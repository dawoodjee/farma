# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only

from frappe.model.document import Document


class FarmaBridgeLog(Document):
	"""Audit row for the optional ERPNext bridge (successes, errors and skips)."""

	def validate(self):
		if not self.title:
			parts = [self.entity or "", self.record_id or "", self.action or "", self.status or ""]
			self.title = (" · ".join(p for p in parts if p) or "Bridge log")[:140]
		if not self.logged_at:
			from frappe.utils import now_datetime

			self.logged_at = now_datetime()
