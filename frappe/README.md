# Farma — Frappe v16 backend app

Offline-first piggery / farm management backend for the **Farma** Android app.
The phone is the source of truth for what the user just recorded; this Frappe
custom app stores, reports and (optionally) mirrors that data. It works with no
server on the phone and exposes a small token-authenticated sync API.

- **App name:** `farma` (Frappe module `Farma`)
- **Version:** `0.1.0`
- **Framework:** Frappe v16 (requires Python 3.14, MariaDB 10.6+/11.x, Redis; verified on Frappe **16.69.1** / MariaDB 11.8)
- **License:** GPL-3.0-only (see [LICENSE](LICENSE); the repository root also carries the same GPL-3.0 LICENSE)
- **Sync contract:** [`docs/SYNC_CONTRACT.md`](../docs/SYNC_CONTRACT.md) in the monorepo (unchanged by this app)

> **Monorepo note.** The installable Frappe app is the `frappe/` directory of the
> `dawoodjee/farma` repository. It is a complete app repo root (pyproject,
> hooks, modules, DocTypes, tests), so `bench get-app` should be pointed at *this
> directory*, not at the monorepo root. See [Install](#install).

---

## Contents

1. [Architecture](#architecture)
2. [Repository layout](#repository-layout)
3. [Install](#install)
4. [Users, API keys and roles](#users-api-keys-and-roles)
5. [Farma Settings (all configuration lives here)](#farma-settings-all-configuration-lives-here)
6. [API reference](#api-reference)
7. [Data model and DocTypes (Desk)](#data-model-and-doctypes-desk)
8. [Optional ERPNext v16 bridge](#optional-erpnext-v16-bridge)
9. [Testing](#testing)
10. [Verification status](#verification-status)
11. [Troubleshooting](#troubleshooting)
12. [Notes for client developers](#notes-for-client-developers)

---

## Architecture

```
Android app ──HTTPS token auth──▶ /api/method/farma.api.*
                                     │
                                farma/api.py            thin whitelisted wrappers, error mapping,
                                     │                  post-commit ERPNext hook
                                farma/sync_engine.py    ALL contract semantics (pure Python):
                                     │                  membership, LWW, append-only moves, join,
                                     │                  batch cap, per-record validation results
                     ┌───────────────┴────────────────┐
              farma/sync_schema.py            farma/sync_repository.py
              contract payload shape,          Frappe ORM adapter: DocType columns +
              validation/defaults,             canonical payload_json, savepoints, SQL reads
              title building (pure Python)
                                     │
                                farma/erpnext_bridge.py   optional, best-effort ERPNext mirroring
                                     │
                       14 DocTypes (Farma Farm, Farma Member, Farma Item, …)
```

Design choices that matter:

- **The contract lives in pure Python.** `farma/sync_engine.py` and
  `farma/sync_schema.py` have no Frappe imports, so every sync rule is
  unit-tested without a site (`farma/tests/test_sync_engine.py`, 92 tests).
  `farma/sync_repository.py` is a thin storage adapter; `farma/api.py` only maps
  arguments/errors and wires the optional ERPNext hook.
- **Every synced record stores two things:** explicit columns mirroring every
  contract field (for Desk list/report views and LWW timestamps) **and** a
  canonical `payload_json` blob. `sync_pull` returns `payload_json`, so the
  payload shape is exact — nulls vs blanks, int vs float, and
  `components_json` arrays survive the round trip. If a row is created/edited
  directly in Desk, the controller rebuilds `payload_json` from the columns and
  bumps `updated_at` so phones pull the change.
- **The client `record_id` is the Frappe document name** (`autoname =
  field:record_id`). That makes upserts idempotent and cheap, and lets
  `farm.id` double as the `farm_id` foreign key. A `record_id` collision across
  farms is rejected (`reason: invalid`) instead of overwriting another farm's
  data.
- **Membership is per farm**, stored in `Farma Member`
  (`<farm_code>:<user>` or a stable hashed id when the e-mail contains `@`),
  not in global Frappe roles. Every pull/push/management call resolves the
  caller's active membership row; a member of farm A can never read or write
  farm B.
- **The farm record goes first on the first push.** If the farm code does not
  exist, the first record must be the farm; the server creates the farm and the
  caller's `Owner` membership in one transaction. If the farm exists, the caller
  must already be an active member (`403` otherwise). The server also accepts a
  later push that omits the farm record (the Android client pushes the farm
  record in its own request first, then dirty batches) — see
  [Notes for client developers](#notes-for-client-developers).
- **LWW is by the envelope `updated_at`** (epoch ms, `Long Int` column).
  Incoming `>= stored` is accepted; incoming `< stored` is rejected with
  `reason: "newer_on_server"`. `stock_move` is append-only: an existing id is an
  accepted no-op with `reason: "duplicate"` and is never overwritten.
- **Per-record isolation.** Each record write runs in a DB savepoint; a
  validation error (`invalid`) or unexpected DB error (`error`) is returned for
  that record only, and the rest of the batch continues. Accepted records are
  committed (`frappe.db.commit()`) before the response is returned.
- **Errors are Frappe-native.** Permission problems are `PermissionError`
  (403), unknown farms/codes are `DoesNotExistError` (404), request/validation
  problems are `ValidationError` (417) with the message in `_server_messages` —
  exactly what the Android client's `serverMessage()` parser and Desk expect.

---

## Repository layout

```
frappe/                          ← app repo root (bench get-app / install source)
├── LICENSE                      GPL-3.0 text (copy of the repository root LICENSE)
├── README.md                    this file
├── VERIFICATION.md              what was actually run/verified, with results
├── pyproject.toml               flit build, version from farma/__init__.py, GPL-3.0-only
├── .gitignore
├── dev/
│   └── generate_doctypes.py     developer tool: regenerates DocType JSON + controllers from schema
└── farma/                       Python package (import path `farma`)
    ├── __init__.py              __version__ = "0.1.0"
    ├── hooks.py                 after_install / after_migrate (role creation); no required_apps
    ├── modules.txt              "Farma"
    ├── patches.txt              (empty pre/post model sync sections)
    ├── install.py               creates the Owner/Manager/Worker/Viewer roles (idempotent)
    ├── api.py                   whitelisted endpoints: ping, join_farm, sync_push, sync_pull,
    │                            set_member_role, remove_member, list_members, retry_bridge
    ├── sync_schema.py           pure: entity specs, validation/normalization, payload<->columns, titles
    ├── sync_engine.py           pure: sync semantics (membership, LWW, append-only, join, batch cap)
    ├── sync_repository.py       Frappe ORM/SQL adapter + savepoints
    ├── erpnext_bridge.py        optional ERPNext v16 mirroring (best effort, error recording)
    ├── farma/                   Frappe module "Farma"
    │   ├── .frappe              default-module marker (written by `bench new-app`)
    │   ├── controllers.py       shared Document controller (Desk edits bump updated_at/rebuild payload)
    │   └── doctype/
    │       ├── farma_farm/ farma_member/ farma_item/ farma_stock_move/
    │       ├── farma_livestock/ farma_livestock_event/ farma_ration/ farma_mix_batch/
    │       ├── farma_feeding/ farma_operation/ farma_treatment/ farma_sample/
    │       ├── farma_settings/          Single: ping metadata + ERPNext bridge switches
    │       └── farma_bridge_log/        audit rows for the optional ERPNext bridge
    └── tests/
        ├── test_sync_engine.py          pure-Python tests (92) — no site required
        ├── fixtures.py                  contract-shaped payloads shared by tests
        ├── in_memory_repository.py      in-memory repository + failure injection
        └── live_api_check.py            end-to-end HTTP checks against a running site (76 checks)
```

> `modules.txt` and `patches.txt` live at the **package root** (`farma/`), not
> inside the `farma/farma/` module folder — this is the Frappe v16 layout and
> is required for DocType discovery during install/migrate.

---

## Install

### Prerequisites

- A working **Frappe v16** bench with a site (Python 3.14, MariaDB 10.6+/11.x, Redis).
  Verified against Frappe 16.69.1 + MariaDB 11.8.
- The site is reachable over HTTPS (the Android app normalises the site URL
  without a trailing slash; HTTP is only acceptable for local testing).
- Optional: **ERPNext v16** on the same site if you want the ERPNext bridge
  (off by default; see [Optional ERPNext v16 bridge](#optional-erpnext-v16-bridge)).
- Node/Yarn are **not** needed for this app: it ships no Desk JS/CSS build
  (`bench get-app` / `install-app` will not run `yarn` for `farma`).

### Local / dev bench (verified)

The app is the `frappe/` directory. From the monorepo checkout:

```bash
# 1. Fetch the app into the bench. Because the app lives in the frappe/ subdirectory
#    of the monorepo, copy/clone it into apps/farma (see the note below).
cd ~/bench-casa                                  # your bench directory
git clone https://github.com/dawoodjee/farma /tmp/farma-src   # or: git -C /tmp/farma-src pull --ff-only
rm -rf apps/farma && cp -R /tmp/farma-src/frappe apps/farma

# 2. Install the Python package into the bench environment (editable).
bench pip install -e apps/farma                  # equivalently: env/bin/python -m pip install -e apps/farma

# 3. Register the app and install it on the site.
grep -qx farma sites/apps.txt || echo farma >> sites/apps.txt
bench --site farma.bantoo.app install-app farma

# 4. Always finish with migrate (idempotent; also syncs DocTypes if the site had
#    the app marked installed before its DocTypes were registered).
bench --site farma.bantoo.app migrate

# 5. Restart web/worker processes in production so the new module is loaded.
bench restart
```

For a local test bench:

```bash
bench --site farma.test install-app farma
bench --site farma.test migrate
```

**Why not `bench get-app https://github.com/dawoodjee/farma`?** `bench get-app`
clones a repository whose *root* is the app (it looks for `pyproject.toml` at the
root). In this monorepo the app root is the `frappe/` subdirectory, next to
`android/` and `web/`, so point the manual copy at `repo/frappe/` as shown
above. (If you mirror this app into a standalone repository, plain
`bench get-app <url>` works unchanged.)

**Fresh-install verification.** The manual steps above were verified on a clean
Frappe 16.69.1 bench (a brand-new site): plain `install-app farma` created all
14 Farma DocTypes and the four roles on its own. On the already-used test site,
where the app had been marked installed before its DocTypes were registered,
`bench migrate` completed the sync (14 DocTypes). Always run `migrate` after
installing or upgrading — it is idempotent and is the reliable repair step. See
[VERIFICATION.md](VERIFICATION.md).

After install, open the site and confirm:

```bash
bench --site farma.bantoo.app console
>>> frappe.db.count("DocType", {"module": "Farma"})          # 14
>>> frappe.db.get_all("Role", filters={"name": ["in", ["Owner","Manager","Worker","Viewer"]]}, pluck="name")
['Manager', 'Owner', 'Viewer', 'Worker']
```

### No bench config needed

Nothing has to be added to `site_config.json` or `common_site_config.json`.
Everything configurable lives in **Farma Settings** (Single DocType in Desk,
search "Farma Settings"). `site_config` keys are only an *optional* fallback for
release metadata (see below) — the app works without them.

### Upgrades

```bash
cd /tmp/farma-src && git pull --ff-only
rm -rf ~/bench-casa/apps/farma && cp -R /tmp/farma-src/frappe ~/bench-casa/apps/farma
cd ~/bench-casa
bench pip install -e apps/farma
bench --site farma.bantoo.app migrate
bench restart
```

---

## Users, API keys and roles

### Roles

The app creates four Frappe Role records on install/migrate:
**Owner, Manager, Worker, Viewer**. They are deliberately created with
**`desk_access = 0`** and no DocType permissions: Desk roles are global, while
Farma data is scoped *per farm*, so Desk-side role permissions cannot express
"member of farm A only" and would leak data across farms if granted. Therefore:

- **Authorization is by `Farma Member` rows**, resolved on every API call.
  The global Frappe role on a user is just a label; promote/demote users with
  `farma.api.set_member_role` (or by editing the `Farma Member` row in Desk).
- **Desk is for administrators** (System Manager / Administrator), who get full
  read/write/report access to all Farma DocTypes for back-office work. System
  Manager has no write/delete permission on `Farma Stock Move` (append-only).
  The controller additionally rejects edits to existing stock moves from any
  non-sync write path.
- An API user needs no Desk access at all. API token auth works for users with
  only a Farma role (verified live: the roles above have `desk_access = 0`).
- **Roles on the wire:** `Owner`, `Manager`, `Worker`, `Viewer`.
  - any active member: `sync_pull`, `list_members`, ordinary `sync_push` records;
  - `Owner` or `Manager`: change farm settings (farm record fields);
  - `Owner`: `set_member_role`, `remove_member`; the last active Owner can be
    neither demoted nor removed;
  - `Owner` or `Manager`: `retry_bridge`.
  - `Worker`/`Viewer` may still push records (the app enforces the UI); they
    cannot change farm settings. A Worker pushing the **unchanged** farm record
    (the client always sends it) is accepted; a changed one gets
    `reason: "forbidden"`.
- `member` is server-managed: pushing `entity: "member"` is rejected
  (`reason: "invalid"`, detail "server-managed").

### Creating an API key/secret for a user

**In Desk (recommended for the farm lead):**

1. Log in as System Manager → **Users** → **New User** (or open an existing user).
2. Enter e-mail, enable the user, assign the matching Farma role
   (e.g. `Owner` for the farm lead, `Worker` for staff) — the role is
   informational; membership is what grants farm access.
3. Save → **API Access** section → **Generate Keys**.
4. Copy the **API Secret immediately** — Frappe only shows it once. The API Key
   stays visible on the user form. (Re-generating invalidates the old secret.)

**Or from the bench console:**

```bash
bench --site farma.bantoo.app console
>>> user = frappe.get_doc("User", "grace@example.com")      # user must exist and be enabled
>>> user.api_key = frappe.generate_hash(length=15)
>>> plain_secret = frappe.generate_hash(length=15)           # save this somewhere safe NOW
>>> user.api_secret = plain_secret
>>> user.flags.ignore_permissions = True
>>> user.save(ignore_permissions=True)
>>> frappe.db.commit()
>>> print(user.api_key, plain_secret)
```

Frappe stores only a hash of the API secret; a saved `User.api_secret` field
reads back as `***`, so keep the plaintext from the moment you generate it.
Clients send it as:

```
Authorization: token <api_key>:<api_secret>
```

A user becomes a member of a farm in one of two ways:

- they created the farm on first push → they are its `Owner`;
- they call `farma.api.join_farm` with the farm's 8-character join code (shown in
  the Android app) → they become a `Worker` (or get their existing role back).

The Owner promotes them with `set_member_role` if they should be a Manager or
Viewer. The `Farma Member` row can also be edited in Desk by System Manager
(role/active/display name); Desk edits bump `updated_at` so phones pull the
change.

### HTTP examples

```bash
SITE=https://farma.bantoo.app
KEY=...; SECRET=...
CODE=ABC12345

# guest ping
curl -s "$SITE/api/method/farma.api.ping"

# join a farm (becomes Worker)
curl -s -X POST "$SITE/api/method/farma.api.join_farm" \
  -H "Authorization: token $KEY:$SECRET" \
  --data-urlencode "code=$CODE"

# push the farm record (first push creates the farm; caller becomes Owner)
curl -s -X POST "$SITE/api/method/farma.api.sync_push" \
  -H "Authorization: token $KEY:$SECRET" \
  --data-urlencode "farm_code=$CODE" \
  --data-urlencode 'records=[{"entity":"farm","record_id":"<farm-uuid>","payload":{...},"updated_at":1790000000000}]'

# pull the snapshot
curl -s -X POST "$SITE/api/method/farma.api.sync_pull" \
  -H "Authorization: token $KEY:$SECRET" --data-urlencode "farm_code=$CODE"
```

---

## Farma Settings (all configuration lives here)

Desk → search **"Farma Settings"** (Single DocType; only System Manager has
access). Fields:

| Field | Default | Purpose |
|---|---|---|
| `release_url` | *(blank)* | Returned by `ping` as `release_url`. Blank → Android uses its own default. |
| `apk_url` | *(blank)* | Returned by `ping` as `apk_url` (direct APK download). |
| `release_notes` | *(blank)* | Returned by `ping` as `release_notes`. |
| `erpnext_bridge_enabled` | **0 (off)** | Master switch for the optional ERPNext mirroring. |
| `erpnext_company` | *(blank)* | ERPNext Company for mirrored warehouses/stock entries. Blank → uses the only Company on the site; must be set if there are several. |
| `erpnext_item_group` | `Farma` | Item Group for mirrored items; created under "All Item Groups" if missing, falls back to `Products`/`Raw Material` if creation fails. |

`ping` precedence: Farma Settings value if non-blank, else the optional
`site_config` keys `farma_release_url`, `farma_apk_url`, `farma_release_notes`,
else `""`. `ping` never raises: if the settings table is unavailable it falls
back to blanks.

`Farma Settings` is read with `cache=False`, so changes apply to the next `ping`
immediately (verified live: setting `release_url`/`apk_url`/`release_notes` in
Farma Settings showed up in the guest `ping` response without a restart).

---

## API reference

Base URL: `{site_url}/api/method/farma.api.<method>` — site URL without a
trailing slash. Every call except `ping` needs the token header. POST bodies are
`application/x-www-form-urlencoded`; JSON values (`records`) are JSON strings.
Successful methods return `{"message": ...}`; errors are non-2xx with
`_server_messages` (the human message), `exc_type` and, where allowed, `exc`.
All arguments are parsed defensively (JSON-quoted strings, whitespace, BOM,
double-encoded `records`, bytes, already-decoded lists when called from Python).

### `ping` — `GET|POST`, guest allowed

Returns exactly:

```json
{"app": "farma", "version": "0.1.0", "release_url": "", "apk_url": "", "release_notes": ""}
```

### `join_farm` — POST, `code`

Adds the caller as a `Worker` member of the farm with this code (case-insensitive
lookup; the join code is shown in the app). Returns
`{"farm": {...}, "role": "Worker"|existing role, "members": [...]}`.
Unknown code → `404` with a clear message (`No farm exists with join code '…'`).
Existing active members keep their role; a previously removed member is
reactivated as `Worker` (same member row). Idempotent.

### `sync_push` — POST, `farm_code`, `records`

`records` is a JSON array of at most **100** envelopes:

```json
{"entity": "feeding", "record_id": "<uuid>", "payload": {...}, "updated_at": 1790000000000}
```

Semantics:

- If the farm does not exist, the **first record must be the farm**; the farm is
  created from its payload and the caller becomes `Owner`. Otherwise the request
  fails (`417`, "Send the farm record first…"). A farm code that already exists
  and belongs to someone else fails with `403` (never overwritten; the client
  treats that as a conflict and uses `join_farm`).
- Existing farm: the caller must be an active member (`403` otherwise).
- Farm record: may only be the first record of the batch. `code` is immutable;
  `record_id` must equal the existing farm id. LWW applies to the farm record
  too. Only `Owner`/`Manager` may change settings; a Worker/Viewer pushing a
  *different* farm payload gets `accepted: false, reason: "forbidden"`. A Worker
  pushing the unchanged farm record (normal client behaviour) is accepted.
- Mutable entities: accept when `updated_at >= stored`; otherwise
  `accepted: false, reason: "newer_on_server"`.
- `stock_move`: append-only; an existing `record_id` (same farm) returns
  `accepted: true, reason: "duplicate"` and is never overwritten. A stock move
  with an id that belongs to another farm is `invalid`.
- `member` cannot be pushed (`invalid`). Unknown entities are `invalid`.
- Validation failure → `accepted: false, reason: "invalid", detail: "…"`; other
  records continue. Unexpected server-side DB errors → `reason: "error"` with a
  generic detail (logged in Error Log); other records continue.
- Records are **committed before the response**. `server_time_ms` is the server
  clock in epoch ms.

Response (`results` in request order):

```json
{"results": [
  {"entity": "farm", "record_id": "…", "accepted": true},
  {"entity": "item", "record_id": "…", "accepted": false, "reason": "newer_on_server"},
  {"entity": "stock_move", "record_id": "…", "accepted": true, "reason": "duplicate"},
  {"entity": "item", "record_id": "…", "accepted": false, "reason": "invalid", "detail": "category must be one of: …"}
], "server_time_ms": 1790000000000}
```

`reason` values: `newer_on_server`, `duplicate`, `invalid` (contract), plus
`forbidden` (non-manager farm-settings change) and `error` (unexpected server
failure). Rejected results always carry a short `detail`. Accepted results carry
no `reason` except `duplicate`.

### `sync_pull` — POST, `farm_code`

Returns `{"farm": {...}, "role": "Owner|Manager|Worker|Viewer", "members": [...], "records": [...]}`.

- `farm`: canonical farm payload.
- `members`: all server-managed member rows for the farm, **including inactive
  rows** (`active: 0`) so the app can show removed members; `role` is the
  caller's role.
- `records`: all non-deleted records of the farm for the 10 sync entities
  (including archived items/livestock and every stock move), ordered by entity
  (contract order: item, stock_move, livestock, livestock_event, ration,
  mix_batch, feeding, operation, treatment, sample), then `updated_at`, `name`.
  Envelope: `{"entity", "record_id", "payload", "updated_at"}`; `payload` has
  exactly the contract keys in contract order, `payload.id == record_id`,
  `payload.farm_id == farm.id`, `payload.updated_at == updated_at`.
- Non-member → `403`; unknown farm → `404`.

### Management extensions (not required by the Android contract)

These are additive and do not change any contract endpoint. They can be used
from the Desk console, a portal, or `curl`.

| Method | Who | Params | Returns / notes |
|---|---|---|---|
| `set_member_role` | Owner | `farm_code`, `user` (e-mail), `role` | `{"member": {...}, "members": [...]}`. Role must be `Owner/Manager/Worker/Viewer`; target must be an active member; cannot demote the last active Owner; Owner may promote co-Owners or step down when another Owner exists. |
| `remove_member` | Owner | `farm_code`, `user` | `{"member": {...}, "members": [...]}`. Soft-removes (`active: 0`); cannot remove the last active Owner; the user loses pull/push access immediately and can rejoin via `join_farm` as Worker. |
| `list_members` | any active member | `farm_code` | `{"farm": ..., "role": caller role, "members": [...]}` (includes inactive rows). |
| `retry_bridge` | Owner/Manager | `farm_code` | Retries ERPNext mirroring for unmapped/failed items and stock moves; returns counts. `417` when the bridge is disabled or ERPNext is not installed. Requires bridge enabled. |

---

## Data model and DocTypes (Desk)

All synced DocTypes are named by the client `record_id` and carry a `title`
field (used as the Desk list title), a `record_id`, a `farm_id` link, a
`created_at`/`updated_at` (epoch ms, `Long Int`), bridge error columns, and a
hidden canonical `payload_json`. A few contract fields are renamed internally
because Frappe reserves `name`:

| Entity | DocType | Renamed field(s) |
|---|---|---|
| `farm` | `Farma Farm` | `name` → `farm_name` (`code` unique, case-insensitive lookups) |
| `member` | `Farma Member` | — (`id` is `<farm_code>:<user>` when name-safe, else `<farm_code>:<16-hex sha1>`; e-mails contain `@`, so normally hashed) |
| `item` | `Farma Item` | `name` → `item_name` |
| `stock_move` | `Farma Stock Move` | — (append-only; no write/delete for System Manager) |
| `livestock` | `Farma Livestock` | `name` → `livestock_name` |
| `livestock_event` | `Farma Livestock Event` | — |
| `ration` | `Farma Ration` | `name` → `ration_name` |
| `mix_batch` | `Farma Mix Batch` | — |
| `feeding` | `Farma Feeding` | — |
| `operation` | `Farma Operation` | — |
| `treatment` | `Farma Treatment` | — |
| `sample` | `Farma Sample` | — |
| — | `Farma Settings` | Single: ping metadata + ERPNext bridge switches |
| — | `Farma Bridge Log` | audit rows for the optional ERPNext bridge |

Other storage notes:

- `id` → column `record_id`; `farm_id` → Link to `Farma Farm` (its doc name is
  the farm id). Other contract ids (`item_id`, `livestock_id`, …) are `Data`
  columns, not Links: offline clients may push records in any order / across
  batch boundaries, and a strict Link would reject valid offline data. The
  denormalised names (`item_name`, `livestock_name`, …) make Desk lists readable.
- Dates are `Date` columns (strict `YYYY-MM-DD` validation, blank/null allowed
  where nullable); enums are `Select` columns with the contract values; booleans
  are `Check` (`0`/`1`); floats are stored with 9 decimals; `components_json` is
  `Long Text` internally and always returned as an array.
- `title` and the `payload_json` blob are maintained automatically for both
  sync writes and Desk edits. Desk edits bump `updated_at` to "now" so all
  phones pull the edited version; `created_at` is preserved. Editing an existing
  `Farma Stock Move` in Desk is refused (append an `Adjustment` move instead).
- Ids are validated as `[A-Za-z0-9][A-Za-z0-9_.:-]*`, max 140 chars (UUIDs and
  the Android id format pass; slashes/spaces/quotes are rejected). Farm codes:
  1–40 chars of letters, digits, `.`, `_`, `-`. Payload unknown keys are dropped;
  missing optional fields are defaulted; explicit `null`/`""` on nullable fields
  is preserved.
- **Validation rules** (all produce `reason: "invalid"` with a short `detail`):
  required identity/fields per entity; enum membership; strict `YYYY-MM-DD`
  dates; integer fields must be integral; booleans accept `0/1/true/false`;
  numeric strings are tolerated; `components_json` must be an array of objects;
  `qty > 0` for feeding; `avg_weight` (number > 0) and `sample_count > 0` for
  `Weigh-in` samples; `description` required for other sample types;
  livestock `count` 0/1 when `is_individual`, non-negative otherwise;
  livestock_event `count` positive except `Adjustment` (signed, non-zero);
  `repeat_days` non-negative when set; payload ≤ 1 MB. Server-side rules mirror
  only what the contract states — the server never blocks offline decisions like
  feeding more than stock on hand, negative derived stock, or archived records.

**Desk list views:** each DocType has a `title_field`, `in_list_view` columns,
standard filters (farm, category/reason/type/status/meal, archived, date) and
search fields. `Farma Farm`, `Farma Item`, `Farma Livestock`, `Farma Ration`
show their names; other lists use a readable title such as
`Grower Mash 0.5 Bag · Morning · Growers Pen A · 2026-12-04`.

**Regenerating DocTypes:** `python3 dev/generate_doctypes.py` (from `frappe/`)
rewrites the DocType JSON + controller skeletons from `farma/sync_schema.py`, so
the wire shape and columns cannot drift. Files are committed; the tool needs no
Frappe import.

---

## Optional ERPNext v16 bridge

**Status: disabled by default and best-effort.** It is designed so ERPNext can
never break sync. *Verified live:* enabling the bridge on a site **without**
ERPNext keeps `sync_push` fully working (records accepted, committed and
pullable) while recording the problem in `Farma Bridge Log`; `retry_bridge`
returns a clear `417`. *Not verified live:* the actual ERPNext Item / Warehouse /
Batch / Stock Entry writes, because the test bench did not have ERPNext
installed. The code was written against ERPNext v16 (`version-16`, e.g.
16.37.0) sources for Item, Warehouse, Batch, UOM, Item Group, Stock Entry and
Stock Entry Detail. Treat the mirroring path as best-effort until it has been
exercised on an ERPNext-enabled site (see [Verification status](#verification-status)).

### Enabling

1. Install ERPNext v16 on the same site and complete its setup (a Company must
   exist; its default stock accounts/settings should be configured).
2. Desk → **Farma Settings** → tick **Enable ERPNext Bridge**; optionally set
   **ERPNext Company** (required if the site has more than one Company) and
   **ERPNext Item Group** (default `Farma`). Save.
3. Recommended in ERPNext **Stock Settings**: allow negative stock (the bridge
   also sets `allow_negative_stock = 1` on each mirrored Item so Farma's
   offline-first "feed more than stock on hand" behaviour can be mirrored).
4. Push records (or call `farma.api.retry_bridge` for existing records).

No bench config files are involved.

### What gets mirrored

- **`Farma Farm`** → a Warehouse per farm, named `Farma <farm_code>`
  (company suffix added by ERPNext's naming), stored in
  `Farma Farm.erpnext_warehouse`. Ensured lazily by the first item/stock move.
- **`Farma Item`** → ERPNext **Item** with deterministic `item_code`
  `FARMA-<farm_code>-<record_id>` (truncated + hashed if > 140 chars), stored
  in `Farma Item.erpnext_item`. Created/updated idempotently
  (`item_name`, `description`, `disabled` from `archived`, `is_stock_item=1`,
  `allow_negative_stock=1`). UOM: uses an existing UOM case-insensitively or
  creates one from the item's `unit` (fallback `Nos`). Item Group: configured
  group, created under "All Item Groups" if missing (fallback `Products`).
  If the item has `batch_no`: sets `has_batch_no=1` (+ `has_expiry_date=1` when
  `expiry_date` is set) and ensures an ERPNext **Batch** with deterministic
  `batch_id` `<farm_code>-<batch_no>` (expiry date copied when present; hashed if
  > 140 chars).
- **`Farma Stock Move`** → a submitted ERPNext **Stock Entry**:
  - `delta > 0` → `Material Receipt` into the farm warehouse (`t_warehouse`);
  - `delta < 0` → `Material Issue` from the farm warehouse (`s_warehouse`), qty
    `abs(delta)`;
  - `delta == 0` → skipped (logged as skipped, no Stock Entry);
  - posting date = the move's `date` (`set_posting_time = 1`); company from
    Farma Settings / the only Company; batch-tracked items carry `batch_no` +
    `use_serial_batch_fields = 1` on the row; `remarks` = `Farma stock move
    <record_id>` (deterministic idempotency marker);
  - the Stock Entry name is stored in `Farma Stock Move.erpnext_stock_entry`.
  - If the referenced item was accepted while the bridge was off, the bridge
    mirrors the item first.
- Only **accepted, non-duplicate** items and stock moves are mirrored (`farm`
  updates only ensure the warehouse later; the other entities are not mirrored).

### Idempotency and error handling

- Bridge steps run **after** the sync commit, each inside a DB savepoint. A
  failing step is rolled back, the Farma record gets `erp_error`, and a
  `Farma Bridge Log` row records `status=Error` with the short error. Sync
  results are unaffected and committed.
- Re-running is safe: mirrored Items/Batches are looked up/updated; Stock Entries
  are skipped when `erpnext_stock_entry` exists **or** a submitted Stock Entry
  with the deterministic `remarks` marker already exists. `retry_bridge`
  processes only unmapped records and commits at the end.
- On success the log records `Success` rows (Item/Batch/Stock Entry; includes
  `item_unchanged` / `stock_entry_exists` style actions), and `erp_error` on the
  record is cleared.
- When the bridge is enabled but ERPNext is missing / not installed / broken, one
  `Farma Bridge Log` error ("ERPNext is not installed …") is written per push
  and sync still succeeds.

### Prerequisites / limitations (documented, not hidden)

- ERPNext v16 must be installed on the same site; `required_apps` is intentionally
  empty so `farma` installs standalone.
- A Company must exist. Finance/stock defaults come from ERPNext; if the
  company's stock accounts are not configured, Stock Entry submit may fail —
  that failure is recorded (`erp_error` + Bridge Log) and can be retried after
  fixing ERPNext.
- Stock Entry posting is subject to ERPNext rules: future-dated moves or
  unavailable batches/valuation settings can be rejected by ERPNext; such
  failures are recorded, never silently dropped.
- Negative stock: mirrored items get `allow_negative_stock = 1`; if the site's
  Stock Settings/valuation still reject an issue, the error is recorded and
  `retry_bridge` can be used after correcting settings.
- Warehouse naming uses the farm code; changing a farm code is not supported by
  the API (farm code is immutable).
- The Farma warehouse has no parent warehouse/account assigned explicitly
  (ERPNext defaults apply); with perpetual inventory enabled you may want to set
  its account or parent in ERPNext after creation.
- This bridge is **best-effort and not runtime-verified against ERPNext** in
  this environment.

### Auditing

`Farma Bridge Log` (Desk, System Manager) lists every mirror attempt:
`logged_at, farm_code, entity, record_id, action, status (Success/Error/Skipped),
erp_doctype, erp_name, error`. `Farma Item.erpnext_item`,
`Farma Stock Move.erpnext_stock_entry`, `Farma Farm.erpnext_warehouse` and the
`erp_error` fields show the current mapping state.

---

## Testing

### 1. Pure-Python sync tests — no site required (verified: 92 passed)

```bash
cd frappe
python3 -m unittest discover -s farma/tests -p 'test_sync_engine.py' -v
# or, from the repo root:
PYTHONPATH=. python3 -m unittest farma.tests.test_sync_engine
```

These run the real engine against `InMemoryRepository` and cover: farm
auto-creation + Owner membership, join/join-idempotency/reactivation, membership
enforcement and cross-farm isolation, record-id collision across farms, LWW
(newer/older/equal, envelope-authoritative timestamps), append-only stock moves
(duplicates, same-batch duplicates, tamper attempts, adjustments), invalid
envelopes/entities/fields/enums/dates/sample/livestock-event rules, tolerant
coercions and null preservation, `components_json` as array or JSON text, batch
cap 100/101, records argument variants (list, JSON string, BOM, double-encoded,
bytes, broken JSON), farm settings role rules (Owner/Manager/Worker), stale farm
records, farm code immutability, member management (promote/demote/last-owner
protection/soft-remove/rejoin), failure injection with per-record rollback and
batch continuation, farm creation races, and schema helpers (titles, column
round-trip).

### 2. Live HTTP checks against a running site (verified: 76 passed)

`farma/tests/live_api_check.py` is stdlib-only and uses the same transport as
the Android client. It creates a fresh farm with random ids each run (it leaves
that test farm on the site — use a throw-away site or delete the farm from Desk).

Create three users with API keys (one to own the test farm, one to join it, one
outsider), then:

```bash
cd frappe
FARMA_URL=http://127.0.0.1:8001 \
FARMA_OWNER_KEY=... FARMA_OWNER_SECRET=... FARMA_OWNER_USER=owner@example.com \
FARMA_WORKER_KEY=... FARMA_WORKER_SECRET=... FARMA_WORKER_USER=worker@example.com \
FARMA_OUTSIDER_KEY=... FARMA_OUTSIDER_SECRET=... FARMA_OUTSIDER_USER=outsider@example.com \
python3 farma/tests/live_api_check.py
```

(Or pass `--url`, `--owner-key`, `--owner-secret`, … as flags.)

It checks: guest ping shape; auth requirement; unknown join code (404); first
push creates the farm + Owner; contract-exact farm and all 10 entity payloads
(keys, order, values, nulls, arrays, titles); LWW older/newer/equal; stock move
duplicate no-op + never overwritten + new append; invalid record handling with
batch continuation; unknown entity; server-managed member; 101 rejected / 100
accepted; double-encoded and malformed `records`; unknown-farm push; join
(lowercase code) + idempotency; Worker pull; non-member 403 for pull/push;
isolation of a second farm (read/write/hijack); Worker cannot change farm
settings but can push ordinary records; unchanged farm record accepted;
`list_members`; Owner-only role management; Manager farm edits; last-Owner
protection; remove → 403 → rejoin; `retry_bridge` gating.

### 3. Static checks (verified)

```bash
cd frappe
find farma dev -name '*.py' -not -path '*/__pycache__/*' -print0 | xargs -0 python3 -m py_compile   # OK
python3 - <<'PY'
import glob, json
files = sorted(glob.glob('farma/farma/doctype/*/*.json'))
for path in files:
    doc = json.load(open(path))
    assert doc['doctype'] == 'DocType'
    assert doc['field_order'] == [f['fieldname'] for f in doc['fields']], path
    names = [f['fieldname'] for f in doc['fields']]
    assert len(names) == len(set(names)), path
print('OK:', len(files), 'DocType JSON files valid')
PY
```

### 4. Live Frappe checks performed in this environment

See [VERIFICATION.md](VERIFICATION.md) for the exact environment, commands and
results, including Desk-edit behaviour, append-only enforcement, permissions,
ping settings, and bridge-disabled / ERPNext-missing behaviour.

---

## Verification status

**Verified live** on a local bench: Frappe **16.69.1** (Python 3.14.7),
MariaDB **11.8.9**, Redis; site `farma.test`, installed via `install-app farma`
+ `migrate`; app version 0.1.0.

- App installs and migrates: 14 DocTypes, 13 tables, 4 roles, module definition;
  `bench migrate` is idempotent; `install-app` verified both on the existing
  site and on a fresh second site (see VERIFICATION.md).
- 92 pure-Python unit tests pass.
- 76 live HTTP checks pass (list above), including every contract endpoint,
  auth/membership, LWW, append-only stock moves, 100/101 batch boundary,
  double-encoded JSON, and error payloads in the format the Android client
  parses (`_server_messages`, `exc_type`).
- Desk-side edit of an item bumps `updated_at` and rebuilds the payload/title;
  the pulled snapshot reflects the edit while `created_at` is preserved.
- Editing an existing stock move is refused (append-only); System Manager lacks
  write/delete permission on Farma Stock Move; Desk-less API users can call the
  API but have no Desk read permission.
- Guest `ping` works with no auth; Farma Settings release fields are returned
  immediately; API key/secret token auth works for users whose only role is a
  desk-less Farma role.
- Bridge enabled while ERPNext is **not** installed: `sync_push` still returns
  200 with records accepted/committed/pullable; `Farma Bridge Log` records the
  error; `retry_bridge` returns a clear `417`; Worker gets `403`.
- `bench --site farma.test migrate` after install is clean.

**Not verified live** (state honestly, do not assume):

- **ERPNext mirroring itself** (Item/Warehouse/Batch/Stock Entry creation and
  submit, batch rows, retry flow): ERPNext was not installed on the test bench.
  Only the "enabled but ERPNext missing" degradation path was exercised live.
- **The remote `dev` host / `~/bench-casa` / farma.bantoo.app**: not reachable
  from this environment (the local `~/bench-casa` directory is empty; the public
  site currently answers `ping` with "App farma is not installed"). Install
  steps for that host are documented above but were not executed there.
- **A real Android device syncing against this site** — Android build/run is the
  Android workstream; the server was exercised with the same form-encoded
  token-auth transport and JSON shapes the Android client uses.
- **Frappe versions other than 16.69.1** (v16 is the target; 16.x APIs used are
  stable within v16), other databases (PostgreSQL), multi-worker concurrency
  (the create race is covered by unit tests with a simulated race), and
  `bench run-tests` (the pure suite + HTTP checks are the tested paths).
- Production hardening: rate limiting, HTTPS termination, backups and log
  rotation are site/bench operations, not shipped by this app.

---

## Troubleshooting

**`install-app farma` says "App farma already installed" but Farma DocTypes are
missing.** Run `bench --site <site> migrate` — it syncs DocTypes of every
installed app (verified: this repaired the state left by an earlier misplaced
`modules.txt`). If you copied the app by hand after changing `modules.txt`/
`patches.txt`, make sure they are at `apps/farma/farma/modules.txt` and
`apps/farma/farma/patches.txt` (package root), then re-run `migrate`.

**`ModuleNotFoundError: No module named 'farma'` during install.** The package
was not installed into the bench environment: run
`bench pip install -e apps/farma` (or `env/bin/python -m pip install -e apps/farma`),
then `bench --site <site> migrate`.

**`bench get-app https://github.com/dawoodjee/farma` fails / installs the wrong
directory.** The monorepo root is not the app root; use the copy steps in
[Install](#install) (clone the monorepo, copy `frappe/` to `apps/farma`).

**401 AuthenticationError from the API.** Check: the header is exactly
`Authorization: token <api_key>:<api_secret>` (no `Bearer`, no quotes); the user
is enabled; you copied the API **secret** in plaintext at generation time (the
`api_secret` field reads back as `***`, and re-generating keys invalidates the
old secret); the site URL has no trailing slash (the app normalises it, curl
doesn't). A user with only desk-less Farma roles works — desk access is not
required.

**403 PermissionError / "Permission denied…" in the app.** The authenticated
user is not an active member of that farm. Have the farm lead share the join
code and use *Join farm* in the app (or call `join_farm`); ask them to check
the member is `active` and not removed. A removed user loses pull/push access
immediately. For management calls (`set_member_role`, `remove_member`,
`retry_bridge`) the caller must be Owner (management) / Owner or Manager
(bridge retry).

**Join code not found (404).** Codes are case-insensitive; check for typos and
that the farm was actually created on the server (a standalone phone farm only
exists on the server after its first successful sync push). The server never
creates a farm from `join_farm`; if the farm code already exists and you are not
a member, the app should use *Join farm* rather than pushing a local farm with
the same code.

**A record comes back `accepted: false`.** Read `detail`:
- `newer_on_server` → the server has a newer version; the app pulls and merges
  it (normal LWW, not an error).
- `invalid` → the payload failed validation; `detail` names the field. Typical
  causes: malformed date (must be `YYYY-MM-DD`), enum value outside the
  contract, `qty <= 0` on feeding, Weigh-in missing `avg_weight`/`sample_count`,
  `description` empty for non-weigh-in samples, missing required field
  (`item_id`, `date`, `meal`, `type`, …), `record_id` containing spaces/slashes,
  or a `record_id` already owned by another farm.
- `forbidden` → a Worker/Viewer tried to change farm settings; only Owner or
  Manager may.
- `error` → unexpected server-side failure while saving that record; it was
  rolled back and logged in **Error Log**; retry the push.
- `duplicate` → stock move already exists (accepted no-op; the server copy is
  authoritative and never overwritten).

**A batch is rejected with "Too many records…"** — max 100 record envelopes per
`sync_push` call (the farm record counts if included). The Android client
chunks dirty rows at 100 and sends the farm record in its own request.

**"Farm '…' does not exist. Send the farm record first"** — no farm exists for
that code and the first record of the batch wasn't the farm. On a first sync the
farm record must be first. If the farm exists, a batch without the farm record
is accepted (that is how the Android client pushes dirty rows).

**`ping` is reachable but has empty release fields.** Fill `release_url`,
`apk_url`, `release_notes` in **Farma Settings** (or optionally define
`farma_release_url`, `farma_apk_url`, `farma_release_notes` in `site_config`).
Blank is valid: the app falls back to its built-in defaults.

**ERPNext bridge errors.** Check **Farma Bridge Log** and the record's
`erp_error` field. Common causes: ERPNext not installed / not enabled in Farma
Settings; no Company or several Companies without `erpnext_company` set; stock
accounts/valuation not configured in ERPNext; ERPNext rejected a future posting
date or a negative stock issue; warehouse/Item Group/UOM creation failed. Fix
the ERPNext side and call `retry_bridge` as Owner/Manager (idempotent). Sync for
Farma itself is unaffected by bridge errors.

**Desk list looks empty / cannot see farm records.** Farma DocTypes are
readable in Desk by **System Manager / Administrator** only (by design, per-farm
scoping is enforced in the API). Assign System Manager to the back-office user,
or use the API/portal with farm membership.

**CORS / browser portal.** The sync API is built for the native Android app;
Frappe's default CORS rules apply. A browser-based portal on a different origin
needs the usual Frappe CORS configuration or should be served behind the same
site/proxy. No CORS headers are added by this app.

**Date/timezone.** `created_at`/`updated_at` are UTC epoch milliseconds;
`date`-style fields are local farm dates (`YYYY-MM-DD`) stored as-is. The server
does not shift them.

**Site URL / HTTPS.** Use the site URL without trailing slash; HTTPS is strongly
recommended. For local HTTP testing use the bench dev server
(`bench serve --port 8001`) and point the app/`live_api_check.py` at
`http://127.0.0.1:8001`.

**`bench flow-server` warnings or `ps: Operation not permitted` in logs.** Not
related to Farma; that is the bench's optional flow server/process checks.

---

## Notes for client developers

The API contract is unchanged; these are observations from checking the Android
client in `android/` against the implementation, all handled without changing
the contract:

1. **Farm record placement.** The Android `SyncEngine` pushes the farm record in
   its own `sync_push` call first, then pushes dirty rows in batches of ≤100
   *without* the farm record. The contract says the farm record is always first
   in a batch. The server accepts both: on first push the farm record must be
   first; on an existing farm a batch without a farm record is processed
   normally. No client change needed.
2. **Join codes.** `FrappeClient.joinFarm` sends `code.trim().uppercase()`. The
   server matches farm codes case-insensitively and preserves the code exactly as
   created, so uppercase codes generated by the app and typed lowercase codes
   both work.
3. **Optional response fields.** The Android client reads optional `user` on
   `join_farm`/`sync_pull` and `version_code`/`update_manifest_url` on `ping`.
   This server returns only the contract fields (no `user`, no `version_code`),
   so those client fallbacks are used (`joined.user` blank → display name input /
   "Team member"; ping version string still drives the updater). Adding them
   would be an additive contract change; not done here to keep responses exact.
4. **Rejected `reason` values.** Android treats anything other than
   `newer_on_server` on a rejected farm record as invalid and shows `detail`.
   The server's `forbidden` (non-manager farm change) and `error` (unexpected DB
   failure) reasons therefore surface clearly in the app's sync message; the
   contract's `invalid` is used for every validation failure.
5. **Reading fields.** The Android codecs treat missing/`null`/`"None"` as blank
   and accept numbers as strings, so the canonical payloads (numbers as JSON
   numbers, nulls preserved, `components_json` as a JSON array) decode cleanly.
   `operation.scope_id`/dates may be sent as `""` or `null`; the server preserves
   whichever was sent (both decode to blank on the phone).
6. **Stock moves / adjustments.** The Android repository currently requires
   `count > 0` for every livestock event (including `Adjustment`), while the
   contract allows signed `Adjustment` counts. The server accepts both positive
   and negative `Adjustment` counts (and rejects zero); no server change needed.
   `stock_move` duplicates are always `accepted: true, reason: "duplicate"`, so
   the client's retry loop marks them synced and pulls the original.
7. **`retry_bridge` / `set_member_role` / `remove_member` / `list_members`**
   are server extensions for the Owner (and for a future portal); the Android
   app does not call them and needs no change.

---

## License

GPL-3.0-only. See [LICENSE](LICENSE) (identical to the repository root `LICENSE`).
