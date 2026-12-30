# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Whitelisted Frappe API for the Farma Android app.

Endpoints (all under ``/api/method/farma.api.<name>``)::

    ping             GET|POST  guest allowed; returns app version + release metadata
    daily_report_save POST     guest allowed; validate + store one simple daily report
    daily_report_pull POST     guest allowed; all stored reports for a farm key
    join_farm        POST      join a farm by code as Worker
    sync_push        POST      push up to 100 dirty records (farm first on first push)
    sync_pull        POST      full farm snapshot for a member
    set_member_role  POST      Owner only: change a member's role
    remove_member    POST      Owner only: deactivate a member
    list_members     POST      any active member: list members
    retry_bridge     POST      Owner/Manager: retry the optional ERPNext bridge for a farm

Auth: Frappe's standard token auth (``Authorization: token <api_key>:<api_secret>``).
All arguments arrive as form-urlencoded strings (JSON values are JSON strings);
the sync engine parses them defensively, including double-encoded JSON.

The two ``daily_report_*`` endpoints are the v0.2 simple-app surface: they are
guest-accessible and authenticate only by the high-entropy ``farm_key``
capability (no Frappe token, no Frappe user, no member row).  Their contract is
``docs/REPORT_SYNC_CONTRACT.md``; domain validation and stale conflicts return
structured ``message`` objects with HTTP 200 (never raw validation exceptions).
Storage is ``Farma Daily Report`` + ``Farma Daily Report Livestock`` /
``Farma Daily Report Feed``; a ``Farma Farm`` is auto-provisioned on the first
valid save for an unknown key.  Existing v0.1 endpoints above are unchanged.

