#!/usr/bin/env python3
"""Developer tool: (re)generate Farma DocType JSON + controller skeletons.

The DocType definitions are derived from ``farma/sync_schema.py`` so the wire
payload contract and the database columns cannot drift apart.  The generated
files are committed to the repository; you only need to run this after changing
the schema::

    python3 dev/generate_doctypes.py

It is intentionally dependency-free (no Frappe import required).
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from farma.sync_schema import ENTITIES, SYNC_ENTITIES, FieldSpec  # noqa: E402

DOCTYPE_DIR = ROOT / "farma" / "farma" / "doctype"
CREATED = "2026-12-30 10:00:00.000000"
MODIFIED = "2026-12-30 10:00:00.000000"

ENTITY_ORDER = ("farm", "member") + SYNC_ENTITIES

LABELS = {
    "record_id": "Record ID",
    "farm_id": "Farm",
    "farm_name": "Farm Name",
    "item_name": "Item Name",
    "livestock_name": "Livestock Name",
    "ration_name": "Ration Name",
    "item_id": "Item ID",
    "livestock_id": "Livestock ID",
    "ration_id": "Ration ID",
    "feed_item_id": "Feed Item ID",
    "feed_item_name": "Feed Item Name",
    "medicine_item_id": "Medicine Item ID",
    "medicine_name": "Medicine Name",
    "output_item_id": "Output Item ID",
    "output_item_name": "Output Item Name",
    "output_qty": "Output Qty",
    "output_unit": "Output Unit",
    "components_json": "Components (JSON array)",
    "avg_weight": "Average Weight (kg)",
    "sample_count": "Sample Count",
    "feed_bag_kg": "Feed Bag (kg)",
    "qty_used": "Qty Used",
    "is_individual": "Individual Animal",
    "follow_up_done": "Follow-up Done",
    "follow_up_date": "Follow-up Date",
    "follow_up_of": "Follow-up Of",
    "photo_path": "Photo Path (device-local, opaque)",
    "template_key": "Template Key",
    "ref_type": "Ref Type",
    "ref_id": "Ref ID",
    "dose_note": "Dose Note",
    "withdrawal_end_date": "Withdrawal End Date",
    "withdrawal_days": "Withdrawal Days",
    "default_withdrawal_days": "Default Withdrawal Days",
    "repeat_days": "Repeat Days",
    "next_date": "Next Date",
    "completed_at": "Completed At",
    "scope_type": "Scope Type",
    "scope_id": "Scope ID",
    "scope_label": "Scope Label",
    "created_by": "Created By",
    "treated_by": "Treated By",
    "made_by": "Made By",
    "production_type": "Production Type",
    "weight_unit": "Weight Unit",
    "feed_unit": "Feed Unit",
    "owner_name": "Owner Name",
    "batch_no": "Batch No",
    "reorder_level": "Reorder Level",
    "archived": "Archived",
    "payload_json": "Sync Payload (JSON)",
    "erpnext_warehouse": "ERPNext Warehouse",
    "erpnext_item": "ERPNext Item Code",
    "erpnext_stock_entry": "ERPNext Stock Entry",
    "erp_error": "ERPNext Bridge Error",
    "release_url": "Release URL",
    "apk_url": "APK URL",
    "release_notes": "Release Notes",
    "erpnext_bridge_enabled": "Enable ERPNext Bridge",
    "erpnext_company": "ERPNext Company",
    "erpnext_item_group": "ERPNext Item Group",
    "farm_code": "Farm Code",
    "entity": "Entity",
    "action": "Action",
    "erp_doctype": "ERPNext DocType",
    "erp_name": "ERPNext Record",
    "error": "Error",
    "logged_at": "Logged At",
}

EXTRA_FIELDS = {
    "Farma Farm": [
        {"fieldname": "section_break_erpnext", "fieldtype": "Section Break", "label": "ERPNext Bridge (optional)"},
        {"fieldname": "erpnext_warehouse", "fieldtype": "Data", "label": LABELS["erpnext_warehouse"], "read_only": 1, "description": "Warehouse ensured by the optional ERPNext bridge."},
        {"fieldname": "erp_error", "fieldtype": "Small Text", "label": LABELS["erp_error"], "read_only": 1},
    ],
    "Farma Item": [
        {"fieldname": "section_break_erpnext", "fieldtype": "Section Break", "label": "ERPNext Bridge (optional)"},
        {"fieldname": "erpnext_item", "fieldtype": "Data", "label": LABELS["erpnext_item"], "read_only": 1, "description": "ERPNext Item mirrored by the optional bridge."},
        {"fieldname": "erp_error", "fieldtype": "Small Text", "label": LABELS["erp_error"], "read_only": 1},
    ],
    "Farma Stock Move": [
        {"fieldname": "section_break_erpnext", "fieldtype": "Section Break", "label": "ERPNext Bridge (optional)"},
        {"fieldname": "erpnext_stock_entry", "fieldtype": "Data", "label": LABELS["erpnext_stock_entry"], "read_only": 1, "description": "Submitted ERPNext Stock Entry mirrored by the optional bridge."},
        {"fieldname": "erp_error", "fieldtype": "Small Text", "label": LABELS["erp_error"], "read_only": 1},
    ],
}

# list view / filters / search / default sort per DocType
LIST_CONFIG = {
    "Farma Farm": {
        "list": ["code", "production_type", "currency", "owner_name"],
        "filters": ["production_type"],
        "search": ["farm_name", "code", "owner_name"],
        "sort": ("updated_at", "DESC"),
    },
    "Farma Member": {
        "list": ["user", "role", "active"],
        "filters": ["role", "active"],
        "search": ["user", "display_name"],
        "sort": ("updated_at", "DESC"),
    },
    "Farma Item": {
        "list": ["item_name", "category", "unit", "batch_no", "expiry_date", "archived"],
        "filters": ["category", "archived"],
        "search": ["item_name", "supplier", "batch_no"],
        "sort": ("updated_at", "DESC"),
    },
    "Farma Stock Move": {
        "list": ["item_name", "delta", "unit", "date", "reason"],
        "filters": ["reason", "farm_id"],
        "search": ["item_name", "item_id", "ref_id", "note", "created_by"],
        "sort": ("date", "DESC"),
    },
    "Farma Livestock": {
        "list": ["livestock_name", "species", "category", "tag", "count", "archived"],
        "filters": ["species", "archived"],
        "search": ["livestock_name", "tag", "species", "category"],
        "sort": ("updated_at", "DESC"),
    },
    "Farma Livestock Event": {
        "list": ["type", "count", "species", "date"],
        "filters": ["type", "farm_id"],
        "search": ["livestock_id", "species", "note", "created_by"],
        "sort": ("date", "DESC"),
    },
    "Farma Ration": {
        "list": ["ration_name", "output_item_name"],
        "filters": ["farm_id"],
        "search": ["ration_name", "output_item_name", "notes"],
        "sort": ("updated_at", "DESC"),
    },
    "Farma Mix Batch": {
        "list": ["output_item_name", "output_qty", "output_unit", "ration_name", "date"],
        "filters": ["farm_id"],
        "search": ["ration_name", "output_item_name", "made_by", "note"],
        "sort": ("date", "DESC"),
    },
    "Farma Feeding": {
        "list": ["feed_item_name", "qty", "unit", "meal", "livestock_name", "date"],
        "filters": ["meal", "farm_id"],
        "search": ["feed_item_name", "livestock_name", "created_by", "note"],
        "sort": ("date", "DESC"),
    },
    "Farma Operation": {
        "list": ["activity", "scope_label", "date", "next_date", "status"],
        "filters": ["status", "scope_type", "farm_id"],
        "search": ["activity", "template_key", "scope_label", "notes"],
        "sort": ("date", "DESC"),
    },
    "Farma Treatment": {
        "list": ["scope_label", "medicine_name", "qty_used", "date", "follow_up_done", "withdrawal_end_date"],
        "filters": ["follow_up_done", "farm_id"],
        "search": ["medicine_name", "scope_label", "diagnosis", "treated_by"],
        "sort": ("date", "DESC"),
    },
    "Farma Sample": {
        "list": ["type", "scope_label", "avg_weight", "sample_count", "date"],
        "filters": ["type", "farm_id"],
        "search": ["scope_label", "description", "created_by"],
        "sort": ("date", "DESC"),
    },
}

CONTROLLER_BASE = {
    "entity": None,
}

# Farma Settings (Single) fields
SETTINGS_FIELDS = [
    {"fieldname": "section_break_release", "fieldtype": "Section Break", "label": "App Update (returned by farma.api.ping)"},
    {"fieldname": "release_url", "fieldtype": "Data", "label": "Release URL", "description": "Optional. Leave blank to let the Android app use its built-in default."},
    {"fieldname": "apk_url", "fieldtype": "Data", "label": "APK URL", "description": "Optional. Direct download URL for the Android APK."},
    {"fieldname": "release_notes", "fieldtype": "Small Text", "label": "Release Notes", "description": "Optional. Shown to users before updating."},
    {"fieldname": "section_break_erpnext", "fieldtype": "Section Break", "label": "ERPNext Bridge (optional, disabled by default)"},
    {"fieldname": "erpnext_bridge_enabled", "fieldtype": "Check", "label": "Enable ERPNext Bridge", "default": "0",
     "description": "Mirror Farma items and stock moves into ERPNext (Item, Warehouse, Batch, Stock Entry). Safe to leave off; requires ERPNext v16."},
    {"fieldname": "erpnext_company", "fieldtype": "Data", "label": "ERPNext Company",
     "description": "Company used for warehouses and stock entries. Leave blank to use the only Company on the site."},
    {"fieldname": "erpnext_item_group", "fieldtype": "Data", "label": "ERPNext Item Group", "default": "Farma",
     "description": "Item Group used for mirrored items. Created under 'All Item Groups' if missing; falls back to 'Products'."},
]

BRIDGE_LOG_FIELDS = [
    {"fieldname": "logged_at", "fieldtype": "Datetime", "label": "Logged At", "default": "now", "read_only": 1, "in_list_view": 1},
    {"fieldname": "farm_code", "fieldtype": "Data", "label": "Farm Code", "read_only": 1, "in_list_view": 1, "in_standard_filter": 1},
    {"fieldname": "entity", "fieldtype": "Data", "label": "Entity", "read_only": 1, "in_list_view": 1, "in_standard_filter": 1},
    {"fieldname": "record_id", "fieldtype": "Data", "label": "Record ID", "read_only": 1},
    {"fieldname": "action", "fieldtype": "Data", "label": "Action", "read_only": 1, "in_list_view": 1, "in_standard_filter": 1},
    {"fieldname": "status", "fieldtype": "Select", "label": "Status", "options": "Success\nError\nSkipped", "read_only": 1, "in_list_view": 1, "in_standard_filter": 1},
    {"fieldname": "erp_doctype", "fieldtype": "Data", "label": "ERPNext DocType", "read_only": 1},
    {"fieldname": "erp_name", "fieldtype": "Data", "label": "ERPNext Record", "read_only": 1},
    {"fieldname": "error", "fieldtype": "Long Text", "label": "Error", "read_only": 1},
]


def _snake(name: str) -> str:
    return name.lower().replace(" ", "_").replace("-", "_")


def _classname(name: str) -> str:
    return name.replace(" ", "")


def _label(fieldname: str) -> str:
    return LABELS.get(fieldname) or fieldname.replace("_", " ").title()


def _fieldtype(f: FieldSpec) -> str:
    return {
        "server": "Link" if f.key == "farm_id" else "Data",
        "str": "Data",
        "text": "Long Text",
        "int": "Int",
        "float": "Float",
        "bool": "Check",
        "date": "Date",
        "enum": "Select",
        "json_array": "Long Text",
        "timestamp": "Long Int",
    }[f.kind]


def build_entity_fields(entity: str) -> list[dict]:
    spec = ENTITIES[entity]
    doctype = spec.doctype
    cfg = LIST_CONFIG.get(doctype, {})
    list_fields = set(cfg.get("list", []))
    filter_fields = set(cfg.get("filters", []))
    fields: list[dict] = [
        {
            "fieldname": "title",
            "fieldtype": "Data",
            "label": "Title",
            "read_only": 1,
            "in_list_view": 0,
            "description": "Human-readable summary shown in Desk list views (maintained automatically).",
        }
    ]
    for f in spec.fields:
        df: dict = {"fieldname": f.column, "fieldtype": _fieldtype(f), "label": _label(f.column)}
        kind = f.kind
        if kind == "server":
            if f.key == "id":
                df.update({"unique": 1, "reqd": 1, "read_only": 1, "description": "Client-generated record id; also the Frappe document name."})
            else:  # farm_id
                df.update({"options": "Farma Farm", "reqd": 1, "search_index": 1})
        elif kind == "timestamp":
            df["read_only"] = 1
            df["description"] = "Epoch milliseconds (UTC), set by the client. Desk edits bump it to the current time."
            if f.key == "updated_at":
                df["search_index"] = 1
        elif kind == "enum":
            df["options"] = "\n".join(f.options)
            if f.required:
                df["reqd"] = 1
        elif kind == "json_array":
            df["read_only"] = 1
            df["description"] = "Stored as JSON text; returned as an array in the sync payload."
        elif kind == "bool":
            df["default"] = "0"
        elif kind == "float":
            df["precision"] = "6"
        elif kind == "date":
            df["description"] = "Local farm date (YYYY-MM-DD)."
        elif kind == "str":
            pass
        elif kind == "text":
            pass
        if f.required and kind in ("str", "int", "float", "date"):
            df["reqd"] = 1
        if f.column in list_fields:
            df["in_list_view"] = 1
        if f.column in filter_fields:
            df["in_standard_filter"] = 1
        if f.column == "code" and entity == "farm":
            df["unique"] = 1
            df["in_list_view"] = 1
        fields.append(df)

    # ERPNext bridge columns
    fields.extend(dict(x) for x in EXTRA_FIELDS.get(doctype, []))

    # Canonical JSON payload for pull + fallback for Desk edits (hidden in forms)
    fields.append(
        {
            "fieldname": "payload_json",
            "fieldtype": "Long Text",
            "label": LABELS["payload_json"],
            "read_only": 1,
            "hidden": 1,
            "no_copy": 1,
            "description": "Canonical contract payload returned by sync_pull (maintained automatically).",
        }
    )
    return fields


def build_doctype_json(
    name: str,
    fields: list[dict],
    *,
    entity: str | None = None,
    is_single: bool = False,
    naming: str | None = None,
    list_config: dict | None = None,
    permissions: list[dict] | None = None,
    title_field: str | None = "title",
    search_fields: str | None = None,
    sort_field: str | None = None,
    sort_order: str = "DESC",
    icon: str | None = None,
) -> dict:
    doc: dict = {
        "actions": [],
        "allow_rename": 0,
        "creation": CREATED,
        "doctype": "DocType",
        "editable_grid": 1,
        "engine": "InnoDB",
        "field_order": [f["fieldname"] for f in fields],
        "fields": fields,
        "index_web_pages_for_search": 0,
        "links": [],
        "modified": MODIFIED,
        "modified_by": "Administrator",
        "module": "Farma",
        "name": name,
        "owner": "Administrator",
        "permissions": permissions or [],
        "quick_entry": 0,
        "sort_field": sort_field or "updated_at",
        "sort_order": sort_order,
        "states": [],
        "track_changes": 0,
    }
    if is_single:
        doc["issingle"] = 1
        doc.pop("sort_field", None)
        doc.pop("sort_order", None)
        doc.pop("allow_rename", None)
    else:
        doc["autoname"] = "field:record_id"
        doc["naming_rule"] = "By fieldname"
        doc["title_field"] = title_field
        doc["show_title_field_in_link"] = 1
        doc["search_fields"] = search_fields or ""
        doc["sort_field"] = sort_field or "updated_at"
        doc["sort_order"] = sort_order
    if icon:
        doc["icon"] = icon
    return doc


def full_permissions() -> list[dict]:
    return [
        {
            "create": 1,
            "delete": 1,
            "email": 1,
            "export": 1,
            "print": 1,
            "read": 1,
            "report": 1,
            "role": "System Manager",
            "share": 1,
            "write": 1,
        }
    ]


def write_doctype(name: str, doc: dict, controller_py: str) -> None:
    folder = DOCTYPE_DIR / _snake(name)
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "__init__.py").write_text("", encoding="utf-8")
    (folder / f"{_snake(name)}.json").write_text(
        json.dumps(doc, indent=1, ensure_ascii=False) + "\n", encoding="utf-8"
    )
    (folder / f"{_snake(name)}.py").write_text(controller_py, encoding="utf-8")


HEADER = """# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""


