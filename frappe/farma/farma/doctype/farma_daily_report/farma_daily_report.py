# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only

"""Farma Daily Report controller (v0.2 simple-app daily reports).

The simple-app API writes reports with ``flags.from_report_save`` after full
validation; this controller still recomputes server-side totals, the Desk
title and the canonical ``payload_json`` snapshot so Desk edits and scripts
cannot corrupt them.  Reports are created by the API (one per farm key + date);
Desk access is for administrators to view/query and correct data.
"""

from __future__ import annotations

import json
import time

from frappe.model.document import Document

from farma.report_schema import (
	VALIDATION_STATUS,
	VALIDATION_VERSION,
	canonical_number,
	canonical_report,
	compute_totals,
)


def _date_str(value) -> str:
	if value is None:
		return ""
	if hasattr(value, "isoformat"):
		return value.isoformat()
	return str(value)


class FarmaDailyReport(Document):
	"""Farma Daily Report — one current daily report per farm key + report date."""

	def _rows(self):
		livestock = [
			{"species": (row.species or "").strip(), "count": int(row.count or 0)}
			for row in (self.livestock or [])
		]
		feeds = [
			{
				"name": (row.feed_name or "").strip(),
				"balance": canonical_number(row.balance),
				"used_today": canonical_number(row.used_today),
			}
			for row in (self.feeds or [])
		]
		return livestock, feeds

	def _refresh_derived(self, livestock, feeds, events, totals) -> None:
		"""Recompute totals/title/payload_json (server-owned derived data)."""
		self.total_livestock = totals["livestock"]
		self.total_births = totals["births"]
		self.total_mortality = totals["mortality"]
		self.total_sold = totals["sold"]
		self.total_culled = totals["culled"]
		self.total_feed_used = totals["feed_used"]
		self.total_feed_balance = totals["feed_balance"]
		self.title = f"{_date_str(self.report_date)} · {self.farm_name or ''}".strip(" ·")[:140]
		self.payload_json = json.dumps(
			canonical_report(
				report_id=self.report_id or self.name or "",
				farm_key=self.farm_key or "",
				report_date=_date_str(self.report_date),
				farm_name=self.farm_name or "",
				reporter_name=self.reporter_name or "",
				livestock=livestock,
				events=events,
				feeds=feeds,
				totals=totals,
				updated_at=int(self.updated_at or 0),
				server_updated_at=int(self.server_updated_at or 0),
				validated_at=int(self.validated_at or 0),
				validation_status=self.validation_status or VALIDATION_STATUS,
				validation_version=int(self.validation_version or VALIDATION_VERSION),
			),
			ensure_ascii=False,
			separators=(",", ":"),
		)

	def validate(self):
		if self.report_id:
			self.report_id = str(self.report_id).strip()
		if self.farm_key:
			self.farm_key = str(self.farm_key).strip().upper()
		if self.report_date and hasattr(self.report_date, "isoformat"):
			self.report_date = self.report_date.isoformat()
		livestock, feeds = self._rows()
		events = {
			"births": int(self.births or 0),
			"mortality": int(self.mortality or 0),
			"sold": int(self.sold or 0),
			"culled": int(self.culled or 0),
		}
		totals = compute_totals(livestock, events, feeds)

		if getattr(self.flags, "from_report_save", False):
			# API write: identity, timestamps, validation metadata and source were
			# set by the report repository from already-validated input.
			self._refresh_derived(livestock, feeds, events, totals)
			return

		# Desk / script write: keep metadata + canonical snapshot consistent.
		now = int(time.time() * 1000)
		if not self.source:
			self.source = "desk"
		if not self.validation_status:
			self.validation_status = VALIDATION_STATUS
		if not self.validation_version:
			self.validation_version = VALIDATION_VERSION
		if not self.updated_at:
			self.updated_at = now
		if self.is_new() or not self.validated_at:
			self.validated_at = now
		self.server_updated_at = now
		self._refresh_derived(livestock, feeds, events, totals)
