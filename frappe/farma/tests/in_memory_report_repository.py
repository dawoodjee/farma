# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""In-memory repository for the Farma v0.2 daily-report engine tests.

Implements the same duck-typed interface as
``farma.report_repository.FrappeReportRepository`` (plus savepoints via deep
copies and injectable failures/races).  No Frappe import is required.
"""

from __future__ import annotations

import copy
from typing import Any

from farma.report_schema import (
	REPORT_SOURCE,
	VALIDATION_STATUS,
	VALIDATION_VERSION,
	ReportConflict,
	ReportFarmExists,
	canonical_report,
)


class InMemoryReportRepository:
	def __init__(self, *, now_ms: int = 1_800_000_000_000):
		self.clock = int(now_ms)
		#: farm_key -> {record_id, farm_key, farm_name, owner_name, updated_at}
		self.farms: dict[str, dict] = {}
		#: report_id -> {"canonical": canonical report, "source": source}
		self.reports: dict[str, dict] = {}
		#: reports "committed" by a simulated concurrent request; not rolled back
		#: by this request's savepoints (like a separate DB transaction).
		self.concurrent_store: dict[str, dict] = {}
		self.commits = 0
		self.errors: list[tuple[str, str]] = []
		self.writes = 0
		self.farm_writes = 0
		self.snapshots: dict[str, tuple] = {}
		# failure / race injection for tests
		self.fail_create_farm: BaseException | None = None
		self.fail_update_farm: BaseException | None = None
		self.fail_write: BaseException | None = None
		self.hide_farm_once = False
		self.create_farm_race_once = False
		self.conflict_on_write_once = False
		#: when set, a simulated concurrent writer stores this record before
		#: raising ReportConflict on the next write attempt.
		self.concurrent_record: dict | None = None

	# -- environment -------------------------------------------------------

	def now_ms(self) -> int:
		return self.clock

	def advance(self, ms: int) -> None:
		self.clock += int(ms)

	def log_exception(self, title: str, detail: str = "") -> None:
		self.errors.append((title, detail))

	# -- transaction -------------------------------------------------------

	def _state(self):
		return (copy.deepcopy(self.farms), copy.deepcopy(self.reports))

	def _restore(self, state) -> None:
		self.farms, self.reports = state

	def commit(self) -> None:
		self.commits += 1

	def savepoint(self, name: str) -> None:
		self.snapshots[name] = self._state()

	def rollback_to(self, name: str) -> None:
		state = self.snapshots.pop(name, None)
		if state is not None:
			self._restore(state)

	# -- farms -------------------------------------------------------------

	def find_farm_by_key(self, farm_key: str):
		if self.hide_farm_once:
			self.hide_farm_once = False
			return None
		farm = self.farms.get(farm_key)
		return copy.deepcopy(farm) if farm else None

	def create_farm(self, farm_key: str, farm_name: str, reporter_name: str) -> dict:
		if self.fail_create_farm is not None:
			raise self.fail_create_farm
		if self.create_farm_race_once:
			# Simulate another request auto-provisioning the farm first.
			self.create_farm_race_once = False
			self.farms[farm_key] = {
				"record_id": farm_key,
				"farm_key": farm_key,
				"farm_name": farm_name,
				"owner_name": reporter_name or "",
				"updated_at": self.now_ms(),
			}
			self.farm_writes += 1
			raise ReportFarmExists(farm_key)
		if farm_key in self.farms:
			raise ReportFarmExists(farm_key)
		self.farms[farm_key] = {
			"record_id": farm_key,
			"farm_key": farm_key,
			"farm_name": farm_name,
			"owner_name": reporter_name or "",
			"updated_at": self.now_ms(),
		}
		self.farm_writes += 1
		return copy.deepcopy(self.farms[farm_key])

	def update_farm_display(self, farm_key: str, farm_name: str, reporter_name: str = "") -> None:
		if self.fail_update_farm is not None:
			raise self.fail_update_farm
		farm = self.farms.get(farm_key)
		if farm is None:
			return
		new_name = farm_name or farm.get("farm_name") or ""
		new_owner = reporter_name or farm.get("owner_name") or ""
		if farm.get("farm_name") == new_name and farm.get("owner_name") == new_owner:
			return
		farm["farm_name"] = new_name
		farm["owner_name"] = new_owner
		farm["updated_at"] = self.now_ms()
		self.farm_writes += 1

	# -- reports -----------------------------------------------------------

	def _store_record(self, record: dict) -> dict:
		report_id = record["id"]
		canonical = canonical_report(
			report_id=report_id,
			farm_key=record["farm_key"],
			report_date=record["report_date"],
			farm_name=record["farm_name"],
			reporter_name=record.get("reporter_name") or "",
			livestock=record["livestock"],
			events=record["events"],
			feeds=record["feeds"],
			totals=record["totals"],
			updated_at=int(record["updated_at"]),
			server_updated_at=int(record["server_updated_at"]),
			validated_at=int(record["validated_at"]),
			validation_status=record.get("validation_status") or VALIDATION_STATUS,
			validation_version=record.get("validation_version") or VALIDATION_VERSION,
		)
		self.reports[report_id] = {
			"canonical": canonical,
			"source": record.get("source") or REPORT_SOURCE,
		}
		return copy.deepcopy(canonical)

	def seed_report(self, record: dict) -> dict:
		"""Store a record directly (bypasses write races; used to test pull caps)."""
		return self._store_record(record)

	def _all_entries(self) -> list[dict]:
		"""Reports visible to reads: own writes shadow concurrent writes by id."""
		merged: dict[str, dict] = dict(self.concurrent_store)
		merged.update(self.reports)
		return list(merged.values())

	def get_report(self, farm_key: str, report_date: str):
		for entry in self._all_entries():
			canonical = entry["canonical"]
			if canonical["farm_key"] == farm_key and canonical["report_date"] == report_date:
				return copy.deepcopy(canonical)
		return None

	def get_latest_report(self, farm_key: str):
		candidates = [
			entry["canonical"] for entry in self._all_entries() if entry["canonical"]["farm_key"] == farm_key
		]
		if not candidates:
			return None
		candidates.sort(key=lambda c: (c["report_date"], c["id"]))
		return copy.deepcopy(candidates[-1])

	def list_reports(self, farm_key: str, limit: int = 1000) -> list[dict]:
		candidates = [
			copy.deepcopy(entry["canonical"])
			for entry in self._all_entries()
			if entry["canonical"]["farm_key"] == farm_key
		]
		candidates.sort(key=lambda c: (c["report_date"], c["id"]))
		try:
			limit_int = max(1, int(limit or 1000))
		except (TypeError, ValueError):
			limit_int = 1000
		return candidates[-limit_int:]

	def write_report(self, record: dict, *, create: bool) -> dict:
		if self.conflict_on_write_once:
			self.conflict_on_write_once = False
			if self.concurrent_record is not None:
				concurrent = self.concurrent_record
				self.concurrent_record = None
				report_id = str(concurrent["id"])
				self.concurrent_store[report_id] = {
					"canonical": canonical_report(
						report_id=report_id,
						farm_key=concurrent["farm_key"],
						report_date=concurrent["report_date"],
						farm_name=concurrent["farm_name"],
						reporter_name=concurrent.get("reporter_name") or "",
						livestock=concurrent["livestock"],
						events=concurrent["events"],
						feeds=concurrent["feeds"],
						totals=concurrent["totals"],
						updated_at=int(concurrent["updated_at"]),
						server_updated_at=int(concurrent["server_updated_at"]),
						validated_at=int(concurrent["validated_at"]),
					),
					"source": REPORT_SOURCE,
				}
			raise ReportConflict(str(record.get("id") or ""))
		if self.fail_write is not None:
			raise self.fail_write
		report_id = str(record.get("id") or "")
		exists = report_id in self.reports or report_id in self.concurrent_store
		if create and exists:
			raise ReportConflict(report_id)
		if not create and not exists:
			raise ReportConflict(report_id)
		self.writes += 1
		return self._store_record(record)
