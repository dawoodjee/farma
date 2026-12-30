# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""In-memory repository used to unit-test the sync engine without a Frappe site.

It implements the same duck-typed repository interface as
``farma.sync_repository.FrappeRepository`` (plus savepoints via deep copies and
injectable write failures for rollback tests).
"""

from __future__ import annotations

import copy
from typing import Any

from farma.sync_engine import set_member_role, remove_member
from farma.sync_engine import sync_push, sync_pull, join_farm
from farma.sync_schema import (
	ENTITIES,
	ROLES,
	SYNC_ENTITIES,
	FarmAlreadyExists,
	FarmIdConflict,
	RecordConflict,
	RecordInvalid,
	build_title,
	member_id_for,
)


class InMemoryRepository:
	def __init__(self, *, now_ms: int = 1_800_000_000_000, user: str = "owner@example.com", display_names: dict | None = None):
		self.clock = int(now_ms)
		self.user = user
		self.display_names = dict(display_names or {})
		self.farms: dict[str, dict] = {}
		self.members: dict[str, dict] = {}
		self.records: dict[str, dict[str, dict]] = {entity: {} for entity in SYNC_ENTITIES}
		self.commits = 0
		self.errors: list[tuple[str, str]] = []
		self.snapshots: dict[str, tuple] = {}
		# failure injection for tests
		self.fail_writes: dict[tuple[str, str], BaseException] = {}
		self.fail_farm_create: BaseException | None = None
		self.fail_farm_update: BaseException | None = None
		self.fail_member_add: BaseException | None = None

	# -- environment -------------------------------------------------------

	def now_ms(self) -> int:
		return self.clock

	def advance(self, ms: int) -> None:
		self.clock += int(ms)

	def current_user(self) -> str:
		return self.user

	def switch_user(self, user: str) -> None:
		self.user = user

	def display_name_for(self, user: str) -> str:
		if user in self.display_names:
			return self.display_names[user]
		return user.split("@")[0] if user else ""

	def log_exception(self, title: str, detail: str = "") -> None:
		self.errors.append((title, detail))

	# -- transaction -------------------------------------------------------

	def _state(self):
		return (copy.deepcopy(self.farms), copy.deepcopy(self.members), copy.deepcopy(self.records))

	def _restore(self, state) -> None:
		self.farms, self.members, self.records = state

	def commit(self) -> None:
		self.commits += 1

	def savepoint(self, name: str) -> None:
		self.snapshots[name] = self._state()

	def rollback_to(self, name: str) -> None:
		state = self.snapshots.pop(name, None)
		if state is not None:
			self._restore(state)

	# -- farms -------------------------------------------------------------

	def find_farm_by_code(self, code: str):
		for farm in self.farms.values():
			if (farm.get("code") or "").lower() == (code or "").lower():
				return copy.deepcopy(farm)
		return None

	def get_farm(self, farm_id: str):
		farm = self.farms.get(farm_id)
		return copy.deepcopy(farm) if farm else None

	def create_farm(self, farm_id: str, payload: dict, updated_at: int, user: str, owner_display_name: str) -> None:
		if self.fail_farm_create is not None:
			raise self.fail_farm_create
		code = payload.get("code") or ""
		if farm_id in self.farms:
			if (self.farms[farm_id].get("code") or "").lower() == code.lower():
				raise FarmAlreadyExists(code)
			raise FarmIdConflict(f"farm id '{farm_id}' is already in use")
		if any((f.get("code") or "").lower() == code.lower() for f in self.farms.values()):
			raise FarmAlreadyExists(code)
		self.farms[farm_id] = {
			"record_id": farm_id,
			"code": code,
			"payload": copy.deepcopy(payload),
			"updated_at": int(updated_at),
		}
		self.add_member(farm_id, code, user, "Owner", owner_display_name or payload.get("owner_name") or user, self.now_ms())

	def update_farm(self, farm_id: str, payload: dict, updated_at: int) -> None:
		if self.fail_farm_update is not None:
			raise self.fail_farm_update
		farm = self.farms.get(farm_id)
		if farm is None:
			raise RecordConflict(farm_id)
		farm["payload"] = copy.deepcopy(payload)
		farm["code"] = payload.get("code") or farm.get("code") or ""
		farm["updated_at"] = int(updated_at)

	# -- members -----------------------------------------------------------

	def _member_copy(self, payload: dict) -> dict:
		return copy.deepcopy(payload)

	def get_member(self, farm_id: str, user: str):
		for member in self.members.values():
			if member.get("farm_id") == farm_id and (member.get("user") or "").lower() == (user or "").lower():
				return self._member_copy(member)
		return None

	def list_members(self, farm_id: str) -> list[dict]:
		return [self._member_copy(m) for m in sorted(self.members.values(), key=lambda m: m["id"]) if m.get("farm_id") == farm_id]

	def add_member(self, farm_id: str, farm_code: str, user: str, role: str, display_name: str, now_ms: int) -> dict:
		if self.fail_member_add is not None:
			raise self.fail_member_add
		member_id = member_id_for(farm_code, user)
		if member_id in self.members:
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
		self.members[member_id] = payload
		return self._member_copy(payload)

	def update_member(self, member_id: str, *, role=None, active=None, display_name=None, now_ms: int = 0) -> dict:
		member = self.members.get(member_id)
		if member is None:
			raise RecordConflict(member_id)
		if role is not None:
			member["role"] = role
		if active is not None:
			member["active"] = 1 if active else 0
		if display_name is not None:
			member["display_name"] = display_name
		member["updated_at"] = int(now_ms or self.now_ms())
		return self._member_copy(member)

	# -- records -----------------------------------------------------------

	def get_record_meta(self, entity: str, record_id: str):
		rec = self.records[entity].get(record_id)
		if rec is None:
			return None
		return {"farm_id": rec["farm_id"], "updated_at": int(rec["updated_at"])}

	def create_record(self, entity: str, record_id: str, payload: dict, updated_at: int) -> None:
		failure = self.fail_writes.get((entity, record_id))
		if failure is not None:
			raise failure
		if record_id in self.records[entity]:
			raise RecordConflict(record_id)
		self.records[entity][record_id] = {
			"farm_id": payload.get("farm_id"),
			"updated_at": int(updated_at),
			"payload": copy.deepcopy(payload),
		}

	def update_record(self, entity: str, record_id: str, payload: dict, updated_at: int) -> None:
		failure = self.fail_writes.get((entity, record_id))
		if failure is not None:
			raise failure
		if entity == "stock_move":
			raise RecordInvalid("stock moves are append-only")
		rec = self.records[entity].get(record_id)
		if rec is None:
			raise RecordConflict(record_id)
		if rec["farm_id"] != payload.get("farm_id"):
			raise RecordInvalid("record belongs to another farm")
		rec["payload"] = copy.deepcopy(payload)
		rec["updated_at"] = int(updated_at)

	def list_records(self, farm_id: str) -> list[dict]:
		envelopes: list[dict] = []
		for entity in SYNC_ENTITIES:
			rows = [
				(record_id, rec)
				for record_id, rec in self.records[entity].items()
				if rec["farm_id"] == farm_id
			]
			rows.sort(key=lambda pair: (pair[1]["updated_at"], pair[0]))
			for record_id, rec in rows:
				envelopes.append(
					{
						"entity": entity,
						"record_id": record_id,
						"payload": copy.deepcopy(rec["payload"]),
						"updated_at": int(rec["updated_at"]),
					}
				)
		return envelopes

	# -- raw seeding helpers (bypass engine; for tests) --------------------

	def seed_record(self, entity: str, record_id: str, payload: dict, updated_at: int) -> None:
		"""Insert a record without validation; payload id/farm_id/updated_at are overwritten."""
		stored = copy.deepcopy(payload)
		stored["id"] = record_id
		stored["updated_at"] = int(updated_at)
		self.records[entity][record_id] = {
			"farm_id": stored.get("farm_id"),
			"updated_at": int(updated_at),
			"payload": stored,
		}
