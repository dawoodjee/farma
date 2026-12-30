#!/usr/bin/env python3
# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""End-to-end HTTP checks for a running Farma site (stdlib only).

Unlike ``test_sync_engine.py`` (pure Python, no site), this script talks to a
real Frappe site over HTTP using exactly the transport the Android client uses:
``POST /api/method/farma.api.<method>`` with form-urlencoded bodies and
``Authorization: token <api_key>:<api_secret>``.

It creates a fresh farm with random ids/codes on the target site, so it can be
re-run safely; it leaves that test farm behind (delete it from Desk or use a
throw-away site).  It needs three users with API keys:

* an Owner-capable account (``--owner-key`` / ``--owner-secret``),
* another account for the same farm (``--worker-key`` / ``--worker-secret``),
* a third account that is not a member (``--outsider-key`` / ``--outsider-secret``).

Example (against a local bench)::

    python3 farma/tests/live_api_check.py \\
        --url http://127.0.0.1:8001 \\
        --owner-key KEY --owner-secret SECRET \\
        --worker-key KEY --worker-secret SECRET \\
        --outsider-key KEY --outsider-secret SECRET

Keys can also come from ``FARMA_OWNER_KEY``, ``FARMA_OWNER_SECRET``,
``FARMA_WORKER_KEY``, ``FARMA_WORKER_SECRET``, ``FARMA_OUTSIDER_KEY``,
``FARMA_OUTSIDER_SECRET``.  Exit code is non-zero if any check fails.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
if ROOT not in sys.path:
	sys.path.insert(0, ROOT)

from farma.tests.fixtures import (  # noqa: E402
	BASE,
	RECORD_IDS,
	entity_payloads,
	farm_payload,
)

_TAG_RE = re.compile(r"<[^>]+>")


def strip_html(text: str) -> str:
	return " ".join(_TAG_RE.sub(" ", text or "").replace("&nbsp;", " ").replace("&amp;", "&").split())


def error_text(body) -> str:
	"""Best-effort extraction of the message the Android client would show."""
	if isinstance(body, dict):
		raw = body.get("_server_messages")
		if raw:
			try:
				messages = json.loads(raw)
				if messages:
					first = messages[0]
					try:
						inner = json.loads(first)
						if isinstance(inner, dict) and inner.get("message"):
							return strip_html(str(inner["message"]))
					except Exception:
						pass
					return strip_html(str(first))
			except Exception:
				pass
		for key in ("message", "exception", "exc"):
			value = body.get(key)
			if value:
				return strip_html(str(value))[:500]
	return strip_html(json.dumps(body) if body else "")


class Client:
	def __init__(self, url: str):
		self.base = url.rstrip("/")

	def call(self, path: str, params: dict | None = None, auth: tuple[str, str] | None = None, get: bool = False):
		url = f"{self.base}/api/method/farma.api.{path}"
		data = None
		headers = {"Accept": "application/json", "User-Agent": "Farma-LiveCheck/0.1.0"}
		if get:
			if params:
				url += "?" + urllib.parse.urlencode(params)
		else:
			data = urllib.parse.urlencode(params or {}).encode("utf-8")
			headers["Content-Type"] = "application/x-www-form-urlencoded; charset=UTF-8"
		if auth:
			headers["Authorization"] = f"token {auth[0]}:{auth[1]}"
		request = urllib.request.Request(url, data=data, headers=headers, method="GET" if get else "POST")
		try:
			with urllib.request.urlopen(request, timeout=60) as response:
				raw = response.read().decode("utf-8", "replace")
				try:
					return response.status, json.loads(raw or "{}")
				except ValueError:
					return response.status, {"_raw": raw}
		except urllib.error.HTTPError as exc:
			raw = exc.read().decode("utf-8", "replace")
			try:
				return exc.code, json.loads(raw or "{}")
			except ValueError:
				return exc.code, {"_raw": raw}

	def ok(self, path: str, params: dict | None = None, auth=None, get: bool = False):
		status, body = self.call(path, params, auth=auth, get=get)
		if status != 200:
			raise AssertionError(f"{path}: expected HTTP 200, got {status}: {error_text(body)}")
		return body.get("message")


