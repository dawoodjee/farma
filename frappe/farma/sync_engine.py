"""Frappe-independent sync engine implementing the Farma sync contract.

The engine orchestrates everything that is defined by ``docs/SYNC_CONTRACT.md``:

* token auth is handled by Frappe before we are called; the engine receives the
  authenticated user from the repository;
* membership checks for pull/push/management calls;
* first-push farm auto-creation with the caller as ``Owner``;
* ``join_farm`` as ``Worker``;
* last-write-wins for mutable entities (accept when ``incoming >= stored``);
* append-only ``stock_move`` (duplicate id is an accepted no-op);
* per-record results with ``accepted`` / ``reason`` / ``detail``;
* batch size limit and robust argument parsing;
* Owner/Manager-only farm settings changes and Owner-only member management.

The storage layer is a small repository object (see ``sync_repository.py`` for
the Frappe implementation and ``tests/in_memory_repository.py`` for the pure
Python one).  Keeping the semantics here means they can be unit-tested without
a Frappe site.
"""

from __future__ import annotations

from contextlib import contextmanager
from dataclasses import dataclass, field
from typing import Any, Iterable

from farma.sync_schema import (
    ENTITIES,
    MANAGER_ROLES,
    MAX_BATCH_SIZE,
    ROLES,
    BadRequest,
    FarmAlreadyExists,
    FarmIdConflict,
    FarmNotFound,
    NotPermitted,
    RecordConflict,
    RecordInvalid,
    envelope_identity,
    normalize_entity_payload,
    normalize_farm_payload,
    parse_envelope,
    parse_farm_code_arg,
    parse_plain_string_arg,
    parse_records_arg,
)

_DETAIL_MAX = 300


@dataclass
class PushOutcome:
    """Result of ``sync_push``: the wire response plus accepted writes for hooks."""

    response: dict[str, Any]
    accepted: list[tuple[str, str]] = field(default_factory=list)
    farm_id: str = ""
    farm_code: str = ""


# ---------------------------------------------------------------------------
# Result helpers
# ---------------------------------------------------------------------------


def _result(
    entity: str,
    record_id: str,
    accepted: bool,
    *,
    reason: str | None = None,
    detail: str | None = None,
) -> dict[str, Any]:
    out: dict[str, Any] = {"entity": entity, "record_id": record_id, "accepted": bool(accepted)}
    if reason:
        out["reason"] = reason
    if detail is not None:
        text = str(detail).strip() or "Invalid record"
        out["detail"] = text if len(text) <= _DETAIL_MAX else text[: _DETAIL_MAX - 1] + "…"
    return out


def _invalid(record: Any, detail: str) -> dict[str, Any]:
    entity, record_id = envelope_identity(record)
    return _result(entity, record_id, False, reason="invalid", detail=detail)


def _log_exception(repo: Any, title: str, detail: str = "") -> None:
    logger = getattr(repo, "log_exception", None)
    if callable(logger):
        try:
            logger(title, detail)
        except Exception:  # logging must never break the sync response
            pass


@contextmanager
def _atomic(repo: Any, name: str):
    """Run a write inside a repository savepoint, rolling back on any error."""
    repo.savepoint(name)
    try:
        yield
    except BaseException:
        try:
            repo.rollback_to(name)
        except Exception:
            pass
        raise


# ---------------------------------------------------------------------------
# Membership helpers
# ---------------------------------------------------------------------------


def require_member(repo: Any, farm_code_raw: Any, field: str = "farm_code") -> tuple[str, dict[str, Any], dict[str, Any]]:
    """Resolve farm + active member for the current user or raise a clear error."""
    code = parse_farm_code_arg(farm_code_raw, field)
    farm = repo.find_farm_by_code(code)
    if farm is None:
        raise FarmNotFound(f"Farm '{code}' was not found.")
    member = repo.get_member(farm["record_id"], repo.current_user())
    if not member or not member.get("active"):
        raise NotPermitted(f"You are not a member of farm '{code}'.")
    return code, farm, member


