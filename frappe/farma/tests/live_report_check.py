#!/usr/bin/env python3
# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Live HTTP checks for the Farma v0.2 simple daily-report endpoints.

Uses only the Python standard library and the exact transport the Android app
uses for the simple app: ``POST /api/method/farma.api.<method>`` with
``application/x-www-form-urlencoded`` fields, JSON values encoded as JSON
strings, **no token auth** (guest + farm_key capability).  Every request is
checked for HTTP 200 and the contract's ``message`` envelope.

Usage::

    python3 farma/tests/live_report_check.py --url http://127.0.0.1:8001

The script generates fresh random farm keys per run, so it can be re-run; it
leaves the test farms/reports on the site (use a throw-away site or clean up
afterwards, see README).  Exits non-zero if any check fails.
"""

from __future__ import annotations

import argparse
import json
import secrets
import sys
import time
from datetime import date, datetime, timedelta, timezone
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"  # 32 symbols; excludes I, O, 0, 1
CANONICAL_KEYS = [
	"id",
	"farm_key",
	"report_date",
	"farm_name",
	"reporter_name",
	"livestock",
	"events",
	"feeds",
	"totals",
	"updated_at",
	"server_updated_at",
	"validation",
]
TOTAL_KEYS = ["livestock", "births", "mortality", "sold", "culled", "feed_used", "feed_balance"]
EVENT_KEYS = ["births", "mortality", "sold", "culled"]
MAX_REPORT_BYTES = 64 * 1024
OMIT = object()


def new_farm_key() -> str:
	groups = ["".join(secrets.choice(ALPHABET) for _ in range(4)) for _ in range(3)]
	return "FRM-" + "-".join(groups)


def now_ms() -> int:
	return int(time.time() * 1000)


def utc_today() -> date:
	return datetime.now(timezone.utc).date()


def sample_report(report_date: str, updated_at: int, **overrides) -> dict:
	report = {
		"report_date": report_date,
		"farm_name": "Mwamba Piggery",
		"reporter_name": "Chanda",
		"livestock": [{"species": "Pig", "count": 649}, {"species": "Goat", "count": 9}],
		"events": {"births": 0, "mortality": 0, "sold": 0, "culled": 2},
		"feeds": [
			{"name": "Maize", "balance": 0, "used_today": 4},
			{"name": "No. 3", "balance": 0, "used_today": 30},
		],
		"updated_at": updated_at,
	}
	report.update(overrides)
	return report


def compact(report) -> str:
	return json.dumps(report, ensure_ascii=False, separators=(",", ":"))


def expect(condition: bool, message: str) -> None:
	if not condition:
		raise AssertionError(message)


class LiveChecks:
	def __init__(self, url: str):
		self.url = url.rstrip("/")
		self.passed = 0
		self.failed: list[tuple[str, str]] = []

	def call(self, method: str, params: dict | None = None) -> tuple[int, dict | None, str]:
		"""POST form-urlencoded to farma.api.<method>; returns (status, json, raw)."""
		form = {}
		for key, value in (params or {}).items():
			if value is OMIT:
				continue
			form[key] = value
		request = Request(
			f"{self.url}/api/method/farma.api.{method}",
			data=urlencode(form).encode("utf-8"),
			headers={
				"Content-Type": "application/x-www-form-urlencoded; charset=utf-8",
				"Accept": "application/json",
				"User-Agent": "farma-live-report-check/0.2",
			},
			method="POST",
		)
		try:
			with urlopen(request, timeout=30) as response:
				status = response.status
				body = response.read().decode("utf-8", "replace")
		except HTTPError as exc:
			status = exc.code
			body = exc.read().decode("utf-8", "replace")
		except URLError as exc:
			raise AssertionError(f"could not reach {self.url}: {exc}") from exc
		try:
			parsed = json.loads(body)
		except ValueError:
			parsed = None
		return status, parsed, body

	def save(self, farm_key, report, *, raw: str | None = None) -> dict:
		payload = raw if raw is not None else compact(report)
		params = {}
		if farm_key is not OMIT:
			params["farm_key"] = farm_key
		if payload is not OMIT:
			params["report"] = payload
		status, parsed, body = self.call("daily_report_save", params)
		expect(status == 200, f"daily_report_save HTTP {status}: {body[:500]}")
		expect(isinstance(parsed, dict) and isinstance(parsed.get("message"), dict), f"no message envelope: {body[:500]}")
		return parsed["message"]

	def save_params(self, params: dict) -> dict:
		status, parsed, body = self.call("daily_report_save", params)
		expect(status == 200, f"daily_report_save HTTP {status}: {body[:500]}")
		expect(isinstance(parsed, dict) and isinstance(parsed.get("message"), dict), f"no message envelope: {body[:500]}")
		return parsed["message"]

	def pull(self, farm_key) -> dict:
		params = {} if farm_key is OMIT else {"farm_key": farm_key}
		status, parsed, body = self.call("daily_report_pull", params)
		expect(status == 200, f"daily_report_pull HTTP {status}: {body[:500]}")
		expect(isinstance(parsed, dict) and isinstance(parsed.get("message"), dict), f"no message envelope: {body[:500]}")
		return parsed["message"]

	def check(self, name: str, fn) -> None:
		try:
			fn()
		except Exception as exc:  # noqa: BLE001 - report every failure and continue
			self.failed.append((name, f"{type(exc).__name__}: {exc}"))
			print(f"FAIL  {name}: {type(exc).__name__}: {exc}")
		else:
			self.passed += 1
			print(f"ok    {name}")

	# -- validators used by checks ----------------------------------------

	def assert_invalid(self, message: dict, contains: str = "") -> None:
		expect(message.get("accepted") is False, f"expected accepted false: {message}")
		expect(message.get("reason") == "invalid", f"expected reason invalid: {message}")
		expect(
			list(message.keys()) == ["accepted", "reason", "errors", "server_time_ms"],
			f"unexpected invalid envelope keys: {list(message.keys())}",
		)
		errors = message.get("errors")
		expect(isinstance(errors, list) and len(errors) > 0, f"errors must be a non-empty list: {message}")
		expect(all(isinstance(e, str) for e in errors), f"errors must be strings: {message}")
		if contains:
			expect(contains in "\n".join(errors), f"expected {contains!r} in errors: {errors}")

	def assert_stale(self, message: dict, current: dict) -> None:
		expect(message.get("accepted") is False, f"expected accepted false: {message}")
		expect(message.get("reason") == "stale", f"expected reason stale: {message}")
		expect(
			list(message.keys()) == ["accepted", "reason", "report", "errors", "server_time_ms"],
			f"unexpected stale envelope keys: {list(message.keys())}",
		)
		expect(message.get("errors") == [], f"stale errors must be []: {message}")
		expect(message.get("report") == current, "stale response must return the current canonical report")

	def assert_canonical(self, report: dict, *, farm_key: str, report_date: str, updated_at: int) -> None:
		expect(isinstance(report, dict), f"report must be an object: {report}")
		expect(list(report.keys()) == CANONICAL_KEYS, f"canonical key order mismatch: {list(report.keys())}")
		expect(report["id"].startswith("FR-"), f"id must start with FR-: {report['id']}")
		expect(farm_key.replace("FRM-", "") not in report["id"], "report id must not embed the farm key")
		expect(report["farm_key"] == farm_key, f"farm_key mismatch: {report['farm_key']}")
		expect(report["report_date"] == report_date, f"report_date mismatch: {report['report_date']}")
		expect(report["updated_at"] == updated_at, f"updated_at mismatch: {report['updated_at']}")
		expect(isinstance(report["server_updated_at"], int) and report["server_updated_at"] > 0, "server_updated_at")
		expect(list(report["events"].keys()) == EVENT_KEYS, f"events key order: {list(report['events'].keys())}")
		expect(list(report["totals"].keys()) == TOTAL_KEYS, f"totals key order: {list(report['totals'].keys())}")
		expect(
			report["validation"] == {
				"status": "valid",
				"version": 1,
				"validated_at": report["server_updated_at"],
			},
			f"validation metadata mismatch: {report['validation']}",
		)
		for row in report["livestock"]:
			expect(list(row.keys()) == ["species", "count"], f"livestock row keys: {row}")
			expect(isinstance(row["count"], int), f"count must be int: {row}")
		for row in report["feeds"]:
			expect(list(row.keys()) == ["name", "balance", "used_today"], f"feed row keys: {row}")

	def pull_reports(self, farm_key) -> list[dict]:
		return self.pull(farm_key)["reports"]


def run(url: str) -> int:
	checks = LiveChecks(url)
	today = utc_today()
	day0 = (today - timedelta(days=2)).isoformat()
	day1 = (today - timedelta(days=1)).isoformat()
	day2 = today.isoformat()
	farm_a = new_farm_key()
	farm_b = new_farm_key()
	farm_c = new_farm_key()
	base_ts = now_ms()

	# ------------------------------------------------------------------
	# ping + guest access
	# ------------------------------------------------------------------
	def check_ping():
		status, parsed, body = checks.call("ping")
		expect(status == 200, f"ping HTTP {status}: {body[:300]}")
		expect(parsed["message"]["app"] == "farma", parsed)
		expect(parsed["message"]["version"] == "0.2.0", f"expected app version 0.2.0, got {parsed['message']['version']}")

	checks.check("v0.1 guest ping still works and reports app version 0.2.0", check_ping)

	# ------------------------------------------------------------------
	# Pull: invalid / unknown keys
	# ------------------------------------------------------------------
	checks.check(
		"pull unknown valid key -> found false, reports [], error, HTTP 200",
		lambda: (
			lambda m: (
				expect(m["found"] is False, f"found: {m}"),
				expect(m["reports"] == [], f"reports: {m}"),
				expect(m["farm_key"] == farm_a, f"normalized farm_key: {m}"),
				expect("No farm found" in m["error"], f"error: {m}"),
				expect(isinstance(m["server_time_ms"], int), f"server_time_ms: {m}"),
			)
		)(checks.pull(f"  {farm_a.lower()}  ")),
	)

	def check_pull_bad_keys():
		for key in ("not-a-key", "FRM-ABCD-EFGH-JKLI", "FRM-ABCD-EFGH-JKL0", ""):
			message = checks.pull(key)
			expect(message["found"] is False, f"key {key!r}: {message}")
			expect(message["reports"] == [], f"key {key!r}: {message}")
			expect(message["error"].startswith("farm_key:"), f"key {key!r}: {message}")
		missing = checks.pull(OMIT)
		expect(missing["found"] is False and missing["error"].startswith("farm_key:"), missing)

	checks.check("pull invalid/missing farm keys -> found false with farm_key error", check_pull_bad_keys)

	# ------------------------------------------------------------------
	# Save: guest, malformed params, invalid farm key, invalid report
	# ------------------------------------------------------------------
	def check_save_bad_params():
		message = checks.save_params({})
		checks.assert_invalid(message, "farm_key:")
		message = checks.save_params({"farm_key": farm_a})
		checks.assert_invalid(message, "report: required")
		message = checks.save_params({"farm_key": farm_a, "report": "{not json"})
		checks.assert_invalid(message, "valid JSON")
		message = checks.save_params({"farm_key": farm_a, "report": "[]"})
		checks.assert_invalid(message, "must be a JSON object")
		# nothing was stored or provisioned
		expect(checks.pull(farm_a)["found"] is False, "malformed saves must not create/store")

	checks.check("save malformed/missing params -> invalid envelopes, nothing stored", check_save_bad_params)

	def check_bad_farm_key():
		report = sample_report(day2, base_ts)
		for key in ("bad-key", "FRM-ABCD-EFGH-JKLO", "FRM-ABCD-EFGH-JKL1", "FRM-ABCD-EFGH-JKLMN", "  "):
			message = checks.save(key, report)
			checks.assert_invalid(message, "farm_key:")
			expect(message["errors"][0].startswith("farm_key:"), message)
		missing = checks.save_params({"report": compact(report)})
		checks.assert_invalid(missing, "farm_key:")

	checks.check("save invalid farm keys -> invalid with farm_key: error, no store/farm", check_bad_farm_key)

	def check_invalid_report():
		payload = sample_report(
			day2,
			base_ts,
			farm_name="",
			livestock=[],
			events={"births": -1, "mortality": 0, "sold": 0, "culled": 0},
			feeds=[
				{"name": "Maize", "balance": 0, "used_today": 4},
				{"name": "No. 3", "balance": 0, "used_today": 4.123},
			],
		)
		message = checks.save(farm_a, payload)
		checks.assert_invalid(message, "farm_name:")
		joined = "\n".join(message["errors"])
		for expected in (
			"livestock: at least one species row is required",
			"events.births:",
			"feeds[1].used_today: must be a number between 0 and 10000000 with at most 2 decimal places",
		):
			expect(expected in joined, f"expected {expected!r} in {message['errors']}")
		expect(checks.pull(farm_a)["found"] is False, "invalid report must not create farm")

	checks.check("save invalid report aggregates contract errors and stores nothing", check_invalid_report)

	def check_other_invalid_reports():
		cases = [
			(sample_report("1999-12-31", base_ts), "report_date:"),
			(sample_report((today + timedelta(days=2)).isoformat(), base_ts), "report_date:"),
			(sample_report("2026-02-30", base_ts), "report_date:"),
			(sample_report(day2, base_ts, farm_name="X" * 81), "farm_name:"),
			(sample_report(day2, base_ts, reporter_name="Y" * 81), "reporter_name:"),
			(sample_report(day2, base_ts, livestock=[{"species": "Pig", "count": -1}]), "livestock[0].count:"),
			(sample_report(day2, base_ts, livestock=[{"species": "Pig", "count": 1}, {"species": "pig", "count": 2}]), "duplicate species"),
			(sample_report(day2, base_ts, feeds=[{"name": "Maize", "balance": 0, "used_today": "4"}]), "feeds[0].used_today:"),
			(sample_report(day2, base_ts, feeds=[{"name": "Maize", "balance": 0, "used_today": 10_000_000.01}]), "feeds[0].used_today:"),
			(sample_report(day2, base_ts, feeds=[{"name": "Maize", "balance": 0, "used_today": 1}, {"name": "maize", "balance": 0, "used_today": 1}]), "duplicate feed name"),
			(sample_report(day2, updated_at=-1), "updated_at:"),
			(sample_report(day2, updated_at=1.5), "updated_at:"),
			(
				sample_report(day2, base_ts, livestock=[{"species": f"S{i}", "count": 1} for i in range(51)]),
				"at most 50",
			),
			(
				sample_report(day2, base_ts, feeds=[{"name": f"F{i}", "balance": 0, "used_today": 1} for i in range(51)]),
				"at most 50",
			),
		]
		for payload, expected in cases:
			message = checks.save(farm_a, payload)
			checks.assert_invalid(message, expected)
		# NaN literal is not valid JSON
		raw = compact(sample_report(day2, base_ts)).replace('"used_today":4', '"used_today":NaN', 1)
		checks.assert_invalid(checks.save(farm_a, None, raw=raw), "valid JSON")
		expect(checks.pull(farm_a)["found"] is False, "invalid reports must not create the farm")

	checks.check("save rejects date/limit/duplicate/unnumber/NaN violations without storing", check_other_invalid_reports)

	def check_size_cap():
		base = sample_report(day2, base_ts)
		base_len = len(compact(dict(base, pad="")).encode("utf-8"))
		pad_len = MAX_REPORT_BYTES - base_len
		exact = compact(dict(base, pad="x" * pad_len))
		expect(len(exact.encode("utf-8")) == MAX_REPORT_BYTES, "test setup: exact size")
		too_big = compact(dict(base, pad="x" * (pad_len + 1)))
		message = checks.save(farm_a, None, raw=too_big)
		checks.assert_invalid(message, "too large")
		expect("65536" in "\n".join(message["errors"]), message)
		expect(checks.pull(farm_a)["found"] is False, "oversize report must not create/store")
		# the exact 64 KiB payload is valid (unknown top-level keys ignored)
		accepted = checks.save(farm_c, None, raw=exact)
		expect(accepted.get("accepted") is True, f"64 KiB report should be accepted: {accepted}")
		# clean up farm_c's exact-size report by continuing with a fresh farm key
		return accepted

	checks.check("save enforces the 64 KiB payload cap (65537 rejected, 65536 accepted)", check_size_cap)

	# farm_c is intentionally left with the exact-size report; use fresh keys below.

	# ------------------------------------------------------------------
	# Save: first valid report, canonical shape, pull, auto-provision
	# ------------------------------------------------------------------
	state: dict = {}

	def check_first_save():
		payload = sample_report(
			day1,
			base_ts,
			farm_name="  Mwamba Piggery  ",
			reporter_name="  Chanda  ",
			livestock=[
				{"species": " Pig ", "count": 649, "tag": "ignored"},
				{"species": "Goat", "count": 9},
			],
			events={"births": 0, "mortality": 0, "sold": 0, "culled": 2, "extra": 99},
			feeds=[
				{"name": " Maize ", "balance": 0, "used_today": 4, "unit": "kg"},
				{"name": "No. 3", "balance": 0, "used_today": 30},
			],
			id="HACK",
			totals={"livestock": 1, "feed_used": 1},
			unknown_key={"x": 1},
		)
		message = checks.save(f"  {farm_a.lower()} ", payload)
		expect(message.get("accepted") is True, f"expected accepted: {message}")
		expect(list(message.keys()) == ["accepted", "report", "server_time_ms"], f"accepted envelope keys: {list(message.keys())}")
		report = message["report"]
		checks.assert_canonical(report, farm_key=farm_a, report_date=day1, updated_at=base_ts)
		expect(report["server_updated_at"] == message["server_time_ms"], "server_updated_at must equal envelope server_time_ms")
		expect(report["farm_name"] == "Mwamba Piggery", f"farm_name trim: {report['farm_name']}")
		expect(report["reporter_name"] == "Chanda", f"reporter trim: {report['reporter_name']}")
		expect([r["species"] for r in report["livestock"]] == ["Pig", "Goat"], f"row order/trim: {report['livestock']}")
		expect([r["name"] for r in report["feeds"]] == ["Maize", "No. 3"], f"feed order/trim: {report['feeds']}")
		expect(
			report["totals"]
			== {
				"livestock": 658,
				"births": 0,
				"mortality": 0,
				"sold": 0,
				"culled": 2,
				"feed_used": 34,
				"feed_balance": 0,
			},
			f"totals must be server-computed: {report['totals']}",
		)
		state["first"] = report
		# pulled report matches the save response exactly
		pulled = checks.pull(farm_a)
		expect(list(pulled.keys()) == ["found", "farm_key", "farm_name", "reports", "server_time_ms"], pulled)
		expect(pulled["found"] is True, pulled)
		expect(pulled["farm_key"] == farm_a, pulled)
		expect(pulled["farm_name"] == "Mwamba Piggery", pulled)
		expect(pulled["reports"] == [report], f"pull mismatch:\n{pulled['reports']}\nvs\n{report}")

	checks.check("first valid save accepted; canonical shape/totals/order; pull matches; farm auto-provisioned", check_first_save)

	# ------------------------------------------------------------------
	# Idempotent equal timestamp, equal-timestamp changed payload, newer
	# ------------------------------------------------------------------
	def check_idempotent_resend():
		time.sleep(0.01)
		message = checks.save(farm_a, sample_report(day1, base_ts))
		expect(message.get("accepted") is True, message)
		expect(message["report"] == state["first"], "idempotent resend must return the stored canonical report unchanged")
		expect(message["report"]["server_updated_at"] == state["first"]["server_updated_at"], "server timestamp must not churn")
		expect(len(checks.pull_reports(farm_a)) == 1, "idempotent resend must not duplicate")

	checks.check("equal updated_at identical resend is accepted and idempotent", check_idempotent_resend)

	def check_equal_timestamp_changed():
		time.sleep(0.01)
		message = checks.save(
			farm_a,
			sample_report(
				day1,
				base_ts,
				farm_name="Mwamba Piggery v2",
				livestock=[{"species": "Pig", "count": 700}],
				feeds=[{"name": "Maize", "balance": 2.5, "used_today": 5.25}],
			),
		)
		expect(message.get("accepted") is True, message)
		report = message["report"]
		checks.assert_canonical(report, farm_key=farm_a, report_date=day1, updated_at=base_ts)
		expect(report["id"] == state["first"]["id"], "report id must be stable")
		expect(report["farm_name"] == "Mwamba Piggery v2", report)
		expect(report["totals"]["livestock"] == 700, report)
		expect(report["totals"]["feed_used"] == 5.25, report)
		expect(report["totals"]["feed_balance"] == 2.5, report)
		expect(report["server_updated_at"] >= state["first"]["server_updated_at"], "server timestamp")
		expect(len(checks.pull_reports(farm_a)) == 1, "same farm+date must stay one report")
		state["current"] = report

	checks.check("equal updated_at with changed content validates and replaces (same identity)", check_equal_timestamp_changed)

	def check_newer_save():
		time.sleep(0.01)
		updated = checks.save(
			farm_a,
			sample_report(
				day1,
				base_ts + 1000,
				farm_name="Mwamba Piggery v3",
				reporter_name="Banda",
				livestock=[{"species": "Pig", "count": 701}, {"species": "Goat", "count": 10}],
				events={"births": 5, "mortality": 1, "sold": 2, "culled": 0},
				feeds=[{"name": "Maize", "balance": 10.5, "used_today": 20.25}],
			),
		)
		expect(updated.get("accepted") is True, updated)
		report = updated["report"]
		checks.assert_canonical(report, farm_key=farm_a, report_date=day1, updated_at=base_ts + 1000)
		expect(report["id"] == state["first"]["id"], "report id stable across updates")
		expect(report["totals"] == {
			"livestock": 711,
			"births": 5,
			"mortality": 1,
			"sold": 2,
			"culled": 0,
			"feed_used": 20.25,
			"feed_balance": 10.5,
		}, report["totals"])
		state["current"] = report

	checks.check("newer updated_at overwrites same farm+date report and totals", check_newer_save)

	# ------------------------------------------------------------------
	# Stale + invalid writes must not modify stored data
	# ------------------------------------------------------------------
	def check_stale_older():
		stale = checks.save(
			farm_a,
			sample_report(
				day1,
				base_ts + 999,
				farm_name="Should Not Win",
				livestock=[{"species": "Pig", "count": 1}],
				feeds=[{"name": "Maize", "balance": 0, "used_today": 1}],
			),
		)
		checks.assert_stale(stale, state["current"])
		expect(isinstance(stale["server_time_ms"], int), stale)
		expect(checks.pull_reports(farm_a)[0] == state["current"], "stale write must not modify stored data")
		# stale takes precedence for a lower timestamp even if other fields are invalid
		stale_invalid = checks.save(
			farm_a,
			sample_report(day1, base_ts + 998, livestock=[], feeds=[{"name": "Maize", "balance": 0, "used_today": 4.123}]),
		)
		checks.assert_stale(stale_invalid, state["current"])

	checks.check("stale older write returns current canonical report with errors [] and changes nothing", check_stale_older)

	def check_invalid_newer_does_not_modify():
		message = checks.save(
			farm_a,
			sample_report(day1, base_ts + 9_999, farm_name="", livestock=[], feeds=[]),
		)
		checks.assert_invalid(message, "livestock:")
		expect(checks.pull_reports(farm_a)[0] == state["current"], "invalid newer write must not modify stored data")
		message = checks.save(
			farm_a,
			sample_report(day1, base_ts + 1_000, feeds=[{"name": "Maize", "balance": 0, "used_today": 4.123}]),
		)
		checks.assert_invalid(message, "feeds[0].used_today:")
		expect(checks.pull_reports(farm_a)[0] == state["current"], "invalid equal-timestamp write must not modify stored data")

	checks.check("invalid newer/equal writes are rejected and stored data is unchanged", check_invalid_newer_does_not_modify)

	# ------------------------------------------------------------------
	# Multiple dates, backdated write, sorting, farm name semantics
	# ------------------------------------------------------------------
	def check_multi_date():
		time.sleep(0.01)
		message = checks.save(
			farm_a,
			sample_report(
				day2,
				base_ts + 5_000,
				farm_name="Mwamba Piggery Latest",
				reporter_name="Chanda",
				livestock=[{"species": "Pig", "count": 2}],
				feeds=[{"name": "Maïs", "balance": 0.1, "used_today": 4.5}],
			),
		)
		expect(message.get("accepted") is True, message)
		latest = message["report"]
		checks.assert_canonical(latest, farm_key=farm_a, report_date=day2, updated_at=base_ts + 5_000)
		expect(latest["feeds"] == [{"name": "Maïs", "balance": 0.1, "used_today": 4.5}], latest["feeds"])
		expect(latest["totals"]["feed_used"] == 4.5 and latest["totals"]["feed_balance"] == 0.1, latest["totals"])
		state["latest"] = latest

		# backdated report for an earlier date with an older client timestamp is
		# not stale (identity includes the date) and must not steal the farm name
		backdated = checks.save(
			farm_a,
			sample_report(day0, base_ts + 10, farm_name="Mwamba Piggery Old Name", reporter_name="Old Reporter"),
		)
		expect(backdated.get("accepted") is True, backdated)
		checks.assert_canonical(backdated["report"], farm_key=farm_a, report_date=day0, updated_at=base_ts + 10)

		pulled = checks.pull(farm_a)
		expect(pulled["found"] is True, pulled)
		expect(pulled["farm_name"] == "Mwamba Piggery Latest", f"farm_name must be latest report's: {pulled['farm_name']}")
		expect(
			[report["report_date"] for report in pulled["reports"]] == [day0, day1, day2],
			f"reports must be sorted ascending: {[r['report_date'] for r in pulled['reports']]}",
		)
		expect(pulled["reports"][0] == backdated["report"], "backdated report round-trip")
		expect(pulled["reports"][1] == state["current"], "day1 report unchanged")
		expect(pulled["reports"][2] == latest, "latest report round-trip")

	checks.check("multiple dates sorted ascending; backdated save accepted; farm_name from latest report", check_multi_date)

	# ------------------------------------------------------------------
	# Capability isolation: a different key cannot read farm A
	# ------------------------------------------------------------------
	def check_isolation():
		message = checks.save(
			farm_b,
			sample_report(day2, base_ts + 20_000, farm_name="Other Farm", livestock=[{"species": "Cow", "count": 3}]),
		)
		expect(message.get("accepted") is True, message)
		other = message["report"]
		checks.assert_canonical(other, farm_key=farm_b, report_date=day2, updated_at=base_ts + 20_000)
		b_pull = checks.pull(farm_b)
		expect(b_pull["found"] is True and b_pull["reports"] == [other], b_pull)
		expect(b_pull["farm_name"] == "Other Farm", b_pull)
		# farm A unaffected, no cross-farm read
		a_pull = checks.pull(farm_a)
		expect(len(a_pull["reports"]) == 3, a_pull)
		expect(all(r["farm_key"] == farm_a for r in a_pull["reports"]), a_pull)
		expect(all(r["farm_key"] == farm_b for r in b_pull["reports"]), b_pull)

	checks.check("farm key capability isolates farms (no cross-farm reads/writes)", check_isolation)

	# ------------------------------------------------------------------
	# 50-row boundaries on a fresh farm
	# ------------------------------------------------------------------
	def check_row_boundaries():
		key = new_farm_key()
		livestock = [{"species": f"S{i}", "count": i} for i in range(50)]
		feeds = [{"name": f"Feed {i}", "balance": i, "used_today": i + 0.5} for i in range(50)]
		message = checks.save(
			key,
			sample_report(day2, base_ts + 30_000, livestock=livestock, feeds=feeds),
		)
		expect(message.get("accepted") is True, message)
		report = message["report"]
		checks.assert_canonical(report, farm_key=key, report_date=day2, updated_at=base_ts + 30_000)
		expect(len(report["livestock"]) == 50 and len(report["feeds"]) == 50, "50 rows each")
		expect([r["species"] for r in report["livestock"]] == [f"S{i}" for i in range(50)], "livestock order")
		expect([r["name"] for r in report["feeds"]] == [f"Feed {i}" for i in range(50)], "feed order")
		expect(report["totals"]["livestock"] == sum(range(50)), report["totals"])
		expect(report["totals"]["feed_used"] == sum(i + 0.5 for i in range(50)), report["totals"])
		expect(report["totals"]["feed_balance"] == sum(range(50)), report["totals"])
		expect(checks.pull_reports(key) == [report], "50-row report round-trip")

	checks.check("50 livestock + 50 feed rows accepted, ordered, totals exact, round-trip", check_row_boundaries)

	# ------------------------------------------------------------------
	# Blank reporter allowed; 0 counts allowed
	# ------------------------------------------------------------------
	def check_blank_reporter_and_zero():
		key = new_farm_key()
		message = checks.save(
			key,
			sample_report(
				day2,
				base_ts + 40_000,
				reporter_name="   ",
				livestock=[{"species": "Pig", "count": 0}],
				events={"births": 0, "mortality": 0, "sold": 0, "culled": 0},
				feeds=[{"name": "Maize", "balance": 0, "used_today": 0}],
			),
		)
		expect(message.get("accepted") is True, message)
		report = message["report"]
		expect(report["reporter_name"] == "", report)
		expect(report["livestock"] == [{"species": "Pig", "count": 0}], report)
		expect(report["totals"]["livestock"] == 0 and report["totals"]["feed_used"] == 0, report["totals"])
		# reporter_name omitted entirely is also allowed
		payload = sample_report(day1, base_ts + 40_001)
		payload.pop("reporter_name")
		second = checks.save(key, payload)
		expect(second.get("accepted") is True, second)
		expect(second["report"]["reporter_name"] == "", second["report"])
		# farm display keeps the latest report date's name
		third = checks.save(
			key,
			sample_report(day2, base_ts + 40_002, farm_name="Latest Farm Name", reporter_name=""),
		)
		expect(third.get("accepted") is True, third)
		pulled = checks.pull(key)
		expect(pulled["farm_name"] == "Latest Farm Name", pulled)
		expect(len(pulled["reports"]) == 2, pulled)

	checks.check("blank/missing reporter allowed; zero counts allowed; latest farm_name kept", check_blank_reporter_and_zero)

	# ------------------------------------------------------------------
	# Unicode + money-like decimals already covered; extra: unknown key pull
	# ------------------------------------------------------------------
	print()
	if checks.failed:
		print(f"Live daily-report checks: {checks.passed} passed, {len(checks.failed)} failed against {url}")
		for name, detail in checks.failed:
			print(f"  - {name}: {detail}")
		return 1
	print(f"Live daily-report checks: {checks.passed} passed, 0 failed against {url}")
	print(f"test farm keys this run: {farm_a}, {farm_b}, {farm_c}")
	return 0


def main(argv: list[str] | None = None) -> int:
	parser = argparse.ArgumentParser(description="Live HTTP checks for Farma v0.2 daily-report endpoints")
	parser.add_argument("--url", default="http://127.0.0.1:8001", help="Base URL of the Frappe site")
	args = parser.parse_args(argv)
	return run(args.url)


if __name__ == "__main__":
	sys.exit(main())
