# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Farma v0.2 simple daily-report contract: validation, canonical shape, totals.

This module is deliberately free of Frappe imports so the contract can be
unit-tested with plain Python (see ``farma/tests/test_daily_report.py``).

It implements the validation rules and canonical report shape defined in
``docs/REPORT_SYNC_CONTRACT.md``:

* farm key format ``FRM-XXXX-XXXX-XXXX`` (trimmed + uppercased, ambiguous
  ``I``, ``O``, ``0``, ``1`` excluded);
* report fields, row limits, numeric bounds / decimal places, date window;
* 64 KiB JSON payload cap;
* canonical report (key order, row order, server-computed totals, validation
  metadata, timestamps);
* stable, opaque report ids (``FR-<20 hex>``) derived from farm key + date so
  one farm+date always maps to the same Frappe document.

Validation errors are collected into human-readable strings prefixed with the
offending path (``feeds[1].used_today: ...``).  The API returns them in the
contract's ``accepted: false, reason: "invalid"`` envelope (HTTP 200) instead of
raising raw exceptions.
"""

from __future__ import annotations

import hashlib
import json
import re
from collections.abc import Mapping
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal, InvalidOperation
from typing import Any

# ---------------------------------------------------------------------------
# Constants (contract values)
# ---------------------------------------------------------------------------

#: Farm key format: 3 groups of 4 symbols from a 32-symbol alphabet without
#: ambiguous characters I, O, 0, 1 (12 random chars = 60 bits of entropy).
FARM_KEY_RE = re.compile(r"^FRM-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$")
FARM_KEY_HINT = "FRM-XXXX-XXXX-XXXX (uppercase letters/digits, excluding I, O, 0 and 1)"

#: Maximum size of the ``report`` JSON value in UTF-8 bytes (64 KiB).
MAX_REPORT_BYTES = 64 * 1024

MIN_REPORT_DATE = date(2000, 1, 1)
MAX_FUTURE_DAYS = 1

MAX_LIVESTOCK_ROWS = 50
MAX_FEED_ROWS = 50
MAX_FARM_NAME_LEN = 80
MAX_REPORTER_NAME_LEN = 80
MAX_SPECIES_LEN = 40
MAX_FEED_NAME_LEN = 50
MAX_COUNT = 1_000_000
MAX_FEED_NUMBER = 10_000_000
MAX_FEED_DECIMALS = 2
MAX_TIMESTAMP_MS = 2**63 - 1

EVENT_KEYS: tuple[str, ...] = ("births", "mortality", "sold", "culled")
TOTAL_KEYS: tuple[str, ...] = (
	"livestock",
	"births",
	"mortality",
	"sold",
	"culled",
	"feed_used",
	"feed_balance",
)

VALIDATION_STATUS = "valid"
VALIDATION_VERSION = 1
#: ``source`` recorded on reports written through the simple-app API.
REPORT_SOURCE = "simple-app"

#: Most recent reports returned by ``daily_report_pull``.
MAX_PULL_REPORTS = 1000

_MISSING = object()
_CENT = Decimal("0.01")
_DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


# ---------------------------------------------------------------------------
# Exceptions
# ---------------------------------------------------------------------------


class ReportInvalid(Exception):
	"""A domain validation error. ``str(exc)`` is the human-readable message."""


class ReportConflict(Exception):
	"""A concurrent write created/updated the report between read and write."""


class ReportFarmExists(Exception):
	"""A concurrent save auto-provisioned the farm first."""


class ReportStoreError(Exception):
	"""The storage layer could not persist a validated report."""


# ---------------------------------------------------------------------------
# Small helpers
# ---------------------------------------------------------------------------


def server_today_utc(now_ms: int) -> date:
	"""Server's current UTC date from an epoch-millisecond clock."""
	return datetime.fromtimestamp(int(now_ms) / 1000.0, tz=timezone.utc).date()