The contract itself is documented in ``docs/SYNC_CONTRACT.md`` at the repo root;
see ``README.md`` for install, credentials, roles and the ERPNext bridge.  The
sync semantics live in ``farma.sync_engine`` and are unit-tested without a
Frappe site (``farma/tests/test_sync_engine.py``).
"""

from __future__ import annotations

import frappe

from farma import __version__
from farma.erpnext_bridge import bridge_for_push, bridge_for_retry
from farma.report_engine import (
    daily_report_pull as _daily_report_pull_impl,
    daily_report_save as _daily_report_save_impl,
)
from farma.report_repository import FrappeReportRepository
from farma.sync_engine import (
	BadRequest,
	FarmNotFound,
	NotPermitted,
	PushOutcome,
	join_farm as _join_farm_impl,
	list_members as _list_members_impl,
	remove_member as _remove_member_impl,
	require_manager,
	set_member_role as _set_member_role_impl,
	sync_pull as _sync_pull_impl,
	sync_push as _sync_push_impl,
)
from farma.sync_repository import FrappeRepository

#: site_config keys used as fallbacks for release metadata when Farma Settings is blank
_PING_CONF_KEYS = {
	"release_url": "farma_release_url",
	"apk_url": "farma_apk_url",
	"release_notes": "farma_release_notes",
}


def _handle_sync_error(exc) -> None:
	"""Translate engine errors into clear Frappe HTTP errors.

	* ``NotPermitted``  -> 403 PermissionError
	* ``FarmNotFound``  -> 404 DoesNotExistError
	* ``BadRequest``    -> 417 ValidationError (Frappe's standard validation error)

	Frappe puts the message in ``_server_messages`` for all of these, which the
	Android client (and Desk) know how to read.
	"""
	if isinstance(exc, NotPermitted):
		frappe.throw(str(exc), exc=frappe.PermissionError)
	if isinstance(exc, FarmNotFound):
		frappe.throw(str(exc), exc=frappe.DoesNotExistError)
	frappe.throw(str(exc), exc=frappe.ValidationError)


def _run(fn, *args):
	repo = FrappeRepository()
	try:
		return fn(repo, *args)
	except (BadRequest, FarmNotFound, NotPermitted) as exc:
		_handle_sync_error(exc)


# ---------------------------------------------------------------------------
# ping
# ---------------------------------------------------------------------------


def _ping_settings() -> dict:
	"""Read release metadata from Farma Settings, then site_config; never raise."""
	values: dict[str, str] = {}
	try:
		for fieldname in _PING_CONF_KEYS:
			value = frappe.db.get_single_value("Farma Settings", fieldname, cache=False)
			values[fieldname] = value if isinstance(value, str) else ""
	except Exception:
		values = {}
	conf = getattr(frappe, "conf", None) or {}
	for fieldname, conf_key in _PING_CONF_KEYS.items():
		if not values.get(fieldname):
			value = conf.get(conf_key) if hasattr(conf, "get") else None
			values[fieldname] = value if isinstance(value, str) else ""
	return values


@frappe.whitelist(allow_guest=True)
def ping():
	"""Guest-capable app/update check. Never requires credentials."""
	settings = _ping_settings()
	return {
		"app": "farma",
		"version": __version__,
		"release_url": settings.get("release_url") or "",
		"apk_url": settings.get("apk_url") or "",
		"release_notes": settings.get("release_notes") or "",
	}


# ---------------------------------------------------------------------------
# v0.2 simple daily-report endpoints (guest-accessible, farm_key capability)
# ---------------------------------------------------------------------------


@frappe.whitelist(allow_guest=True)
def daily_report_save(farm_key=None, report=None):
    """Validate and upsert one daily report for a farm key; no token required.

    Returns the contract envelope in ``message`` (HTTP 200 for domain results):

    * accepted: ``{"accepted": true, "report": {...canonical...}, "server_time_ms": ...}``
    * invalid:  ``{"accepted": false, "reason": "invalid", "errors": [...], "server_time_ms": ...}``
    * stale:    ``{"accepted": false, "reason": "stale", "report": {...stored...}, "errors": [], ...}``

    ``report`` is the JSON object encoded as a string (form-urlencoded).  A
    valid save for an unknown farm key auto-provisions the ``Farma Farm``
    (``code = farm_key``) and stores the report; rejected/stale writes never
    modify stored data and never create a farm.  No Frappe user is created.
    Message/payload validation and stale conflicts never raise raw exceptions.
    """
    return _daily_report_save_impl(FrappeReportRepository(), farm_key, report)


@frappe.whitelist(allow_guest=True)
def daily_report_pull(farm_key=None):
    """Return every stored report for a farm key, sorted by report_date ascending.

    ``message`` is ``{"found": true, "farm_key": ..., "farm_name": ...,
    "reports": [...], "server_time_ms": ...}``; invalid keys/unknown farms
    return ``{"found": false, "reports": [], "error": "...", ...}`` with HTTP
    200.  Reports are rebuilt from the structured DocType columns/child rows.
    """
    return _daily_report_pull_impl(FrappeReportRepository(), farm_key)


# ---------------------------------------------------------------------------
# Sync contract endpoints
# ---------------------------------------------------------------------------


@frappe.whitelist()
def join_farm(code=None):
	"""Add the authenticated user as a Worker member of the farm with this code.

	Returns ``{"farm": {...}, "role": "Worker", "members": [...]}``. Unknown code
	-> 404 with a clear message. Existing members keep their current role.
	"""
	return _run(_join_farm_impl, code)


@frappe.whitelist()
def sync_push(farm_code=None, records=None):
	"""Push up to 100 records for a farm.

	* first push: the first record must be the farm record; the farm is created
	  and the caller becomes its Owner;
	* existing farm: caller must be an active member (else 403);
	* LWW for mutable entities, append-only duplicates for stock moves;
	* per-record results; accepted records are committed before responding.

	Optional ERPNext mirroring runs after the commit and can never fail the
	sync response (errors are recorded on the record and in Farma Bridge Log).
	"""
	repo = FrappeRepository()
	try:
		outcome: PushOutcome = _sync_push_impl(repo, farm_code, records)
	except (BadRequest, FarmNotFound, NotPermitted) as exc:
		_handle_sync_error(exc)
	_run_bridge_after_push(outcome)
	return outcome.response


@frappe.whitelist()
def sync_pull(farm_code=None):
	"""Return the full snapshot of a farm for an active member.

	``{"farm": {...}, "role": "Owner|Manager|Worker|Viewer", "members": [...],
	"records": [{"entity", "record_id", "payload", "updated_at"}, ...]}``
	"""
	return _run(_sync_pull_impl, farm_code)


# ---------------------------------------------------------------------------
# Management endpoints (extensions; not required by the Android contract)
# ---------------------------------------------------------------------------


@frappe.whitelist()
def set_member_role(farm_code=None, user=None, role=None):
	"""Owner only: set an active member's role to Owner/Manager/Worker/Viewer."""
	return _run(_set_member_role_impl, farm_code, user, role)


@frappe.whitelist()
def remove_member(farm_code=None, user=None):
	"""Owner only: deactivate a member (the last active Owner cannot be removed)."""
	return _run(_remove_member_impl, farm_code, user)


@frappe.whitelist()
def list_members(farm_code=None):
	"""Any active member: list the farm's members (including inactive rows)."""
	return _run(_list_members_impl, farm_code)


@frappe.whitelist()
def retry_bridge(farm_code=None):
	"""Owner/Manager only: retry mirroring a farm's items and stock moves to ERPNext.

	Idempotent: only records that are not yet mirrored (or previously failed) are
	processed.  Fails clearly when the bridge is disabled or ERPNext is absent.
	"""
	repo = FrappeRepository()
	try:
		farm, _member = require_manager(repo, farm_code)
	except (BadRequest, FarmNotFound, NotPermitted) as exc:
		_handle_sync_error(exc)
	try:
		bridge = bridge_for_retry(farm["record_id"], farm.get("code") or "")
	except Exception:
		frappe.log_error(title="Farma ERPNext bridge retry failed", message=frappe.get_traceback())
		frappe.throw(
			"The ERPNext bridge could not start. Check Farma Settings and the Error Log.",
			exc=frappe.ValidationError,
		)
	if bridge is None:
		frappe.throw(
			"The ERPNext bridge is disabled or ERPNext is not installed on this site. "
			"Enable it in Farma Settings first.",
			exc=frappe.ValidationError,
		)
	return bridge.retry_farm()


# ---------------------------------------------------------------------------
# ERPNext bridge hook (best effort, after the sync commit)
# ---------------------------------------------------------------------------


def _run_bridge_after_push(outcome: PushOutcome) -> None:
	"""Mirror accepted records to ERPNext when the optional bridge is enabled.

	Never raises: sync results are already committed and must be returned even if
	ERPNext or its stock settings are unavailable.
	"""
	if not outcome.accepted:
		return
	try:
		bridge = bridge_for_push(outcome.farm_id, outcome.farm_code)
	except Exception:
		try:
			frappe.log_error(title="Farma ERPNext bridge failed to start", message=frappe.get_traceback())
		except Exception:
			pass
		return
	if bridge is None:
		return
	try:
		bridge.process_accepted(outcome.accepted)
	except Exception:
		# The bridge records its own per-record errors; this is only a last resort.
		try:
			frappe.log_error(title="Farma ERPNext bridge failed unexpectedly", message=frappe.get_traceback())
			frappe.db.commit()
		except Exception:
			pass