# ---------------------------------------------------------------------------
# v0.2 simple daily report storage (Farma Daily Report + 2 child tables)
# ---------------------------------------------------------------------------

REPORT_LIVESTOCK_FIELDS = [
    {"fieldname": "species", "fieldtype": "Data", "label": "Species", "reqd": 1, "in_list_view": 1},
    {"fieldname": "count", "fieldtype": "Int", "label": "Count", "default": "0", "in_list_view": 1},
]

REPORT_FEED_FIELDS = [
    {"fieldname": "feed_name", "fieldtype": "Data", "label": "Feed Name", "reqd": 1, "in_list_view": 1},
    {"fieldname": "balance", "fieldtype": "Float", "label": "Balance", "precision": "2", "default": "0", "in_list_view": 1},
    {"fieldname": "used_today", "fieldtype": "Float", "label": "Used Today", "precision": "2", "default": "0", "in_list_view": 1},
]

REPORT_FIELDS = [
    {"fieldname": "title", "fieldtype": "Data", "label": "Title", "read_only": 1,
     "description": "Human-readable summary shown in Desk list views (maintained automatically)."},
    {"fieldname": "report_id", "fieldtype": "Data", "label": "Report ID", "unique": 1, "reqd": 1, "read_only": 1,
     "in_list_view": 0,
     "description": "Stable opaque report id (FR-...); also the Frappe document name. Derived deterministically from farm key + report date; reports are created by the API."},
    {"fieldname": "farm_key", "fieldtype": "Data", "label": "Farm Key", "reqd": 1, "read_only": 1,
     "in_list_view": 1, "in_standard_filter": 1, "search_index": 1,
     "description": "Farm capability key FRM-XXXX-XXXX-XXXX (normalized uppercase). Lookup/identity key for the simple-app API."},
    {"fieldname": "farm", "fieldtype": "Link", "label": "Farm", "options": "Farma Farm", "read_only": 1,
     "search_index": 1,
     "description": "Farma Farm auto-provisioned from the farm key (looked up by code = farm_key)."},
    {"fieldname": "report_date", "fieldtype": "Date", "label": "Report Date", "reqd": 1, "read_only": 1,
     "in_list_view": 1, "in_standard_filter": 1, "search_index": 1},
    {"fieldname": "farm_name", "fieldtype": "Data", "label": "Farm Name", "reqd": 1, "in_list_view": 1},
    {"fieldname": "reporter_name", "fieldtype": "Data", "label": "Reporter Name", "in_list_view": 1},
    {"fieldname": "section_break_livestock", "fieldtype": "Section Break", "label": "Livestock"},
    {"fieldname": "livestock", "fieldtype": "Table", "label": "Livestock Rows", "options": "Farma Daily Report Livestock",
     "reqd": 1},
    {"fieldname": "total_livestock", "fieldtype": "Int", "label": "Total Livestock", "read_only": 1, "in_list_view": 1,
     "description": "Server-computed sum of livestock counts."},
    {"fieldname": "section_break_events", "fieldtype": "Section Break", "label": "Events"},
    {"fieldname": "births", "fieldtype": "Int", "label": "Births", "default": "0"},
    {"fieldname": "mortality", "fieldtype": "Int", "label": "Mortality", "default": "0"},
    {"fieldname": "sold", "fieldtype": "Int", "label": "Sold", "default": "0"},
    {"fieldname": "culled", "fieldtype": "Int", "label": "Culled", "default": "0"},
    {"fieldname": "section_break_totals", "fieldtype": "Section Break", "label": "Server-computed Totals"},
    {"fieldname": "total_births", "fieldtype": "Int", "label": "Total Births", "read_only": 1},
    {"fieldname": "total_mortality", "fieldtype": "Int", "label": "Total Mortality", "read_only": 1},
    {"fieldname": "total_sold", "fieldtype": "Int", "label": "Total Sold", "read_only": 1},
    {"fieldname": "total_culled", "fieldtype": "Int", "label": "Total Culled", "read_only": 1},
    {"fieldname": "total_feed_used", "fieldtype": "Float", "label": "Total Feed Used", "precision": "2", "read_only": 1},
    {"fieldname": "total_feed_balance", "fieldtype": "Float", "label": "Total Feed Balance", "precision": "2", "read_only": 1},
    {"fieldname": "section_break_feeds", "fieldtype": "Section Break", "label": "Feeds"},
    {"fieldname": "feeds", "fieldtype": "Table", "label": "Feed Rows", "options": "Farma Daily Report Feed", "reqd": 1},
    {"fieldname": "section_break_metadata", "fieldtype": "Section Break", "label": "Sync & Validation Metadata"},
    {"fieldname": "updated_at", "fieldtype": "Long Int", "label": "Client Updated At", "read_only": 1, "search_index": 1,
     "description": "Winning client edit timestamp (epoch milliseconds UTC). Server rejects older writes as stale."},
    {"fieldname": "server_updated_at", "fieldtype": "Long Int", "label": "Server Updated At", "read_only": 1,
     "description": "When the server last accepted/wrote this report (epoch milliseconds UTC)."},
    {"fieldname": "validated_at", "fieldtype": "Long Int", "label": "Validated At", "read_only": 1,
     "description": "When the server last validated this report (epoch milliseconds UTC)."},
    {"fieldname": "validation_status", "fieldtype": "Select", "label": "Validation Status", "options": "valid",
     "default": "valid", "read_only": 1, "in_standard_filter": 1},
    {"fieldname": "validation_version", "fieldtype": "Int", "label": "Validation Version", "default": "1", "read_only": 1},
    {"fieldname": "source", "fieldtype": "Data", "label": "Source", "read_only": 1, "in_standard_filter": 1,
     "description": "simple-app for API writes, desk for Desk-created/edited rows."},
    {"fieldname": "payload_json", "fieldtype": "Long Text", "label": "Canonical Report (JSON)", "read_only": 1,
     "hidden": 1, "no_copy": 1,
     "description": "Canonical report snapshot maintained automatically; pull rebuilds from structured columns/child rows."},
]