def max_report_date(now_ms: int) -> date:
	"""Latest report date accepted for a given server clock."""
	return server_today_utc(now_ms) + timedelta(days=MAX_FUTURE_DAYS)


def normalize_farm_key(value: Any) -> str:
	"""Trim + uppercase a farm key and validate its format.

	Raises :class:`ReportInvalid` with a message starting ``farm_key:``.
	"""
	if value is None:
		raise ReportInvalid("farm_key: required")
	if not isinstance(value, str):
		raise ReportInvalid(f"farm_key: must be text in the format {FARM_KEY_HINT}")
	text = value.strip().upper()
	if not text:
		raise ReportInvalid("farm_key: required")
	if not FARM_KEY_RE.match(text):
		raise ReportInvalid(f"farm_key: must be in the format {FARM_KEY_HINT}")
	return text


def report_id_for(farm_key: str, report_date: str) -> str:
	"""Stable, opaque report id for one farm key + date (also the Frappe name).

	The farm key is deliberately **not** embedded in the id (the key is a
	bearer capability and report ids are shown in Desk / logs).  The id is a
	truncated SHA-256 of the identity, so idempotent resends and retries map to
	the same Frappe document.
	"""
	digest = hashlib.sha256(f"farma-daily-report|{farm_key}|{report_date}".encode()).hexdigest()
	return f"FR-{digest[:20].upper()}"


def canonical_number(value: Any) -> int | float:
	"""Canonical JSON number: integral values as int, else at most 2 decimals."""
	if value is None or value == "":
		return 0
	if isinstance(value, bool):
		return 1 if value else 0
	if isinstance(value, Decimal):
		if value == value.to_integral_value():
			return int(value)
		return float(value.quantize(_CENT))
	if isinstance(value, int):
		return value
	try:
		number = float(value)
	except (TypeError, ValueError):
		return 0
	if number.is_integer():
		return int(number)
	return round(number, MAX_FEED_DECIMALS)


def _to_decimal(value: int | float) -> Decimal:
	if isinstance(value, int):
		return Decimal(value)
	return Decimal(str(value))


def _canonical_decimal(value: Decimal) -> int | float:
	if value == value.to_integral_value():
		return int(value)
	return float(value.quantize(_CENT))


def compute_totals(livestock: list[dict], events: dict, feeds: list[dict]) -> dict[str, int | float]:
	"""Server-computed totals (never trusted from the client)."""
	feed_used = Decimal(0)
	feed_balance = Decimal(0)
	for row in feeds:
		feed_used += _to_decimal(row.get("used_today", 0))
		feed_balance += _to_decimal(row.get("balance", 0))
	return {
		"livestock": sum(int(row.get("count", 0)) for row in livestock),
		"births": int(events.get("births", 0)),
		"mortality": int(events.get("mortality", 0)),
		"sold": int(events.get("sold", 0)),
		"culled": int(events.get("culled", 0)),
		"feed_used": _canonical_decimal(feed_used),
		"feed_balance": _canonical_decimal(feed_balance),
	}


def canonical_report(
	*,
	report_id: str,
	farm_key: str,
	report_date: str,
	farm_name: str,
	reporter_name: str,
	livestock: list[dict],
	events: dict,
	feeds: list[dict],
	totals: dict,
	updated_at: int,
	server_updated_at: int,
	validated_at: int,
	validation_status: str = VALIDATION_STATUS,
	validation_version: int = VALIDATION_VERSION,
) -> dict[str, Any]:
	"""Build the exact canonical report shape (key order matters for the wire)."""
	return {
		"id": report_id,
		"farm_key": farm_key,
		"report_date": report_date,
		"farm_name": farm_name,
		"reporter_name": reporter_name,
		"livestock": [{"species": row["species"], "count": int(row["count"])} for row in livestock],
		"events": {key: int(events[key]) for key in EVENT_KEYS},
		"feeds": [
			{"name": row["name"], "balance": canonical_number(row["balance"]), "used_today": canonical_number(row["used_today"])}
			for row in feeds
		],
		"totals": {key: totals[key] for key in TOTAL_KEYS},
		"updated_at": int(updated_at),
		"server_updated_at": int(server_updated_at),
		"validation": {
			"status": validation_status or VALIDATION_STATUS,
			"version": int(validation_version or VALIDATION_VERSION),
			"validated_at": int(validated_at),
		},
	}