def require_manager(repo: Any, farm_code_raw: Any, field: str = "farm_code") -> tuple[dict[str, Any], dict[str, Any]]:
    """Resolve farm + caller, requiring the Owner or Manager role."""
    _code, farm, member = require_member(repo, farm_code_raw, field=field)
    if member.get("role") not in MANAGER_ROLES:
        raise NotPermitted("Only an Owner or Manager of the farm can perform this action.")
    return farm, member


# ---------------------------------------------------------------------------
# Farm record handling
# ---------------------------------------------------------------------------


def _create_farm(
    repo: Any, record: Any, farm_code: str, user: str
) -> tuple[dict[str, Any], dict[str, Any]] | None:
    """Create a farm (and Owner membership) from the first record of a batch.

    Returns ``None`` if another request created the same farm code concurrently
    so the caller can fall back to the regular "farm already exists" path.
    """
    entity, record_id, payload_raw, updated_at = parse_envelope(record)
    user_display = repo.display_name_for(user)
    try:
        payload = normalize_farm_payload(
            payload_raw,
            record_id=record_id,
            farm_code_param=farm_code,
            updated_at=updated_at,
            user_display=user_display,
            existing=None,
        )
    except RecordInvalid as exc:
        raise BadRequest(f"Could not create farm '{farm_code}': {exc.detail}") from None

    savepoint = "farma_farm_create"
    repo.savepoint(savepoint)
    try:
        repo.create_farm(
            record_id,
            payload,
            updated_at,
            user,
            payload.get("owner_name") or user_display,
        )
    except FarmAlreadyExists:
        repo.rollback_to(savepoint)
        return None
    except FarmIdConflict as exc:
        repo.rollback_to(savepoint)
        # A concurrent first push of the *same* farm (same id + code) may have won
        # the race; factories report that as FarmAlreadyExists, but be defensive.
        if repo.find_farm_by_code(farm_code) is not None:
            return None
        raise BadRequest(f"Could not create farm '{farm_code}': {exc}") from None
    except RecordInvalid as exc:
        repo.rollback_to(savepoint)
        raise BadRequest(f"Could not create farm '{farm_code}': {exc.detail}") from None
    except Exception:
        repo.rollback_to(savepoint)
        raise

    farm = repo.find_farm_by_code(farm_code)
    if farm is None:  # defensive: repository did not persist the farm
        farm = {
            "record_id": record_id,
            "code": payload["code"],
            "payload": payload,
            "updated_at": updated_at,
        }
    member = repo.get_member(farm["record_id"], user)
    if member is None or not member.get("active"):
        raise RuntimeError("Farm creation did not produce an active Owner membership")
    return farm, member


def _farm_changed(stored: dict[str, Any], incoming: dict[str, Any]) -> bool:
    """True if the incoming farm payload changes any setting (ignores timestamps)."""
    keys = [k for k in ENTITIES["farm"].keys if k not in ("created_at", "updated_at")]

    def norm(value: Any) -> Any:
        return "" if value is None else value

    return any(norm(stored.get(k)) != norm(incoming.get(k)) for k in keys)


