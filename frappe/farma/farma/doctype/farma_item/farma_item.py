# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only

from farma.farma.controllers import FarmaRecord


class FarmaItem(FarmaRecord):
	"""Farma Item — synced entity ``item`` (see farma/sync_schema.py)."""

	entity = "item"