class Checker:
	def __init__(self):
		self.passed = 0
		self.failures: list[tuple[str, str]] = []

	def check(self, name: str, condition: bool, info: str = "") -> bool:
		if condition:
			self.passed += 1
			print(f"PASS  {name}")
		else:
			self.failures.append((name, str(info)[:400]))
			print(f"FAIL  {name} :: {str(info)[:400]}")
		return bool(condition)


def _replace_ids(node, mapping: dict[str, str]):
	if isinstance(node, dict):
		for key, value in list(node.items()):
			if isinstance(value, str) and value in mapping:
				node[key] = mapping[value]
			elif isinstance(value, (dict, list)):
				_replace_ids(value, mapping)
	elif isinstance(node, list):
		for index, value in enumerate(node):
			if isinstance(value, str) and value in mapping:
				node[index] = mapping[value]
			elif isinstance(value, (dict, list)):
				_replace_ids(value, mapping)


def build_records(farm_id: str, base: int = BASE):
	"""Fresh unique ids + contract-shaped payloads for every sync entity."""
	old_ids = [*RECORD_IDS.values(), "item-output", "item-soya", "item-med"]
	mapping = {old: str(uuid.uuid4()) for old in old_ids}
	payloads = entity_payloads(farm_id)
	records = []
	for entity, payload in payloads.items():
		payload["created_at"] = base
		payload["updated_at"] = base
		old_id = payload["id"]
		_replace_ids(payload, mapping)
		payload["id"] = mapping[old_id]
		records.append({"entity": entity, "record_id": payload["id"], "payload": payload, "updated_at": base})
	return records, mapping


def farm_record(farm_id: str, code: str, updated_at: int = BASE, **overrides) -> dict:
	payload = farm_payload(farm_id, code, **overrides)
	payload["created_at"] = BASE
	payload["updated_at"] = updated_at
	return {"entity": "farm", "record_id": farm_id, "payload": payload, "updated_at": updated_at}


def by_id(records: list[dict]) -> dict[tuple[str, str], dict]:
	return {(record["entity"], record["record_id"]): record for record in records}


