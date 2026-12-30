# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Frappe-independent save/pull engine for the Farma v0.2 simple daily report.

Implements the semantics of ``docs/REPORT_SYNC_CONTRACT.md``:

* identity is (farm_key, report_date); one current report per day;
* auto-provision a Farma Farm on the first valid save for an unknown key (no
  Frappe user or member rows are created for simple-app reporters);
* incoming ``updated_at`` < stored -> ``stale`` (stored canonical report, no
  writes); incoming >= stored -> validate and store; equal is idempotent
  (an identical resend returns the stored report unchanged, a changed payload
  with the same timestamp replaces it);
* invalid/stale writes never modify stored data and never create a farm;
* domain results are returned as the contract's structured envelopes (HTTP 200
  from the API), never raised as raw validation exceptions;
* pull returns all reports sorted by report_date ascending (capped at the 1000
  most recent), or ``found: false`` for invalid/unknown keys.

Storage is a duck-typed repository (``farma.report_repository`` for Frappe,
``farma/tests/in_memory_report_repository.py`` for unit tests) so the whole
engine can be tested without a site.
"""

from __future__ import annotations

import traceback
from typing import Any, Mapping

from farma.report_schema import (
	MAX_PULL_REPORTS,
	ReportConflict,
	ReportFarmExists,
	ReportInvalid,
	ValidatedReport,
	normalize_farm_key,
	parse_report_arg,
	peek_report_identity,
	report_id_for,
	validate_report_payload,
)

#: How many times a save retries when a concurrent write wins the race.
MAX_WRITE_ATTEMPTS = 3

#: Fields compared for idempotent equal-timestamp resends (server timestamps
#: and validation metadata are server-owned and excluded).
_IDEMPOTENT_FIELDS: tuple[str, ...] = (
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
)


# ---------------------------------------------------------------------------
# Envelope helpers
# ---------------------------------------------------------------------------


def _accepted(report: dict[str, Any], now_ms: int) -> dict[str, Any]:
	return {"accepted": True, "report": report, "server_time_ms": int(now_ms)}


def _invalid(errors: list[str], now_ms: int) -> dict[str, Any]:
	return {
		"accepted": False,
		"reason": "invalid",
		"errors": [str(error) for error in errors],
		"server_time_ms": int(now_ms),
	}


def _stale(report: dict[str, Any], now_ms: int) -> dict[str, Any]:
	return {
		"accepted": False,
		"reason": "stale",
		"report": report,
		"errors": [],
		"server_time_ms": int(now_ms),
	}


def _pull_found(
	farm_key: str, farm_name: str, reports: list[dict[str, Any]], now_ms: int
) -> dict[str, Any]:
	return {
		"found": True,
		"farm_key": farm_key,
		"farm_name": farm_name,
		"reports": reports,
		"server_time_ms": int(now_ms),
	}


def _pull_not_found(farm_key: str, error: str, now_ms: int) -> dict[str, Any]:
	return {
		"found": False,
		"farm_key": farm_key,
		"reports": [],
		"error": error,
		"server_time_ms": int(now_ms),
	}


def _log_exception(repo: Any, title: str, detail: str = "") -> None:
	logger = getattr(repo, "log_exception", None)
	if callable(logger):
		try:
			logger(title, detail)
		except Exception:  # logging must never mask the original failure
			pass


def _discard(repo: Any, savepoint: str) -> None:
	"""Roll back to ``savepoint`` (undo farm creation / partial writes)."""
	try:
		repo.rollback_to(savepoint)
	except Exception:
		pass


def content_matches(stored: Mapping[str, Any], incoming_content: Mapping[str, Any]) -> bool:
	"""True when a stored canonical report equals the incoming report content."""
	for key in _IDEMPOTENT_FIELDS:
		if stored.get(key) != incoming_content.get(key):
			return False
	return True


# ---------------------------------------------------------------------------
# daily_report_save
# ---------------------------------------------------------------------------


def daily_report_save(repo: Any, farm_key_raw: Any, report_raw: Any) -> dict[str, Any]:
	"""Validate + upsert one daily report; always returns a contract envelope.

	Domain failures (invalid farm key, malformed/invalid report, stale write)
	are returned as structured messages.  Unexpected storage failures propagate
	after the savepoint rollback (the API maps them to a server error, which the
	client treats as a transient sync failure).
	"""
	now = int(repo.now_ms())

	# 1. farm key (capability) -------------------------------------------------
	try:
		farm_key = normalize_farm_key(farm_key_raw)
	except ReportInvalid as exc:
		return _invalid([str(exc)], now)

	# 2. report argument: size cap, JSON decode, object check ------------------
	obj, parse_errors = parse_report_arg(report_raw)
	if parse_errors or obj is None:
		return _invalid(parse_errors or ["report: must be a JSON object"], now)

	# 3. stale pre-check (identity fields only) --------------------------------
	# The contract says incoming < stored -> stale, returning the stored report.
	# We need only a valid report_date + updated_at to know which report and
	# which timestamp; a stale write is answered even if other fields are bad
	# (it cannot be stored anyway).  Invalid date/timestamp falls through to
	# full validation and the aggregated ``invalid`` envelope.
	report_date, updated_at = peek_report_identity(obj, now_ms=now)
	if report_date is not None and updated_at is not None:
		existing = repo.get_report(farm_key, report_date)
		if existing is not None and updated_at < int(existing.get("updated_at") or 0):
			return _stale(existing, now)

	# 4. full validation (all errors aggregated) -------------------------------
	validated, errors = validate_report_payload(obj, farm_key=farm_key, now_ms=now)
	if errors or validated is None:
		return _invalid(errors or ["report: invalid"], now)

	# 5. validate-and-store, auto-provisioning the farm -------------------------
	return _save_validated(repo, validated, now)


def _save_validated(repo: Any, validated: ValidatedReport, now: int) -> dict[str, Any]:
	farm_key = validated.farm_key
	report_date = validated.report_date
	updated_at = validated.updated_at

	for attempt in range(MAX_WRITE_ATTEMPTS):
		savepoint = f"farma_daily_report_save_{attempt}"
		repo.savepoint(savepoint)
		try:
			farm = repo.find_farm_by_key(farm_key)
			if farm is None:
				try:
					repo.create_farm(farm_key, validated.farm_name, validated.reporter_name)
				except ReportFarmExists:
					# A concurrent save auto-provisioned the farm first.
					farm = repo.find_farm_by_key(farm_key)
					if farm is None:
						raise

			stored = repo.get_report(farm_key, report_date)
			report_id = (stored or {}).get("id") or validated.report_id
			incoming_content = validated.content(report_id=report_id)

			if stored is not None:
				stored_ts = int(stored.get("updated_at") or 0)
				if updated_at < stored_ts:
					# Only reachable on a concurrent write between pre-check and here.
					_discard(repo, savepoint)
					return _stale(stored, now)
				if updated_at == stored_ts and content_matches(stored, incoming_content):
					# Idempotent resend: accepted, stored report returned unchanged.
					_discard(repo, savepoint)
					return _accepted(stored, now)

			record = validated.to_record(
				report_id=report_id,
				server_updated_at=now,
				validated_at=now,
			)
			canonical = repo.write_report(record, create=stored is None)

			# Keep the Farma Farm display data in step with the latest report
			# (latest = highest report_date).  Failed/stale writes never get here.
			latest = repo.get_latest_report(farm_key)
			if latest is not None:
				repo.update_farm_display(
					farm_key,
					latest.get("farm_name") or validated.farm_name,
					latest.get("reporter_name") or "",
				)
			repo.commit()
			return _accepted(canonical, now)
		except ReportConflict:
			# Another request created the report between our read and write.
			_discard(repo, savepoint)
			if attempt + 1 < MAX_WRITE_ATTEMPTS:
				continue
			raise
		except Exception:
			_discard(repo, savepoint)
			_log_exception(repo, "Farma daily report save failed", traceback.format_exc())
			raise

	# Unreachable: the loop returns or raises on every path.
	raise ReportConflict(f"Could not save report for {report_date} after {MAX_WRITE_ATTEMPTS} attempts")


# ---------------------------------------------------------------------------
# daily_report_pull
# ---------------------------------------------------------------------------


def daily_report_pull(repo: Any, farm_key_raw: Any) -> dict[str, Any]:
	"""Return all stored reports for a farm key (sorted by report_date ascending).

	Invalid key formats and unknown farms return ``found: false`` with HTTP 200
	at the API layer.  A farm record with no reports yet returns ``found: true``
	and an empty list.  At most the 1000 most recent reports are returned, still
	sorted ascending.
	"""
	now = int(repo.now_ms())

	try:
		farm_key = normalize_farm_key(farm_key_raw)
	except ReportInvalid as exc:
		return _pull_not_found("", str(exc), now)

	try:
		farm = repo.find_farm_by_key(farm_key)
		reports = list(repo.list_reports(farm_key, limit=MAX_PULL_REPORTS))
	except Exception:
		_log_exception(repo, "Farma daily report pull failed", traceback.format_exc())
		raise

	# Defensive ordering + cap: "1000 most recent", returned ascending.
	reports.sort(key=lambda report: (str(report.get("report_date") or ""), str(report.get("id") or "")))
	if len(reports) > MAX_PULL_REPORTS:
		reports = reports[-MAX_PULL_REPORTS:]

	if not reports:
		if farm is None:
			return _pull_not_found(farm_key, "No farm found for this farm key.", now)
		return _pull_found(farm_key, (farm.get("farm_name") or ""), [], now)

	# farm_name is the latest stored report's farm name, or the farm record's.
	farm_name = str(reports[-1].get("farm_name") or "").strip()
	if not farm_name and farm is not None:
		farm_name = str(farm.get("farm_name") or "").strip()
	return _pull_found(farm_key, farm_name, reports, now)


__all__ = [
	"MAX_WRITE_ATTEMPTS",
	"content_matches",
	"daily_report_pull",
	"daily_report_save",
	"report_id_for",
]
