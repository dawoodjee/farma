# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only

from farma.farma.controllers import FarmaRecord


class FarmaStockMove(FarmaRecord):
	"""Farma Stock Move — synced entity ``stock_move`` (see farma/sync_schema.py)."""

	entity = "stock_move"
	append_only = True