def run(url: str, owner, worker, outsider) -> int:
	client = Client(url)
	checker = Checker()
	check = checker.check

	run_tag = uuid.uuid4().hex[:6].upper()
	farm_id = str(uuid.uuid4())
	code = "LV" + run_tag
	farm2_id = str(uuid.uuid4())
	code2 = "LX" + run_tag
	now_base = int(time.time() * 1000)

	# -- 1. ping ----------------------------------------------------------
	status, body = client.call("ping", get=True)
	message = body.get("message") or {}
	check("ping: guest GET returns 200", status == 200, f"HTTP {status}: {error_text(body)}")
	check(
		"ping: exact contract keys",
		set(message.keys()) == {"app", "version", "release_url", "apk_url", "release_notes"},
		message,
	)
	check("ping: app=farma version=0.1.0", message.get("app") == "farma" and message.get("version") == "0.1.0", message)

	# -- 2. auth is required for non-ping endpoints -----------------------
	status, body = client.call("sync_pull", {"farm_code": code})
	check("auth: guest sync_pull is rejected", status != 200, f"HTTP {status}")

	# -- 3. unknown join code ---------------------------------------------
	status, body = client.call("join_farm", {"code": "ZZZZ9999"}, auth=owner)
	check("join_farm: unknown code is a clear 404", status == 404 and "ZZZZ9999" in error_text(body), f"HTTP {status}: {error_text(body)}")

	# -- 4. first push creates the farm + Owner membership -----------------
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([farm_record(farm_id, code)])}, auth=owner)
	results = (body.get("message") or {}).get("results") or []
	check("first push: farm created and accepted", status == 200 and len(results) == 1 and results[0].get("accepted") is True, f"HTTP {status}: {error_text(body)} {results}")
	check("first push: server_time_ms present", isinstance((body.get("message") or {}).get("server_time_ms"), int), body)

	pulled = client.ok("sync_pull", {"farm_code": code}, auth=owner)
	check("pull: role Owner and farm payload", pulled.get("role") == "Owner" and pulled.get("farm", {}).get("id") == farm_id and pulled.get("farm", {}).get("code") == code, pulled.get("farm"))
	check("pull: farm keys match contract", list(pulled.get("farm", {}).keys()) == ["id", "name", "code", "production_type", "currency", "weight_unit", "feed_unit", "feed_bag_kg", "default_withdrawal_days", "owner_name", "created_at", "updated_at"], list(pulled.get("farm", {}).keys()))
	check("pull: one active Owner member", len(pulled.get("members", [])) == 1 and pulled["members"][0]["role"] == "Owner" and pulled["members"][0]["active"] == 1 and pulled["members"][0]["user"] == owner[2], pulled.get("members"))
	check("pull: new farm has no records", pulled.get("records") == [], pulled.get("records"))

	# -- 5. push farm + every entity --------------------------------------
	records, ids = build_records(farm_id)
	full = [farm_record(farm_id, code, updated_at=BASE + 1000)] + [
		{**record, "updated_at": BASE + 1000, "payload": {**record["payload"], "updated_at": BASE + 1000}} for record in records
	]
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps(full)}, auth=owner)
	results = (body.get("message") or {}).get("results") or []
	check("full batch: 11 records accepted", status == 200 and len(results) == 11 and all(r.get("accepted") for r in results), f"HTTP {status}: {error_text(body)} {[r for r in results if not r.get('accepted')]}")

	# -- 6. pull snapshot and verify payload shapes -----------------------
	pulled = client.ok("sync_pull", {"farm_code": code}, auth=owner)
	envelopes = {(r["entity"], r["record_id"]): r for r in pulled.get("records", [])}
	check("pull: 10 entity records", len(pulled.get("records", [])) == 10, len(pulled.get("records", [])))
	expected_keys = {
		"item": ["id", "farm_id", "name", "category", "unit", "reorder_level", "batch_no", "expiry_date", "withdrawal_days", "supplier", "notes", "photo_path", "archived", "created_at", "updated_at"],
		"stock_move": ["id", "farm_id", "item_id", "item_name", "delta", "unit", "date", "reason", "ref_type", "ref_id", "note", "created_by", "created_at", "updated_at"],
		"livestock": ["id", "farm_id", "species", "name", "category", "tag", "is_individual", "count", "photo_path", "notes", "archived", "created_at", "updated_at"],
		"livestock_event": ["id", "farm_id", "livestock_id", "species", "type", "count", "date", "note", "photo_path", "created_by", "created_at", "updated_at"],
		"ration": ["id", "farm_id", "name", "output_item_id", "output_item_name", "components_json", "notes", "created_at", "updated_at"],
		"mix_batch": ["id", "farm_id", "ration_id", "ration_name", "output_item_id", "output_item_name", "output_qty", "output_unit", "components_json", "date", "note", "photo_path", "made_by", "created_at", "updated_at"],
		"feeding": ["id", "farm_id", "livestock_id", "livestock_name", "date", "feed_item_id", "feed_item_name", "qty", "unit", "meal", "note", "photo_path", "created_by", "created_at", "updated_at"],
		"operation": ["id", "farm_id", "template_key", "activity", "icon", "scope_type", "scope_id", "scope_label", "date", "next_date", "repeat_days", "status", "notes", "photo_path", "completed_at", "created_by", "created_at", "updated_at"],
		"treatment": ["id", "farm_id", "livestock_id", "scope_label", "diagnosis", "medicine_item_id", "medicine_name", "qty_used", "unit", "dose_note", "date", "follow_up_date", "follow_up_done", "follow_up_of", "withdrawal_days", "withdrawal_end_date", "notes", "photo_path", "treated_by", "created_at", "updated_at"],
		"sample": ["id", "farm_id", "livestock_id", "scope_label", "type", "avg_weight", "sample_count", "description", "date", "note", "photo_path", "created_by", "created_at", "updated_at"],
	}
	for entity, keys in expected_keys.items():
		record_id = ids[RECORD_IDS[entity]]
		envelope = envelopes.get((entity, record_id))
		payload = (envelope or {}).get("payload") or {}
		check(f"pull: {entity} envelope + exact key order", envelope is not None and list(payload.keys()) == keys and envelope["updated_at"] == BASE + 1000, list(payload.keys()))

	item = envelopes[("item", ids[RECORD_IDS["item"]])]["payload"]
	ration = envelopes[("ration", ids[RECORD_IDS["ration"]])]["payload"]
	mix = envelopes[("mix_batch", ids[RECORD_IDS["mix_batch"]])]["payload"]
	feeding = envelopes[("feeding", ids[RECORD_IDS["feeding"]])]["payload"]
	operation = envelopes[("operation", ids[RECORD_IDS["operation"]])]["payload"]
	sample = envelopes[("sample", ids[RECORD_IDS["sample"]])]["payload"]
	check("pull: item values preserved", item["name"] == "Maize Bran" and item["category"] == "Feed" and item["archived"] == 0 and item["expiry_date"] == "2026-06-30", item)
	check("pull: components_json returned as arrays", isinstance(ration["components_json"], list) and ration["components_json"][0]["parts"] == 60 and isinstance(mix["components_json"], list) and mix["components_json"][1]["qty"] == 1.6, (ration.get("components_json"), mix.get("components_json")))
	check("pull: feeding decimals and enums", feeding["qty"] == 0.5 and feeding["meal"] == "Morning", feeding)
	check("pull: nullable operation fields stay null", operation["completed_at"] is None and operation["repeat_days"] == 30 and operation["scope_id"] == ids[RECORD_IDS["livestock"]], {k: operation[k] for k in ("completed_at", "repeat_days", "scope_id")})
	check("pull: weigh-in sample values", sample["avg_weight"] == 61.5 and sample["sample_count"] == 5 and sample["type"] == "Weigh-in", sample)
	check("pull: list views populated (title present)", all(e["payload"].get("id") for e in pulled["records"]))

	# -- 7. LWW ------------------------------------------------------------
	item_id = ids[RECORD_IDS["item"]]
	stale = records[0]
	old_payload = {**stale["payload"], "name": "Stale Name", "updated_at": BASE + 500}
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([{"entity": "item", "record_id": item_id, "payload": old_payload, "updated_at": BASE + 500}])}, auth=owner)
	result = ((body.get("message") or {}).get("results") or [{}])[0]
	check("LWW: older write rejected as newer_on_server", status == 200 and result.get("accepted") is False and result.get("reason") == "newer_on_server", f"HTTP {status}: {result} {error_text(body)}")
	item_after = {(r["entity"], r["record_id"]): r for r in client.ok("sync_pull", {"farm_code": code}, auth=owner)["records"]}[("item", item_id)]["payload"]
	check("LWW: rejected write did not change payload", item_after["name"] == "Maize Bran", item_after["name"])

	newer_payload = {**stale["payload"], "name": "Maize Bran Premium", "reorder_level": 8, "updated_at": BASE + 5000}
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([{"entity": "item", "record_id": item_id, "payload": newer_payload, "updated_at": BASE + 5000}])}, auth=owner)
	result = ((body.get("message") or {}).get("results") or [{}])[0]
	check("LWW: newer write accepted", status == 200 and result.get("accepted") is True, f"HTTP {status}: {result} {error_text(body)}")
	item_after = {(r["entity"], r["record_id"]): r for r in client.ok("sync_pull", {"farm_code": code}, auth=owner)["records"]}[("item", item_id)]
	check("LWW: newer payload + envelope timestamp stored", item_after["payload"]["name"] == "Maize Bran Premium" and item_after["updated_at"] == BASE + 5000 and item_after["payload"]["updated_at"] == BASE + 5000, item_after["payload"])

	equal_payload = {**stale["payload"], "name": "Equal Timestamp Rename", "updated_at": BASE + 5000}
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([{"entity": "item", "record_id": item_id, "payload": equal_payload, "updated_at": BASE + 5000}])}, auth=owner)
	result = ((body.get("message") or {}).get("results") or [{}])[0]
	item_after = {(r["entity"], r["record_id"]): r for r in client.ok("sync_pull", {"farm_code": code}, auth=owner)["records"]}[("item", item_id)]["payload"]
	check("LWW: equal timestamp accepted (incoming >= stored)", result.get("accepted") is True and item_after["name"] == "Equal Timestamp Rename", (result, item_after.get("name")))

	# -- 8. append-only stock move ----------------------------------------
	move_id = ids[RECORD_IDS["stock_move"]]
	move_original = next(r for r in records if r["entity"] == "stock_move")
	tampered = {**move_original["payload"], "delta": 999, "note": "tampered", "updated_at": BASE + 9000}
	before_move = {(r["entity"], r["record_id"]): r for r in client.ok("sync_pull", {"farm_code": code}, auth=owner)["records"]}[("stock_move", move_id)]
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([{"entity": "stock_move", "record_id": move_id, "payload": tampered, "updated_at": BASE + 9000}])}, auth=owner)
	result = ((body.get("message") or {}).get("results") or [{}])[0]
	check("stock_move: duplicate is accepted no-op with reason duplicate", status == 200 and result.get("accepted") is True and result.get("reason") == "duplicate", f"HTTP {status}: {result} {error_text(body)}")
	after_move = {(r["entity"], r["record_id"]): r for r in client.ok("sync_pull", {"farm_code": code}, auth=owner)["records"]}[("stock_move", move_id)]
	check("stock_move: existing move never overwritten", after_move["payload"]["delta"] == 10 and after_move["payload"]["note"] == "Opening stock purchase" and after_move["updated_at"] == before_move["updated_at"], after_move["payload"])

	new_move_id = str(uuid.uuid4())
	new_move = {"entity": "stock_move", "record_id": new_move_id, "updated_at": BASE + 9000, "payload": {**move_original["payload"], "id": new_move_id, "delta": -2.5, "reason": "Feed", "note": "New append", "created_at": BASE + 9000, "updated_at": BASE + 9000}}
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([new_move])}, auth=owner)
	result = ((body.get("message") or {}).get("results") or [{}])[0]
	check("stock_move: new move appends normally", status == 200 and result.get("accepted") is True and "reason" not in result, f"HTTP {status}: {result} {error_text(body)}")

	# -- 9. invalid records / unknown entity / member ----------------------
	bad_item = {"entity": "item", "record_id": str(uuid.uuid4()), "payload": {"id": "x", "farm_id": farm_id, "name": "Bad", "category": "Bogus"}, "updated_at": BASE + 9000}
	bad_item["record_id"] = bad_item["payload"]["id"] = str(uuid.uuid4())
	good_feeding_id = str(uuid.uuid4())
	feeding_original = next(r for r in records if r["entity"] == "feeding")["payload"]
	good_feeding = {"entity": "feeding", "record_id": good_feeding_id, "updated_at": BASE + 9000, "payload": {**feeding_original, "id": good_feeding_id, "date": "2026-12-08", "qty": 0.25, "meal": "Evening", "created_at": BASE + 9000, "updated_at": BASE + 9000}}
	unknown = {"entity": "widget", "record_id": "widget-1", "payload": {"x": 1}, "updated_at": BASE + 9000}
	member_push = {"entity": "member", "record_id": "anything", "payload": {"user": outsider[2], "role": "Owner"}, "updated_at": BASE + 9000}
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([bad_item, good_feeding, unknown, member_push])}, auth=owner)
	results = (body.get("message") or {}).get("results") or []
	check("invalid: batch returns 4 per-record results", status == 200 and len(results) == 4, f"HTTP {status}: {error_text(body)} {results}")
	if len(results) == 4:
		check("invalid: bad enum rejected with reason invalid + detail", results[0].get("accepted") is False and results[0].get("reason") == "invalid" and "category" in results[0].get("detail", ""), results[0])
		check("invalid: good record in same batch accepted", results[1].get("accepted") is True, results[1])
		check("invalid: unknown entity rejected clearly", results[2].get("accepted") is False and results[2].get("reason") == "invalid" and "Unknown entity" in results[2].get("detail", ""), results[2])
		check("invalid: member push rejected as server-managed", results[3].get("accepted") is False and results[3].get("reason") == "invalid" and "server-managed" in results[3].get("detail", ""), results[3])

	# -- 10. batch cap and robust JSON -------------------------------------
	too_many = [{"entity": "item", "record_id": str(uuid.uuid4()), "payload": {"id": "placeholder", "farm_id": farm_id, "name": f"Bulk {i}", "category": "Other"}, "updated_at": BASE + 9000} for i in range(101)]
	for rec in too_many:
		rec["payload"]["id"] = rec["record_id"]
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps(too_many)}, auth=owner)
	check("batch: 101 records rejected with clear 4xx", status != 200 and "100" in error_text(body), f"HTTP {status}: {error_text(body)}")

	hundred = []
	for i in range(99):
		rid = str(uuid.uuid4())
		hundred.append({"entity": "item", "record_id": rid, "updated_at": BASE + 9000, "payload": {"id": rid, "farm_id": farm_id, "name": f"Bulk {i:02d}", "category": "Other", "unit": "Piece", "created_at": BASE + 9000, "updated_at": BASE + 9000}})
	hundred = [farm_record(farm_id, code, updated_at=BASE + 9000)] + hundred
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps(hundred)}, auth=owner)
	results = (body.get("message") or {}).get("results") or []
	check("batch: exactly 100 records (farm + 99 items) accepted", status == 200 and len(results) == 100 and all(r.get("accepted") for r in results), f"HTTP {status}: {error_text(body)} {[r for r in results if not r.get('accepted')][:2]}")

	dbl_id = str(uuid.uuid4())
	dbl_record = {"entity": "item", "record_id": dbl_id, "updated_at": BASE + 9000, "payload": {"id": dbl_id, "farm_id": farm_id, "name": "Double Encoded", "category": "Other", "unit": "Piece", "created_at": BASE + 9000, "updated_at": BASE + 9000}}
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps(json.dumps([dbl_record]))}, auth=owner)
	result = ((body.get("message") or {}).get("results") or [{}])[0]
	check("JSON: double-encoded records string accepted", status == 200 and result.get("accepted") is True, f"HTTP {status}: {result} {error_text(body)}")

	status, body = client.call("sync_push", {"farm_code": code, "records": "[{broken"}, auth=owner)
	check("JSON: malformed records string is a clear 4xx", status != 200 and "records" in error_text(body).lower(), f"HTTP {status}: {error_text(body)}")

	status, body = client.call("sync_push", {"farm_code": "GHOST" + run_tag, "records": json.dumps([records[0]])}, auth=owner)
	check("push: unknown farm without farm record is a clear 4xx", status != 200 and "Send the farm record first" in error_text(body), f"HTTP {status}: {error_text(body)}")

	# -- 11. membership: join, worker enforcement, isolation ---------------
	joined = client.ok("join_farm", {"code": code.lower()}, auth=worker)
	check("join_farm: worker joins as Worker (lowercase code accepted)", joined.get("role") == "Worker" and len(joined.get("members", [])) == 2, joined)
	joined_again = client.ok("join_farm", {"code": code}, auth=worker)
	check("join_farm: idempotent for existing member", joined_again.get("role") == "Worker" and len(joined_again.get("members", [])) == 2, joined_again)

	status, body = client.call("sync_pull", {"farm_code": code}, auth=worker)
	worker_pull = body.get("message") or {}
	check("worker: pull succeeds with role Worker", status == 200 and worker_pull.get("role") == "Worker", f"HTTP {status}: {error_text(body)}")
	check("worker: sees same snapshot", len(worker_pull.get("records", [])) == len(pulled.get("records", [])) + 2 + 99 + 1, len(worker_pull.get("records", [])))

	status, body = client.call("sync_pull", {"farm_code": code}, auth=outsider)
	check("non-member: pull is 403 PermissionError", status == 403 and "PermissionError" in json.dumps(body), f"HTTP {status}: {error_text(body)}")
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([good_feeding])}, auth=outsider)
	check("non-member: push is 403 PermissionError", status == 403, f"HTTP {status}: {error_text(body)}")

	# second farm owned by outsider; worker must not read or write it
	status, body = client.call("sync_push", {"farm_code": code2, "records": json.dumps([farm_record(farm2_id, code2, name="Other Farm")])}, auth=outsider)
	check("isolation: outsider creates their own farm", status == 200 and ((body.get("message") or {}).get("results") or [{}])[0].get("accepted") is True, f"HTTP {status}: {error_text(body)}")
	status, body = client.call("sync_pull", {"farm_code": code2}, auth=worker)
	check("isolation: worker cannot pull another farm (403)", status == 403, f"HTTP {status}: {error_text(body)}")
	status, body = client.call("sync_push", {"farm_code": code2, "records": json.dumps([good_feeding])}, auth=worker)
	check("isolation: worker cannot push into another farm (403)", status == 403, f"HTTP {status}: {error_text(body)}")
	status, body = client.call("sync_push", {"farm_code": code2, "records": json.dumps([farm_record(farm2_id, code2, updated_at=BASE + 20000, name="Hijacked")])}, auth=worker)
	check("isolation: worker cannot hijack another farm's settings (403)", status == 403, f"HTTP {status}: {error_text(body)}")

	# -- 12. farm settings: Owner/Manager only -----------------------------
	current_farm = client.ok("sync_pull", {"farm_code": code}, auth=owner)["farm"]
	worker_edit = farm_record(farm_id, code, updated_at=current_farm["updated_at"] + 1000, name="Worker Rename", currency="USD")
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([worker_edit])}, auth=worker)
	result = ((body.get("message") or {}).get("results") or [{}])[0]
	check("worker: changing farm settings is rejected (forbidden)", status == 200 and result.get("accepted") is False and result.get("reason") == "forbidden" and "Owner or Manager" in result.get("detail", ""), f"HTTP {status}: {result} {error_text(body)}")
	check("worker: farm settings unchanged after rejected edit", client.ok("sync_pull", {"farm_code": code}, auth=owner)["farm"]["name"] == "Chongwe Piggery")

	worker_same = farm_record(farm_id, code, updated_at=current_farm["updated_at"] + 2000)
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([worker_same])}, auth=worker)
	result = ((body.get("message") or {}).get("results") or [{}])[0]
	check("worker: unchanged farm record is accepted", status == 200 and result.get("accepted") is True, f"HTTP {status}: {result} {error_text(body)}")

	worker_new_feeding_id = str(uuid.uuid4())
	worker_feeding = {"entity": "feeding", "record_id": worker_new_feeding_id, "updated_at": BASE + 30000, "payload": {**feeding_original, "id": worker_new_feeding_id, "date": "2026-12-09", "qty": 0.75, "meal": "Midday", "created_at": BASE + 30000, "updated_at": BASE + 30000}}
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([worker_feeding])}, auth=worker)
	result = ((body.get("message") or {}).get("results") or [{}])[0]
	check("worker: can push ordinary records", status == 200 and result.get("accepted") is True, f"HTTP {status}: {result} {error_text(body)}")

	# -- 13. member management (Owner only) --------------------------------
	listed = client.ok("list_members", {"farm_code": code}, auth=worker)
	check("list_members: any member can list", len(listed.get("members", [])) == 2, listed.get("members"))

	status, body = client.call("set_member_role", {"farm_code": code, "user": worker[2], "role": "Manager"}, auth=worker)
	check("management: Worker cannot change roles (403)", status == 403, f"HTTP {status}: {error_text(body)}")

	promoted = client.ok("set_member_role", {"farm_code": code, "user": worker[2], "role": "Manager"}, auth=owner)
	check("management: Owner promotes Worker to Manager", promoted.get("member", {}).get("role") == "Manager", promoted)
	check("management: promoted member's pull role is Manager", client.ok("sync_pull", {"farm_code": code}, auth=worker).get("role") == "Manager")

	status, body = client.call("set_member_role", {"farm_code": code, "user": owner[2], "role": "Worker"}, auth=worker)
	check("management: Manager cannot change roles (403)", status == 403, f"HTTP {status}: {error_text(body)}")

	manager_edit = farm_record(farm_id, code, updated_at=BASE + 40000, name="Manager Renamed Farm", feed_bag_kg=25)
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([manager_edit])}, auth=worker)
	result = ((body.get("message") or {}).get("results") or [{}])[0]
	check("manager: can change farm settings", status == 200 and result.get("accepted") is True, f"HTTP {status}: {result} {error_text(body)}")
	check("manager: farm settings updated", client.ok("sync_pull", {"farm_code": code}, auth=owner)["farm"]["name"] == "Manager Renamed Farm")

	status, body = client.call("set_member_role", {"farm_code": code, "user": owner[2], "role": "Manager"}, auth=owner)
	check("management: last Owner cannot be demoted", status != 200 and "last active Owner" in error_text(body), f"HTTP {status}: {error_text(body)}")
	status, body = client.call("remove_member", {"farm_code": code, "user": owner[2]}, auth=owner)
	check("management: last Owner cannot be removed", status != 200 and "last active Owner" in error_text(body), f"HTTP {status}: {error_text(body)}")

	removed = client.ok("remove_member", {"farm_code": code, "user": worker[2]}, auth=owner)
	check("management: Owner removes Worker (soft delete)", removed.get("member", {}).get("active") == 0 and len(removed.get("members", [])) == 2, removed)
	status, body = client.call("sync_pull", {"farm_code": code}, auth=worker)
	check("management: removed member loses access (403)", status == 403, f"HTTP {status}: {error_text(body)}")
	status, body = client.call("sync_push", {"farm_code": code, "records": json.dumps([worker_feeding])}, auth=worker)
	check("management: removed member cannot push (403)", status == 403, f"HTTP {status}: {error_text(body)}")

	rejoined = client.ok("join_farm", {"code": code}, auth=worker)
	check("management: removed member can rejoin as Worker", rejoined.get("role") == "Worker" and [m for m in rejoined["members"] if m["user"] == worker[2]][0]["active"] == 1, rejoined.get("members"))

	# -- 14. bridge retry is gated -----------------------------------------
	status, body = client.call("retry_bridge", {"farm_code": code}, auth=worker)
	check("bridge: Worker cannot retry bridge (403)", status == 403, f"HTTP {status}: {error_text(body)}")
	status, body = client.call("retry_bridge", {"farm_code": code}, auth=owner)
	disabled_msg = error_text(body)
	check("bridge: disabled bridge returns a clear 4xx (no 500)", status in (417, 400, 404) and ("disabled" in disabled_msg.lower() or "erpnext" in disabled_msg.lower()), f"HTTP {status}: {disabled_msg}")

	# -- summary ------------------------------------------------------------
	print("")
	print(f"Live API checks: {checker.passed} passed, {len(checker.failures)} failed against {url}")
	if checker.failures:
		for name, info in checker.failures:
			print(f"  FAILED: {name} :: {info}")
		return 1
	return 0


