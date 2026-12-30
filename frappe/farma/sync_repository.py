# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Frappe storage adapter for the Farma sync engine.

Implements the repository interface expected by ``farma.sync_engine`` using
Frappe's ORM for writes (so DocType validation, naming and hooks still run) and
small indexed SQL queries for reads.  Every record keeps:

* explicit columns mirroring the contract fields (usable in Desk list/report
  views and for LWW timestamps), and
* a canonical ``payload_json`` blob that is what ``sync_pull`` returns, so the
  payload shape is exact (nulls, number types and ``components_json`` arrays
  survive the round trip).
"""

from __future__ import annotations

import json
import re
import time

import frappe

from farma.sync_schema import (
	ENTITIES,
	SYNC_ENTITIES,
	FarmAlreadyExists,
	FarmIdConflict,
	RecordConflict,
	RecordInvalid,
	build_title,
	columns_from_payload,
	member_id_for,
	payload_from_columns,
)

_HTML_TAG_RE = re.compile(r"<[^>]+>")


def _now_ms() -> int:
	return int(time.time() * 1000)


def _clean_error(exc: BaseException) -> str:
	text = _HTML_TAG_RE.sub(" ", str(exc or ""))
	text = " ".join(text.split())
	return text[:280] or exc.__class__.__name__


def _dumps(payload) -> str:
	return json.dumps(payload, ensure_ascii=False, separators=(",", ":"))


class FrappeRepository:
	"""Repository backed by Frappe DocTypes (see ``sync_engine`` for the interface)."""

	# -- environment -------------------------------------------------------

	def now_ms(self) -> int:
		return _now_ms()

	def current_user(self) -> str:
		return frappe.session.user

	def display_name_for(self, user: str) -> str:
		if not user or user == "Guest":
			return ""
		try:
			full_name = frappe.db.get_value("User", user, "full_name")
		except Exception:
			full_name = None
		return (full_name or user or "").strip()

	def log_exception(self, title: str, detail: str = "") -> None:
		try:
			frappe.log_error(title=(title or "Farma sync error")[:140], message=detail or frappe.get_traceback())
		except Exception:
			pass

	# -- transaction -------------------------------------------------------

	def commit(self) -> None:
		frappe.db.commit()

	def savepoint(self, name: str) -> None:
		frappe.db.savepoint(name)

	def rollback_to(self, name: str) -> None:
		frappe.db.rollback(save_point=name)

	# -- payload helpers ---------------------------------------------------

	def _payload_from_row(self, entity: str, doctype: str, row, farm_id: str) -> dict:
		"""Return the canonical contract payload for a DB row."""
		spec = ENTITIES[entity]
		name = row.get("name")
		updated_at = int(row.get("updated_at") or 0)
		raw = row.get("payload_json")
		payload = None
		if raw:
			try:
				parsed = json.loads(raw)
			except (TypeError, ValueError):
				parsed = None
			if isinstance(parsed, dict) and all(k in parsed for k in spec.keys):
				payload = {k: parsed.get(k) for k in spec.keys}
		if payload is None:
			# Fallback for rows typed in Desk/scripts without a payload blob.
			try:
				doc = frappe.get_doc(doctype, name)
				payload = payload_from_columns(entity, doc)
			except Exception:
				payload = payload_from_columns(entity, row)
		payload["id"] = name
		if entity == "farm":
			payload["code"] = row.get("code") or payload.get("code") or ""
		else:
			payload["farm_id"] = farm_id or row.get("farm_id")
		payload["updated_at"] = updated_at
		return payload

	# -- farms -------------------------------------------------------------

	def _farm_from_row(self, row) -> dict:
		farm_id = row.get("name")
		payload = self._payload_from_row("farm", "Farma Farm", row, farm_id)
		return {
			"record_id": farm_id,
			"code": payload.get("code") or row.get("code") or "",
			"payload": payload,
			"updated_at": int(row.get("updated_at") or 0),
		}

	_FARM_COLUMNS = "name, code, payload_json, updated_at"

	def find_farm_by_code(self, code: str):
		rows = frappe.db.sql(
			f"select {self._FARM_COLUMNS} from `tabFarma Farm` where lower(code) = lower(%s) order by name limit 1",
			(code,),
			as_dict=True,
		)
		return self._farm_from_row(rows[0]) if rows else None

	def get_farm(self, farm_id: str):
		if not farm_id:
			return None
		rows = frappe.db.sql(
			f"select {self._FARM_COLUMNS} from `tabFarma Farm` where name = %s limit 1",
			(farm_id,),
			as_dict=True,
		)
		return self._farm_from_row(rows[0]) if rows else None

	def create_farm(self, farm_id: str, payload: dict, updated_at: int, user: str, owner_display_name: str) -> None:
		if frappe.db.exists("Farma Farm", farm_id):
			existing_code = frappe.db.get_value("Farma Farm", farm_id, "code") or ""
			if existing_code.lower() == (payload.get("code") or "").lower():
				raise FarmAlreadyExists(payload.get("code"))
			raise FarmIdConflict(f"farm id '{farm_id}' is already in use")
		dupe = frappe.db.sql(
			"select name from `tabFarma Farm` where lower(code) = lower(%s) limit 1", (payload.get("code"),)
		)
		if dupe:
			raise FarmAlreadyExists(payload.get("code"))

		doc = frappe.new_doc("Farma Farm")
		doc.update(columns_from_payload("farm", payload))
		doc.record_id = farm_id
		doc.payload_json = _dumps(payload)
		doc.title = build_title("farm", payload)
		doc.flags.from_sync = True
		doc.flags.ignore_links = True
		try:
			doc.insert(ignore_permissions=True)
		except (frappe.DuplicateEntryError, frappe.UniqueValidationError) as exc:
			if frappe.db.exists("Farma Farm", farm_id):
				raise FarmIdConflict(f"farm id '{farm_id}' is already in use") from exc
			raise FarmAlreadyExists(payload.get("code")) from exc
		except frappe.ValidationError as exc:
			raise RecordInvalid(_clean_error(exc)) from None

		self.add_member(
			farm_id,
			payload.get("code") or "",
			user,
			"Owner",
			owner_display_name or payload.get("owner_name") or user,
			_now_ms(),
		)

	def update_farm(self, farm_id: str, payload: dict, updated_at: int) -> None:
		doc = frappe.get_doc("Farma Farm", farm_id)
		columns = columns_from_payload("farm", payload)
		for fieldname, value in columns.items():
			if fieldname == "record_id":
				continue
			doc.set(fieldname, value)
		doc.payload_json = _dumps(payload)
		doc.title = build_title("farm", payload)
		doc.flags.from_sync = True
		doc.flags.ignore_links = True
		try:
			doc.save(ignore_permissions=True)
		except frappe.ValidationError as exc:
			raise RecordInvalid(_clean_error(exc)) from None

	# -- members -----------------------------------------------------------

	_MEMBER_COLUMNS = "name, farm_id, user, display_name, role, active, updated_at"

	def _member_payload(self, row) -> dict:
		return {
			"id": row.get("name"),
			"farm_id": row.get("farm_id"),
			"user": row.get("user"),
			"display_name": row.get("display_name") or "",
			"role": row.get("role") or "Worker",
			"active": 1 if row.get("active") else 0,
			"updated_at": int(row.get("updated_at") or 0),
		}

	def _member_rows(self, where: str, values: tuple, order: str = "order by name asc") -> list:
		return frappe.db.sql(
			f"select {self._MEMBER_COLUMNS} from `tabFarma Member` where {where} {order}",
			values,
			as_dict=True,
		)

	def _get_member_by_id(self, member_id: str):
		rows = self._member_rows("name = %s", (member_id,), order="limit 1")
		return self._member_payload(rows[0]) if rows else None

	def get_member(self, farm_id: str, user: str):
		rows = self._member_rows("farm_id = %s and lower(user) = lower(%s)", (farm_id, user), order="limit 1")
		return self._member_payload(rows[0]) if rows else None

	def list_members(self, farm_id: str) -> list[dict]:
		return [self._member_payload(row) for row in self._member_rows("farm_id = %s", (farm_id,))]

	def add_member(self, farm_id: str, farm_code: str, user: str, role: str, display_name: str, now_ms: int) -> dict:
		member_id = member_id_for(farm_code, user)
		if frappe.db.exists("Farma Member", member_id):
			raise RecordConflict(member_id)
		payload = {
			"id": member_id,
			"farm_id": farm_id,
			"user": user,
			"display_name": display_name or user,
			"role": role,
			"active": 1,
			"updated_at": int(now_ms),
		}
		doc = frappe.new_doc("Farma Member")
		doc.update(columns_from_payload("member", payload))
		doc.record_id = member_id
		doc.title = build_title("member", payload)
		doc.flags.from_sync = True
		doc.flags.ignore_links = True
		try:
			doc.insert(ignore_permissions=True)
		except (frappe.DuplicateEntryError, frappe.UniqueValidationError) as exc:
			raise RecordConflict(member_id) from exc
		except frappe.ValidationError as exc:
			raise RecordInvalid(_clean_error(exc)) from None
		return self.get_member(farm_id, user) or payload

	def update_member(
		self,
		member_id: str,
		*,
		role: str | None = None,
		active: int | None = None,
		display_name: str | None = None,
		now_ms: int = 0,
	) -> dict:
		doc = frappe.get_doc("Farma Member", member_id)
		if role is not None:
			doc.role = role
		if active is not None:
			doc.active = 1 if active else 0
		if display_name is not None:
			doc.display_name = display_name
		doc.updated_at = int(now_ms or _now_ms())
		doc.title = build_title(
			"member",
			{
				"id": doc.record_id or member_id,
				"farm_id": doc.farm_id,
				"user": doc.user,
				"display_name": doc.display_name,
				"role": doc.role,
				"active": 1 if doc.active else 0,
				"updated_at": doc.updated_at,
			},
		)
		doc.flags.from_sync = True
		doc.save(ignore_permissions=True)
		return self._get_member_by_id(member_id) or {
			"id": member_id,
			"farm_id": doc.farm_id,
			"user": doc.user,
			"display_name": doc.display_name or "",
			"role": doc.role,
			"active": 1 if doc.active else 0,
			"updated_at": int(doc.updated_at or 0),
		}

	# -- synced records ----------------------------------------------------

	def get_record_meta(self, entity: str, record_id: str):
		doctype = ENTITIES[entity].doctype
		rows = frappe.db.sql(
			f"select farm_id, updated_at from `tab{doctype}` where name = %s limit 1",
			(record_id,),
			as_dict=True,
		)
		if not rows:
			return None
		return {"farm_id": rows[0].get("farm_id"), "updated_at": int(rows[0].get("updated_at") or 0)}

	def create_record(self, entity: str, record_id: str, payload: dict, updated_at: int) -> None:
		doctype = ENTITIES[entity].doctype
		if frappe.db.exists(doctype, record_id):
			raise RecordConflict(record_id)
		doc = frappe.new_doc(doctype)
		doc.update(columns_from_payload(entity, payload))
		doc.record_id = record_id
		doc.payload_json = _dumps(payload)
		doc.title = build_title(entity, payload)
		doc.flags.from_sync = True
		doc.flags.ignore_links = True
		try:
			doc.insert(ignore_permissions=True)
		except (frappe.DuplicateEntryError, frappe.UniqueValidationError) as exc:
			raise RecordConflict(record_id) from exc
		except frappe.ValidationError as exc:
			raise RecordInvalid(_clean_error(exc)) from None

	def update_record(self, entity: str, record_id: str, payload: dict, updated_at: int) -> None:
		if entity == "stock_move":
			raise RecordInvalid("stock moves are append-only")
		doctype = ENTITIES[entity].doctype
		doc = frappe.get_doc(doctype, record_id)
		if doc.farm_id != payload.get("farm_id"):
			raise RecordInvalid("record belongs to another farm")
		for fieldname, value in columns_from_payload(entity, payload).items():
			if fieldname in ("record_id", "farm_id"):
				continue
			doc.set(fieldname, value)
		doc.payload_json = _dumps(payload)
		doc.title = build_title(entity, payload)
		doc.flags.from_sync = True
		doc.flags.ignore_links = True
		try:
			doc.save(ignore_permissions=True)
		except frappe.ValidationError as exc:
			raise RecordInvalid(_clean_error(exc)) from None

	def list_records(self, farm_id: str) -> list[dict]:
		envelopes: list[dict] = []
		for entity in SYNC_ENTITIES:
			doctype = ENTITIES[entity].doctype
			rows = frappe.db.sql(
				f"select name, farm_id, payload_json, updated_at from `tab{doctype}` "
				"where farm_id = %s order by updated_at asc, name asc",
				(farm_id,),
				as_dict=True,
			)
			for row in rows:
				updated = int(row.get("updated_at") or 0)
				envelopes.append(
					{
						"entity": entity,
						"record_id": row.get("name"),
						"payload": self._payload_from_row(entity, doctype, row, farm_id),
						"updated_at": updated,
					}
				)
		return envelopes
