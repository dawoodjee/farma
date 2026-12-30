# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Shared Document controllers for synced Farma records.

The sync API writes records with ``flags.from_sync = True`` and already knows
the exact contract payload/timestamps, so the controller leaves those writes
alone.  Anything else (a Desk edit, an import script, the ERPNext bridge) is
treated as a new write: the row gets a fresh millisecond timestamp so Android
clients pull it, and the stored ``payload_json`` is rebuilt from the columns.
"""

from __future__ import annotations

import json
import time

import frappe
from frappe.model.document import Document

from farma.sync_schema import build_title, payload_from_columns


def _now_ms() -> int:
	return int(time.time() * 1000)


def _is_internal_write(doc) -> bool:
	return bool(getattr(doc.flags, "from_sync", False) or getattr(doc.flags, "from_bridge", False))


class FarmaRecord(Document):
	"""Base controller for every client-synced Farma DocType."""

	#: contract entity name (set by each DocType controller)
	entity: str | None = None
	#: append-only entities refuse Desk edits after creation
	append_only: bool = False

	def validate(self):
		if _is_internal_write(self):
			return
		entity = self.entity
		if not entity:
			return

		if self.append_only and not self.is_new():
			frappe.throw(
				"Farma stock moves are append-only and cannot be edited. "
				"Append an Adjustment stock move instead."
			)

		now = _now_ms()
		if self.is_new():
			if not self.updated_at:
				self.updated_at = now
			if entity != "member" and not self.created_at:
				self.created_at = self.updated_at
		else:
			# A Desk/script edit is a new client-visible version.
			self.updated_at = now

		if entity == "member":
			self.title = build_title("member", payload_from_columns("member", self))
			return

		payload = payload_from_columns(entity, self)
		payload["id"] = self.record_id or self.name or ""
		payload["updated_at"] = int(self.updated_at or 0)
		if entity == "farm":
			payload["code"] = self.code or ""
		else:
			payload["farm_id"] = self.farm_id
		self.payload_json = json.dumps(payload, ensure_ascii=False, separators=(",", ":"))
		self.title = build_title(entity, payload)


class FarmaStockMoveRecord(FarmaRecord):
	"""Append-only stock move controller shared by Farma Stock Move."""

	entity = "stock_move"
	append_only = True