def main() -> int:
	parser = argparse.ArgumentParser(description="Farma live HTTP API checks")
	parser.add_argument("--url", default=os.environ.get("FARMA_URL", "http://127.0.0.1:8001"))
	parser.add_argument("--owner-key", default=os.environ.get("FARMA_OWNER_KEY", ""))
	parser.add_argument("--owner-secret", default=os.environ.get("FARMA_OWNER_SECRET", ""))
	parser.add_argument("--owner-user", default=os.environ.get("FARMA_OWNER_USER", ""))
	parser.add_argument("--worker-key", default=os.environ.get("FARMA_WORKER_KEY", ""))
	parser.add_argument("--worker-secret", default=os.environ.get("FARMA_WORKER_SECRET", ""))
	parser.add_argument("--worker-user", default=os.environ.get("FARMA_WORKER_USER", ""))
	parser.add_argument("--outsider-key", default=os.environ.get("FARMA_OUTSIDER_KEY", ""))
	parser.add_argument("--outsider-secret", default=os.environ.get("FARMA_OUTSIDER_SECRET", ""))
	parser.add_argument("--outsider-user", default=os.environ.get("FARMA_OUTSIDER_USER", ""))
	args = parser.parse_args()
	missing = [
		name
		for name, value in {
			"owner key/secret": args.owner_key and args.owner_secret,
			"worker key/secret": args.worker_key and args.worker_secret,
			"outsider key/secret": args.outsider_key and args.outsider_secret,
		}.items()
		if not value
	]
	if missing:
		parser.error("missing credentials: " + ", ".join(missing))
	owner = (args.owner_key, args.owner_secret, args.owner_user or "owner")
	worker = (args.worker_key, args.worker_secret, args.worker_user or "worker")
	outsider = (args.outsider_key, args.outsider_secret, args.outsider_user or "outsider")
	return run(args.url, owner, worker, outsider)


if __name__ == "__main__":
	sys.exit(main())
