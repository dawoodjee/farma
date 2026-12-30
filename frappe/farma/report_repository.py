# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Frappe storage adapter for the Farma v0.2 simple daily report.

Implements the repository interface expected by ``farma.report_engine``:

* ``Farma Daily Report`` — one document per (farm_key, report_date), named by
  the stable opaque report id (``FR-...``); structured columns for events,
  server-computed totals, client/server timestamps, validation metadata, source,
  plus child tables for livestock and feed rows.
* ``Farma Daily Report Livestock`` and ``Farma Daily Report Feed`` — child
  tables preserving the client's row order (``idx``); read back ordered by idx
  so the canonical report round-trips exactly.
* ``Farma Farm`` — auto-provisioned with ``code = farm_key`` on the first valid
  save for an unknown key.  No Frappe user, member row, or API key is created
  for simple-app reporters.

Canonical reports are rebuilt from the structured columns/child rows (not from
the ``payload_json`` blob), so Desk edits and server-side processing see the
same data the API returns.  ``payload_json`` is still maintained as a canonical
snapshot for convenience and compatibility with the v0.1 pattern.

Reads use small indexed SQL queries; writes go through the ORM so DocType
metadata, controllers and child-table handling run normally.
"""

from __future__ import annotations

import hashlib
import json
import re
import time

import frappe

from farma.report_schema import (
	REPORT_SOURCE,
	VALIDATION_STATUS,
	VALIDATION_VERSION,
	ReportConflict,
	ReportFarmExists,
	ReportStoreError,
	canonical_number,
	canonical_report,
)
from farma.sync_schema import build_title, columns_from_payload, payload_from_columns

REPORT_DOCTYPE = "Farma Daily Report"
LIVESTOCK_DOCTYPE = "Farma Daily Report Livestock"
FEED_DOCTYPE = "Farma Daily Report Feed"
FARM_DOCTYPE = "Farma Farm"

_HTML_TAG_RE = re.compile(r"<[^>]+>")

_REPORT_COLUMNS = (
	"name, report_id, farm_key, farm, report_date, farm_name, reporter_name, "
	"births, mortality, sold, culled, "
	"total_livestock, total_births, total_mortality, total_sold, total_culled, "
	"total_feed_used, total_feed_balance, "
	"updated_at, server_updated_at, validated_at, "
	"validation_status, validation_version, source"
)

_FARM_COLUMNS = "name, code, farm_name, owner_name, updated_at"


def _now_ms() -> int:
	return int(time.time() * 1000)


def _clean_error(exc: BaseException) -> str:
	text = _HTML_TAG_RE.sub(" ", str(exc or ""))
	text = " ".join(text.split())
	return text[:280] or exc.__class__.__name__


def _dumps(value) -> str:
	return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def _date_str(value) -> str:
	if value is None:
		return ""
	if hasattr(value, "isoformat"):
		return value.isoformat()
	return str(value)


def _int_or_zero(value) -> int:
	try:
		return int(value or 0)
	except (TypeError, ValueError):
		return 0


class FrappeReportRepository:
	"""Frappe-backed storage for the simple daily-report API."""

	# -- environment -------------------------------------------------------

	def now_ms(self) -> int:
		return _now_ms()

	def log_exception(self, title: str, detail: str = "") -> None:
		try:
			frappe.log_error(title=(title or "Farma daily report error")[:140], message=detail or frappe.get_traceback())
		except Exception:
			pass

	# -- transaction -------------------------------------------------------

	def commit(self) -> None:
		frappe.db.commit()

	def savepoint(self, name: str) -> None:
		frappe.db.savepoint(name)

	def rollback_to(self, name: str) -> None:
		frappe.db.rollback(save_point=name)

	# -- farms -------------------------------------------------------------

	def _farm_from_row(self, row) -> dict:
		code = (row.get("code") or "").strip()
		return {
			"record_id": row.get("name"),
			"code": code,
			"farm_key": code.upper(),
			"farm_name": row.get("farm_name") or "",
			"owner_name": row.get("owner_name") or "",
			"updated_at": _int_or_zero(row.get("updated_at")),
		}

	def find_farm_by_key(self, farm_key: str):
		"""Look up a farm by its capability key (case-insensitive on ``code``)."""
		rows = frappe.db.sql(
			f"select {_FARM_COLUMNS} from `tab{FARM_DOCTYPE}` where lower(code) = lower(%s) order by name limit 1",
			(farm_key,),
			as_dict=True,
		)
		return self._farm_from_row(rows[0]) if rows else None

	def _free_farm_record_id(self, farm_key: str) -> str:
		for candidate in (
			farm_key,
			f"farm-{farm_key}",
			f"farm-{farm_key}-2",
			f"farm-{farm_key}-3",
		):
			if not frappe.db.exists(FARM_DOCTYPE, candidate):
				return candidate
		digest = hashlib.sha1(farm_key.encode("utf-8")).hexdigest()[:16]
		return f"farm-{digest}"

	def create_farm(self, farm_key: str, farm_name: str, reporter_name: str) -> dict:
		"""Auto-provision a Farma Farm for a farm key (no users/members created)."""
		last_exc: BaseException | None = None
		for _ in range(3):
			if self.find_farm_by_key(farm_key) is not None:
				raise ReportFarmExists(farm_key)
			farm_id = self._free_farm_record_id(farm_key)
			now = self.now_ms()
			payload = {
				"id": farm_id,
				"name": farm_name,
				"code": farm_key,
				"production_type": "",
				"currency": "",
				"weight_unit": "",
				"feed_unit": "",
				"feed_bag_kg": 0,
				"default_withdrawal_days": 0,
				"owner_name": reporter_name or "",
				"created_at": now,
				"updated_at": now,
			}
			doc = frappe.new_doc(FARM_DOCTYPE)
			doc.update(columns_from_payload("farm", payload))
			doc.record_id = farm_id
			doc.payload_json = _dumps(payload)
			doc.title = build_title("farm", payload)
			doc.flags.from_sync = True
			doc.flags.ignore_links = True
			try:
				doc.insert(ignore_permissions=True)
			except (frappe.DuplicateEntryError, frappe.UniqueValidationError) as exc:
				last_exc = exc
				if self.find_farm_by_key(farm_key) is not None:
					raise ReportFarmExists(farm_key) from exc
				continue
			except frappe.ValidationError as exc:
				raise ReportStoreError(f"could not create farm for key: {_clean_error(exc)}") from None
			farm = self.find_farm_by_key(farm_key)
			if farm is None:  # pragma: no cover - insert succeeded but lookup missed
				raise ReportStoreError("created farm could not be read back")
			return farm
		raise ReportConflict(f"could not allocate a Farma Farm record for {farm_key}") from last_exc

	def update_farm_display(self, farm_key: str, farm_name: str, reporter_name: str = "") -> None:
		"""Keep the Farma Farm display data in step with the latest report.

		``farm_name`` always follows the latest report; ``owner_name`` only
		changes when the latest report carries a non-blank reporter name (so a
		blank reporter does not wipe a known name).  Lookups stay keyed by
		``code = farm_key``.
		"""
		farm = self.find_farm_by_key(farm_key)
		if farm is None:
			return
		doc = frappe.get_doc(FARM_DOCTYPE, farm["record_id"])
		new_name = farm_name or doc.farm_name or ""
		new_owner = reporter_name or doc.owner_name or ""
		if (doc.farm_name or "") == new_name and (doc.owner_name or "") == new_owner:
			return
		now = self.now_ms()
		try:
			payload = payload_from_columns("farm", doc)
		except Exception:
			payload = {}
		payload["id"] = doc.name
		payload["name"] = new_name
		payload["code"] = doc.code or farm_key
		payload["owner_name"] = new_owner
		payload["created_at"] = _int_or_zero(doc.created_at) or now
		payload["updated_at"] = now
		doc.farm_name = new_name
		doc.owner_name = new_owner
		doc.updated_at = now
		doc.payload_json = _dumps(payload)
		doc.title = build_title("farm", payload)
		doc.flags.from_sync = True
		doc.flags.ignore_links = True
		try:
			doc.save(ignore_permissions=True)
		except frappe.ValidationError as exc:
			raise ReportStoreError(f"could not update farm display data: {_clean_error(exc)}") from None

	# -- report reads ------------------------------------------------------

	def _child_rows(self, names: list[str]) -> tuple[dict[str, list[dict]], dict[str, list[dict]]]:
		"""Load child rows for several reports in two queries, preserving idx order."""
		livestock: dict[str, list[dict]] = {name: [] for name in names}
		feeds: dict[str, list[dict]] = {name: [] for name in names}
		if not names:
			return livestock, feeds
		placeholders = ", ".join(["%s"] * len(names))
		params = tuple(names)
		live_rows = frappe.db.sql(
			f"select parent, species, `count` from `tab{LIVESTOCK_DOCTYPE}` "
			f"where parent in ({placeholders}) order by parent asc, idx asc",
			params,
			as_dict=True,
		)
		for row in live_rows:
			livestock.setdefault(row.get("parent"), []).append(
				{"species": row.get("species") or "", "count": _int_or_zero(row.get("count"))}
			)
		feed_rows = frappe.db.sql(
			f"select parent, feed_name, balance, used_today from `tab{FEED_DOCTYPE}` "
			f"where parent in ({placeholders}) order by parent asc, idx asc",
			params,
			as_dict=True,
		)
		for row in feed_rows:
			feeds.setdefault(row.get("parent"), []).append(
				{
					"name": row.get("feed_name") or "",
					"balance": canonical_number(row.get("balance")),
					"used_today": canonical_number(row.get("used_today")),
				}
			)
		return livestock, feeds

	def _canonical_from_row(self, row, livestock_rows: list[dict], feed_rows: list[dict]) -> dict:
		totals = {
			"livestock": _int_or_zero(row.get("total_livestock")),
			"births": _int_or_zero(row.get("total_births")),
			"mortality": _int_or_zero(row.get("total_mortality")),
			"sold": _int_or_zero(row.get("total_sold")),
			"culled": _int_or_zero(row.get("total_culled")),
			"feed_used": canonical_number(row.get("total_feed_used")),
			"feed_balance": canonical_number(row.get("total_feed_balance")),
		}
		events = {
			"births": _int_or_zero(row.get("births")),
			"mortality": _int_or_zero(row.get("mortality")),
			"sold": _int_or_zero(row.get("sold")),
			"culled": _int_or_zero(row.get("culled")),
		}
		return canonical_report(
			report_id=row.get("report_id") or row.get("name") or "",
			farm_key=row.get("farm_key") or "",
			report_date=_date_str(row.get("report_date")),
			farm_name=row.get("farm_name") or "",
			reporter_name=row.get("reporter_name") or "",
			livestock=livestock_rows,
			events=events,
			feeds=feed_rows,
			totals=totals,
			updated_at=_int_or_zero(row.get("updated_at")),
			server_updated_at=_int_or_zero(row.get("server_updated_at")),
			validated_at=_int_or_zero(row.get("validated_at")),
			validation_status=row.get("validation_status") or VALIDATION_STATUS,
			validation_version=_int_or_zero(row.get("validation_version")) or VALIDATION_VERSION,
		)

	def _canonical_for_rows(self, rows: list) -> list[dict]:
		if not rows:
			return []
		names = [row.get("name") for row in rows]
		livestock, feeds = self._child_rows(names)
		return [
			self._canonical_from_row(row, livestock.get(row.get("name"), []), feeds.get(row.get("name"), []))
			for row in rows
		]

	def _get_report_by_id(self, report_id: str):
		rows = frappe.db.sql(
			f"select {_REPORT_COLUMNS} from `tab{REPORT_DOCTYPE}` where name = %s limit 1",
			(report_id,),
			as_dict=True,
		)
		if not rows:
			return None
		return self._canonical_for_rows(rows)[0]

	def get_report(self, farm_key: str, report_date: str):
		"""Canonical report for (farm_key, report_date), or ``None``."""
		rows = frappe.db.sql(
			f"select {_REPORT_COLUMNS} from `tab{REPORT_DOCTYPE}` "
			"where farm_key = %s and report_date = %s order by name asc limit 1",
			(farm_key, report_date),
			as_dict=True,
		)
		return self._canonical_for_rows(rows)[0] if rows else None

	def get_latest_report(self, farm_key: str):
		"""Canonical report with the highest report_date for the farm, or ``None``."""
		rows = frappe.db.sql(
			f"select {_REPORT_COLUMNS} from `tab{REPORT_DOCTYPE}` "
			"where farm_key = %s order by report_date desc, name desc limit 1",
			(farm_key,),
			as_dict=True,
		)
		return self._canonical_for_rows(rows)[0] if rows else None

	def list_reports(self, farm_key: str, limit: int = 1000) -> list[dict]:
		"""Return up to ``limit`` most recent reports, sorted by report_date ascending."""
		try:
			limit_int = max(1, min(int(limit or 1000), 10000))
		except (TypeError, ValueError):
			limit_int = 1000
		rows = frappe.db.sql(
			f"select {_REPORT_COLUMNS} from `tab{REPORT_DOCTYPE}` "
			f"where farm_key = %s order by report_date desc, name desc limit {limit_int}",
			(farm_key,),
			as_dict=True,
		)
		return self._canonical_for_rows(list(reversed(rows)))

	# -- report write ------------------------------------------------------

	def write_report(self, record: dict, *, create: bool) -> dict:
		"""Insert or update one Farma Daily Report from a validated record.

		Returns the canonical report read back from storage.  Raises
		:class:`ReportConflict` when another request created/changed the report
		concurrently (the engine then re-reads and applies stale/idempotent
		rules), and :class:`ReportStoreError` for other persistence failures.
		"""
		report_id = str(record.get("id") or "")
		if not report_id:
			raise ReportStoreError("report id is missing")
		farm_key = record["farm_key"]
		report_date = record["report_date"]

		if create:
			if frappe.db.exists(REPORT_DOCTYPE, report_id):
				raise ReportConflict(report_id)
			doc = frappe.new_doc(REPORT_DOCTYPE)
		else:
			if not frappe.db.exists(REPORT_DOCTYPE, report_id):
				raise ReportConflict(report_id)
			doc = frappe.get_doc(REPORT_DOCTYPE, report_id)
			if (doc.farm_key or "") != farm_key or _date_str(doc.report_date) != report_date:
				raise ReportConflict(report_id)

		farm = self.find_farm_by_key(farm_key)
		events = record["events"]
		totals = record["totals"]
		livestock = [
			{"species": row["species"], "count": int(row["count"])} for row in record["livestock"]
		]
		feeds = [
			{"feed_name": row["name"], "balance": row["balance"], "used_today": row["used_today"]}
			for row in record["feeds"]
		]

		doc.report_id = report_id
		doc.farm_key = farm_key
		doc.farm = farm["record_id"] if farm else None
		doc.report_date = report_date
		doc.farm_name = record["farm_name"]
		doc.reporter_name = record.get("reporter_name") or ""
		doc.births = int(events["births"])
		doc.mortality = int(events["mortality"])
		doc.sold = int(events["sold"])
		doc.culled = int(events["culled"])
		doc.total_livestock = int(totals["livestock"])
		doc.total_births = int(totals["births"])
		doc.total_mortality = int(totals["mortality"])
		doc.total_sold = int(totals["sold"])
		doc.total_culled = int(totals["culled"])
		doc.total_feed_used = totals["feed_used"]
		doc.total_feed_balance = totals["feed_balance"]
		doc.updated_at = int(record["updated_at"])
		doc.server_updated_at = int(record["server_updated_at"])
		doc.validated_at = int(record["validated_at"])
		doc.validation_status = record.get("validation_status") or VALIDATION_STATUS
		doc.validation_version = int(record.get("validation_version") or VALIDATION_VERSION)
		doc.source = record.get("source") or REPORT_SOURCE
		doc.title = f"{report_date} · {record['farm_name']}"[:140]
		doc.set("livestock", livestock)
		doc.set("feeds", feeds)
		doc.payload_json = _dumps(
			canonical_report(
				report_id=report_id,
				farm_key=farm_key,
				report_date=report_date,
				farm_name=record["farm_name"],
				reporter_name=record.get("reporter_name") or "",
				livestock=livestock,
				events={key: int(events[key]) for key in ("births", "mortality", "sold", "culled")},
				feeds=[{"name": row["name"], "balance": row["balance"], "used_today": row["used_today"]} for row in record["feeds"]],
				totals=totals,
				updated_at=int(record["updated_at"]),
				server_updated_at=int(record["server_updated_at"]),
				validated_at=int(record["validated_at"]),
				validation_status=record.get("validation_status") or VALIDATION_STATUS,
				validation_version=int(record.get("validation_version") or VALIDATION_VERSION),
			)
		)
		doc.flags.from_report_save = True
		doc.flags.ignore_links = True
		try:
			if create:
				doc.insert(ignore_permissions=True)
			else:
				doc.save(ignore_permissions=True)
		except (frappe.DuplicateEntryError, frappe.UniqueValidationError) as exc:
			raise ReportConflict(report_id) from exc
		except frappe.ValidationError as exc:
			raise ReportStoreError(_clean_error(exc)) from None

		stored = self._get_report_by_id(report_id)
		if stored is None:  # pragma: no cover - insert/save succeeded but read failed
			raise ReportStoreError("stored report could not be read back")
		return stored
