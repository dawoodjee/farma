# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Contract-shaped test payloads shared by the pure and Frappe test suites."""

from __future__ import annotations

import copy

FARM_ID = "11111111-1111-4111-8111-111111111111"
FARM_CODE = "FARMA001"
OWNER = "grace@example.com"
WORKER = "peter@example.com"
MANAGER = "mary@example.com"
OUTSIDER = "outsider@example.com"
NOW = 1_800_000_000_000
BASE = 1_790_000_000_000

#: entity -> (record id, payload overrides / builder)
RECORD_IDS = {
	"item": "22222222-2222-4222-8222-222222222222",
	"stock_move": "33333333-3333-4333-8333-333333333333",
	"livestock": "44444444-4444-4444-8444-444444444444",
	"livestock_event": "55555555-5555-4555-8555-555555555555",
	"ration": "66666666-6666-4666-8666-666666666666",
	"mix_batch": "77777777-7777-4777-8777-777777777777",
	"feeding": "88888888-8888-4888-8888-888888888888",
	"operation": "99999999-9999-4999-8999-999999999999",
	"treatment": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
	"sample": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
}


def farm_payload(farm_id: str = FARM_ID, code: str = FARM_CODE, **overrides):
	payload = {
		"id": farm_id,
		"name": "Chongwe Piggery",
		"code": code,
		"production_type": "Piggery",
		"currency": "ZMW",
		"weight_unit": "kg",
		"feed_unit": "Bag",
		"feed_bag_kg": 50,
		"default_withdrawal_days": 7,
		"owner_name": "Grace Banda",
		"created_at": BASE,
		"updated_at": BASE,
	}
	payload.update(overrides)
	return payload


