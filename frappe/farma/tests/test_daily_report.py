# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Pure-Python tests for the Farma v0.2 simple daily-report contract.

Run from the app repo root::

    python3 -m unittest discover -s farma/tests -p 'test_daily_report.py' -v
    # or, from the repo root:
    PYTHONPATH=. python3 -m unittest farma.tests.test_daily_report

Covers ``farma.report_schema`` (validation rules, limits, farm-key format,
canonical shape/totals/order, size cap) and ``farma.report_engine`` (save/pull,
auto-provision, upsert, idempotent equal timestamp, stale writes, rejected
writes never stored, pull found/not-found, caps, races, rollback) against the
same repository interface the Frappe adapter implements.
"""

from __future__ import annotations

import json
import unittest
from datetime import datetime, timedelta, timezone

from farma.report_engine import content_matches, daily_report_pull, daily_report_save
from farma.report_schema import (
	EVENT_KEYS,
	FARM_KEY_RE,
	MAX_FEED_NUMBER,
	MAX_PULL_REPORTS,
	MAX_REPORT_BYTES,
	MAX_TIMESTAMP_MS,
	TOTAL_KEYS,
	canonical_report,
	compute_totals,
	normalize_farm_key,
	parse_report_arg,
	report_id_for,
	server_today_utc,
	validate_report,
	validate_report_payload,
)
from farma.tests.in_memory_report_repository import InMemoryReportRepository

FARM_KEY = "FRM-ABCD-EFGH-JKLM"
FARM_KEY_2 = "FRM-WXYZ-2345-6789"
SERVER_NOW = int(datetime(2026, 12, 30, 12, 0, tzinfo=timezone.utc).timestamp() * 1000)
UPDATED = 1_798_640_000_000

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


def sample_report(**overrides) -> dict:
	report = {
		"report_date": "2026-12-30",
		"farm_name": "Mwamba Piggery",
		"reporter_name": "Chanda",
		"livestock": [{"species": "Pig", "count": 649}, {"species": "Goat", "count": 9}],
		"events": {"births": 0, "mortality": 0, "sold": 0, "culled": 2},
		"feeds": [
			{"name": "Maize", "balance": 0, "used_today": 4},
			{"name": "No. 3", "balance": 0, "used_today": 30},
		],
		"updated_at": UPDATED,
	}
	report.update(overrides)
	return report


def dumps(report) -> str:
	return json.dumps(report, ensure_ascii=False, separators=(",", ":"))


def base_test_case():
	class _Base(unittest.TestCase):
		def setUp(self):
			self.repo = InMemoryReportRepository(now_ms=SERVER_NOW)

		def save(self, report=None, farm_key=FARM_KEY):
			payload = sample_report() if report is None else report
			raw = payload if isinstance(payload, str) else dumps(payload)
			return daily_report_save(self.repo, farm_key, raw)

		def pull(self, farm_key=FARM_KEY):
			return daily_report_pull(self.repo, farm_key)

		def assertInvalid(self, result, contains=None):
			self.assertIsInstance(result, dict)
			self.assertFalse(result.get("accepted"), result)
			self.assertEqual(result.get("reason"), "invalid", result)
			self.assertEqual(
				list(result.keys()), ["accepted", "reason", "errors", "server_time_ms"], result
			)
			self.assertIsInstance(result["errors"], list)
			self.assertGreater(len(result["errors"]), 0, result)
			self.assertTrue(all(isinstance(error, str) for error in result["errors"]), result)
			if contains is not None:
				joined = "\n".join(result["errors"])
				self.assertIn(contains, joined, result)
			return result

		def assertStale(self, result, stored):
			self.assertIsInstance(result, dict)
			self.assertFalse(result.get("accepted"), result)
			self.assertEqual(result.get("reason"), "stale", result)
			self.assertEqual(
				list(result.keys()), ["accepted", "reason", "report", "errors", "server_time_ms"], result
			)
			self.assertEqual(result["errors"], [])
			self.assertEqual(result["report"], stored)

		def assertNoWrites(self):
			self.assertEqual(self.repo.reports, {})
			self.assertEqual(self.repo.writes, 0)
			self.assertEqual(self.repo.commits, 0)

	return _Base


BaseCase = base_test_case()


# ---------------------------------------------------------------------------
# Validator / canonical shape
# ---------------------------------------------------------------------------


class ReportValidationTests(BaseCase):
	def test_valid_report_canonical_shape(self):
		result = self.save()
		self.assertTrue(result["accepted"], result)
		self.assertEqual(list(result.keys()), ["accepted", "report", "server_time_ms"])
		self.assertEqual(result["server_time_ms"], SERVER_NOW)
		report = result["report"]
		self.assertEqual(list(report.keys()), CANONICAL_KEYS)
		self.assertEqual(report["id"], report_id_for(FARM_KEY, "2026-12-30"))
		self.assertTrue(report["id"].startswith("FR-"))
		self.assertNotIn(FARM_KEY.replace("FRM-", ""), report["id"])
		self.assertEqual(report["farm_key"], FARM_KEY)
		self.assertEqual(report["report_date"], "2026-12-30")
		self.assertEqual(report["farm_name"], "Mwamba Piggery")
		self.assertEqual(report["reporter_name"], "Chanda")
		self.assertEqual(report["livestock"], [{"species": "Pig", "count": 649}, {"species": "Goat", "count": 9}])
		self.assertEqual(list(report["events"].keys()), list(EVENT_KEYS))
		self.assertEqual(report["events"], {"births": 0, "mortality": 0, "sold": 0, "culled": 2})
		self.assertEqual(
			report["feeds"],
			[
				{"name": "Maize", "balance": 0, "used_today": 4},
				{"name": "No. 3", "balance": 0, "used_today": 30},
			],
		)
		self.assertEqual(list(report["totals"].keys()), list(TOTAL_KEYS))
		self.assertEqual(
			report["totals"],
			{
				"livestock": 658,
				"births": 0,
				"mortality": 0,
				"sold": 0,
				"culled": 2,
				"feed_used": 34,
				"feed_balance": 0,
			},
		)
		self.assertEqual(report["updated_at"], UPDATED)
		self.assertEqual(report["server_updated_at"], SERVER_NOW)
		self.assertEqual(
			report["validation"], {"status": "valid", "version": 1, "validated_at": SERVER_NOW}
		)
		# exact JSON shape/order as sent on the wire
		wire = json.dumps(result, separators=(",", ":"), ensure_ascii=False)
		self.assertIn('"validation":{"status":"valid","version":1,"validated_at":', wire)

	def test_client_totals_ids_and_server_fields_are_ignored(self):
		payload = sample_report(
			id="HACK-ID",
			farm_key="FRM-ZZZZ-ZZZZ-ZZZZ",
			totals={"livestock": 1, "feed_used": 1},
			validation={"status": "forged", "version": 99, "validated_at": 1},
			server_updated_at=1,
			validated_at=1,
			unknown_top_level={"anything": [1, 2, 3]},
		)
		result = self.save(payload)
		self.assertTrue(result["accepted"], result)
		report = result["report"]
		self.assertEqual(report["id"], report_id_for(FARM_KEY, "2026-12-30"))
		self.assertEqual(report["farm_key"], FARM_KEY)
		self.assertEqual(report["totals"]["livestock"], 658)
		self.assertEqual(report["totals"]["feed_used"], 34)
		self.assertEqual(report["server_updated_at"], SERVER_NOW)
		self.assertEqual(report["validation"], {"status": "valid", "version": 1, "validated_at": SERVER_NOW})
		self.assertNotIn("unknown_top_level", report)

	def test_trims_names_and_row_labels(self):
		payload = sample_report(
			farm_name="  Mwamba Piggery  ",
			reporter_name="  Chanda  ",
			livestock=[{"species": "  Pig  ", "count": 2}],
			feeds=[{"name": "  Maize  ", "balance": 0, "used_today": 4}],
		)
		report = self.save(payload)["report"]
		self.assertEqual(report["farm_name"], "Mwamba Piggery")
		self.assertEqual(report["reporter_name"], "Chanda")
		self.assertEqual(report["livestock"], [{"species": "Pig", "count": 2}])
		self.assertEqual(report["feeds"], [{"name": "Maize", "balance": 0, "used_today": 4}])

	def test_reporter_name_optional_blank_or_null(self):
		for variant in ("missing", None, "", "   "):
			with self.subTest(reporter=variant):
				payload = sample_report()
				if variant == "missing":
					payload.pop("reporter_name")
				else:
					payload["reporter_name"] = variant
				result = self.save(payload)
				self.assertTrue(result["accepted"], result)
				self.assertEqual(result["report"]["reporter_name"], "")

	def test_unknown_keys_inside_rows_and_events_ignored(self):
		payload = sample_report(
			livestock=[{"species": "Pig", "count": 2, "tag": "x", "extra": {"a": 1}}],
			events={"births": 1, "mortality": 0, "sold": 0, "culled": 0, "note": "ignored"},
			feeds=[{"name": "Maize", "balance": 1.5, "used_today": 2.25, "unit": "kg"}],
		)
		report = self.save(payload)["report"]
		self.assertEqual(report["livestock"], [{"species": "Pig", "count": 2}])
		self.assertEqual(report["events"], {"births": 1, "mortality": 0, "sold": 0, "culled": 0})
		self.assertEqual(report["feeds"], [{"name": "Maize", "balance": 1.5, "used_today": 2.25}])

	def test_row_order_preserved(self):
		payload = sample_report(
			livestock=[
				{"species": "Zebu", "count": 1},
				{"species": "Pig", "count": 2},
				{"species": "Goat", "count": 3},
			],
			feeds=[
				{"name": "Zeta", "balance": 1, "used_today": 1},
				{"name": "Alpha", "balance": 2, "used_today": 2},
			],
		)
		report = self.save(payload)["report"]
		self.assertEqual([row["species"] for row in report["livestock"]], ["Zebu", "Pig", "Goat"])
		self.assertEqual([row["name"] for row in report["feeds"]], ["Zeta", "Alpha"])

	def test_report_as_mapping_argument_is_accepted(self):
		result = daily_report_save(self.repo, FARM_KEY, sample_report())
		self.assertTrue(result["accepted"], result)
		self.assertEqual(result["report"]["farm_name"], "Mwamba Piggery")

	def test_farm_key_normalization_and_format(self):
		self.assertEqual(normalize_farm_key("  frm-abcd-efgh-jklm  "), FARM_KEY)
		self.assertRegex(FARM_KEY, FARM_KEY_RE)
		self.assertRegex(FARM_KEY_2, FARM_KEY_RE)
		result = self.save(farm_key="  frm-abcd-efgh-jklm \n")
		self.assertTrue(result["accepted"], result)
		self.assertEqual(result["report"]["farm_key"], FARM_KEY)
		self.assertEqual(self.repo.farms.keys(), {FARM_KEY})

	def test_invalid_farm_keys_rejected_without_writes(self):
		invalid = [
			None,
			123,
			["FRM-ABCD-EFGH-JKLM"],
			"",
			"   ",
			"FRM-ABCD-EFGH-JKLI",  # I excluded
			"FRM-ABCD-EFGH-JKLO",  # O excluded
			"FRM-ABCD-EFGH-JKL0",  # 0 excluded
			"FRM-ABCD-EFGH-JKL1",  # 1 excluded
			"FRM-ABCD-EFGH-JKL",  # short group
			"FRM-ABCD-EFGH-JKLMN",  # long group
			"FRM-ABCD-EFGH-JKLM-EXTRA",
			"ABC-ABCD-EFGH-JKLM",
			"FRM-ABCD-EFGH-JKL!",
			"FRM ABCD EFGH JKLM",
			"FRM-ABCD-EFGH-JKLM/../../etc",
		]
		for key in invalid:
			with self.subTest(farm_key=key):
				result = daily_report_save(self.repo, key, dumps(sample_report()))
				self.assertInvalid(result, "farm_key:")
				self.assertTrue(result["errors"][0].startswith("farm_key:"), result)
		self.assertNoWrites()
		self.assertEqual(self.repo.farms, {})

	def test_missing_or_malformed_report_param(self):
		cases = [
			(None, "report: required"),
			("", "report: required"),
			("   ", "report: required"),
			("{not json", "valid JSON"),
			("[]", "must be a JSON object"),
			("123", "must be a JSON object"),
			("null", "must be a JSON object"),
			('"text"', "must be a JSON object"),
			(b"{}", "must be a JSON object"),
			(123, "must be a JSON object"),
		]
		for raw, expected in cases:
			with self.subTest(report=raw):
				result = daily_report_save(self.repo, FARM_KEY, raw)
				self.assertInvalid(result, expected)
		self.assertNoWrites()
		self.assertEqual(self.repo.farms, {})

	def test_report_json_size_cap_64kib(self):
		base = sample_report()
		base_with_pad = dict(base, pad="")
		base_len = len(dumps(base_with_pad).encode("utf-8"))
		pad_len = MAX_REPORT_BYTES - base_len

		exact = dumps(dict(base, pad="x" * pad_len))
		self.assertEqual(len(exact.encode("utf-8")), MAX_REPORT_BYTES)
		accepted = daily_report_save(self.repo, FARM_KEY, exact)
		self.assertTrue(accepted["accepted"], accepted)

		too_big = dumps(dict(base, pad="x" * (pad_len + 1)))
		self.assertEqual(len(too_big.encode("utf-8")), MAX_REPORT_BYTES + 1)
		result = daily_report_save(self.repo, FARM_KEY_2, too_big)
		self.assertInvalid(result, "too large")
		self.assertIn("65536", "\n".join(result["errors"]))
		self.assertNotIn(FARM_KEY_2, self.repo.farms)
		self.assertEqual(len(self.repo.reports), 1)
		self.assertEqual(self.repo.writes, 1)

	def test_size_cap_counts_utf8_bytes(self):
		# 40,000 two-byte characters = 80,000 bytes > 64 KiB even though the
		# character count is below the byte cap.
		payload = sample_report(pad="é" * 40_000)
		raw = dumps(payload)
		self.assertLess(len(raw), MAX_REPORT_BYTES)
		self.assertGreater(len(raw.encode("utf-8")), MAX_REPORT_BYTES)
		result = daily_report_save(self.repo, FARM_KEY, raw)
		self.assertInvalid(result, "too large")
		self.assertNoWrites()

	def test_report_date_rules(self):
		# server UTC date is 2026-12-30; +1 day is allowed
		for good in ("2000-01-01", "2026-12-30", "2026-12-31"):
			with self.subTest(report_date=good):
				repo = InMemoryReportRepository(now_ms=SERVER_NOW)
				result = daily_report_save(repo, FARM_KEY, dumps(sample_report(report_date=good)))
				self.assertTrue(result["accepted"], result)
				self.assertEqual(result["report"]["report_date"], good)

		bad = [
			("1999-12-31", "before 2000-01-01"),
			("2027-01-01", "more than 1 day"),
			("2026-02-30", "real date"),
			("2026-13-01", "real date"),
			("2026-1-1", "real date"),
			("30-12-2026", "real date"),
			("2026-12-30T00:00:00", "real date"),
			(None, "required"),
			(20261230, "real date"),
			("", "required"),
			(" 2026-12-30 ", "real date"),
		]
		for value, expected in bad:
			with self.subTest(report_date=value):
				result = self.save(sample_report(report_date=value))
				self.assertInvalid(result, "report_date:")
				self.assertIn(expected, "\n".join(result["errors"]))
		self.assertNoWrites()

	def test_updated_at_rules(self):
		max_ok = int(MAX_TIMESTAMP_MS)
		for good in (0, 1, UPDATED, max_ok):
			with self.subTest(updated_at=good):
				repo = InMemoryReportRepository(now_ms=SERVER_NOW)
				result = daily_report_save(repo, FARM_KEY, dumps(sample_report(updated_at=good)))
				self.assertTrue(result["accepted"], result)
				self.assertEqual(result["report"]["updated_at"], good)

		bad = ["-1", "1.5", "1.0", '"123"', "true", "false", "null", str(max_ok + 1), "[]", "{}"]
		for literal in bad:
			with self.subTest(raw=literal):
				payload = sample_report()
				payload["updated_at"] = "__RAW__"
				raw = dumps(payload).replace('"__RAW__"', literal)
				result = daily_report_save(self.repo, FARM_KEY, raw)
				self.assertInvalid(result, "updated_at:")
		missing = sample_report()
		missing.pop("updated_at")
		self.assertInvalid(self.save(missing), "updated_at:")
		self.assertNoWrites()

	def test_farm_name_rules(self):
		good_80 = "A" * 80
		report = self.save(sample_report(farm_name="  " + good_80 + "  "))["report"]
		self.assertEqual(report["farm_name"], good_80)
		bad = [
			(None, "required"),
			("", "after trimming"),
			("   ", "after trimming"),
			("A" * 81, "after trimming"),
			(123, "must be text"),
			({"name": "x"}, "must be text"),
		]
		for value, expected in bad:
			with self.subTest(farm_name=value):
				result = self.save(sample_report(farm_name=value))
				self.assertInvalid(result, "farm_name:")
				self.assertIn(expected, "\n".join(result["errors"]))

	def test_reporter_name_rules(self):
		good_80 = "B" * 80
		report = self.save(sample_report(reporter_name="  " + good_80 + "  "))["report"]
		self.assertEqual(report["reporter_name"], good_80)
		result = self.save(sample_report(reporter_name="C" * 81))
		self.assertInvalid(result, "reporter_name:")
		result = self.save(sample_report(reporter_name=123))
		self.assertInvalid(result, "reporter_name:")

	def test_events_rules_and_bounds(self):
		repo = InMemoryReportRepository(now_ms=SERVER_NOW)
		result = daily_report_save(
			repo,
			FARM_KEY,
			dumps(
				sample_report(
					events={"births": 1_000_000, "mortality": 0, "sold": 0, "culled": 1_000_000}
				)
			),
		)
		self.assertTrue(result["accepted"], result)
		self.assertEqual(result["report"]["events"]["births"], 1_000_000)
		self.assertEqual(result["report"]["totals"]["culled"], 1_000_000)

		cases = [
			(sample_report(events=None), "events:"),
			(sample_report(events=[1, 2, 3]), "events:"),
			(sample_report(events={"births": 0, "mortality": 0, "sold": 0}), "events.culled:"),
			(sample_report(events={"births": -1, "mortality": 0, "sold": 0, "culled": 0}), "events.births:"),
			(
				sample_report(events={"births": 1_000_001, "mortality": 0, "sold": 0, "culled": 0}),
				"events.births:",
			),
			(sample_report(events={"births": True, "mortality": 0, "sold": 0, "culled": 0}), "events.births:"),
			(sample_report(events={"births": 1.0, "mortality": 0, "sold": 0, "culled": 0}), "events.births:"),
			(sample_report(events={"births": "1", "mortality": 0, "sold": 0, "culled": 0}), "events.births:"),
			(sample_report(events={"births": None, "mortality": 0, "sold": 0, "culled": 0}), "events.births:"),
		]
		for payload, expected in cases:
			with self.subTest(expected=expected):
				self.assertInvalid(self.save(payload), expected)

	def test_livestock_structure_and_limits(self):
		# 50 rows accepted, 51 rejected
		rows_50 = [{"species": f"S{i}", "count": i} for i in range(50)]
		repo = InMemoryReportRepository(now_ms=SERVER_NOW)
		accepted = daily_report_save(repo, FARM_KEY, dumps(sample_report(livestock=rows_50)))
		self.assertTrue(accepted["accepted"], accepted)
		self.assertEqual(accepted["report"]["totals"]["livestock"], sum(range(50)))

		rows_51 = [{"species": f"S{i}", "count": 1} for i in range(51)]
		self.assertInvalid(self.save(sample_report(livestock=rows_51)), "at most 50")

		cases = [
			({"__missing__": True}, "at least one species row"),
			([], "at least one species row"),
			("Pig", "must be an array"),
			(None, "must be an array"),
			([None], "livestock[0]: must be an object"),
			(["Pig"], "livestock[0]: must be an object"),
			([{"count": 1}], "livestock[0].species:"),
			([{"species": "", "count": 1}], "livestock[0].species:"),
			([{"species": "   ", "count": 1}], "livestock[0].species:"),
			([{"species": "A" * 41, "count": 1}], "livestock[0].species:"),
			([{"species": 7, "count": 1}], "livestock[0].species:"),
			([{"species": "Pig"}], "livestock[0].count:"),
			([{"species": "Pig", "count": -1}], "livestock[0].count:"),
			([{"species": "Pig", "count": 1_000_001}], "livestock[0].count:"),
			([{"species": "Pig", "count": True}], "livestock[0].count:"),
			([{"species": "Pig", "count": 1.0}], "livestock[0].count:"),
			([{"species": "Pig", "count": "1"}], "livestock[0].count:"),
			([{"species": "Pig", "count": None}], "livestock[0].count:"),
		]
		for rows, expected in cases:
			payload = sample_report()
			if isinstance(rows, dict) and rows.pop("__missing__", False):
				payload.pop("livestock")
			else:
				payload["livestock"] = rows
			with self.subTest(expected=expected, rows=rows):
				self.assertInvalid(self.save(payload), expected)

		# 40-char species and 0 / 1,000,000 counts are valid
		repo2 = InMemoryReportRepository(now_ms=SERVER_NOW)
		edge = daily_report_save(
			repo2,
			FARM_KEY,
			dumps(
				sample_report(
					livestock=[
						{"species": "A" * 40, "count": 0},
						{"species": "B" * 40, "count": 1_000_000},
					]
				)
			),
		)
		self.assertTrue(edge["accepted"], edge)
		self.assertEqual(edge["report"]["totals"]["livestock"], 1_000_000)

	def test_livestock_uniqueness_case_insensitive(self):
		for rows in (
			[{"species": "Pig", "count": 1}, {"species": "pig", "count": 2}],
			[{"species": " Pig ", "count": 1}, {"species": "PIG", "count": 2}],
		):
			with self.subTest(rows=rows):
				result = self.save(sample_report(livestock=rows))
				self.assertInvalid(result, "livestock[1].species: duplicate species")
		ok = self.save(sample_report(livestock=[{"species": "Pig", "count": 1}, {"species": "Goat", "count": 2}]))
		self.assertTrue(ok["accepted"], ok)

	def test_feeds_structure_and_limits(self):
		rows_50 = [{"name": f"F{i}", "balance": i, "used_today": i} for i in range(50)]
		repo = InMemoryReportRepository(now_ms=SERVER_NOW)
		accepted = daily_report_save(repo, FARM_KEY, dumps(sample_report(feeds=rows_50)))
		self.assertTrue(accepted["accepted"], accepted)
		self.assertEqual(accepted["report"]["totals"]["feed_used"], sum(range(50)))

		rows_51 = [{"name": f"F{i}", "balance": 0, "used_today": 1} for i in range(51)]
		self.assertInvalid(self.save(sample_report(feeds=rows_51)), "at most 50")

		cases = [
			({"__missing__": True}, "at least one feed row"),
			([], "at least one feed row"),
			("Maize", "must be an array"),
			(None, "must be an array"),
			([None], "feeds[0]: must be an object"),
			([{"balance": 0, "used_today": 1}], "feeds[0].name:"),
			([{"name": "", "balance": 0, "used_today": 1}], "feeds[0].name:"),
			([{"name": "   ", "balance": 0, "used_today": 1}], "feeds[0].name:"),
			([{"name": "X" * 51, "balance": 0, "used_today": 1}], "feeds[0].name:"),
			([{"name": 3, "balance": 0, "used_today": 1}], "feeds[0].name:"),
			([{"name": "Maize", "used_today": 1}], "feeds[0].balance:"),
			([{"name": "Maize", "balance": 0}], "feeds[0].used_today:"),
		]
		for rows, expected in cases:
			payload = sample_report()
			if isinstance(rows, dict) and rows.pop("__missing__", False):
				payload.pop("feeds")
			else:
				payload["feeds"] = rows
			with self.subTest(expected=expected, rows=rows):
				self.assertInvalid(self.save(payload), expected)

	def test_feed_numbers_bounds_and_decimals(self):
		good = [
			{"name": "A", "balance": 0, "used_today": 0},
			{"name": "B", "balance": 0.01, "used_today": 99.99},
			{"name": "C", "balance": 9_999_999.99, "used_today": 10_000_000},
			{"name": "D", "balance": 4.5, "used_today": 2.05},
		]
		repo = InMemoryReportRepository(now_ms=SERVER_NOW)
		accepted = daily_report_save(repo, FARM_KEY, dumps(sample_report(feeds=good)))
		self.assertTrue(accepted["accepted"], accepted)
		self.assertEqual(accepted["report"]["totals"]["feed_balance"], 10_000_004.5)
		self.assertEqual(accepted["report"]["totals"]["feed_used"], 10_000_102.04)

		bad_literals = [
			"-0.01",
			"10000000.01",
			"4.123",
			"0.001",
			'"4"',
			'"4.5"',
			"null",
			"true",
			"false",
			"[]",
			"{}",
		]
		base = dumps(sample_report(feeds=[{"name": "Maize", "balance": 0, "used_today": 4}]))
		for literal in bad_literals:
			for field in ("balance", "used_today"):
				with self.subTest(literal=literal, field=field):
					if field == "balance":
						raw = base.replace('"balance":0', f'"balance":{literal}', 1)
					else:
						raw = base.replace('"used_today":4', f'"used_today":{literal}', 1)
					result = self.save(raw)
					self.assertInvalid(result, f"feeds[0].{field}:")

	def test_feed_numbers_accept_extra_trailing_zeros(self):
		raw = dumps(
			sample_report(feeds=[{"name": "Maize", "balance": 4.5, "used_today": 4}])
		).replace('"balance":4.5', '"balance":4.500').replace('"used_today":4', '"used_today":4.0')
		result = self.save(raw)
		self.assertTrue(result["accepted"], result)
		self.assertEqual(result["report"]["feeds"], [{"name": "Maize", "balance": 4.5, "used_today": 4}])

	def test_feed_errors_use_contract_wording(self):
		result = self.save(
			sample_report(
				feeds=[{"name": "Maize", "balance": 0, "used_today": 4.123}],
				livestock=[],
			)
		)
		self.assertInvalid(result)
		# exact sample wording from the contract for the row-level error
		self.assertIn(
			"feeds[0].used_today: must be a number between 0 and 10000000 with at most 2 decimal places",
			"\n".join(result["errors"]),
		)
		self.assertIn("livestock: at least one species row is required", "\n".join(result["errors"]))

	def test_feed_uniqueness_case_insensitive(self):
		for rows in (
			[
				{"name": "Maize", "balance": 0, "used_today": 1},
				{"name": "maize", "balance": 0, "used_today": 1},
			],
			[
				{"name": " Maize ", "balance": 0, "used_today": 1},
				{"name": "MAIZE", "balance": 0, "used_today": 1},
			],
		):
			with self.subTest(rows=rows):
				self.assertInvalid(self.save(sample_report(feeds=rows)), "feeds[1].name: duplicate feed name")

	def test_nan_and_infinity_are_invalid_json(self):
		payload = sample_report()
		payload["updated_at"] = 1
		base = dumps(payload)
		for token in ("NaN", "Infinity", "-Infinity"):
			raw = base.replace('"updated_at":1', f'"updated_at":{token}')
			with self.subTest(token=token):
				result = self.save(raw)
				self.assertInvalid(result, "valid JSON")
		# a mapping with NaN serializes to a NaN token and is rejected too
		import math

		bad = sample_report()
		bad["livestock"][0]["count"] = math.nan
		self.assertInvalid(self.save(bad), "valid JSON")
		self.assertNoWrites()

	def test_numbers_canonicalized(self):
		raw = dumps(
			sample_report(
				feeds=[
					{"name": "A", "balance": 0.10, "used_today": 4.0},
					{"name": "B", "balance": 1.25, "used_today": 2.75},
				]
			)
		)
		report = self.save(raw)["report"]
		self.assertEqual(
			report["feeds"],
			[
				{"name": "A", "balance": 0.1, "used_today": 4},
				{"name": "B", "balance": 1.25, "used_today": 2.75},
			],
		)
		self.assertEqual(
			report["totals"],
			{
				"livestock": 658,
				"births": 0,
				"mortality": 0,
				"sold": 0,
				"culled": 2,
				"feed_used": 6.75,
				"feed_balance": 1.35,
			},
		)

	def test_total_maximum_values(self):
		livestock = [{"species": f"S{i}", "count": 1_000_000} for i in range(50)]
		feeds = [{"name": f"F{i}", "balance": 10_000_000, "used_today": 10_000_000} for i in range(50)]
		result = self.save(sample_report(livestock=livestock, feeds=feeds))
		self.assertTrue(result["accepted"], result)
		totals = result["report"]["totals"]
		self.assertEqual(totals["livestock"], 50_000_000)
		self.assertEqual(totals["feed_used"], 500_000_000)
		self.assertEqual(totals["feed_balance"], 500_000_000)

	def test_unicode_roundtrip(self):
		payload = sample_report(
			farm_name="Mwamba Piggery — Péggery 🐖",
			reporter_name="Chanda Mwale",
			livestock=[{"species": "Pig 🐖", "count": 2}],
			feeds=[{"name": "Maïs", "balance": 0, "used_today": 1.5}],
		)
		report = self.save(payload)["report"]
		self.assertEqual(report["farm_name"], "Mwamba Piggery — Péggery 🐖")
		self.assertEqual(report["livestock"], [{"species": "Pig 🐖", "count": 2}])
		self.assertEqual(report["feeds"], [{"name": "Maïs", "balance": 0, "used_today": 1.5}])

	def test_error_aggregation_collects_all_fields(self):
		result = self.save(
			sample_report(
				report_date="2026-02-30",
				farm_name="",
				reporter_name="X" * 81,
				livestock=[],
				events={"births": -1, "mortality": 0, "sold": 0, "culled": 0},
				feeds=[{"name": "Maize", "balance": 0, "used_today": 4.123}],
				updated_at=-5,
			)
		)
		self.assertInvalid(result)
		errors = result["errors"]
		joined = "\n".join(errors)
		for prefix in (
			"report_date:",
			"farm_name:",
			"reporter_name:",
			"livestock:",
			"events.births:",
			"feeds[0].used_today:",
			"updated_at:",
		):
			self.assertIn(prefix, joined)
		# aggregation order follows the contract field listing
		self.assertLess(
			next(i for i, e in enumerate(errors) if e.startswith("report_date:")),
			next(i for i, e in enumerate(errors) if e.startswith("updated_at:")),
		)

	def test_multiple_errors_in_one_row_are_reported(self):
		result = self.save(
			sample_report(
				livestock=[{"species": "", "count": -1}],
				feeds=[{"name": "", "balance": -1, "used_today": 10_000_001}],
			)
		)
		joined = "\n".join(result["errors"])
		for expected in (
			"livestock[0].species:",
			"livestock[0].count:",
			"feeds[0].name:",
			"feeds[0].balance:",
			"feeds[0].used_today:",
		):
			self.assertIn(expected, joined)

	def test_validate_helpers(self):
		validated, errors = validate_report(
			" frm-abcd-efgh-jklm ", dumps(sample_report()), now_ms=SERVER_NOW
		)
		self.assertEqual(errors, [])
		self.assertIsNotNone(validated)
		self.assertEqual(validated.farm_key, FARM_KEY)
		validated, errors = validate_report("bad", dumps(sample_report()), now_ms=SERVER_NOW)
		self.assertIsNone(validated)
		self.assertTrue(errors[0].startswith("farm_key:"))
		obj, parse_errors = parse_report_arg("[]")
		self.assertIsNone(obj)
		self.assertTrue(parse_errors)
		obj, parse_errors = parse_report_arg(dumps(sample_report()))
		self.assertEqual(parse_errors, [])
		self.assertIn("livestock", obj)
		validated2, errors2 = validate_report_payload(obj, farm_key=FARM_KEY, now_ms=SERVER_NOW)
		self.assertEqual(errors2, [])
		self.assertEqual(validated2.farm_name, "Mwamba Piggery")

	def test_schema_helpers(self):
		self.assertEqual(server_today_utc(SERVER_NOW).isoformat(), "2026-12-30")
		self.assertEqual(report_id_for(FARM_KEY, "2026-12-30"), report_id_for(FARM_KEY, "2026-12-30"))
		self.assertNotEqual(report_id_for(FARM_KEY, "2026-12-30"), report_id_for(FARM_KEY, "2026-12-31"))
		self.assertNotEqual(report_id_for(FARM_KEY, "2026-12-30"), report_id_for(FARM_KEY_2, "2026-12-30"))
		totals = compute_totals(
			[{"species": "Pig", "count": 3}],
			{"births": 1, "mortality": 2, "sold": 3, "culled": 4},
			[{"name": "A", "balance": 1.5, "used_today": 2.25}],
		)
		self.assertEqual(
			totals,
			{
				"livestock": 3,
				"births": 1,
				"mortality": 2,
				"sold": 3,
				"culled": 4,
				"feed_used": 2.25,
				"feed_balance": 1.5,
			},
		)
		canonical = canonical_report(
			report_id="FR-TEST",
			farm_key=FARM_KEY,
			report_date="2026-12-30",
			farm_name="Farm",
			reporter_name="",
			livestock=[],
			events={"births": 0, "mortality": 0, "sold": 0, "culled": 0},
			feeds=[],
			totals=totals,
			updated_at=0,
			server_updated_at=1,
			validated_at=2,
		)
		self.assertEqual(list(canonical.keys()), CANONICAL_KEYS)


# ---------------------------------------------------------------------------
# Save engine: auto-provision, upsert, idempotency, stale, rollback
# ---------------------------------------------------------------------------


class ReportSaveTests(BaseCase):
	def test_first_save_auto_provisions_farm(self):
		result = self.save()
		self.assertTrue(result["accepted"], result)
		self.assertEqual(len(self.repo.farms), 1)
		farm = self.repo.farms[FARM_KEY]
		self.assertEqual(farm["farm_key"], FARM_KEY)
		self.assertEqual(farm["record_id"], FARM_KEY)
		self.assertEqual(farm["farm_name"], "Mwamba Piggery")
		self.assertEqual(farm["owner_name"], "Chanda")
		self.assertEqual(self.repo.writes, 1)
		self.assertEqual(self.repo.farm_writes, 1)
		self.assertEqual(self.repo.commits, 1)
		# no member/user records exist in the simple-report repository at all
		self.assertFalse(hasattr(self.repo, "members"))
		self.assertFalse(hasattr(self.repo, "users"))

	def test_invalid_does_not_store_or_create_farm(self):
		payload = sample_report(feeds=[{"name": "Maize", "balance": 0, "used_today": 4.123}])
		result = self.save(payload)
		self.assertInvalid(result, "feeds[0].used_today:")
		self.assertNoWrites()
		self.assertEqual(self.repo.farms, {})

	def test_invalid_does_not_create_farm_for_bad_formats(self):
		for payload in (
			sample_report(report_date="1999-01-01"),
			sample_report(livestock=[]),
			sample_report(events=None),
			sample_report(updated_at=-1),
		):
			with self.subTest(payload=payload):
				self.assertInvalid(self.save(payload))
		self.assertNoWrites()
		self.assertEqual(self.repo.farms, {})

	def test_newer_save_updates_same_day_report(self):
		first = self.save(sample_report(feeds=[{"name": "Maize", "balance": 0, "used_today": 4}]))
		self.assertTrue(first["accepted"])
		stored_id = first["report"]["id"]
		self.repo.advance(1000)
		second = self.save(
			sample_report(
				updated_at=UPDATED + 5000,
				farm_name="Mwamba Piggery Renamed",
				reporter_name="Banda",
				livestock=[{"species": "Pig", "count": 700}],
				events={"births": 5, "mortality": 1, "sold": 2, "culled": 0},
				feeds=[{"name": "Maize", "balance": 10.5, "used_today": 20.25}],
			)
		)
		self.assertTrue(second["accepted"], second)
		report = second["report"]
		self.assertEqual(report["id"], stored_id)
		self.assertEqual(len(self.repo.reports), 1)
		self.assertEqual(report["updated_at"], UPDATED + 5000)
		self.assertEqual(report["server_updated_at"], SERVER_NOW + 1000)
		self.assertEqual(report["farm_name"], "Mwamba Piggery Renamed")
		self.assertEqual(report["livestock"], [{"species": "Pig", "count": 700}])
		self.assertEqual(report["totals"]["livestock"], 700)
		self.assertEqual(report["totals"]["feed_used"], 20.25)
		self.assertEqual(report["totals"]["feed_balance"], 10.5)
		self.assertEqual(self.repo.writes, 2)
		self.assertEqual(self.repo.commits, 2)
		self.assertEqual(self.repo.farms[FARM_KEY]["farm_name"], "Mwamba Piggery Renamed")
		self.assertEqual(self.repo.farms[FARM_KEY]["owner_name"], "Banda")

	def test_idempotent_equal_timestamp_resend(self):
		first = self.save()
		self.assertTrue(first["accepted"])
		self.repo.advance(5000)
		resend = self.save(sample_report())
		self.assertTrue(resend["accepted"], resend)
		self.assertEqual(resend["report"], first["report"])
		self.assertEqual(resend["report"]["server_updated_at"], SERVER_NOW)
		self.assertEqual(resend["server_time_ms"], SERVER_NOW + 5000)
		self.assertEqual(self.repo.writes, 1)
		self.assertEqual(self.repo.commits, 1)
		self.assertEqual(len(self.repo.reports), 1)

	def test_equal_timestamp_with_changed_content_replaces(self):
		first = self.save(sample_report(feeds=[{"name": "Maize", "balance": 0, "used_today": 4}]))
		self.repo.advance(5000)
		second = self.save(
			sample_report(
				farm_name="Mwamba Piggery v2",
				livestock=[{"species": "Pig", "count": 1}],
				feeds=[{"name": "Maize", "balance": 0, "used_today": 5}],
			)
		)
		self.assertTrue(second["accepted"], second)
		self.assertEqual(second["report"]["id"], first["report"]["id"])
		self.assertEqual(second["report"]["updated_at"], UPDATED)
		self.assertEqual(second["report"]["server_updated_at"], SERVER_NOW + 5000)
		self.assertEqual(second["report"]["validation"]["validated_at"], SERVER_NOW + 5000)
		self.assertEqual(second["report"]["farm_name"], "Mwamba Piggery v2")
		self.assertEqual(second["report"]["totals"]["livestock"], 1)
		self.assertEqual(second["report"]["totals"]["feed_used"], 5)
		self.assertEqual(self.repo.writes, 2)
		self.assertEqual(len(self.repo.reports), 1)
		self.assertEqual(self.repo.farms[FARM_KEY]["farm_name"], "Mwamba Piggery v2")

	def test_stale_older_write_returns_stored_report_and_modifies_nothing(self):
		first = self.save(sample_report())
		self.assertTrue(first["accepted"])
		self.repo.advance(2000)
		stale_payload = sample_report(
			updated_at=UPDATED - 1,
			farm_name="Old Name",
			livestock=[{"species": "Pig", "count": 1}],
			feeds=[{"name": "Maize", "balance": 0, "used_today": 1}],
		)
		result = self.save(stale_payload)
		self.assertStale(result, first["report"])
		self.assertEqual(result["server_time_ms"], SERVER_NOW + 2000)
		# stored data + farm untouched
		self.assertEqual(self.repo.get_report(FARM_KEY, "2026-12-30"), first["report"])
		self.assertEqual(self.repo.farms[FARM_KEY]["farm_name"], "Mwamba Piggery")
		self.assertEqual(self.repo.writes, 1)
		self.assertEqual(self.repo.commits, 1)
		self.assertEqual(self.repo.farm_writes, 1)

	def test_stale_older_write_with_other_invalid_fields_still_stale(self):
		first = self.save()
		result = self.save(
			sample_report(
				updated_at=UPDATED - 1,
				livestock=[],
				feeds=[{"name": "Maize", "balance": 0, "used_today": 4.123}],
				events=None,
			)
		)
		self.assertStale(result, first["report"])
		self.assertEqual(self.repo.writes, 1)

	def test_backdated_day_is_not_stale_when_not_stored(self):
		newer_day = self.save(sample_report(report_date="2026-12-31", updated_at=UPDATED + 10_000))
		self.assertTrue(newer_day["accepted"])
		older_day = self.save(sample_report(report_date="2026-12-30", updated_at=UPDATED))
		self.assertTrue(older_day["accepted"], older_day)
		self.assertEqual(len(self.repo.reports), 2)
		# farm display follows the latest report_date, not the save order
		self.assertEqual(self.repo.farms[FARM_KEY]["farm_name"], "Mwamba Piggery")
		backdated = self.save(
			sample_report(
				report_date="2026-12-29", updated_at=UPDATED - 100, farm_name="Very Old Name"
			)
		)
		self.assertTrue(backdated["accepted"], backdated)
		self.assertEqual(self.repo.farms[FARM_KEY]["farm_name"], "Mwamba Piggery")
		pulled = self.pull()
		self.assertEqual(
			[report["report_date"] for report in pulled["reports"]],
			["2026-12-29", "2026-12-30", "2026-12-31"],
		)
		self.assertEqual(pulled["farm_name"], "Mwamba Piggery")

	def test_invalid_newer_write_does_not_modify_existing(self):
		first = self.save()
		result = self.save(
			sample_report(updated_at=UPDATED + 10_000, livestock=[], farm_name="")
		)
		self.assertInvalid(result)
		self.assertEqual(self.repo.get_report(FARM_KEY, "2026-12-30"), first["report"])
		self.assertEqual(self.repo.writes, 1)
		self.assertEqual(self.repo.commits, 1)

	def test_invalid_equal_timestamp_write_does_not_modify_existing(self):
		first = self.save()
		result = self.save(sample_report(feeds=[{"name": "Maize", "balance": 0, "used_today": 4.123}]))
		self.assertInvalid(result)
		self.assertEqual(self.repo.get_report(FARM_KEY, "2026-12-30"), first["report"])
		self.assertEqual(self.repo.writes, 1)

	def test_blank_reporter_keeps_existing_farm_owner_name(self):
		self.save(sample_report(reporter_name="Chanda"))
		result = self.save(
			sample_report(
				report_date="2026-12-31",
				updated_at=UPDATED + 1000,
				farm_name="Renamed Piggery",
				reporter_name="",
			)
		)
		self.assertTrue(result["accepted"], result)
		self.assertEqual(self.repo.farms[FARM_KEY]["farm_name"], "Renamed Piggery")
		self.assertEqual(self.repo.farms[FARM_KEY]["owner_name"], "Chanda")
		pulled = self.pull()
		self.assertEqual(pulled["farm_name"], "Renamed Piggery")
		self.assertEqual(pulled["reports"][-1]["farm_name"], "Renamed Piggery")

	def test_farm_key_capability_is_normalized_in_storage(self):
		self.save(farm_key="  frm-wxyz-2345-6789 ")
		self.assertEqual(self.repo.farms.keys(), {FARM_KEY_2})
		self.assertEqual(self.repo.farms[FARM_KEY_2]["farm_key"], FARM_KEY_2)
		self.assertTrue(self.pull(farm_key="frm-wxyz-2345-6789")["found"])

	def test_auto_provision_race_handled(self):
		self.repo.create_farm_race_once = True
		result = self.save()
		self.assertTrue(result["accepted"], result)
		self.assertEqual(list(self.repo.farms), [FARM_KEY])
		self.assertEqual(self.repo.writes, 1)
		self.assertEqual(self.repo.commits, 1)

	def test_report_write_race_with_older_concurrent_report(self):
		# Another request stores an older report between our read and write.
		concurrent = {
			"id": report_id_for(FARM_KEY, "2026-12-30"),
			"farm_key": FARM_KEY,
			"report_date": "2026-12-30",
			"farm_name": "Concurrent Farm",
			"reporter_name": "Other",
			"livestock": [{"species": "Pig", "count": 1}],
			"events": {"births": 0, "mortality": 0, "sold": 0, "culled": 0},
			"feeds": [{"name": "Maize", "balance": 0, "used_today": 1}],
			"totals": {
				"livestock": 1,
				"births": 0,
				"mortality": 0,
				"sold": 0,
				"culled": 0,
				"feed_used": 1,
				"feed_balance": 0,
			},
			"updated_at": UPDATED - 100,
			"server_updated_at": SERVER_NOW,
			"validated_at": SERVER_NOW,
		}
		self.repo.conflict_on_write_once = True
		self.repo.concurrent_record = concurrent
		result = self.save()
		self.assertTrue(result["accepted"], result)
		self.assertEqual(result["report"]["updated_at"], UPDATED)
		self.assertEqual(result["report"]["farm_name"], "Mwamba Piggery")
		self.assertEqual(len(self.repo.reports), 1)
		self.assertEqual(self.repo.writes, 1)

	def test_report_write_race_with_newer_concurrent_report_returns_stale(self):
		concurrent = {
			"id": report_id_for(FARM_KEY, "2026-12-30"),
			"farm_key": FARM_KEY,
			"report_date": "2026-12-30",
			"farm_name": "Newer Concurrent",
			"reporter_name": "Other",
			"livestock": [{"species": "Pig", "count": 1}],
			"events": {"births": 0, "mortality": 0, "sold": 0, "culled": 0},
			"feeds": [{"name": "Maize", "balance": 0, "used_today": 1}],
			"totals": {
				"livestock": 1,
				"births": 0,
				"mortality": 0,
				"sold": 0,
				"culled": 0,
				"feed_used": 1,
				"feed_balance": 0,
			},
			"updated_at": UPDATED + 100,
			"server_updated_at": SERVER_NOW,
			"validated_at": SERVER_NOW,
		}
		self.repo.conflict_on_write_once = True
		self.repo.concurrent_record = concurrent
		result = self.save()
		self.assertFalse(result["accepted"], result)
		self.assertEqual(result["reason"], "stale")
		self.assertEqual(result["report"]["farm_name"], "Newer Concurrent")
		self.assertEqual(result["report"]["updated_at"], UPDATED + 100)
		self.assertEqual(self.repo.writes, 0)

	def test_write_failure_rolls_back_farm_and_report(self):
		self.repo.fail_write = RuntimeError("db write failed")
		with self.assertRaises(RuntimeError):
			self.save()
		self.assertEqual(self.repo.reports, {})
		self.assertEqual(self.repo.farms, {})
		self.assertEqual(self.repo.commits, 0)
		self.assertTrue(self.repo.errors)

	def test_farm_create_failure_propagates_and_rolls_back(self):
		self.repo.fail_create_farm = RuntimeError("farm insert failed")
		with self.assertRaises(RuntimeError):
			self.save()
		self.assertEqual(self.repo.reports, {})
		self.assertEqual(self.repo.farms, {})
		self.assertEqual(self.repo.commits, 0)
		self.assertTrue(self.repo.errors)

	def test_farm_display_update_failure_rolls_back_report(self):
		self.repo.fail_update_farm = RuntimeError("farm update failed")
		with self.assertRaises(RuntimeError):
			self.save()
		self.assertEqual(self.repo.reports, {})
		self.assertEqual(self.repo.farms, {})
		self.assertEqual(self.repo.commits, 0)
		self.assertTrue(self.repo.errors)

	def test_content_matches_helper(self):
		first = self.save()
		stored = first["report"]
		_, errors = validate_report(FARM_KEY, dumps(sample_report()), now_ms=SERVER_NOW)
		self.assertEqual(errors, [])
		from farma.report_schema import validate_report_payload

		obj, _ = parse_report_arg(dumps(sample_report()))
		validated, _ = validate_report_payload(obj, farm_key=FARM_KEY, now_ms=SERVER_NOW)
		self.assertTrue(content_matches(stored, validated.content(report_id=stored["id"])))
		changed = validated.content(report_id=stored["id"])
		changed["farm_name"] = "Different"
		self.assertFalse(content_matches(stored, changed))
		changed = validated.content(report_id=stored["id"])
		changed["updated_at"] = UPDATED + 1
		self.assertFalse(content_matches(stored, changed))


# ---------------------------------------------------------------------------
# Pull engine
# ---------------------------------------------------------------------------


class ReportPullTests(BaseCase):
	def test_pull_unknown_valid_key_not_found(self):
		result = self.pull()
		self.assertFalse(result["found"])
		self.assertEqual(result["reports"], [])
		self.assertEqual(result["farm_key"], FARM_KEY)
		self.assertIn("No farm found", result["error"])
		self.assertEqual(result["server_time_ms"], SERVER_NOW)
		self.assertEqual(self.repo.writes, 0)
		self.assertEqual(self.repo.commits, 0)

	def test_pull_invalid_key_not_found(self):
		for key, expected in (
			(None, "farm_key: required"),
			("", "farm_key: required"),
			("bad-key", "farm_key:"),
			("FRM-ABCD-EFGH-JKLI", "farm_key:"),
			(123, "farm_key:"),
		):
			with self.subTest(key=key):
				result = daily_report_pull(self.repo, key)
				self.assertFalse(result["found"])
				self.assertEqual(result["reports"], [])
				self.assertIn(expected, result["error"])
				self.assertEqual(result["farm_key"], "")

	def test_pull_sorted_ascending_and_exact_roundtrip(self):
		save_30 = self.save(sample_report(report_date="2026-12-30", farm_name="Latest Name"))
		self.repo.advance(1000)
		save_28 = self.save(
			sample_report(
				report_date="2026-12-28",
				updated_at=UPDATED - 5000,
				farm_name="Oldest Name",
				feeds=[{"name": "Maize", "balance": 1.5, "used_today": 2.25}],
			)
		)
		self.repo.advance(1000)
		save_29 = self.save(
			sample_report(
				report_date="2026-12-29",
				updated_at=UPDATED - 1000,
				farm_name="Middle Name",
				livestock=[{"species": "Goat", "count": 4}],
			)
		)
		result = self.pull(farm_key="  frm-abcd-efgh-jklm ")
		self.assertEqual(
			list(result.keys()), ["found", "farm_key", "farm_name", "reports", "server_time_ms"]
		)
		self.assertTrue(result["found"])
		self.assertEqual(result["farm_key"], FARM_KEY)
		self.assertEqual(result["farm_name"], "Latest Name")
		self.assertEqual(result["server_time_ms"], SERVER_NOW + 2000)
		self.assertEqual(
			[report["report_date"] for report in result["reports"]],
			["2026-12-28", "2026-12-29", "2026-12-30"],
		)
		self.assertEqual(result["reports"][0], save_28["report"])
		self.assertEqual(result["reports"][1], save_29["report"])
		self.assertEqual(result["reports"][2], save_30["report"])
		# each pulled report has the exact canonical key order
		for report in result["reports"]:
			self.assertEqual(list(report.keys()), CANONICAL_KEYS)

	def test_pull_farm_record_without_reports_is_found(self):
		self.repo.create_farm(FARM_KEY, "Desk Farm", "Owner")
		result = self.pull()
		self.assertTrue(result["found"])
		self.assertEqual(result["reports"], [])
		self.assertEqual(result["farm_name"], "Desk Farm")
		self.assertEqual(result["farm_key"], FARM_KEY)

	def test_pull_isolates_farms(self):
		self.save(sample_report(farm_name="Farm A"))
		self.save(
			sample_report(farm_name="Farm B", report_date="2026-12-29", updated_at=UPDATED - 1),
			farm_key=FARM_KEY_2,
		)
		a = self.pull(FARM_KEY)
		b = self.pull(FARM_KEY_2)
		self.assertEqual([r["farm_name"] for r in a["reports"]], ["Farm A"])
		self.assertEqual([r["farm_name"] for r in b["reports"]], ["Farm B"])
		self.assertEqual(a["farm_name"], "Farm A")
		self.assertEqual(b["farm_name"], "Farm B")

	def test_pull_caps_at_1000_most_recent_sorted_ascending(self):
		self.repo.create_farm(FARM_KEY, "Big Farm", "Owner")
		start = datetime(2020, 1, 1).date()
		total = MAX_PULL_REPORTS + 5
		for index in range(total):
			report_date = (start + timedelta(days=index)).isoformat()
			self.repo.seed_report(
				{
					"id": f"FR-SEED{index:05d}",
					"farm_key": FARM_KEY,
					"report_date": report_date,
					"farm_name": "Big Farm",
					"reporter_name": "Owner",
					"livestock": [{"species": "Pig", "count": index}],
					"events": {"births": 0, "mortality": 0, "sold": 0, "culled": 0},
					"feeds": [{"name": "Maize", "balance": 0, "used_today": 1}],
					"totals": {
						"livestock": index,
						"births": 0,
						"mortality": 0,
						"sold": 0,
						"culled": 0,
						"feed_used": 1,
						"feed_balance": 0,
					},
					"updated_at": UPDATED + index,
					"server_updated_at": SERVER_NOW + index,
					"validated_at": SERVER_NOW + index,
					"validation_status": "valid",
					"validation_version": 1,
					"source": "simple-app",
				}
			)
		result = self.pull()
		self.assertTrue(result["found"])
		self.assertEqual(len(result["reports"]), MAX_PULL_REPORTS)
		dates = [report["report_date"] for report in result["reports"]]
		self.assertEqual(dates, sorted(dates))
		self.assertEqual(dates[0], (start + timedelta(days=total - MAX_PULL_REPORTS)).isoformat())
		self.assertEqual(dates[-1], (start + timedelta(days=total - 1)).isoformat())
		self.assertEqual(result["reports"][0]["totals"]["livestock"], total - MAX_PULL_REPORTS)
		self.assertEqual(result["reports"][-1]["totals"]["livestock"], total - 1)

	def test_pull_after_resend_and_update_returns_current_only(self):
		first = self.save(sample_report(feeds=[{"name": "Maize", "balance": 0, "used_today": 4}]))
		self.assertTrue(first["accepted"])
		resend = self.save(sample_report(feeds=[{"name": "Maize", "balance": 0, "used_today": 4}]))
		self.assertEqual(resend["report"], first["report"])
		updated = self.save(
			sample_report(
				updated_at=UPDATED + 1,
				farm_name="Updated Name",
				feeds=[{"name": "Maize", "balance": 1.5, "used_today": 9.75}],
			)
		)
		result = self.pull()
		self.assertEqual(len(result["reports"]), 1)
		self.assertEqual(result["reports"][0], updated["report"])
		self.assertEqual(result["farm_name"], "Updated Name")

	def test_unknown_keys_in_payload_do_not_leak_into_pull(self):
		payload = sample_report(forged="x")
		self.save(payload)
		pulled = self.pull()
		self.assertNotIn("forged", pulled["reports"][0])
		self.assertEqual(list(pulled["reports"][0].keys()), CANONICAL_KEYS)


if __name__ == "__main__":
	unittest.main()