def _handle_farm_record(
    repo: Any,
    record: Any,
    farm: dict[str, Any],
    member: dict[str, Any],
    user: str,
) -> tuple[dict[str, Any], dict[str, Any] | None, bool]:
    """Process an existing farm record under LWW + role rules.

    Returns ``(result, new_farm_or_None, accepted_write)``.
    """
    try:
        entity, record_id, payload_raw, updated_at = parse_envelope(record)
    except RecordInvalid as exc:
        return _invalid(record, exc.detail), None, False

    farm_id = farm["record_id"]
    if record_id != farm_id:
        return (
            _result(
                "farm",
                record_id,
                False,
                reason="invalid",
                detail="record_id does not match the existing farm id for this farm_code",
            ),
            None,
            False,
        )

    try:
        payload = normalize_farm_payload(
            payload_raw,
            record_id=record_id,
            farm_code_param=farm.get("code") or "",
            updated_at=updated_at,
            user_display=repo.display_name_for(user),
            existing=farm.get("payload") or {},
        )
    except RecordInvalid as exc:
        return _result("farm", record_id, False, reason="invalid", detail=exc.detail), None, False

    if updated_at < int(farm.get("updated_at") or 0):
        return _result("farm", record_id, False, reason="newer_on_server"), None, False

    caller_role = (member or {}).get("role")
    if caller_role not in MANAGER_ROLES and _farm_changed(farm.get("payload") or {}, payload):
        return (
            _result(
                "farm",
                record_id,
                False,
                reason="forbidden",
                detail="Only an Owner or Manager can change farm settings",
            ),
            None,
            False,
        )

    try:
        with _atomic(repo, "farma_farm_update"):
            repo.update_farm(record_id, payload, updated_at)
    except RecordInvalid as exc:
        return _result("farm", record_id, False, reason="invalid", detail=exc.detail), None, False
    except Exception:
        _log_exception(repo, f"Farma: failed to update farm {record_id}")
        return (
            _result(
                "farm",
                record_id,
                False,
                reason="error",
                detail="Unexpected error while saving the farm record",
            ),
            None,
            False,
        )

    new_farm = {
        "record_id": record_id,
        "code": payload["code"],
        "payload": payload,
        "updated_at": updated_at,
    }
    return _result("farm", record_id, True), new_farm, True


# ---------------------------------------------------------------------------
# Record writes
# ---------------------------------------------------------------------------


def _write_record(
    repo: Any,
    entity: str,
    record_id: str,
    payload: dict[str, Any],
    updated_at: int,
    meta: dict[str, Any] | None,
    farm_id: str,
    index: int,
) -> dict[str, Any]:
    """Create/update one record, handling concurrent-create races and errors."""
    for attempt in range(2):
        try:
            with _atomic(repo, f"farma_record_{index}_{attempt}"):
                if meta is None:
                    repo.create_record(entity, record_id, payload, updated_at)
                else:
                    repo.update_record(entity, record_id, payload, updated_at)
            return _result(entity, record_id, True)
        except RecordConflict:
            meta = repo.get_record_meta(entity, record_id)
            if meta is None:
                return _result(
                    entity,
                    record_id,
                    False,
                    reason="error",
                    detail="Could not save the record because of a concurrent update; please retry",
                )
            if meta.get("farm_id") != farm_id:
                return _result(
                    entity,
                    record_id,
                    False,
                    reason="invalid",
                    detail="record_id is already in use by another farm",
                )
            if entity == "stock_move":
                return _result(entity, record_id, True, reason="duplicate")
            if updated_at < int(meta.get("updated_at") or 0):
                return _result(entity, record_id, False, reason="newer_on_server")
            continue
        except RecordInvalid as exc:
            return _result(entity, record_id, False, reason="invalid", detail=exc.detail)
        except Exception:
            _log_exception(repo, f"Farma: failed to save {entity} {record_id}")
            return _result(
                entity,
                record_id,
                False,
                reason="error",
                detail="Unexpected error while saving the record",
            )
    return _result(
        entity,
        record_id,
        False,
        reason="error",
        detail="Could not save the record because of a concurrent update; please retry",
    )


# ---------------------------------------------------------------------------
# sync_push
# ---------------------------------------------------------------------------


