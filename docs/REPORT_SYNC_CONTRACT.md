# Farma v0.2 simple daily-report sync contract

This is the contract for the single-page Farma app. It replaces the multi-entity
sync for the simple app. The existing v0.1 endpoints and DocTypes must remain
working untouched.

The simple app is hosted-first: the default base URL is `https://farma.bantoo.app`
(self-hosters may override the server in the app). A farm is identified by a
high-entropy **farm key** shared by the team; the key is a capability (bearer
secret). No Frappe account, email, API key or API secret is needed in the simple app.

All endpoints are `POST {base}/api/method/farma.api.<method>`,
`application/x-www-form-urlencoded`, JSON values passed as JSON strings, and
successful Frappe responses use the usual `{"message": {...}}` envelope. The two
report endpoints are guest-accessible and authenticate by `farm_key`; they do not
use Frappe token auth.

## Farm key

Generated on the phone. Format:

```
FRM-XXXX-XXXX-XXXX
```

- Uppercase letters/digits only; alphabet excludes ambiguous `I`, `O`, `0`, `1`.
- Regex: `^FRM-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$`
- The app generates it with a cryptographically secure RNG (12 random characters
  from 32 symbols = 60 bits) and stores it with the farm profile.
- The server normalises by trimming and uppercasing. Invalid format is a validation
  error (not stored).
- Anyone holding the key can read and write that farm's reports. This is deliberate
  for a minimal hosted client; the app warns the owner to share it only with the
  team. There is no listing of farms by key and no anonymous cross-farm read.

A farm is auto-provisioned on the first valid save for an unknown farm key. No
separate registration endpoint is required.

## Report payload

The client sends a single JSON object:

```json
{
  "report_date": "2026-12-30",
  "farm_name": "Mwamba Piggery",
  "reporter_name": "Chanda",
  "livestock": [
    {"species": "Pig", "count": 649},
    {"species": "Goat", "count": 9}
  ],
  "events": {"births": 0, "mortality": 0, "sold": 0, "culled": 2},
  "feeds": [
    {"name": "Maize", "balance": 0, "used_today": 4},
    {"name": "No. 3", "balance": 0, "used_today": 30}
  ],
  "updated_at": 1798640000000
}
```

- `report_date`: `YYYY-MM-DD`, a real date, not more than 1 day after the server's
  current UTC date, and not before `2000-01-01`.
- `farm_name`: trimmed, 1–80 characters.
- `reporter_name`: trimmed, 0–80 characters (blank allowed).
- `livestock`: array of 1–50 unique species rows. `species` trimmed 1–40 chars;
  uniqueness is case-insensitive. `count` is a JSON integer 0–1,000,000.
- `events`: object with all four integer keys `births`, `mortality`, `sold`,
  `culled`, each 0–1,000,000.
- `feeds`: array of 1–50 unique feed rows. `name` trimmed 1–50 chars; uniqueness is
  case-insensitive. `balance` and `used_today` are JSON numbers 0–10,000,000 with at
  most 2 decimal places. Booleans, strings, nulls, NaN and infinities are invalid.
  (The app's steppers and validation keep the data non-negative; the server is the
  final authority.)
- `updated_at`: JSON integer epoch milliseconds >= 0. The server rejects a save
  older than the stored client timestamp for the same farm+date.
- JSON payload size cap: 64 KiB.

Extra top-level keys are ignored. Missing required objects/keys (except
`reporter_name`) are validation errors. Unknown extra keys inside row objects are
ignored.

### Validation result envelope

Domain validation is returned as HTTP 200 with a structured result, so the app can
show clear messages and keep working offline. Network/server-level failures may be
non-2xx or unparseable; the client treats them as transient sync errors.

## `POST farma.api.daily_report_save`

Form params:

- `farm_key` (required)
- `report` (required, JSON object encoded as a string)

Response `message` shapes:

Accepted (including idempotent resend with the same `updated_at`):

```json
{
  "accepted": true,
  "report": { "...canonical report..." },
  "server_time_ms": 1798640001234
}
```

Invalid input (nothing stored, farm not created):

```json
{
  "accepted": false,
  "reason": "invalid",
  "errors": [
    "feeds[1].used_today: must be a number between 0 and 10000000 with at most 2 decimal places",
    "livestock: at least one species row is required"
  ],
  "server_time_ms": 1798640001234
}
```

Stale write (a newer report already exists for this farm+date):