# ---------------------------------------------------------------------------
# Field validators
# ---------------------------------------------------------------------------


def _validate_report_date(value: Any, now_ms: int) -> tuple[str | None, str | None]:
	"""Return ``(iso_date, error)`` for the report_date field."""
	if value is _MISSING or value is None or (isinstance(value, str) and not value.strip()):
		return None, "report_date: required (YYYY-MM-DD)"
	if not isinstance(value, str):
		return None, "report_date: must be a real date in YYYY-MM-DD format"
	if not _DATE_RE.match(value):
		return None, "report_date: must be a real date in YYYY-MM-DD format"
	try:
		parsed = date.fromisoformat(value)
	except ValueError:
		return None, "report_date: must be a real date in YYYY-MM-DD format"
	if parsed < MIN_REPORT_DATE:
		return None, "report_date: must not be before 2000-01-01"
	latest = max_report_date(now_ms)
	if parsed > latest:
		return None, f"report_date: must not be more than 1 day after the server UTC date (latest {latest.isoformat()})"
	return parsed.isoformat(), None


def _validate_updated_at(value: Any) -> tuple[int | None, str | None]:
	"""Return ``(ms, error)`` for the updated_at field (strict JSON integer >= 0)."""
	if isinstance(value, bool) or not isinstance(value, int):
		return None, "updated_at: must be a JSON integer >= 0 (epoch milliseconds)"
	if value < 0:
		return None, "updated_at: must be a JSON integer >= 0 (epoch milliseconds)"
	if value > MAX_TIMESTAMP_MS:
		return None, f"updated_at: is too large (maximum {MAX_TIMESTAMP_MS})"
	return int(value), None


def _validate_required_text(
	value: Any,
	path: str,
	*,
	min_len: int,
	max_len: int,
	required: bool = True,
	allow_null: bool = False,
) -> tuple[str | None, str | None]:
	"""Validate + trim a text field. Missing/null handling depends on flags."""
	if value is _MISSING or (value is None and allow_null):
		if required:
			return None, f"{path}: required ({min_len}-{max_len} characters)"
		return "", None
	if value is None:
		if required:
			return None, f"{path}: required ({min_len}-{max_len} characters)"
		return None, f"{path}: must be text ({min_len}-{max_len} characters)"
	if not isinstance(value, str):
		return None, f"{path}: must be text ({min_len}-{max_len} characters)"
	text = value.strip()
	if len(text) < min_len:
		if min_len == 0:
			return text, None
		return None, f"{path}: must be {min_len}-{max_len} characters after trimming"
	if len(text) > max_len:
		return None, f"{path}: must be {min_len}-{max_len} characters after trimming"
	return text, None


def _validate_int_field(value: Any, path: str, maximum: int = MAX_COUNT) -> tuple[int | None, str | None]:
	"""Strict JSON integer in ``0..maximum`` (booleans/floats/strings rejected)."""
	message = f"{path}: must be a JSON integer between 0 and {maximum}"
	if isinstance(value, bool) or not isinstance(value, int):
		return None, message
	if value < 0 or value > maximum:
		return None, message
	return int(value), None