REPORT_CONTROLLER = (
    HEADER
    + '\n'
    + r'''"""Farma Daily Report controller (v0.2 simple-app daily reports).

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
'''
)


def child_doctype_json(name: str, fields: list[dict]) -> dict:
    return {
        "actions": [],
        "allow_rename": 0,
        "creation": CREATED,
        "doctype": "DocType",
        "editable_grid": 1,
        "engine": "InnoDB",
        "field_order": [f["fieldname"] for f in fields],
        "fields": fields,
        "index_web_pages_for_search": 0,
        "istable": 1,
        "links": [],
        "modified": MODIFIED,
        "modified_by": "Administrator",
        "module": "Farma",
        "name": name,
        "owner": "Administrator",
        "permissions": [],
        "sort_field": "modified",
        "sort_order": "DESC",
        "states": [],
    }


def write_report_doctypes() -> list[str]:
    """Write the v0.2 Farma Daily Report parent + child DocTypes."""
    written: list[str] = []

    for name, fields, cls in (
        ("Farma Daily Report Livestock", REPORT_LIVESTOCK_FIELDS, "FarmaDailyReportLivestock"),
        ("Farma Daily Report Feed", REPORT_FEED_FIELDS, "FarmaDailyReportFeed"),
    ):
        controller = (
            HEADER
            + "\nfrom frappe.model.document import Document\n\n\n"
            + f"class {cls}(Document):\n"
            + f'\t"""Child row of ``Farma Daily Report`` ({name})."""\n\n'
            + "\tpass\n"
        )
        write_doctype(name, child_doctype_json(name, fields), controller)
        written.append(name)

    report_doc = build_doctype_json(
        "Farma Daily Report",
        [dict(field) for field in REPORT_FIELDS],
        permissions=full_permissions(),
        title_field="title",
        search_fields="report_id,farm_key,farm_name,reporter_name",
        sort_field="report_date",
        sort_order="DESC",
    )
    report_doc["autoname"] = "field:report_id"
    report_doc["naming_rule"] = "By fieldname"
    write_doctype("Farma Daily Report", report_doc, REPORT_CONTROLLER)
    written.append("Farma Daily Report")
    return written