```json
{
  "accepted": false,
  "reason": "stale",
  "report": { "...current canonical report on server..." },
  "errors": [],
  "server_time_ms": 1798640001234
}
```

Invalid farm-key format uses the `invalid` shape with an error beginning
`farm_key:`. Domain errors must be human-readable and prefixed with the offending
path where practical. The server must never raise a raw validation exception for
these normal cases.

Semantics:

- Identity is (`farm_key`, `report_date`). There is one current report per day.
- On first valid save for an unknown farm key, create the farm from `farm_name`
  and `reporter_name` (Farma Farm record with code = farm_key, owner/lead name as
  available) and store the report. The key is the capability; no Frappe user is
  required or created for simple-app reporters.
- Compare the incoming `updated_at` with the stored client timestamp:
  - incoming < stored → `stale`, return stored canonical report; do not modify.
  - incoming >= stored → validate and store; equal is idempotent.
- `farm_name`/`reporter_name` are stored per report. If the farm name changes in a
  later report, that report's `farm_name` is canonical for it; server farm display
  data should not break lookups by key.
- Store the accepted validated report in Frappe so it is usable in Desk and by
  other server-side code; rejected reports must not be stored. Include a stable
  report id in the response.

### Canonical report (returned by save and pull)

```json
{
  "id": "FR-...",
  "farm_key": "FRM-ABCD-EFGH-JKLM",
  "report_date": "2026-12-30",
  "farm_name": "Mwamba Piggery",
  "reporter_name": "Chanda",
  "livestock": [{"species": "Pig", "count": 649}],
  "events": {"births": 0, "mortality": 0, "sold": 0, "culled": 2},
  "feeds": [{"name": "Maize", "balance": 0, "used_today": 4}],
  "totals": {
    "livestock": 649,
    "births": 0,
    "mortality": 0,
    "sold": 0,
    "culled": 2,
    "feed_used": 4,
    "feed_balance": 0
  },
  "updated_at": 1798640000000,
  "server_updated_at": 1798640001234,
  "validation": {"status": "valid", "version": 1, "validated_at": 1798640001234}
}
```

- `updated_at` is the client edit timestamp that won; `server_updated_at` and
  `validation.validated_at` are epoch milliseconds set by the server.
- Row order is the order supplied by the client.
- Totals are server-computed (not trusted from the client).
- `validation.status` is `"valid"` for stored reports.

## `POST farma.api.daily_report_pull`

Form params: `farm_key` (required).

Response `message`:

```json
{
  "found": true,
  "farm_key": "FRM-ABCD-EFGH-JKLM",
  "farm_name": "Mwamba Piggery",
  "reports": [ { "...canonical report..." } ],
  "server_time_ms": 1798640001234
}
```

- Reports are sorted by `report_date` ascending and include all stored reports for
  the farm (cap at 1000 most recent; the simple app needs the full set). Invalid
  farms/keys return `{"found": false, "reports": [], "error": "..."}` with HTTP 200.
- `farm_name` is the latest stored report's farm name, or the farm record's name.
- This is the read surface for further processing: a holder of the farm key can
  retrieve every validated daily report as structured JSON. The same data must
  also be visible/queryable in Frappe Desk as a normal DocType so server-side jobs
  and reports can use it without the mobile app.

## Frappe storage requirements

- Add structured storage (e.g. `Farma Daily Report` with child tables for
  livestock and feed rows) linked to the farm key. Reports must be listable and
  viewable in Desk; include totals, validation metadata, timestamps, farm name,
  reporter name, source and client id if useful.
- Child/field data should round-trip exactly to the canonical report shape.
- One record per farm key + report date (idempotent upsert).
- Keep all existing Farma DocTypes/endpoints and their behaviour unchanged.
- Bump the Farma app version to `0.2.0`; update the backend README with the new
  endpoints, DocType location, validation rules, security note, and migration
  steps. Tests must cover validation, upsert/stale/idempotency, auto-provision,
  pull/found/not-found, and the live HTTP paths on a bench if available.

## Non-goals for this contract

- No per-report deletion, version history, attachments/photos, roles or multi-user
  audit trail in the simple API. Farm key = shared team capability.
- Existing token-auth `/sync_push`/`/sync_pull`/`join_farm` endpoints remain for
  the v0.1 app and desk-managed teams; the simple app does not call them.
- No separate Frappe user is created for simple reporters. Desk access stays with
  administrators.