def _validate_feed_number(value: Any, path: str) -> tuple[int | float | None, str | None]:
	"""JSON number (int/Decimal) in ``0..10,000,000`` with at most 2 decimals."""
	message = (
		f"{path}: must be a number between 0 and {MAX_FEED_NUMBER} "
		f"with at most {MAX_FEED_DECIMALS} decimal places"
	)
	if isinstance(value, bool):
		return None, message
	if isinstance(value, int):
		number = Decimal(value)
	elif isinstance(value, Decimal):
		number = value
	else:
		# strings, nulls, lists/objects, NaN/Infinity all land here
		return None, message
	try:
		if not number.is_finite():
			return None, message
		if number < 0 or number > MAX_FEED_NUMBER:
			return None, message
		quantized = number.quantize(_CENT)
		if quantized != number:
			return None, message
	except (InvalidOperation, ValueError):
		return None, message
	if quantized == quantized.to_integral_value():
		return int(quantized), None
	return float(quantized), None


# ---------------------------------------------------------------------------
# Report parsing / validation
# ---------------------------------------------------------------------------


def _reject_json_constant(token: str):
	raise ValueError(f"invalid JSON constant: {token}")


def parse_report_arg(report_raw: Any) -> tuple[dict[str, Any] | None, list[str]]:
	"""Parse the ``report`` form param into a JSON object (or return errors).

	Accepts the contract's JSON string (with its 64 KiB size cap) and, as a
	convenience for JSON-body callers, an already-decoded mapping (which is
	re-serialized and goes through the same checks).  ``NaN``/``Infinity``
	tokens are rejected; every failure is a human-readable error string.
	"""
	if report_raw is None or (isinstance(report_raw, str) and not report_raw.strip()):
		return None, ["report: required (a JSON object encoded as a string)"]
	if isinstance(report_raw, str):
		text = report_raw
	elif isinstance(report_raw, Mapping):
		try:
			text = json.dumps(report_raw, ensure_ascii=False, separators=(",", ":"), allow_nan=True)
		except (TypeError, ValueError):
			return None, ["report: must be a JSON object"]
	else:
		return None, ["report: must be a JSON object"]

	size = len(text.encode("utf-8"))
	if size > MAX_REPORT_BYTES:
		return None, [
			f"report: JSON payload is too large ({size} bytes; maximum is {MAX_REPORT_BYTES} bytes / 64 KiB)"
		]
	try:
		parsed = json.loads(
			text.lstrip("\ufeff"),
			parse_float=Decimal,
			parse_constant=_reject_json_constant,
		)
	except (ValueError, TypeError):
		return None, ["report: must be valid JSON (a single JSON object)"]
	if not isinstance(parsed, dict):
		return None, ["report: must be a JSON object"]
	return parsed, []


def peek_report_identity(obj: Mapping[str, Any], *, now_ms: int) -> tuple[str | None, int | None]:
	"""Extract just ``report_date`` and ``updated_at`` when individually valid.

	Used by the save engine for the stale-timestamp check before full
	validation (a stale write returns the stored report even if other fields
	would not validate).  Never raises.
	"""
	report_date, _ = _validate_report_date(obj.get("report_date", _MISSING), now_ms)
	updated_at, _ = _validate_updated_at(obj.get("updated_at", _MISSING))
	return report_date, updated_at


@dataclass
class ValidatedReport:
	"""A fully validated, normalized report ready to store."""

	farm_key: str
	report_date: str
	farm_name: str
	reporter_name: str
	livestock: list[dict[str, Any]] = field(default_factory=list)
	events: dict[str, int] = field(default_factory=dict)
	feeds: list[dict[str, Any]] = field(default_factory=list)
	updated_at: int = 0
	totals: dict[str, int | float] = field(default_factory=dict)

	@property
	def report_id(self) -> str:
		"""Deterministic report id for this farm key + date."""
		return report_id_for(self.farm_key, self.report_date)

	def content(self, report_id: str | None = None) -> dict[str, Any]:
		"""Canonical content *without* server timestamps (used for idempotency)."""
		return {
			"id": report_id or self.report_id,
			"farm_key": self.farm_key,
			"report_date": self.report_date,
			"farm_name": self.farm_name,
			"reporter_name": self.reporter_name,
			"livestock": [{"species": row["species"], "count": row["count"]} for row in self.livestock],
			"events": {key: self.events[key] for key in EVENT_KEYS},
			"feeds": [
				{"name": row["name"], "balance": row["balance"], "used_today": row["used_today"]}
				for row in self.feeds
			],
			"totals": {key: self.totals[key] for key in TOTAL_KEYS},
			"updated_at": self.updated_at,
		}

	def to_record(
		self,
		*,
		report_id: str | None = None,
		server_updated_at: int,
		validated_at: int,
		source: str = REPORT_SOURCE,
	) -> dict[str, Any]:
		"""Flat storage record passed to the repository (canonical + metadata)."""
		content = self.content(report_id=report_id)
		record = dict(content)
		record.update(
			{
				"server_updated_at": int(server_updated_at),
				"validated_at": int(validated_at),
				"validation_status": VALIDATION_STATUS,
				"validation_version": VALIDATION_VERSION,
				"source": source,
			}
		)
		return record