def sync_push(repo: Any, farm_code_raw: Any, records_raw: Any) -> PushOutcome:
    """Handle ``sync_push``: validate batch, enforce membership, apply records, commit."""
    farm_code = parse_farm_code_arg(farm_code_raw)
    records = parse_records_arg(records_raw)
    if len(records) > MAX_BATCH_SIZE:
        raise BadRequest(
            f"Too many records in one call: {len(records)} (maximum {MAX_BATCH_SIZE}). "
            "Split the batch and retry."
        )

    user = repo.current_user()
    farm = repo.find_farm_by_code(farm_code)
    member: dict[str, Any] | None = None

    if farm is not None:
        member = repo.get_member(farm["record_id"], user)
        if not member or not member.get("active"):
            raise NotPermitted(f"You are not a member of farm '{farm_code}'.")
    else:
        if not records:
            raise BadRequest(
                f"Farm '{farm_code}' does not exist. Send the farm record first to create it."
            )
        first = records[0]
        if not isinstance(first, dict) or first.get("entity") != "farm":
            raise BadRequest(
                f"Farm '{farm_code}' does not exist. Send the farm record first to create it."
            )
        created = _create_farm(repo, first, farm_code, user)
        if created is None:
            # Another request created the farm between our lookup and insert.
            farm = repo.find_farm_by_code(farm_code)
            if farm is None:
                raise BadRequest(f"Farm '{farm_code}' could not be created. Please retry.")
            member = repo.get_member(farm["record_id"], user)
            if not member or not member.get("active"):
                raise NotPermitted(f"You are not a member of farm '{farm_code}'.")
        else:
            farm, member = created

    farm_id = farm["record_id"]
    stored_code = farm.get("code") or farm_code
    results: list[dict[str, Any]] = []
    accepted: list[tuple[str, str]] = []

    for index, record in enumerate(records):
        try:
            entity, record_id, payload_raw, updated_at = parse_envelope(record)
        except RecordInvalid as exc:
            results.append(_invalid(record, exc.detail))
            continue

        if entity == "farm":
            if index != 0:
                results.append(
                    _result(
                        "farm",
                        record_id,
                        False,
                        reason="invalid",
                        detail="farm record must be the first record in the batch",
                    )
                )
                continue
            result, new_farm, was_accepted = _handle_farm_record(repo, record, farm, member, user)
            results.append(result)
            if new_farm is not None:
                farm = new_farm
                stored_code = farm.get("code") or stored_code
            if was_accepted:
                accepted.append(("farm", record_id))
            continue

        if entity == "member":
            results.append(
                _result(
                    "member",
                    record_id,
                    False,
                    reason="invalid",
                    detail="member records are server-managed and cannot be pushed",
                )
            )
            continue

        if entity not in ENTITIES:
            results.append(
                _result(entity, record_id, False, reason="invalid", detail=f"Unknown entity: {entity}")
            )
            continue

        try:
            payload = normalize_entity_payload(
                entity,
                payload_raw,
                record_id=record_id,
                farm_id=farm_id,
                updated_at=updated_at,
            )
        except RecordInvalid as exc:
            results.append(_result(entity, record_id, False, reason="invalid", detail=exc.detail))
            continue

        meta = repo.get_record_meta(entity, record_id)
        if meta is not None and meta.get("farm_id") != farm_id:
            results.append(
                _result(
                    entity,
                    record_id,
                    False,
                    reason="invalid",
                    detail="record_id is already in use by another farm",
                )
            )
            continue

        # Append-only stock moves: an existing id is an accepted no-op.
        if entity == "stock_move" and meta is not None:
            results.append(_result(entity, record_id, True, reason="duplicate"))
            continue

        # Last write wins: accept when incoming updated_at >= stored timestamp.
        if meta is not None and updated_at < int(meta.get("updated_at") or 0):
            results.append(_result(entity, record_id, False, reason="newer_on_server"))
            continue

        outcome = _write_record(repo, entity, record_id, payload, updated_at, meta, farm_id, index)
        results.append(outcome)
        if outcome.get("accepted") and outcome.get("reason") != "duplicate":
            accepted.append((entity, record_id))

    # Accepted records are committed before the response is returned.
    repo.commit()
    return PushOutcome(
        response={"results": results, "server_time_ms": repo.now_ms()},
        accepted=accepted,
        farm_id=farm_id,
        farm_code=stored_code,
    )


# ---------------------------------------------------------------------------
# sync_pull
# ---------------------------------------------------------------------------


def sync_pull(repo: Any, farm_code_raw: Any) -> dict[str, Any]:
    """Return the full snapshot for a farm member."""
    _code, farm, member = require_member(repo, farm_code_raw)
    farm_id = farm["record_id"]
    members = repo.list_members(farm_id)
    records = repo.list_records(farm_id)
    return {
        "farm": farm["payload"],
        "role": member["role"],
        "members": members,
        "records": records,
    }


