# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only

from farma.farma.controllers import FarmaRecord


class FarmaTreatment(FarmaRecord):
	"""Farma Treatment — synced entity ``treatment`` (see farma/sync_schema.py)."""

	entity = "treatment"