def validate_report_payload(
	obj: Mapping[str, Any], *, farm_key: str, now_ms: int
) -> tuple[ValidatedReport | None, list[str]]:
	"""Validate a parsed report object; return ``(validated, errors)``.

	``farm_key`` must already be normalized (see :func:`normalize_farm_key`).
	All field errors are collected (not fail-fast) in path order so the app can
	show every problem at once.  Unknown top-level keys and unknown keys inside
	row/event objects are ignored; totals/client ids are never trusted.
	"""
	errors: list[str] = []

	# -- report_date -------------------------------------------------------
	report_date, error = _validate_report_date(obj.get("report_date", _MISSING), now_ms)
	if error:
		errors.append(error)

	# -- farm_name / reporter_name ----------------------------------------
	farm_name, error = _validate_required_text(
		obj.get("farm_name", _MISSING), "farm_name", min_len=1, max_len=MAX_FARM_NAME_LEN
	)
	if error:
		errors.append(error)

	# reporter_name is optional and may be blank (missing or null -> "")
	reporter_name, error = _validate_required_text(
		obj.get("reporter_name", _MISSING),
		"reporter_name",
		min_len=0,
		max_len=MAX_REPORTER_NAME_LEN,
		required=False,
		allow_null=True,
	)
	if error:
		errors.append(error)

	# -- livestock ---------------------------------------------------------
	livestock_rows: list[dict[str, Any]] = []
	raw_livestock = obj.get("livestock", _MISSING)
	if raw_livestock is _MISSING:
		errors.append("livestock: at least one species row is required")
	elif not isinstance(raw_livestock, list):
		errors.append("livestock: must be an array of 1-50 species rows")
	elif len(raw_livestock) == 0:
		errors.append("livestock: at least one species row is required")
	else:
		if len(raw_livestock) > MAX_LIVESTOCK_ROWS:
			errors.append(f"livestock: at most {MAX_LIVESTOCK_ROWS} species rows are allowed")
		seen_species: set[str] = set()
		for index, row in enumerate(raw_livestock):
			path = f"livestock[{index}]"
			if not isinstance(row, Mapping):
				errors.append(f"{path}: must be an object with species and count")
				continue
			species, species_error = _validate_required_text(
				row.get("species", _MISSING),
				f"{path}.species",
				min_len=1,
				max_len=MAX_SPECIES_LEN,
			)
			duplicate = False
			if species_error:
				errors.append(species_error)
			elif species is not None:
				folded = species.casefold()
				if folded in seen_species:
					errors.append(
						f"{path}.species: duplicate species '{species}' (species names must be unique, case-insensitive)"
					)
					duplicate = True
				else:
					seen_species.add(folded)
			count, count_error = _validate_int_field(row.get("count", _MISSING), f"{path}.count")
			if count_error:
				errors.append(count_error)
			if (
				species is not None
				and count is not None
				and not species_error
				and not duplicate
				and not count_error
			):
				livestock_rows.append({"species": species, "count": count})

	# -- events ------------------------------------------------------------
	events: dict[str, int] = {}
	raw_events = obj.get("events", _MISSING)
	if raw_events is _MISSING:
		errors.append("events: required object with integer keys births, mortality, sold, culled")
	elif not isinstance(raw_events, Mapping):
		errors.append("events: must be an object with integer keys births, mortality, sold, culled")
	else:
		for key in EVENT_KEYS:
			value, event_error = _validate_int_field(raw_events.get(key, _MISSING), f"events.{key}")
			if event_error:
				errors.append(event_error)
			else:
				events[key] = int(value)

	# -- feeds -------------------------------------------------------------
	feed_rows: list[dict[str, Any]] = []
	raw_feeds = obj.get("feeds", _MISSING)
	if raw_feeds is _MISSING:
		errors.append("feeds: at least one feed row is required")
	elif not isinstance(raw_feeds, list):
		errors.append("feeds: must be an array of 1-50 feed rows")
	elif len(raw_feeds) == 0:
		errors.append("feeds: at least one feed row is required")
	else:
		if len(raw_feeds) > MAX_FEED_ROWS:
			errors.append(f"feeds: at most {MAX_FEED_ROWS} feed rows are allowed")
		seen_feeds: set[str] = set()
		for index, row in enumerate(raw_feeds):
			path = f"feeds[{index}]"
			if not isinstance(row, Mapping):
				errors.append(f"{path}: must be an object with name, balance and used_today")
				continue
			name, name_error = _validate_required_text(
				row.get("name", _MISSING),
				f"{path}.name",
				min_len=1,
				max_len=MAX_FEED_NAME_LEN,
			)
			duplicate = False
			if name_error:
				errors.append(name_error)
			elif name is not None:
				folded = name.casefold()
				if folded in seen_feeds:
					errors.append(
						f"{path}.name: duplicate feed name '{name}' (feed names must be unique, case-insensitive)"
					)
					duplicate = True
				else:
					seen_feeds.add(folded)
			balance, balance_error = _validate_feed_number(row.get("balance", _MISSING), f"{path}.balance")
			if balance_error:
				errors.append(balance_error)
			used_today, used_error = _validate_feed_number(
				row.get("used_today", _MISSING), f"{path}.used_today"
			)
			if used_error:
				errors.append(used_error)
			if (
				name is not None
				and balance is not None
				and used_today is not None
				and not name_error
				and not duplicate
				and not balance_error
				and not used_error
			):
				feed_rows.append({"name": name, "balance": balance, "used_today": used_today})

	# -- updated_at --------------------------------------------------------
	updated_at, updated_error = _validate_updated_at(obj.get("updated_at", _MISSING))
	if updated_error:
		errors.append(updated_error)

	if errors:
		return None, errors

	# All fields valid: assemble (mypy-friendly non-None assertions).
	assert report_date is not None
	assert farm_name is not None
	assert reporter_name is not None
	assert updated_at is not None
	totals = compute_totals(livestock_rows, events, feed_rows)
	validated = ValidatedReport(
		farm_key=farm_key,
		report_date=report_date,
		farm_name=farm_name,
		reporter_name=reporter_name,
		livestock=livestock_rows,
		events=events,
		feeds=feed_rows,
		updated_at=updated_at,
		totals=totals,
	)
	return validated, []


def validate_report(
	farm_key_raw: Any, report_raw: Any, *, now_ms: int
) -> tuple[ValidatedReport | None, list[str]]:
	"""Convenience wrapper: normalize farm key, parse + validate a report.

	Returns ``(validated, errors)``.  On an invalid farm key the errors list has
	a single ``farm_key: ...`` entry and the report is not inspected further.
	"""
	try:
		farm_key = normalize_farm_key(farm_key_raw)
	except ReportInvalid as exc:
		return None, [str(exc)]
	obj, parse_errors = parse_report_arg(report_raw)
	if parse_errors or obj is None:
		return None, parse_errors or ["report: must be a JSON object"]
	return validate_report_payload(obj, farm_key=farm_key, now_ms=now_ms)
