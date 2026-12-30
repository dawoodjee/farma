# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only

from farma.farma.controllers import FarmaRecord


class FarmaRation(FarmaRecord):
	"""Farma Ration — synced entity ``ration`` (see farma/sync_schema.py)."""

	entity = "ration"