def entity_payloads(farm_id: str = FARM_ID) -> dict[str, dict]:
	"""One realistic payload per sync entity (contract field names and types)."""
	ids = RECORD_IDS
	return {
		"item": {
			"id": ids["item"],
			"farm_id": farm_id,
			"name": "Maize Bran",
			"category": "Feed",
			"unit": "Bag",
			"reorder_level": 5,
			"batch_no": "B-2026-01",
			"expiry_date": "2026-06-30",
			"withdrawal_days": 0,
			"supplier": "AgriCo",
			"notes": "Fine bran",
			"photo_path": "/data/user/0/app.farma.android/files/photos/item.jpg",
			"archived": 0,
			"created_at": BASE,
			"updated_at": BASE,
		},
		"stock_move": {
			"id": ids["stock_move"],
			"farm_id": farm_id,
			"item_id": ids["item"],
			"item_name": "Maize Bran",
			"delta": 10,
			"unit": "Bag",
			"date": "2026-12-01",
			"reason": "Purchase",
			"ref_type": "purchase",
			"ref_id": "PUR-001",
			"note": "Opening stock purchase",
			"created_by": "Grace Banda",
			"created_at": BASE,
			"updated_at": BASE,
		},
		"livestock": {
			"id": ids["livestock"],
			"farm_id": farm_id,
			"species": "Pig",
			"name": "Growers Pen A",
			"category": "Growers",
			"tag": "",
			"is_individual": 0,
			"count": 24,
			"photo_path": "",
			"notes": "Pen A",
			"archived": 0,
			"created_at": BASE,
			"updated_at": BASE,
		},
		"livestock_event": {
			"id": ids["livestock_event"],
			"farm_id": farm_id,
			"livestock_id": ids["livestock"],
			"species": "Pig",
			"type": "Birth",
			"count": 3,
			"date": "2026-12-02",
			"note": "Farrowed overnight",
			"photo_path": "",
			"created_by": "Grace Banda",
			"created_at": BASE,
			"updated_at": BASE,
		},
		"ration": {
			"id": ids["ration"],
			"farm_id": farm_id,
			"name": "Grower Mash",
			"output_item_id": "item-output",
			"output_item_name": "Grower Mash",
			"components_json": [
				{"item_id": ids["item"], "item_name": "Maize Bran", "parts": 60},
				{"item_id": "item-soya", "item_name": "Soya", "parts": 40},
			],
			"notes": "60:40 mix",
			"created_at": BASE,
			"updated_at": BASE,
		},
		"mix_batch": {
			"id": ids["mix_batch"],
			"farm_id": farm_id,
			"ration_id": ids["ration"],
			"ration_name": "Grower Mash",
			"output_item_id": "item-output",
			"output_item_name": "Grower Mash",
			"output_qty": 4,
			"output_unit": "Bag",
			"components_json": [
				{"item_id": ids["item"], "item_name": "Maize Bran", "parts": 60, "qty": 2.4},
				{"item_id": "item-soya", "item_name": "Soya", "parts": 40, "qty": 1.6},
			],
			"date": "2026-12-03",
			"note": "Mixed for week 49",
			"photo_path": "",
			"made_by": "Grace Banda",
			"created_at": BASE,
			"updated_at": BASE,
		},
		"feeding": {
			"id": ids["feeding"],
			"farm_id": farm_id,
			"livestock_id": ids["livestock"],
			"livestock_name": "Growers Pen A",
			"date": "2026-12-04",
			"feed_item_id": "item-output",
			"feed_item_name": "Grower Mash",
			"qty": 0.5,
			"unit": "Bag",
			"meal": "Morning",
			"note": "Half bag for pen A",
			"photo_path": "",
			"created_by": "Grace Banda",
			"created_at": BASE,
			"updated_at": BASE,
		},
		"operation": {
			"id": ids["operation"],
			"farm_id": farm_id,
			"template_key": "deworming",
			"activity": "Deworm growers",
			"icon": "pill",
			"scope_type": "livestock",
			"scope_id": ids["livestock"],
			"scope_label": "Growers Pen A",
			"date": "2026-12-05",
			"next_date": "2027-01-05",
			"repeat_days": 30,
			"status": "Pending",
			"notes": "",
			"photo_path": "",
			"completed_at": None,
			"created_by": "Grace Banda",
			"created_at": BASE,
			"updated_at": BASE,
		},
		"treatment": {
			"id": ids["treatment"],
			"farm_id": farm_id,
			"livestock_id": ids["livestock"],
			"scope_label": "Growers Pen A",
			"diagnosis": "Cough",
			"medicine_item_id": "item-med",
			"medicine_name": "Oxytetracycline",
			"qty_used": 2,
			"unit": "Bottle",
			"dose_note": "2 ml per pig",
			"date": "2026-12-06",
			"follow_up_date": "2026-12-09",
			"follow_up_done": 0,
			"follow_up_of": "",
			"withdrawal_days": 5,
			"withdrawal_end_date": "2026-12-11",
			"notes": "",
			"photo_path": "",
			"treated_by": "Grace Banda",
			"created_at": BASE,
			"updated_at": BASE,
		},
		"sample": {
			"id": ids["sample"],
			"farm_id": farm_id,
			"livestock_id": ids["livestock"],
			"scope_label": "Growers Pen A",
			"type": "Weigh-in",
			"avg_weight": 61.5,
			"sample_count": 5,
			"description": "",
			"date": "2026-12-07",
			"note": "",
			"photo_path": "",
			"created_by": "Grace Banda",
			"created_at": BASE,
			"updated_at": BASE,
		},
	}


def record(entity: str, record_id: str, payload: dict, updated_at: int = BASE) -> dict:
	return {"entity": entity, "record_id": record_id, "payload": payload, "updated_at": updated_at}


def farm_record(farm_id: str = FARM_ID, code: str = FARM_CODE, updated_at: int = BASE, **overrides) -> dict:
	return record("farm", farm_id, farm_payload(farm_id, code, **overrides), updated_at)


def entity_record(entity: str, farm_id: str = FARM_ID, updated_at: int = BASE, **overrides) -> dict:
	payload = copy.deepcopy(entity_payloads(farm_id)[entity])
	payload.update(overrides)
	return record(entity, payload["id"], payload, updated_at)


def all_records(farm_id: str = FARM_ID, updated_at: int = BASE) -> list[dict]:
	payloads = entity_payloads(farm_id)
	return [record(entity, payloads[entity]["id"], payloads[entity], updated_at) for entity in payloads]


def full_batch(farm_id: str = FARM_ID, code: str = FARM_CODE, updated_at: int = BASE) -> list[dict]:
	return [farm_record(farm_id, code, updated_at)] + all_records(farm_id, updated_at)