# ---------------------------------------------------------------------------
# join_farm
# ---------------------------------------------------------------------------


def join_farm(repo: Any, code_raw: Any) -> dict[str, Any]:
    """Add the caller as a Worker member of the farm with the given join code."""
    code = parse_farm_code_arg(code_raw, "code")
    user = repo.current_user()
    farm = repo.find_farm_by_code(code)
    if farm is None:
        raise FarmNotFound(f"No farm exists with join code '{code}'.")
    farm_id = farm["record_id"]
    stored_code = farm.get("code") or code
    member = repo.get_member(farm_id, user)
    display_name = repo.display_name_for(user)

    if member is None:
        repo.savepoint("farma_join")
        try:
            member = repo.add_member(farm_id, stored_code, user, "Worker", display_name, repo.now_ms())
        except RecordConflict:
            repo.rollback_to("farma_join")
            member = repo.get_member(farm_id, user)
            if member is None:
                raise
        except Exception:
            repo.rollback_to("farma_join")
            raise
    elif not member.get("active"):
        member = repo.update_member(
            member["id"],
            role="Worker",
            active=1,
            display_name=display_name,
            now_ms=repo.now_ms(),
        )

    repo.commit()
    return {
        "farm": farm["payload"],
        "role": member["role"],
        "members": repo.list_members(farm_id),
    }


# ---------------------------------------------------------------------------
# Membership management (Owner only)
# ---------------------------------------------------------------------------


def _active_owners(repo: Any, farm_id: str) -> list[dict[str, Any]]:
    return [
        m
        for m in repo.list_members(farm_id)
        if m.get("role") == "Owner" and m.get("active")
    ]


def set_member_role(repo: Any, farm_code_raw: Any, user_raw: Any, role_raw: Any) -> dict[str, Any]:
    """Owner-only: change an active member's role (Owner/Manager/Worker/Viewer)."""
    _code, farm, caller = require_member(repo, farm_code_raw)
    if caller.get("role") != "Owner":
        raise NotPermitted("Only the farm Owner can change member roles.")
    role = parse_plain_string_arg(role_raw, "role")
    if role not in ROLES:
        raise BadRequest(f"role must be one of: {', '.join(ROLES)}")
    target_user = parse_plain_string_arg(user_raw, "user")
    farm_id = farm["record_id"]
    target = repo.get_member(farm_id, target_user)
    if target is None or not target.get("active"):
        raise BadRequest(f"'{target_user}' is not an active member of this farm.")
    if target.get("role") == "Owner" and role != "Owner":
        if len(_active_owners(repo, farm_id)) <= 1:
            raise BadRequest("Cannot demote the last active Owner of the farm.")
    updated = repo.update_member(target["id"], role=role, now_ms=repo.now_ms())
    repo.commit()
    return {"member": updated, "members": repo.list_members(farm_id)}


def remove_member(repo: Any, farm_code_raw: Any, user_raw: Any) -> dict[str, Any]:
    """Owner-only: deactivate an active member (soft removal)."""
    _code, farm, caller = require_member(repo, farm_code_raw)
    if caller.get("role") != "Owner":
        raise NotPermitted("Only the farm Owner can remove members.")
    target_user = parse_plain_string_arg(user_raw, "user")
    farm_id = farm["record_id"]
    target = repo.get_member(farm_id, target_user)
    if target is None or not target.get("active"):
        raise BadRequest(f"'{target_user}' is not an active member of this farm.")
    if target.get("role") == "Owner" and len(_active_owners(repo, farm_id)) <= 1:
        raise BadRequest("Cannot remove the last active Owner of the farm.")
    updated = repo.update_member(target["id"], active=0, now_ms=repo.now_ms())
    repo.commit()
    return {"member": updated, "members": repo.list_members(farm_id)}


def list_members(repo: Any, farm_code_raw: Any) -> dict[str, Any]:
    """Any active member: list the farm's members (including inactive rows)."""
    _code, farm, member = require_member(repo, farm_code_raw)
    return {
        "farm": farm["payload"],
        "role": member["role"],
        "members": repo.list_members(farm["record_id"]),
    }