def main() -> None:
    generated: list[str] = []
    for entity in ENTITY_ORDER:
        spec = ENTITIES[entity]
        doctype = spec.doctype
        cfg = LIST_CONFIG.get(doctype, {})
        fields = build_entity_fields(entity)
        perms = full_permissions()
        extra_cls = ""
        if entity == "stock_move":
            perms[0].update({"write": 0, "delete": 0})
            extra_cls = "\tappend_only = True\n"
        sorting = cfg.get("sort", ("updated_at", "DESC"))
        doc = build_doctype_json(
            doctype,
            fields,
            entity=entity,
            list_config=cfg,
            permissions=perms,
            search_fields=",".join(cfg.get("search", [])),
            sort_field=sorting[0],
            sort_order=sorting[1],
        )
        controller = (
            HEADER
            + "\nfrom farma.farma.controllers import FarmaRecord\n\n\n"
            + f"class {_classname(doctype)}(FarmaRecord):\n"
            + f'\t"""Farma {doctype.split(" ", 1)[1]} — synced entity ``{entity}`` (see farma/sync_schema.py)."""\n\n'
            + f'\tentity = "{entity}"\n'
            + extra_cls
        )
        write_doctype(doctype, doc, controller)
        generated.append(doctype)

    # Farma Settings (Single)
    settings_doc = build_doctype_json(
        "Farma Settings",
        SETTINGS_FIELDS,
        is_single=True,
        permissions=full_permissions(),
        icon="setting",
    )
    settings_doc["issingle"] = 1
    settings_controller = (
        HEADER
        + "\nfrom frappe.model.document import Document\n\n\n"
        + "class FarmaSettings(Document):\n"
        + '\t"""Farma Settings (Single): ping/update metadata and the optional ERPNext bridge."""\n\n'
        + "\tpass\n"
    )
    write_doctype("Farma Settings", settings_doc, settings_controller)
    generated.append("Farma Settings")

    # Farma Bridge Log
    log_fields = [{"fieldname": "title", "fieldtype": "Data", "label": "Title", "read_only": 1}] + [
        dict(x) for x in BRIDGE_LOG_FIELDS
    ]
    log_doc = build_doctype_json(
        "Farma Bridge Log",
        log_fields,
        naming="hash",
        permissions=[
            {
                "delete": 1,
                "email": 0,
                "export": 1,
                "print": 1,
                "read": 1,
                "report": 1,
                "role": "System Manager",
                "share": 0,
                "write": 0,
            }
        ],
        title_field="title",
        search_fields="farm_code,record_id,entity,action,status,error",
        sort_field="logged_at",
        sort_order="DESC",
        icon="integration",
    )
    log_doc["autoname"] = "hash"
    log_doc["naming_rule"] = "Random"
    log_controller = (
        HEADER
        + "\nfrom frappe.model.document import Document\n\n\n"
        + "class FarmaBridgeLog(Document):\n"
        + '\t"""Audit row for the optional ERPNext bridge (successes, errors and skips)."""\n\n'
        + "\tdef validate(self):\n"
        + "\t\tif not self.title:\n"
        + '\t\t\tparts = [self.entity or "", self.record_id or "", self.action or "", self.status or ""]\n'
        + '\t\t\tself.title = (" · ".join(p for p in parts if p) or "Bridge log")[:140]\n'
        + "\t\tif not self.logged_at:\n"
        + "\t\t\tfrom frappe.utils import now_datetime\n\n"
        + "\t\t\tself.logged_at = now_datetime()\n"
    )
    write_doctype("Farma Bridge Log", log_doc, log_controller)
    generated.append("Farma Bridge Log")

    # v0.2 simple daily report storage
    generated.extend(write_report_doctypes())

    print(f"Generated {len(generated)} DocTypes in {DOCTYPE_DIR}:")
    for name in generated:
        print(f"  - {name}")


if __name__ == "__main__":
    main()
