# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only

from farma.farma.controllers import FarmaRecord


class FarmaLivestockEvent(FarmaRecord):
	"""Farma Livestock Event — synced entity ``livestock_event`` (see farma/sync_schema.py)."""

	entity = "livestock_event"
