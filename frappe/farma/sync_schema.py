"""Farma sync schema: entity <-> payload <-> DocType column mapping and validation.

This module is deliberately free of Frappe imports so the sync contract can be
unit-tested with plain Python (see ``farma/tests``).  ``api.py`` and the Frappe
repository adapter build on top of it.

The wire payloads are exactly the shapes documented in ``docs/SYNC_CONTRACT.md``.
Internal DocType column names mostly mirror the contract keys; the few renames
are:

* ``id``                -> ``record_id`` (also the Frappe document name)
* ``farm.name``         -> ``farm_name``  (``name`` is reserved by Frappe)
* ``item.name``         -> ``item_name``
* ``livestock.name``    -> ``livestock_name``
* ``ration.name``       -> ``ration_name``

``farm_id`` and ``updated_at``/``created_at`` keep their contract names.
"""

from __future__ import annotations

import hashlib
import json
import math
import re
from dataclasses import dataclass
from datetime import date
from typing import Any, Iterable, Mapping

# ---------------------------------------------------------------------------
# Constants
# ---------------------------------------------------------------------------

APP_NAME = "farma"

ROLES: tuple[str, ...] = ("Owner", "Manager", "Worker", "Viewer")
MANAGER_ROLES: tuple[str, ...] = ("Owner", "Manager")

ITEM_CATEGORIES: tuple[str, ...] = ("Feed", "Medicine", "Chemical", "Seed", "Product", "Other")
STOCK_MOVE_REASONS: tuple[str, ...] = (
    "Opening",
    "Purchase",
    "Feed",
    "Mix",
    "Treatment",
    "Adjustment",
    "Return",
    "Other",
)
LIVESTOCK_EVENT_TYPES: tuple[str, ...] = ("Birth", "Mortality", "Sold", "Culled", "Purchase", "Adjustment")
MEALS: tuple[str, ...] = ("Morning", "Midday", "Evening", "Other")
OPERATION_SCOPE_TYPES: tuple[str, ...] = ("farm", "livestock")
OPERATION_STATUSES: tuple[str, ...] = ("Pending", "Done", "Skipped")
SAMPLE_TYPES: tuple[str, ...] = ("Weigh-in", "Feed sample", "Other")

#: Maximum number of record envelopes accepted in a single ``sync_push`` call.
MAX_BATCH_SIZE = 100
#: Maximum length of a ``record_id`` (it becomes the Frappe document name).
MAX_RECORD_ID_LEN = 140
#: Maximum length of a farm code / join code.
MAX_FARM_CODE_LEN = 40
#: Data columns are varchar(140) in Frappe.
MAX_DATA_LEN = 140
#: Free-text columns are stored as Long Text; cap to keep a single payload sane.
MAX_TEXT_LEN = 65535
#: Hard cap on a single record payload (serialized JSON bytes).
MAX_PAYLOAD_BYTES = 1_000_000
#: Hard cap on a single JSON array (components_json) serialized bytes.
MAX_ARRAY_BYTES = 500_000
#: Highest value accepted for an epoch-millisecond timestamp (fits signed 64-bit).
MAX_TIMESTAMP_MS = 2**63 - 1

_RECORD_ID_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.:-]*$")
_FARM_CODE_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.-]*$")
_DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


class RecordInvalid(Exception):
    """A record inside a batch failed validation (mapped to ``reason: invalid``)."""

    def __init__(self, detail: str):
        super().__init__(detail)
        self.detail = detail


class BadRequest(Exception):
    """The request as a whole is malformed (bad JSON, batch too large, ...)."""


class FarmNotFound(Exception):
    """No farm exists for the requested farm/join code."""


class NotPermitted(Exception):
    """The authenticated user is not allowed to perform the operation."""


class FarmAlreadyExists(Exception):
    """Raised by the repository if a farm code was created concurrently."""


class FarmIdConflict(Exception):
    """Raised by the repository if the farm id already belongs to another code."""


class RecordConflict(Exception):
    """Raised by the repository if a record id was created concurrently."""


# ---------------------------------------------------------------------------
# Field / entity specs
# ---------------------------------------------------------------------------


@dataclass(frozen=True)
class FieldSpec:
    key: str  # contract payload key
    column: str  # Frappe DocType fieldname
    kind: str  # server | str | text | int | float | bool | date | enum | json_array | timestamp
    nullable: bool = False
    options: tuple[str, ...] = ()
    required: bool = False
    max_len: int | None = None


@dataclass(frozen=True)
class EntitySpec:
    name: str
    doctype: str
    fields: tuple[FieldSpec, ...]

    @property
    def keys(self) -> tuple[str, ...]:
        return tuple(f.key for f in self.fields)


def _f(
    key: str,
    column: str | None = None,
    kind: str = "str",
    *,
    nullable: bool = False,
    options: Iterable[str] = (),
    required: bool = False,
    max_len: int | None = None,
) -> FieldSpec:
    return FieldSpec(
        key=key,
        column=column or key,
        kind=kind,
        nullable=nullable,
        options=tuple(options),
        required=required,
        max_len=max_len,
    )


FARM_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("name", "farm_name", "str", required=True),
    _f("code", "code", "str", required=True, max_len=MAX_FARM_CODE_LEN),
    _f("production_type", "production_type", "str"),
    _f("currency", "currency", "str"),
    _f("weight_unit", "weight_unit", "str"),
    _f("feed_unit", "feed_unit", "str"),
    _f("feed_bag_kg", "feed_bag_kg", "float"),
    _f("default_withdrawal_days", "default_withdrawal_days", "int"),
    _f("owner_name", "owner_name", "str"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

MEMBER_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("user", "user", "str", required=True),
    _f("display_name", "display_name", "str"),
    _f("role", "role", "enum", required=True, options=ROLES),
    _f("active", "active", "bool"),
    _f("updated_at", "updated_at", "timestamp"),
)

ITEM_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("name", "item_name", "str", required=True),
    _f("category", "category", "enum", required=True, options=ITEM_CATEGORIES),
    _f("unit", "unit", "str"),
    _f("reorder_level", "reorder_level", "float"),
    _f("batch_no", "batch_no", "str"),
    _f("expiry_date", "expiry_date", "date", nullable=True),
    _f("withdrawal_days", "withdrawal_days", "int"),
    _f("supplier", "supplier", "str"),
    _f("notes", "notes", "text"),
    _f("photo_path", "photo_path", "text"),
    _f("archived", "archived", "bool"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

STOCK_MOVE_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("item_id", "item_id", "str", required=True),
    _f("item_name", "item_name", "str"),
    _f("delta", "delta", "float", required=True),
    _f("unit", "unit", "str"),
    _f("date", "date", "date", required=True),
    _f("reason", "reason", "enum", required=True, options=STOCK_MOVE_REASONS),
    _f("ref_type", "ref_type", "str"),
    _f("ref_id", "ref_id", "str"),
    _f("note", "note", "text"),
    _f("created_by", "created_by", "str"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

LIVESTOCK_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("species", "species", "str", required=True),
    _f("name", "livestock_name", "str"),
    _f("category", "category", "str"),
    _f("tag", "tag", "str"),
    _f("is_individual", "is_individual", "bool"),
    _f("count", "count", "int"),
    _f("photo_path", "photo_path", "text"),
    _f("notes", "notes", "text"),
    _f("archived", "archived", "bool"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

LIVESTOCK_EVENT_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("livestock_id", "livestock_id", "str", required=True),
    _f("species", "species", "str"),
    _f("type", "type", "enum", required=True, options=LIVESTOCK_EVENT_TYPES),
    _f("count", "count", "int", required=True),
    _f("date", "date", "date", required=True),
    _f("note", "note", "text"),
    _f("photo_path", "photo_path", "text"),
    _f("created_by", "created_by", "str"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

RATION_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("name", "ration_name", "str", required=True),
    _f("output_item_id", "output_item_id", "str", required=True),
    _f("output_item_name", "output_item_name", "str"),
    _f("components_json", "components_json", "json_array"),
    _f("notes", "notes", "text"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

MIX_BATCH_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("ration_id", "ration_id", "str"),
    _f("ration_name", "ration_name", "str"),
    _f("output_item_id", "output_item_id", "str", required=True),
    _f("output_item_name", "output_item_name", "str"),
    _f("output_qty", "output_qty", "float", required=True),
    _f("output_unit", "output_unit", "str"),
    _f("components_json", "components_json", "json_array"),
    _f("date", "date", "date", required=True),
    _f("note", "note", "text"),
    _f("photo_path", "photo_path", "text"),
    _f("made_by", "made_by", "str"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

FEEDING_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("livestock_id", "livestock_id", "str"),
    _f("livestock_name", "livestock_name", "str"),
    _f("date", "date", "date", required=True),
    _f("feed_item_id", "feed_item_id", "str", required=True),
    _f("feed_item_name", "feed_item_name", "str"),
    _f("qty", "qty", "float", required=True),
    _f("unit", "unit", "str"),
    _f("meal", "meal", "enum", required=True, options=MEALS),
    _f("note", "note", "text"),
    _f("photo_path", "photo_path", "text"),
    _f("created_by", "created_by", "str"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

OPERATION_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("template_key", "template_key", "str"),
    _f("activity", "activity", "str", required=True),
    _f("icon", "icon", "str"),
    _f("scope_type", "scope_type", "enum", required=True, options=OPERATION_SCOPE_TYPES),
    _f("scope_id", "scope_id", "str", nullable=True),
    _f("scope_label", "scope_label", "str"),
    _f("date", "date", "date", required=True),
    _f("next_date", "next_date", "date", nullable=True),
    _f("repeat_days", "repeat_days", "int", nullable=True),
    _f("status", "status", "enum", required=True, options=OPERATION_STATUSES),
    _f("notes", "notes", "text"),
    _f("photo_path", "photo_path", "text"),
    _f("completed_at", "completed_at", "date", nullable=True),
    _f("created_by", "created_by", "str"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

TREATMENT_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("livestock_id", "livestock_id", "str"),
    _f("scope_label", "scope_label", "str"),
    _f("diagnosis", "diagnosis", "text"),
    _f("medicine_item_id", "medicine_item_id", "str", required=True),
    _f("medicine_name", "medicine_name", "str"),
    _f("qty_used", "qty_used", "float", required=True),
    _f("unit", "unit", "str"),
    _f("dose_note", "dose_note", "text"),
    _f("date", "date", "date", required=True),
    _f("follow_up_date", "follow_up_date", "date", nullable=True),
    _f("follow_up_done", "follow_up_done", "bool"),
    _f("follow_up_of", "follow_up_of", "str"),
    _f("withdrawal_days", "withdrawal_days", "int"),
    _f("withdrawal_end_date", "withdrawal_end_date", "date", nullable=True),
    _f("notes", "notes", "text"),
    _f("photo_path", "photo_path", "text"),
    _f("treated_by", "treated_by", "str"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

SAMPLE_FIELDS: tuple[FieldSpec, ...] = (
    _f("id", "record_id", "server"),
    _f("farm_id", "farm_id", "server"),
    _f("livestock_id", "livestock_id", "str"),
    _f("scope_label", "scope_label", "str"),
    _f("type", "type", "enum", required=True, options=SAMPLE_TYPES),
    _f("avg_weight", "avg_weight", "float", nullable=True),
    _f("sample_count", "sample_count", "int"),
    _f("description", "description", "text"),
    _f("date", "date", "date", required=True),
    _f("note", "note", "text"),
    _f("photo_path", "photo_path", "text"),
    _f("created_by", "created_by", "str"),
    _f("created_at", "created_at", "timestamp"),
    _f("updated_at", "updated_at", "timestamp"),
)

#: Entity order used by sync_pull (matches the contract's entity listing).
SYNC_ENTITIES: tuple[str, ...] = (
    "item",
    "stock_move",
    "livestock",
    "livestock_event",
    "ration",
    "mix_batch",
    "feeding",
    "operation",
    "treatment",
    "sample",
)

#: All entities that may appear on the wire, in contract order.
ENTITY_ORDER: tuple[str, ...] = ("farm", "member") + SYNC_ENTITIES

#: Entities a client is allowed to push (member is server-managed).
PUSHABLE_ENTITIES: tuple[str, ...] = ("farm",) + SYNC_ENTITIES

ENTITIES: dict[str, EntitySpec] = {
    "farm": EntitySpec("farm", "Farma Farm", FARM_FIELDS),
    "member": EntitySpec("member", "Farma Member", MEMBER_FIELDS),
    "item": EntitySpec("item", "Farma Item", ITEM_FIELDS),
    "stock_move": EntitySpec("stock_move", "Farma Stock Move", STOCK_MOVE_FIELDS),
    "livestock": EntitySpec("livestock", "Farma Livestock", LIVESTOCK_FIELDS),
    "livestock_event": EntitySpec("livestock_event", "Farma Livestock Event", LIVESTOCK_EVENT_FIELDS),
    "ration": EntitySpec("ration", "Farma Ration", RATION_FIELDS),
    "mix_batch": EntitySpec("mix_batch", "Farma Mix Batch", MIX_BATCH_FIELDS),
    "feeding": EntitySpec("feeding", "Farma Feeding", FEEDING_FIELDS),
    "operation": EntitySpec("operation", "Farma Operation", OPERATION_FIELDS),
    "treatment": EntitySpec("treatment", "Farma Treatment", TREATMENT_FIELDS),
    "sample": EntitySpec("sample", "Farma Sample", SAMPLE_FIELDS),
}

ENTITY_BY_DOCTYPE: dict[str, str] = {spec.doctype: name for name, spec in ENTITIES.items()}

# ---------------------------------------------------------------------------
# Small coercion helpers
# ---------------------------------------------------------------------------

_MISSING = object()


def now_ms() -> int:
    """Current wall-clock time in epoch milliseconds."""
    import time

    return int(time.time() * 1000)


def _coerce_timestamp(value: Any, key: str) -> int:
    """Coerce an epoch-millisecond value (int, integral float or numeric string)."""
    if isinstance(value, bool):
        raise RecordInvalid(f"{key} must be an epoch-millisecond timestamp")
    if isinstance(value, int):
        num: float | int = value
    elif isinstance(value, float):
        if math.isnan(value) or math.isinf(value) or not value.is_integer():
            raise RecordInvalid(f"{key} must be an epoch-millisecond timestamp")
        num = int(value)
    elif isinstance(value, str):
        text = value.strip()
        if not text:
            raise RecordInvalid(f"{key} must be an epoch-millisecond timestamp")
        try:
            parsed = float(text)
        except ValueError:
            raise RecordInvalid(f"{key} must be an epoch-millisecond timestamp") from None
        if math.isnan(parsed) or math.isinf(parsed) or not parsed.is_integer():
            raise RecordInvalid(f"{key} must be an epoch-millisecond timestamp")
        num = int(parsed)
    else:
        raise RecordInvalid(f"{key} must be an epoch-millisecond timestamp")
    if num < 0 or num > MAX_TIMESTAMP_MS:
        raise RecordInvalid(f"{key} is out of range")
    return int(num)


def _coerce_number(value: Any, f: FieldSpec) -> int | float:
    """Coerce a JSON number (or numeric string) to int/float per the field spec."""
    integer = f.kind == "int"
    if isinstance(value, bool):
        raise RecordInvalid(f"{f.key} must be a {'integer' if integer else 'number'}")
    if isinstance(value, int):
        num: int | float = value
    elif isinstance(value, float):
        if math.isnan(value) or math.isinf(value):
            raise RecordInvalid(f"{f.key} must be a finite {'integer' if integer else 'number'}")
        num = value
    elif isinstance(value, str):
        text = value.strip()
        if not text:
            raise RecordInvalid(f"{f.key} must be a {'integer' if integer else 'number'}")
        try:
            parsed = float(text)
        except ValueError:
            raise RecordInvalid(f"{f.key} must be a {'integer' if integer else 'number'}") from None
        if math.isnan(parsed) or math.isinf(parsed):
            raise RecordInvalid(f"{f.key} must be a finite {'integer' if integer else 'number'}")
        num = parsed
    else:
        raise RecordInvalid(f"{f.key} must be a {'integer' if integer else 'number'}")

    if integer:
        if isinstance(num, float):
            if not num.is_integer():
                raise RecordInvalid(f"{f.key} must be an integer")
            num = int(num)
        if abs(num) > MAX_TIMESTAMP_MS:
            raise RecordInvalid(f"{f.key} is out of range")
        return int(num)

    if isinstance(num, int):
        if abs(num) > MAX_TIMESTAMP_MS:
            raise RecordInvalid(f"{f.key} is out of range")
        return int(num)
    return float(num)


def _coerce_bool(value: Any, key: str) -> int:
    if value is None:
        return 0
    if isinstance(value, bool):
        return 1 if value else 0
    if isinstance(value, int):
        if value in (0, 1):
            return int(value)
        raise RecordInvalid(f"{key} must be 0 or 1")
    if isinstance(value, float):
        if value in (0.0, 1.0):
            return int(value)
        raise RecordInvalid(f"{key} must be 0 or 1")
    if isinstance(value, str):
        text = value.strip().lower()
        if text in ("1", "true", "yes", "on"):
            return 1
        if text in ("0", "false", "no", "off", ""):
            return 0
    raise RecordInvalid(f"{key} must be 0 or 1")


def _coerce_str(value: Any, f: FieldSpec) -> str | None:
    key = f.key
    max_len = f.max_len or (MAX_DATA_LEN if f.kind == "str" else MAX_TEXT_LEN)
    if value is None:
        if f.required:
            raise RecordInvalid(f"{key} is required")
        return None if f.nullable else ""
    if isinstance(value, bool):
        raise RecordInvalid(f"{key} must be text")
    if isinstance(value, (int, float)):
        if isinstance(value, float) and (math.isnan(value) or math.isinf(value)):
            raise RecordInvalid(f"{key} must be text")
        value = str(value)
    if not isinstance(value, str):
        raise RecordInvalid(f"{key} must be text")
    if f.required and not value.strip():
        raise RecordInvalid(f"{key} is required")
    if len(value) > max_len:
        raise RecordInvalid(f"{key} must be at most {max_len} characters")
    return value


def _coerce_date(value: Any, f: FieldSpec) -> str | None:
    key = f.key
    if value is None or (isinstance(value, str) and not value.strip()):
        if f.required:
            raise RecordInvalid(f"{key} is required (YYYY-MM-DD)")
        return None if value is None else ""
    if not isinstance(value, str):
        raise RecordInvalid(f"{key} must be a YYYY-MM-DD date")
    text = value.strip()
    if not _DATE_RE.match(text):
        raise RecordInvalid(f"{key} must be a YYYY-MM-DD date")
    try:
        date.fromisoformat(text)
    except ValueError:
        raise RecordInvalid(f"{key} must be a valid YYYY-MM-DD date") from None
    return text


def _coerce_enum(value: Any, f: FieldSpec) -> str:
    expected = ", ".join(f.options)
    if value is None or (isinstance(value, str) and not value.strip()):
        raise RecordInvalid(f"{f.key} is required; expected one of: {expected}")
    if not isinstance(value, str):
        raise RecordInvalid(f"{f.key} must be one of: {expected}")
    text = value.strip()
    if text not in f.options:
        raise RecordInvalid(f"{f.key} must be one of: {expected}")
    return text


def _coerce_json_array(value: Any, key: str) -> list:
    if value is None:
        return []
    if isinstance(value, str):
        try:
            value = json.loads(value)
        except (TypeError, ValueError):
            raise RecordInvalid(f"{key} must be a JSON array") from None
    if not isinstance(value, list):
        raise RecordInvalid(f"{key} must be a JSON array")
    for item in value:
        if not isinstance(item, dict):
            raise RecordInvalid(f"{key} must be a JSON array of objects")
    try:
        encoded = json.dumps(value, ensure_ascii=False, separators=(",", ":"))
    except (TypeError, ValueError):
        raise RecordInvalid(f"{key} must be JSON-serializable") from None
    if len(encoded.encode("utf-8")) > MAX_ARRAY_BYTES:
        raise RecordInvalid(f"{key} is too large")
    return value


def _normalize_value(f: FieldSpec, value: Any) -> Any:
    """Normalize one field value, applying missing-value defaults."""
    if value is _MISSING:
        if f.required:
            raise RecordInvalid(f"{f.key} is required")
        if f.kind == "json_array":
            return []
        if f.nullable:
            return None
        if f.kind in ("str", "text"):
            return ""
        if f.kind in ("int", "float", "bool"):
            return 0
        if f.kind == "date":
            return ""
        raise RecordInvalid(f"{f.key} is required")

    if f.kind in ("str", "text"):
        return _coerce_str(value, f)
    if f.kind == "int":
        if value is None:
            if f.required:
                raise RecordInvalid(f"{f.key} is required")
            return None if f.nullable else 0
        return _coerce_number(value, f)
    if f.kind == "float":
        if value is None:
            if f.required:
                raise RecordInvalid(f"{f.key} is required")
            return None if f.nullable else 0
        return _coerce_number(value, f)
    if f.kind == "bool":
        return _coerce_bool(value, f.key)
    if f.kind == "date":
        return _coerce_date(value, f)
    if f.kind == "enum":
        return _coerce_enum(value, f)
    if f.kind == "json_array":
        return _coerce_json_array(value, f.key)
    raise RecordInvalid(f"{f.key}: unsupported field kind")  # pragma: no cover - schema bug


def validate_record_id(value: Any) -> str:
    """Validate a client-generated record id (UUIDs pass; used as Frappe name)."""
    if not isinstance(value, str) or not value:
        raise RecordInvalid("record_id is required and must be a string")
    text = value.strip()
    if text != value:
        raise RecordInvalid("record_id must not contain leading or trailing whitespace")
    if len(text) > MAX_RECORD_ID_LEN:
        raise RecordInvalid(f"record_id must be at most {MAX_RECORD_ID_LEN} characters")
    if not _RECORD_ID_RE.match(text):
        raise RecordInvalid(
            "record_id may only contain letters, digits, '.', '_', ':' or '-' and must start with a letter or digit"
        )
    return text


def validate_farm_code(value: Any, key: str = "farm_code") -> str:
    if not isinstance(value, str) or not value.strip():
        raise BadRequest(f"{key} is required")
    text = value.strip()
    if len(text) > MAX_FARM_CODE_LEN:
        raise BadRequest(f"{key} must be at most {MAX_FARM_CODE_LEN} characters")
    if not _FARM_CODE_RE.match(text):
        raise BadRequest(f"{key} may only contain letters, digits, '.', '_' or '-'")
    return text


def member_id_for(farm_code: str, user: str) -> str:
    """Stable id for a member row: ``<farm_code>:<user>`` (hashed if too long)."""
    raw = f"{farm_code}:{user}"
    if len(raw) <= MAX_RECORD_ID_LEN and _RECORD_ID_RE.match(raw):
        return raw
    digest = hashlib.sha1(user.encode("utf-8")).hexdigest()[:16]
    candidate = f"{farm_code}:{digest}"
    if len(candidate) <= MAX_RECORD_ID_LEN and _RECORD_ID_RE.match(candidate):
        return candidate
    return hashlib.sha1(raw.encode("utf-8")).hexdigest()[:32]


# ---------------------------------------------------------------------------
# Payload normalization
# ---------------------------------------------------------------------------


def _apply_entity_rules(entity: str, payload: dict[str, Any]) -> None:
    """Cross-field / business rules that the contract states explicitly."""
    if entity == "livestock":
        count = payload["count"]
        if payload["is_individual"]:
            if count not in (0, 1):
                raise RecordInvalid("count must be 0 or 1 for an individual animal")
        elif count < 0:
            raise RecordInvalid("count cannot be negative")
    elif entity == "livestock_event":
        count = payload["count"]
        event_type = payload["type"]
        if event_type != "Adjustment" and count <= 0:
            raise RecordInvalid(f"count must be a positive integer for {event_type}")
        if event_type == "Adjustment" and count == 0:
            raise RecordInvalid("count cannot be 0 for an Adjustment")
    elif entity == "feeding":
        if payload["qty"] <= 0:
            raise RecordInvalid("qty must be greater than 0")
    elif entity == "operation":
        repeat_days = payload["repeat_days"]
        if repeat_days is not None and repeat_days < 0:
            raise RecordInvalid("repeat_days cannot be negative")
    elif entity == "sample":
        if payload["type"] == "Weigh-in":
            if payload["avg_weight"] is None:
                raise RecordInvalid("avg_weight is required for a Weigh-in sample")
            if payload["avg_weight"] <= 0:
                raise RecordInvalid("avg_weight must be greater than 0 for a Weigh-in sample")
            if payload["sample_count"] <= 0:
                raise RecordInvalid("sample_count must be greater than 0 for a Weigh-in sample")
        else:
            description = payload["description"]
            if description is None or not str(description).strip():
                raise RecordInvalid(f"description is required for a {payload['type']} sample")


def normalize_entity_payload(
    entity: str,
    raw: Any,
    *,
    record_id: str,
    farm_id: str,
    updated_at: int,
) -> dict[str, Any]:
    """Validate + normalize a non-farm entity payload into the exact contract shape."""
    if entity not in ENTITIES or entity in ("farm", "member"):
        raise RecordInvalid(f"Unknown entity: {entity}")
    if not isinstance(raw, dict):
        raise RecordInvalid("payload must be a JSON object")

    spec = ENTITIES[entity]
    payload: dict[str, Any] = {}
    for f in spec.fields:
        if f.kind == "server":
            if f.key == "id":
                given = raw.get("id", _MISSING)
                if given is not _MISSING and given is not None and given != record_id:
                    raise RecordInvalid("payload.id does not match record_id")
                payload["id"] = record_id
            elif f.key == "farm_id":
                given = raw.get("farm_id", _MISSING)
                if given is not _MISSING and given is not None and given != farm_id:
                    raise RecordInvalid("payload.farm_id does not match the farm")
                payload["farm_id"] = farm_id
            continue
        if f.kind == "timestamp":
            if f.key == "updated_at":
                payload["updated_at"] = updated_at
            else:  # created_at
                given = raw.get(f.key, _MISSING)
                if given is _MISSING or given is None:
                    payload[f.key] = updated_at
                else:
                    payload[f.key] = _coerce_timestamp(given, f.key)
            continue
        payload[f.key] = _normalize_value(f, raw.get(f.key, _MISSING))

    _apply_entity_rules(entity, payload)
    _ensure_payload_size(payload)
    return payload


def normalize_farm_payload(
    raw: Any,
    *,
    record_id: str,
    farm_code_param: str,
    updated_at: int,
    user_display: str = "",
    existing: Mapping[str, Any] | None = None,
) -> dict[str, Any]:
    """Validate + normalize a farm payload.

    ``existing`` is the stored canonical payload when the farm already exists.
    The farm code is immutable once created; ``created_at`` is preserved.
    """
    if not isinstance(raw, dict):
        raise RecordInvalid("payload must be a JSON object")

    existing_payload = dict(existing or {})
    payload: dict[str, Any] = {}
    for f in FARM_FIELDS:
        if f.kind == "server":
            if f.key == "id":
                given = raw.get("id", _MISSING)
                if given is not _MISSING and given is not None and given != record_id:
                    raise RecordInvalid("payload.id does not match record_id")
                payload["id"] = record_id
            continue
        if f.key == "code":
            given = raw.get("code", _MISSING)
            if given is _MISSING or given is None or (isinstance(given, str) and not given.strip()):
                given = existing_payload.get("code") or farm_code_param
            code = _coerce_str(given, f)
            code = (code or "").strip()
            if not code or not _FARM_CODE_RE.match(code) or len(code) > MAX_FARM_CODE_LEN:
                raise RecordInvalid(
                    f"code must be 1-{MAX_FARM_CODE_LEN} characters of letters, digits, '.', '_' or '-'"
                )
            if existing_payload:
                stored_code = existing_payload.get("code") or ""
                if code.lower() != stored_code.lower():
                    raise RecordInvalid("farm code cannot be changed")
                code = stored_code
            elif code.lower() != farm_code_param.lower():
                raise RecordInvalid("payload.code does not match farm_code")
            payload["code"] = code
        elif f.key == "created_at":
            given = raw.get("created_at", _MISSING)
            if existing_payload.get("created_at") not in (None, ""):
                payload["created_at"] = _coerce_timestamp(existing_payload["created_at"], "created_at")
            elif given is _MISSING or given is None:
                payload["created_at"] = updated_at
            else:
                payload["created_at"] = _coerce_timestamp(given, "created_at")
        elif f.key == "updated_at":
            payload["updated_at"] = updated_at
        elif f.key == "owner_name":
            given = raw.get("owner_name", _MISSING)
            if given is _MISSING or given is None or (isinstance(given, str) and not given.strip()):
                fallback = existing_payload.get("owner_name") or user_display or ""
                payload["owner_name"] = fallback
            else:
                payload["owner_name"] = _normalize_value(f, given)
        else:
            payload[f.key] = _normalize_value(f, raw.get(f.key, _MISSING))

    _ensure_payload_size(payload)
    return payload


def _ensure_payload_size(payload: Mapping[str, Any]) -> None:
    try:
        encoded = json.dumps(payload, ensure_ascii=False, separators=(",", ":"))
    except (TypeError, ValueError):
        raise RecordInvalid("payload is not JSON-serializable") from None
    if len(encoded.encode("utf-8")) > MAX_PAYLOAD_BYTES:
        raise RecordInvalid("payload is too large")


def columns_from_payload(entity: str, payload: Mapping[str, Any]) -> dict[str, Any]:
    """Map a canonical payload to Frappe column values (JSON arrays as text)."""
    spec = ENTITIES[entity]
    columns: dict[str, Any] = {}
    for f in spec.fields:
        if f.kind == "server":
            if f.key == "id":
                columns[f.column] = payload.get("id")
            elif f.key == "farm_id":
                columns[f.column] = payload.get("farm_id")
            continue
        value = payload.get(f.key)
        if f.kind == "json_array":
            columns[f.column] = json.dumps(value if isinstance(value, list) else [], ensure_ascii=False, separators=(",", ":"))
        elif f.kind == "date":
            columns[f.column] = value if value not in (None, "") else None
        else:
            columns[f.column] = value
    return columns


def _get_source(source: Any, column: str) -> Any:
    if isinstance(source, Mapping):
        return source.get(column)
    getter = getattr(source, "get", None)
    if callable(getter):
        try:
            return getter(column)
        except Exception:
            pass
    return getattr(source, column, None)


def payload_from_columns(entity: str, source: Any) -> dict[str, Any]:
    """Best-effort rebuild of a contract payload from DocType columns.

    Used only as a fallback when ``payload_json`` is missing/blank (for example
    a record typed directly into Desk), and by the controller when a Desk edit
    must refresh the stored payload.
    """
    spec = ENTITIES[entity]
    payload: dict[str, Any] = {}
    for f in spec.fields:
        raw = _get_source(source, f.column)
        if f.kind == "server":
            if f.key == "id":
                payload["id"] = raw if raw else _get_source(source, "name")
            elif f.key == "farm_id":
                payload["farm_id"] = raw
            continue
        if f.kind == "json_array":
            if isinstance(raw, str):
                try:
                    raw = json.loads(raw)
                except (TypeError, ValueError):
                    raw = []
            payload[f.key] = raw if isinstance(raw, list) else []
        elif f.kind == "bool":
            payload[f.key] = 1 if raw else 0
        elif f.kind == "int":
            if raw is None or raw == "":
                payload[f.key] = None if f.nullable else 0
            else:
                try:
                    payload[f.key] = int(raw)
                except (TypeError, ValueError):
                    payload[f.key] = None if f.nullable else 0
        elif f.kind == "float":
            if raw is None or raw == "":
                payload[f.key] = None if f.nullable else 0
            else:
                try:
                    payload[f.key] = float(raw)
                except (TypeError, ValueError):
                    payload[f.key] = None if f.nullable else 0
        elif f.kind == "date":
            if hasattr(raw, "isoformat"):
                raw = raw.isoformat()
            if raw is None:
                payload[f.key] = None if f.nullable else ""
            elif isinstance(raw, str) and raw == "":
                payload[f.key] = None if f.nullable else ""
            else:
                payload[f.key] = str(raw)
        elif f.kind in ("timestamp",):
            try:
                payload[f.key] = int(raw) if raw not in (None, "") else None
            except (TypeError, ValueError):
                payload[f.key] = raw
        elif f.kind == "enum":
            payload[f.key] = raw if raw is not None else ""
        else:  # str / text
            if raw is None:
                payload[f.key] = None if f.nullable else ""
            elif isinstance(raw, str):
                payload[f.key] = raw
            else:
                payload[f.key] = str(raw)
    return payload


def build_title(entity: str, payload: Mapping[str, Any]) -> str:
    """Short human-readable title for Desk list views (Data, max 140 chars)."""

    def s(key: str) -> str:
        value = payload.get(key)
        return "" if value is None else str(value).strip()

    def n(key: str) -> str:
        value = payload.get(key)
        if value is None:
            return ""
        if isinstance(value, bool):
            return "1" if value else "0"
        if isinstance(value, int):
            return str(value)
        if isinstance(value, float):
            if value.is_integer():
                return str(int(value))
            return ("%.4f" % value).rstrip("0").rstrip(".")
        return str(value)

    if entity == "farm":
        title = s("name") or s("code")
        if s("code") and s("name"):
            title = f"{s('name')} ({s('code')})"
    elif entity == "member":
        title = s("display_name") or s("user")
        if s("role"):
            title += f" · {s('role')}"
        if not payload.get("active"):
            title += " (inactive)"
    elif entity == "item":
        title = s("name") or s("id")
        if s("unit"):
            title += f" · {s('unit')}"
    elif entity == "stock_move":
        delta = payload.get("delta")
        sign = ""
        if isinstance(delta, (int, float)) and not isinstance(delta, bool):
            sign = "+" if delta >= 0 else ""
        title = f"{sign}{n('delta')} {s('unit')} {s('item_name') or s('item_id')}".strip()
        title += f" · {s('reason')}" if s("reason") else ""
        title += f" · {s('date')}" if s("date") else ""
    elif entity == "livestock":
        title = s("name") or s("tag") or s("id")
        extra = s("species")
        if extra and extra.lower() != title.lower():
            title += f" · {extra}"
        if not payload.get("is_individual") and s("count"):
            title += f" ×{s('count')}"
    elif entity == "livestock_event":
        title = f"{s('type')} {n('count')}".strip()
        title += f" · {s('livestock_id') or s('species')}" if (s("livestock_id") or s("species")) else ""
        title += f" · {s('date')}" if s("date") else ""
    elif entity == "ration":
        title = s("name") or s("id")
        if s("output_item_name") or s("output_item_id"):
            title += f" → {s('output_item_name') or s('output_item_id')}"
    elif entity == "mix_batch":
        title = f"{s('output_item_name') or s('output_item_id')} {n('output_qty')} {s('output_unit')}".strip()
        if s("ration_name"):
            title += f" · {s('ration_name')}"
        if s("date"):
            title += f" · {s('date')}"
    elif entity == "feeding":
        title = f"{s('feed_item_name') or s('feed_item_id')} {n('qty')} {s('unit')}".strip()
        if s("meal"):
            title += f" · {s('meal')}"
        if s("livestock_name") or s("livestock_id"):
            title += f" · {s('livestock_name') or s('livestock_id')}"
        if s("date"):
            title += f" · {s('date')}"
    elif entity == "operation":
        title = f"{s('activity') or s('template_key') or s('id')} · {s('status')}"
        if s("date"):
            title += f" · {s('date')}"
        if s("scope_label"):
            title += f" · {s('scope_label')}"
    elif entity == "treatment":
        title = f"{s('medicine_name') or s('medicine_item_id')} · {s('scope_label') or s('livestock_id')}".strip(" ·")
        if s("date"):
            title += f" · {s('date')}"
    elif entity == "sample":
        title = f"{s('type')} · {s('scope_label') or s('livestock_id')}".strip(" ·")
        if s("avg_weight"):
            title += f" · {n('avg_weight')} kg"
        if s("date"):
            title += f" · {s('date')}"
    else:
        title = s("id")
    title = title.strip(" ·")
    if len(title) > MAX_DATA_LEN:
        title = title[: MAX_DATA_LEN - 1] + "…"
    return title


# ---------------------------------------------------------------------------
# Argument parsing (robust to form-encoded JSON strings and double encoding)
# ---------------------------------------------------------------------------


def parse_json_text(raw: Any, field: str = "value", max_depth: int = 3) -> Any:
    """Parse a value that may be a JSON string, a double-encoded string, bytes, or already decoded."""
    value = raw
    depth = 0
    while isinstance(value, (bytes, bytearray)):
        try:
            value = value.decode("utf-8-sig")
        except UnicodeDecodeError:
            raise BadRequest(f"{field} is not valid UTF-8") from None
    while isinstance(value, str) and depth < max_depth:
        text = value.strip()
        if text.startswith("\ufeff"):
            text = text.lstrip("\ufeff").strip()
        if not text:
            break
        try:
            decoded = json.loads(text)
        except ValueError:
            break
        if isinstance(decoded, str):
            value = decoded
            depth += 1
            continue
        return decoded
    return value


def _decode_string_arg(raw: Any, field: str) -> Any:
    if isinstance(raw, (bytes, bytearray)):
        try:
            raw = raw.decode("utf-8-sig")
        except UnicodeDecodeError:
            raise BadRequest(f"{field} is not valid UTF-8") from None
    if isinstance(raw, str):
        text = raw.strip().lstrip("\ufeff").strip()
        if text.startswith('"') and text.endswith('"'):
            try:
                decoded = json.loads(text)
            except ValueError:
                return text
            if isinstance(decoded, str):
                return decoded
        return text
    return raw


def parse_records_arg(raw: Any) -> list[Any]:
    """Parse the ``records`` argument of ``sync_push`` into a list."""
    if raw is None:
        raise BadRequest("records is required and must be a JSON array of record objects")
    if isinstance(raw, (bytes, bytearray)):
        return parse_records_arg(parse_json_text(raw, "records"))
    if isinstance(raw, str):
        text = raw.strip().lstrip("\ufeff").strip()
        if not text:
            raise BadRequest("records is required and must be a JSON array of record objects")
        value: Any = parse_json_text(raw, "records")
        if isinstance(value, str):
            raise BadRequest("records must be a JSON array of record objects")
    else:
        value = raw
    if not isinstance(value, list):
        raise BadRequest("records must be a JSON array of record objects")
    return value


def parse_farm_code_arg(raw: Any, field: str = "farm_code") -> str:
    value = _decode_string_arg(raw, field)
    if value is None:
        raise BadRequest(f"{field} is required")
    return validate_farm_code(value, field)


def parse_plain_string_arg(raw: Any, field: str) -> str:
    """Parse a simple string argument (e.g. join code, user email, role)."""
    value = _decode_string_arg(raw, field)
    if value is None or not isinstance(value, str) or not value.strip():
        raise BadRequest(f"{field} is required")
    return value.strip()


def parse_envelope(record: Any) -> tuple[str, str, dict[str, Any], int]:
    """Validate the record envelope and return ``(entity, record_id, payload, updated_at)``."""
    if not isinstance(record, dict):
        raise RecordInvalid("record must be a JSON object")
    entity = record.get("entity")
    if not isinstance(entity, str) or not entity.strip():
        raise RecordInvalid("entity is required")
    entity = entity.strip()
    record_id = validate_record_id(record.get("record_id"))
    payload = record.get("payload")
    if not isinstance(payload, dict):
        raise RecordInvalid("payload must be a JSON object")
    updated_at_raw = record.get("updated_at", _MISSING)
    if updated_at_raw is _MISSING:
        raise RecordInvalid("updated_at is required")
    updated_at = _coerce_timestamp(updated_at_raw, "updated_at")
    return entity, record_id, payload, updated_at


def envelope_identity(record: Any) -> tuple[str, str]:
    """Best-effort ``(entity, record_id)`` strings for error results."""
    if not isinstance(record, dict):
        return "", ""
    entity = record.get("entity")
    record_id = record.get("record_id")
    return (
        entity if isinstance(entity, str) else "",
        record_id if isinstance(record_id, str) else "",
    )
