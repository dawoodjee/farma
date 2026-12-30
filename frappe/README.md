# Farma — Frappe v16 backend app

Offline-first piggery / farm management backend for the **Farma** Android app.
The phone is the source of truth for what the user just recorded; this Frappe
custom app stores, reports and (optionally) mirrors that data. It works with no
server on the phone and exposes:

- the **v0.1** multi-entity sync API (`sync_push` / `sync_pull` / `join_farm`,
  token-authenticated, farm membership), and
- the **v0.2 simple daily-report API** (`daily_report_save` /
  `daily_report_pull`, **guest-accessible**, authenticated only by a
  high-entropy **farm key** capability, structured `Farma Daily Report` storage).

The v0.2 API is additive: all v0.1 endpoints, DocTypes, permissions and
behaviour are unchanged and still work.

- **App name:** `farma` (Frappe module `Farma`)
- **Version:** `0.2.0`
- **Framework:** Frappe v16 (requires Python 3.14, MariaDB 10.6+/11.x, Redis; verified on Frappe **16.69.1** / MariaDB 11.8)
- **License:** GPL-3.0-only (see [LICENSE](LICENSE); the repository root also carries the same GPL-3.0 LICENSE)
- **Contracts:** [`docs/REPORT_SYNC_CONTRACT.md`](../docs/REPORT_SYNC_CONTRACT.md) (v0.2 simple daily report) and [`docs/SYNC_CONTRACT.md`](../docs/SYNC_CONTRACT.md) (v0.1 multi-entity sync, unchanged)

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
7. [v0.2 simple daily-report API (farm-key capability)](#v02-simple-daily-report-api-farm-key-capability)
8. [Data model and DocTypes (Desk)](#data-model-and-doctypes-desk)
9. [Optional ERPNext v16 bridge](#optional-erpnext-v16-bridge)
10. [Testing](#testing)
11. [Verification status](#verification-status)
12. [Troubleshooting](#troubleshooting)
13. [Notes for client developers](#notes-for-client-developers)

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
                       17 DocTypes (14 v0.1 sync/settings + 3 v0.2 daily-report)
```

The v0.2 simple app has a parallel, much smaller path with **no token, no
Frappe user and no member row** — the farm key is the capability:

```
Farma simple app ──HTTPS form POST (farm_key + report JSON)──▶ /api/method/farma.api.*
                                     │
                                farma/api.py            daily_report_save / daily_report_pull
                                     │                  (@whitelist(allow_guest=True))
                                farma/report_engine.py  ALL v0.2 semantics (pure Python):
                                     │                  validate, auto-provision, upsert/stale/
                                     │                  idempotency, pull sorting/cap, rollback
                     ┌───────────────┴────────────────┐
              farma/report_schema.py          farma/report_repository.py
              validation, canonical shape,    Frappe storage adapter: Farma Daily Report +
              totals, report ids (pure)       child tables, Farma Farm auto-provision, SQL reads
                                     │
                       3 DocTypes: Farma Daily Report + Livestock/Feed child tables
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
- **The v0.2 report contract also lives in pure Python.**
  `farma/report_schema.py` (validation, canonical report shape, server-computed
  totals, deterministic report ids) and `farma/report_engine.py` (save/pull,
  auto-provision, stale/idempotency, rollback) have no Frappe imports and are
  unit-tested without a site (`farma/tests/test_daily_report.py`, 60 tests).
  `farma/report_repository.py` is the thin Frappe storage adapter.
- **v0.2 stores structured rows, not just a blob.** `Farma Daily Report` has
  typed columns for events, server-computed totals, client/server timestamps,
  validation metadata and source, plus `Farma Daily Report Livestock` /
  `Farma Daily Report Feed` child tables whose `idx` preserves the client's row
  order. `daily_report_pull` rebuilds the canonical report from those columns
  and child rows (so Desk edits and server-side jobs see the same data); a
  canonical `payload_json` snapshot is kept in sync as well.
- **v0.2 domain failures are HTTP 200 envelopes, not exceptions.** Invalid
  input, invalid farm keys and stale writes return the contract's structured
  `message` (`accepted: false`, `reason: invalid|stale`, `errors`, …) so the app
  can show clear messages and keep working offline. Only unexpected
  server/storage failures are non-2xx (treated as transient by the client).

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
    ├── __init__.py              __version__ = "0.2.0"
    ├── hooks.py                 after_install / after_migrate (role creation); no required_apps
    ├── modules.txt              "Farma"
    ├── patches.txt              (empty pre/post model sync sections)
    ├── install.py               creates the Owner/Manager/Worker/Viewer roles (idempotent)
    ├── api.py                   whitelisted endpoints: ping, daily_report_save, daily_report_pull,
    │                            join_farm, sync_push, sync_pull, set_member_role, remove_member,
    │                            list_members, retry_bridge
    ├── sync_schema.py           pure: entity specs, validation/normalization, payload<->columns, titles
    ├── sync_engine.py           pure: sync semantics (membership, LWW, append-only, join, batch cap)
    ├── sync_repository.py       Frappe ORM/SQL adapter + savepoints
    ├── report_schema.py         pure v0.2: farm-key format, report validation, canonical shape, totals, ids
    ├── report_engine.py         pure v0.2: save/pull semantics, auto-provision, stale/idempotency, rollback
    ├── report_repository.py     v0.2 Frappe adapter: Farma Daily Report + child tables, Farma Farm provisioning
    ├── erpnext_bridge.py        optional ERPNext v16 mirroring (best effort, error recording)
    ├── farma/                   Frappe module "Farma"
    │   ├── .frappe              default-module marker (written by `bench new-app`)
    │   ├── controllers.py       shared Document controller (Desk edits bump updated_at/rebuild payload)
    │   └── doctype/
    │       ├── farma_farm/ farma_member/ farma_item/ farma_stock_move/
    │       ├── farma_livestock/ farma_livestock_event/ farma_ration/ farma_mix_batch/
    │       ├── farma_feeding/ farma_operation/ farma_treatment/ farma_sample/
    │       ├── farma_settings/          Single: ping metadata + ERPNext bridge switches
    │       ├── farma_bridge_log/        audit rows for the optional ERPNext bridge
    │       ├── farma_daily_report/              v0.2 parent: one report per farm_key + report_date
    │       ├── farma_daily_report_livestock/    v0.2 child: species/count rows (order = idx)
    │       └── farma_daily_report_feed/         v0.2 child: feed_name/balance/used_today rows (order = idx)
    └── tests/
        ├── test_sync_engine.py          pure-Python v0.1 tests (92) — no site required
        ├── test_daily_report.py         pure-Python v0.2 tests (60) — no site required
        ├── fixtures.py                  contract-shaped payloads shared by tests
        ├── in_memory_repository.py      in-memory v0.1 repository + failure injection
        ├── in_memory_report_repository.py  in-memory v0.2 repository + failure/race injection
        ├── live_api_check.py            v0.1 end-to-end HTTP checks against a running site (76 checks)
        └── live_report_check.py         v0.2 guest HTTP checks against a running site (18 checks)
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

**Fresh-install verification.** The manual steps above were verified on clean
Frappe 16.69.1 benches (brand-new sites): plain `install-app farma` created all
**17** Farma DocTypes (14 v0.1 + 3 v0.2 daily-report) and the four roles on its
own; on a site where the app had been marked installed before its DocTypes were
registered, `bench migrate` completed the sync. Always run `migrate` after
installing or upgrading — it is idempotent and is the reliable repair step. See
[VERIFICATION.md](VERIFICATION.md).

After install, open the site and confirm:

```bash
bench --site farma.bantoo.app console
>>> frappe.db.count("DocType", {"module": "Farma"})          # 17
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

**Upgrading 0.1.0 → 0.2.0 (v0.2 simple daily-report API).** There are no
patches, no new roles and no data migration; the existing v0.1 DocTypes, data,
permissions and endpoints are untouched. `bench migrate` after copying the new
code creates the three new DocTypes/tables and updates the app version:

| New DocType | Table | Purpose |
|---|---|---|
| `Farma Daily Report` | `tabFarma Daily Report` | one current report per farm key + report date (named by `report_id`) |
| `Farma Daily Report Livestock` | `tabFarma Daily Report Livestock` | child rows: `species`, `count` (order via `idx`) |
| `Farma Daily Report Feed` | `tabFarma Daily Report Feed` | child rows: `feed_name`, `balance`, `used_today` (order via `idx`) |

Steps (verified from 0.1.0 on two existing sites and on a fresh site; see
[VERIFICATION.md](VERIFICATION.md)):

```bash
# from the monorepo checkout with the v0.2 code (app version 0.2.0)
rm -rf ~/bench-casa/apps/farma && cp -R /path/to/monorepo/frappe ~/bench-casa/apps/farma
cd ~/bench-casa
bench pip install -e apps/farma          # refreshes package metadata/version
bench --site farma.bantoo.app migrate    # creates the 3 new DocTypes + tables (idempotent)
bench restart                            # reload web/worker processes so the new API methods are loaded
bench --site farma.bantoo.app list-apps  # farma 0.2.0
```

After `migrate`:

- `DocType` count for module `Farma` is **17**; `show tables like 'tabFarma Daily Report%'`
  lists the three new tables.
- Farma roles are still exactly `Owner, Manager, Worker, Viewer`; existing
  `Farma Farm`/`Farma Member`/v0.1 records are unchanged.
- No Frappe users or members are created by the upgrade or by simple-app saves;
  the first valid report for an unknown farm key auto-provisions a `Farma Farm`
  with `code = farm_key`.
- `farma.api.ping` reports `"version": "0.2.0"`. Existing v0.1 endpoints keep
  working (the v0.1 live check passes 76/76 after the upgrade).
- The new report tables start empty; no backfill from v0.1 data is attempted.
- To clean up only test data from a verification run, delete `Farma Daily
  Report` rows and `Farma Farm` rows whose `code` matches `FRM-%` (never delete
  v0.1 farms/members).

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

# ---- v0.2 simple app: guest, farm_key capability, no token ----------------
FARM_KEY=FRM-ABCD-EFGH-JKLM
REPORT='{"report_date":"2026-12-30","farm_name":"Mwamba Piggery","reporter_name":"Chanda","livestock":[{"species":"Pig","count":649},{"species":"Goat","count":9}],"events":{"births":0,"mortality":0,"sold":0,"culled":2},"feeds":[{"name":"Maize","balance":0,"used_today":4},{"name":"No. 3","balance":0,"used_today":30}],"updated_at":1798640000000}'

# save one daily report (first valid save auto-provisions the farm)
curl -s -X POST "$SITE/api/method/farma.api.daily_report_save" \
  --data-urlencode "farm_key=$FARM_KEY" --data-urlencode "report=$REPORT"

# pull every stored report for the farm key (sorted by report_date ascending)
curl -s -X POST "$SITE/api/method/farma.api.daily_report_pull" \
  --data-urlencode "farm_key=$FARM_KEY"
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
trailing slash. `ping` and the v0.2 `daily_report_save` / `daily_report_pull`
endpoints are **guest-accessible**; every other call needs the token header.
POST bodies are
`application/x-www-form-urlencoded`; JSON values (`records`) are JSON strings.
Successful methods return `{"message": ...}`; errors are non-2xx with
`_server_messages` (the human message), `exc_type` and, where allowed, `exc`.
All arguments are parsed defensively (JSON-quoted strings, whitespace, BOM,
double-encoded `records`, bytes, already-decoded lists when called from Python).

### `ping` — `GET|POST`, guest allowed

Returns exactly:

```json
{"app": "farma", "version": "0.2.0", "release_url": "", "apk_url": "", "release_notes": ""}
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

---

## v0.2 simple daily-report API (farm-key capability)

The single-page Farma v0.2 app does not use Frappe accounts, API keys or the
v0.1 multi-entity sync. It sends **one daily report per farm per day** and pulls
all stored reports as structured JSON. The full contract is
[`docs/REPORT_SYNC_CONTRACT.md`](../docs/REPORT_SYNC_CONTRACT.md); this section
documents the implementation, the exact rules enforced by the server, storage,
security and how to query reports for further processing.

The surface is additive: all v0.1 methods, DocTypes, permissions and behaviour
above are unchanged and still work. The simple app never calls `sync_push`,
`sync_pull`, `join_farm` or any management method.

### Endpoints at a glance

| Method | Auth | Form params | `message` (HTTP 200 for domain results) |
|---|---|---|---|
| `farma.api.daily_report_save` | **guest** (no token); `farm_key` is the capability | `farm_key` (required), `report` (required JSON object encoded as a string) | accepted `{accepted: true, report, server_time_ms}`; invalid `{accepted: false, reason: "invalid", errors, server_time_ms}`; stale `{accepted: false, reason: "stale", report, errors: [], server_time_ms}` |
| `farma.api.daily_report_pull` | **guest** (no token); `farm_key` is the capability | `farm_key` (required) | found `{found: true, farm_key, farm_name, reports, server_time_ms}`; not found/invalid `{found: false, farm_key, reports: [], error, server_time_ms}` |

- Transport is exactly the contract's: `POST {base}/api/method/farma.api.<method>`,
  `application/x-www-form-urlencoded`, JSON values passed as JSON strings, no
  `Authorization` header, no cookies/session required. Both methods are
  `@frappe.whitelist(allow_guest=True)` and never consult Frappe users, API
  keys or farm membership.
- Successful Frappe responses use the usual `{"message": {...}}` envelope.
- **Domain validation and stale conflicts always return HTTP 200** with the
  structured `message` above — the server never raises a raw validation
  exception for normal cases (bad/missing params, invalid farm key, invalid
  report, stale write). Only unexpected server/storage failures are non-2xx
  (the client treats those as transient sync errors and retries).
- `server_time_ms` is the server clock in epoch milliseconds. On an accepted
  save, `report.server_updated_at == report.validation.validated_at ==
  server_time_ms`; on an idempotent resend the stored timestamps are returned
  unchanged.
- The not-found pull response includes the contract's `found`, `reports` and
  `error` plus additive `farm_key` (`""` for an invalid key) and
  `server_time_ms`; the simple app only needs `found` and `error`.

### Farm key (the capability)

- Format: `FRM-XXXX-XXXX-XXXX`, regex
  `^FRM-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$` — uppercase
  letters/digits only, excluding ambiguous `I`, `O`, `0`, `1` (32-symbol
  alphabet). The phone generates 12 random characters with a CSPRNG = **60 bits
  of entropy** and stores the key with the farm profile.
- The server normalises by **trimming and uppercasing** before validating and
  storing; lowercase or whitespace-padded keys are accepted and stored/returned
  uppercase. Any other format (including `I`/`O`/`0`/`1`, wrong grouping,
  non-text, missing/empty) is an `invalid` envelope with an error beginning
  `farm_key:` (e.g. `farm_key: must be in the format FRM-XXXX-XXXX-XXXX
  (uppercase letters/digits, excluding I, O, 0 and 1)`); nothing is stored and
  no farm is created.
- **Anyone holding the key can read and write that farm's reports.** This is
  deliberate for the minimal hosted client; the app warns owners to share it
  only with their team. Treat the key like a password: it travels in the POST
  body (use HTTPS), ends up in server logs/Desk if you log requests, and is
  visible to System Managers in Desk (`Farma Daily Report.farm_key` and
  `Farma Farm.code`). There is **no listing of farms by key** and **no
  anonymous cross-farm read**: `daily_report_pull` needs the exact key and only
  returns that key's reports. There is no key-rotation endpoint in v0.2 (a new
  farm key is a new farm); revoke by deleting/renaming the farm record on the
  server if a key leaks.
- A farm is **auto-provisioned on the first valid save for an unknown key**: a
  `Farma Farm` record is created with `code = farm_key` (record name = the key
  when free; fallback `farm-<key>`, `farm-<key>-2`, … if that name is already
  used by an unrelated v0.1 farm), `farm_name` from the report and
  `owner_name` from `reporter_name` when non-blank. **No Frappe user, API key or
  `Farma Member` row is created** for simple reporters; Desk access stays with
  administrators (System Manager). A valid key with a farm record but no
  reports yet pulls as `found: true, reports: []` with the farm record's name.
- The stable report id is `FR-<20 uppercase hex>` (truncated SHA-256 of
  `farm_key|report_date`), also the Frappe document name. It is deterministic
  per farm+date so retries/resends always hit the same document, and it
  deliberately **does not embed the farm key** (report ids appear in Desk,
  logs and support screenshots).

### Save request and canonical report

`report` is a single JSON object. Example request body (form-urlencoded):

```
farm_key=FRM-ABCD-EFGH-JKLM
report={"report_date":"2026-12-30","farm_name":"Mwamba Piggery","reporter_name":"Chanda","livestock":[{"species":"Pig","count":649},{"species":"Goat","count":9}],"events":{"births":0,"mortality":0,"sold":0,"culled":2},"feeds":[{"name":"Maize","balance":0,"used_today":4},{"name":"No. 3","balance":0,"used_today":30}],"updated_at":1798640000000}
```

Accepted response (`message`):

```json
{
  "accepted": true,
  "report": {
    "id": "FR-88DF6C66889A7964D605",
    "farm_key": "FRM-ABCD-EFGH-JKLM",
    "report_date": "2026-12-30",
    "farm_name": "Mwamba Piggery",
    "reporter_name": "Chanda",
    "livestock": [{"species": "Pig", "count": 649}, {"species": "Goat", "count": 9}],
    "events": {"births": 0, "mortality": 0, "sold": 0, "culled": 2},
    "feeds": [{"name": "Maize", "balance": 0, "used_today": 4}, {"name": "No. 3", "balance": 0, "used_today": 30}],
    "totals": {
      "livestock": 658,
      "births": 0,
      "mortality": 0,
      "sold": 0,
      "culled": 2,
      "feed_used": 34,
      "feed_balance": 0
    },
    "updated_at": 1798640000000,
    "server_updated_at": 1798640001234,
    "validation": {"status": "valid", "version": 1, "validated_at": 1798640001234}
  },
  "server_time_ms": 1798640001234
}
```

- Canonical key order is exactly: `id, farm_key, report_date, farm_name,
  reporter_name, livestock, events, feeds, totals, updated_at,
  server_updated_at, validation`; `events` is `births, mortality, sold, culled`;
  `totals` is `livestock, births, mortality, sold, culled, feed_used,
  feed_balance`; rows are `{species, count}` and `{name, balance, used_today}`.
  **Row order is the order supplied by the client** (stored via child-row `idx`
  and returned in that order).
- `updated_at` is the winning client edit timestamp; `server_updated_at` and
  `validation.validated_at` are set by the server; `validation.status` is
  `"valid"` and `validation.version` is `1` for stored reports.
- **Totals are server-computed** from the validated rows: `livestock` = sum of
  livestock counts, event totals = the four event counts, `feed_used` = sum of
  `used_today`, `feed_balance` = sum of `balance`. Client-supplied `totals`,
  `id`, `farm_key`, `server_updated_at`, `validation` and any other unknown
  top-level key are ignored. Numbers are canonical: integral feed values are
  returned as JSON integers (`4.0` → `4`), non-integral values with at most 2
  decimals (`4.500` → `4.5`); native JSON numbers, not strings.

### Validation rules (server is the final authority)

All field errors are collected in one response (not fail-fast), are
human-readable and are prefixed with the offending path where practical, e.g.:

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

| Field | Rule | Examples of rejected input |
|---|---|---|
| `farm_key` | required text; trimmed + uppercased; `FRM-XXXX-XXXX-XXXX` regex (no `I/O/0/1`) | `FRM-ABCD-EFGH-JKLI`, `FRM-ABCD-EFGH-JKL0`, wrong length, empty, non-text |
| `report` | required JSON **object** encoded as a string; raw UTF-8 size **≤ 65,536 bytes (64 KiB)**; valid JSON (no `NaN`/`Infinity`); a mapping is also accepted when called from Python | missing/empty, malformed JSON, `[]`, `null`, `"text"`, 65,537-byte payload, `NaN` in a number |
| `report_date` | `YYYY-MM-DD`, a real date, ≥ `2000-01-01`, ≤ **server current UTC date + 1 day** | `1999-12-31`, `2026-02-30`, `2026-1-1`, `2027-01-01` (when server UTC date is 2026-12-30), missing, non-text |
| `farm_name` | required text; trimmed; **1–80 characters** after trimming | missing, blank/whitespace, 81 chars, non-text |
| `reporter_name` | optional; text; trimmed; **0–80 characters**; missing, `null` or blank → `""` | 81 chars, non-text |
| `livestock` | array of **1–50** objects; `species` trimmed **1–40** chars, unique case-insensitively; `count` a **JSON integer** `0–1,000,000` | missing/empty, >50 rows, non-object row, blank/41-char/duplicate species, `count` `-1`, `1000001`, `1.0`, `true`, `"1"`, `null` |
| `events` | object with all four **JSON integer** keys `births`, `mortality`, `sold`, `culled`, each `0–1,000,000` | missing object/key, negative, >1,000,000, `1.0`, `true`, `"1"`, `null` |
| `feeds` | array of **1–50** objects; `name` trimmed **1–50** chars, unique case-insensitively; `balance` and `used_today` **JSON numbers** `0–10,000,000` with **at most 2 decimal places** | missing/empty, >50 rows, non-object row, blank/51-char/duplicate name, `-0.01`, `10000000.01`, `4.123`, `"4"`, `true`, `null`, `NaN`/`Infinity` |
| `updated_at` | **JSON integer** epoch milliseconds, `0 ≤ updated_at ≤ 2^63-1` | missing, `-1`, `1.5`, `"123"`, `true`, `null`, too large |

Additional rules:

- Unknown extra keys at the top level are ignored; unknown extra keys inside
  livestock/feed row objects and inside `events` are ignored. (They never appear
  in the canonical report or in storage.)
- `count`/events/`updated_at` are **strict JSON integers**: `649.0`, `1e3`,
  `"649"`, `true` and `null` are rejected. Feed values are strict JSON numbers
  (no numeric strings, booleans or nulls); `NaN`/`Infinity` are not valid JSON
  and are rejected at decode time with a `report: must be valid JSON …` error.
- `4.500` / `4.0` are valid (the *value* has at most 2 decimal places) and are
  canonicalised to `4.5` / `4`; `4.123` is invalid.
- Missing required objects/keys (`report_date`, `farm_name`, `livestock`,
  `events`, `feeds`, `updated_at`, row fields) are validation errors; missing
  `reporter_name` is not.
- Invalid farm-key format returns the `invalid` shape with `farm_key:` as the
  first error; nothing is stored and no farm is created.

### Save semantics (upsert, idempotency, stale, rejected writes)

Identity is `(farm_key, report_date)` — one current report per day.

1. Normalise/validate `farm_key`, then decode + size-cap `report`.
2. **Stale pre-check:** if `report_date` and `updated_at` are individually valid
   and a stored report exists for that farm+date with a **higher** stored
   `updated_at`, the server returns the `stale` envelope immediately with the
   current canonical report and `errors: []`; nothing is modified. (Because the
   contract says `incoming < stored → stale`, a stale write is answered as stale
   even if other fields would fail validation — it cannot be stored anyway. If
   `report_date` or `updated_at` itself is invalid, the normal aggregated
   `invalid` envelope is returned.)
3. Otherwise run **full validation**. Any error → `invalid`; nothing is stored
   and no farm is created.
4. For a valid report with no existing farm, auto-provision the `Farma Farm`
   (same transaction/savepoint as the report write).
5. Compare incoming `updated_at` with the stored client timestamp for the same
   farm+date:
   - `incoming < stored` → `stale` (only reachable if a concurrent write won
     between the pre-check and the write; the stored report is returned);
   - `incoming > stored` → validate and store; the report's payload, totals and
     row order are replaced, `updated_at` becomes the incoming value, and
     `server_updated_at`/`validation.validated_at` are set to the server's now;
   - `incoming == stored` → **idempotent**:
     - identical canonical content (ignoring server timestamps) → `accepted:
       true` and the stored report is returned **unchanged** (no write, server
       timestamps do not churn);
     - different content with the same timestamp → validated and stored (the
       newer payload wins while `updated_at` stays the same), server timestamps
       bumped;
     - invalid content → `invalid`, stored report unchanged.
6. On success the report and farm display data are committed before the
   response. Rejected/invalid/stale writes never modify stored reports or the
   farm (verified: pulls before/after are identical), and an unexpected storage
   failure rolls back the whole savepoint (including an auto-provisioned farm)
   and returns a non-2xx server error for the client to retry.
7. **Farm display data:** each report stores its own `farm_name`/`reporter_name`
   (that report's values are canonical for it, even if the farm is renamed
   later). The `Farma Farm` record's `farm_name`/`owner_name` are kept in step
   with the **latest report by `report_date`** on every accepted save (a blank
   reporter does not wipe a known owner name), and lookups always use
   `code = farm_key`, so renaming never breaks key lookups.

### Pull response and semantics

`daily_report_pull` form param: `farm_key` (required).

```json
{
  "found": true,
  "farm_key": "FRM-ABCD-EFGH-JKLM",
  "farm_name": "Mwamba Piggery",
  "reports": [
    { "...canonical report for 2026-12-29..." },
    { "...canonical report for 2026-12-30..." }
  ],
  "server_time_ms": 1798640001234
}
```

- `reports` are **all stored reports for that farm key**, sorted by
  `report_date` **ascending** (each a canonical report identical to what save
  returned; rows rebuilt from structured columns/child rows, so Desk edits are
  reflected). If more than 1000 reports exist, the **1000 most recent** are
  returned, still sorted ascending (`reports` key only; no pagination token in
  v0.2).
- `farm_name` is the **latest stored report's** `farm_name` (highest
  `report_date`), or the farm record's name when there are no reports yet.
- A valid key with an existing farm but no reports → `found: true`,
  `reports: []`, `farm_name` from the farm record.
- A valid key with no farm, or an invalid/missing key → `found: false`,
  `reports: []`, `error: "..."`, HTTP 200. Invalid-key errors begin
  `farm_key:`; an unknown farm returns `No farm found for this farm key.`.
- A key only ever returns its own farm's reports; no cross-farm access and no
  list of farms/keys is exposed.

### Storage — `Farma Daily Report` + child tables

| DocType | Kind | Key fields |
|---|---|---|
| `Farma Daily Report` | normal DocType, `autoname = field:report_id` | `report_id` (unique, = document name, read-only), `farm_key` (indexed, filter), `farm` (Link → `Farma Farm`, auto), `report_date` (Date, indexed, filter), `farm_name`, `reporter_name`, `source`, `title`, and the child tables below |
| `Farma Daily Report Livestock` | child table (`istable`), `idx` = client row order | `species` (Data), `count` (Int) |
| `Farma Daily Report Feed` | child table (`istable`), `idx` = client row order | `feed_name` (Data; canonical key `name`), `balance` (Float, 2 dp), `used_today` (Float, 2 dp) |

Parent columns also include:

- **Events:** `births`, `mortality`, `sold`, `culled` (Int).
- **Server-computed totals:** `total_livestock`, `total_births`,
  `total_mortality`, `total_sold`, `total_culled` (Int), `total_feed_used`,
  `total_feed_balance` (Float, 2 dp). The controller recomputes these on every
  save (API or Desk), so they can never drift from the rows/events.
- **Timestamps:** `updated_at` (winning client timestamp, search-indexed),
  `server_updated_at`, `validated_at` (Long Int, epoch ms).
- **Validation metadata:** `validation_status` (Select, `valid`),
  `validation_version` (Int, `1`), `source` (Data: `simple-app` for API writes,
  `desk` for Desk-created rows).
- **Hidden snapshot:** `payload_json` (Long Text) — the canonical report JSON
  snapshot, maintained automatically (it equals the pulled canonical report for
  API/Desk writes; verified live). Pull rebuilds the canonical report from the
  structured columns + ordered child rows rather than trusting the blob.

Other storage properties:

- **One record per farm key + report date**, enforced by the deterministic
  `report_id` (unique document name) and by the engine's upsert logic; child
  rows are replaced on update (no duplicate/stale rows) and read back ordered by
  `idx`.
- **Permissions:** only `System Manager` (Administrator/back-office) has
  read/write/create/delete on the report DocTypes, as with the v0.1 DocTypes.
  Simple reporters never log into Desk; the API is guest + farm key.
- **No Frappe users / member rows:** auto-provisioning creates only a
  `Farma Farm` with `code = farm_key`; it never creates a `User`, API key or
  `Farma Member`. (Verified live: user count and member count unchanged across
  a full live run.)
- **Desk edits:** `farm_name`, `reporter_name`, event counts and the livestock/
  feed rows can be corrected in Desk. The controller then recomputes totals,
  title and `payload_json`, bumps `server_updated_at`/`validated_at`, and keeps
  the client `updated_at`; the next pull returns the corrected data. Identity
  fields (`report_id`, `farm_key`, `report_date`) are read-only — reports are
  created/updated through the API.
- **ERPNext bridge:** not applied to daily reports (v0.2 non-goal); reports are
  plain structured Frappe data available for jobs/reports.

### Querying reports for further processing

The same data is available as normal Frappe DocTypes, so server-side jobs,
scripts and reports do not need the mobile app.

**In Desk (System Manager):** search **Farma Daily Report** → list view shows
`farm_key`, `report_date`, `farm_name`, `reporter_name`, `total_livestock`
(sorted by `report_date` desc; filters on `farm_key`, `report_date`, `source`,
`validation_status`; search on report id/farm key/farm/reporter). Open a report
to see the Livestock Rows and Feed Rows child tables in order, the event counts,
server-computed totals and sync/validation metadata. `Farma Farm` records
auto-provisioned by the simple app are visible with `code = farm_key`; the
`farm` link on each report points at the farm record.

**From server-side Python (desk console / scheduler / hooks):**

```python
import frappe

# Parent rows — one per farm+date, indexed/filterable; totals are columns.
rows = frappe.get_all(
    "Farma Daily Report",
    filters={"report_date": ["between", ["2026-12-01", "2026-12-31"]]},
    fields=[
        "name", "report_id", "farm_key", "farm", "report_date", "farm_name",
        "reporter_name", "births", "mortality", "sold", "culled",
        "total_livestock", "total_births", "total_mortality", "total_sold",
        "total_culled", "total_feed_used", "total_feed_balance",
        "updated_at", "server_updated_at", "validation_status", "source",
    ],
    order_by="report_date asc, farm_key asc",
)

# One report with ordered child rows.
doc = frappe.get_doc("Farma Daily Report", rows[0]["name"])
livestock = [(r.idx, r.species, r.count) for r in doc.livestock]
feeds = [(r.idx, r.feed_name, r.balance, r.used_today) for r in doc.feeds]

# Child rows for many parents in one query (order by idx preserves client order).
live_rows = frappe.get_all(
    "Farma Daily Report Livestock",
    filters={"parent": ["in", [r["name"] for r in rows]]},
    fields=["parent", "idx", "species", "count"],
    order_by="parent asc, idx asc",
)

# Farm lookup by capability key (always by code = farm_key).
farm = frappe.db.get_value("Farma Farm", {"code": "FRM-ABCD-EFGH-JKLM"}, ["name", "farm_name", "owner_name"], as_dict=True)
```

**Direct SQL** (read-only reporting; the tables are normal Frappe tables):

```sql
SELECT r.farm_key, r.report_date, r.farm_name, r.total_livestock,
       r.total_births, r.total_mortality, r.total_sold, r.total_culled,
       r.total_feed_used, r.total_feed_balance, r.updated_at, r.server_updated_at
FROM `tabFarma Daily Report` r
WHERE r.report_date BETWEEN '2026-12-01' AND '2026-12-31'
ORDER BY r.report_date, r.farm_key;

SELECT l.parent, l.idx, l.species, l.count
FROM `tabFarma Daily Report Livestock` l
WHERE l.parent = 'FR-...'
ORDER BY l.idx;
```

**REST (System Manager token, optional):**
`GET {site}/api/resource/Farma Daily Report?filters=[["farm_key","=","FRM-..."]]&fields=["name","report_date","total_livestock"]&limit_page_length=...`
with `Authorization: token <api_key>:<api_secret>`. The simple app itself uses
`daily_report_pull` (farm key only) and never needs a token.

**Python API (same process):** `from farma.report_repository import
FrappeReportRepository; repo.get_report(key, date)`, `repo.get_latest_report(key)`,
`repo.list_reports(key, limit=1000)` return canonical reports; the pure engine
is `farma.report_engine.daily_report_save(repo, farm_key, report_json)` /
`daily_report_pull(repo, farm_key)`.

### Security note — farm key is a bearer capability

- **The farm key is the only credential for the simple API.** Anyone who knows
  a key can read every report for that farm and overwrite any day's report
  (if their `updated_at` is newer). Share it only with the farm team; do not
  post it publicly or reuse it across farms. There is no user-level audit trail
  per reporter in v0.2 (non-goal); the last accepted report per day wins.
- Keys are 60-bit random values generated on the phone; the server only
  validates format/entropy structure and never generates, lists or looks up
  keys by anything other than an exact (case-insensitive) match. Guessability
  is the security boundary: do not use weak or human-chosen keys — a key that
  does not match the `FRM-XXXX-XXXX-XXXX` format (12 random symbols from the
  32-symbol alphabet) is rejected.
- There is **no farm listing endpoint** and no anonymous cross-farm read;
  `daily_report_pull` returns only the reports whose `farm_key` matches the
  supplied key. Report ids are opaque hashes and do not reveal the key.
- **No rate limiting or extra brute-force protection is built into the app**
  (the key space is 60 bits, so online guessing is impractical, but add proxy/
  WAF rate limits for `/api/method/farma.api.daily_report_*` if you want
  defense in depth). HTTPS is required in production: the key travels in the
  form body. Frappe request logs may record request bodies depending on site
  config; treat server logs with the same care as the keys.
- Farm keys and reporter names are visible in Desk to System Managers; keep
  Desk access restricted to administrators. Do not expose `Farma Daily Report`
  or `Farma Farm` to portal/website users (no such permissions are granted).
- No Frappe user/API key is created for simple reporters, so a leaked key does
  not grant Desk or v0.1 API access — it grants read/write of that one farm's
  daily reports only. v0.1 token auth, membership and roles are unchanged and
  independent.

### Errors, retries and edge cases (summary for client developers)

- Malformed/missing `/api/method` params and all domain validation failures are
  HTTP 200 `invalid` envelopes — safe to display `errors` and keep the report
  dirty offline.
- `stale` means the server has a newer report for that farm+date: adopt
  `message.report` (the current canonical server report) and mark the local
  report clean; do not overwrite it with the older local copy.
- Retry-safe: resending the same report (same `updated_at` and content) is
  idempotent and returns the stored canonical report; the report id is stable
  per farm+date. A network timeout after a successful save is therefore safe to
  retry.
- Future dates: only up to **one day after the server's current UTC date** is
  accepted; the phone should compute `report_date` in UTC (`YYYY-MM-DD`) or use
  local date only if it is within the server window. Dates before 2000-01-01 are
  rejected.
- The payload cap is 65,536 UTF-8 bytes on the raw `report` JSON string; 50
  livestock + 50 feed rows fit comfortably (verified live with a near-limit
  payload and 50+50 rows).
- Malformed `report` (bad JSON/non-object/oversize/`NaN`) returns `invalid` with
  a `report:` error; an invalid farm key returns `invalid` with a `farm_key:`
  error and never reveals/stores anything. Unexpected server failures are
  non-2xx and should be retried as transient.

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
| — | `Farma Daily Report` | v0.2 parent: one report per farm key + report date; `report_id` → name; feed child field `feed_name` maps to canonical `name` |
| — | `Farma Daily Report Livestock` | v0.2 child table of `Farma Daily Report`: `species`, `count`; order = `idx` |
| — | `Farma Daily Report Feed` | v0.2 child table of `Farma Daily Report`: `feed_name`, `balance`, `used_today`; order = `idx` |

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

### v0.2 daily-report DocTypes

The simple daily-report storage is deliberately separate from the v0.1 sync
DocTypes and does not touch them:

- **`Farma Daily Report`** — normal DocType named by `report_id` (stable opaque
  `FR-...`, deterministic per farm key + date). Fields: `farm_key` (capability
  key; indexed/filter), `farm` (Link → `Farma Farm`, auto-provisioned),
  `report_date` (Date), `farm_name`, `reporter_name`, event counts (`births`,
  `mortality`, `sold`, `culled`), **server-computed totals** (`total_livestock`,
  `total_births`, `total_mortality`, `total_sold`, `total_culled`,
  `total_feed_used`, `total_feed_balance`), timestamps (`updated_at`,
  `server_updated_at`, `validated_at`), validation metadata
  (`validation_status`, `validation_version`), `source` (`simple-app` /
  `desk`), `title`, hidden canonical `payload_json`, and the two child tables.
- **`Farma Daily Report Livestock`** — child rows `species` + `count`; **`Farma
  Daily Report Feed`** — child rows `feed_name` + `balance` + `used_today`. Child
  rows are replaced on each update and returned in `idx` order, so the canonical
  report round-trips the client's row order exactly.
- One report per `(farm_key, report_date)` is enforced by the deterministic
  document name and the save engine's upsert. Reports are created/updated by the
  API; Desk is for viewing/querying and correcting data (the controller
  recomputes totals/title/`payload_json` on Desk edits and bumps
  `server_updated_at`/`validated_at` while keeping the client `updated_at`).
- Only `System Manager` has permissions on these DocTypes (same as v0.1);
  simple reporters never become Frappe users. A valid save for an unknown farm
  key auto-provisions `Farma Farm` with `code = farm_key` (no member rows).
- See [v0.2 simple daily-report API](#v02-simple-daily-report-api-farm-key-capability)
  for the contract, validation rules, security note and query examples
  (`frappe.get_all`, `frappe.get_doc`, SQL, REST, Python repository).

**Regenerating DocTypes:** `python3 dev/generate_doctypes.py` (from `frappe/`)
rewrites the v0.1 DocType JSON + controller skeletons from
`farma/sync_schema.py` (so the v0.1 wire shape and columns cannot drift) and
also emits the three v0.2 daily-report DocTypes from the `REPORT_FIELDS` /
`REPORT_*_FIELDS` definitions in the same script. Files are committed; the tool
needs no Frappe import. Running it should produce no diff unless a schema /
field definition changed.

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

### 1. Pure-Python unit tests — no site required (verified: 92 + 60 = 152 passed)

Both suites are plain `unittest`, need no Frappe import/site, and use in-memory
repositories implementing the same interfaces as the Frappe adapters.

**v0.1 sync semantics — 92 tests:**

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

**v0.2 daily-report validator + save/pull engine — 60 tests:**

```bash
cd frappe
python3 -m unittest discover -s farma/tests -p 'test_daily_report.py' -v
# or, from the repo root:
PYTHONPATH=. python3 -m unittest farma.tests.test_daily_report
# both suites together:
PYTHONPATH=. python3 -m unittest discover -s farma/tests -p 'test_*.py'   # 152 tests
```

Coverage (all against `farma.tests.in_memory_report_repository`):

- **Farm key:** trim/uppercase normalisation; valid/invalid formats (`I`, `O`,
  `0`, `1`, short/long groups, wrong prefix, whitespace, non-text, empty);
  invalid key returns `farm_key:` error and stores/creates nothing.
- **Farm/reporter names:** trimming, 1–80 / 0–80 bounds, required vs optional,
  missing/null/blank `reporter_name`; non-text rejection.
- **Dates/updated_at:** real dates, `2000-01-01` floor, server-UTC +1 day
  ceiling, format violations, integer-only non-negative timestamps, max bound.
- **Livestock:** 1–50 rows, 50 accepted / 51 rejected, row shape, species
  trim/1–40/case-insensitive uniqueness, count integer bounds `0..1,000,000`,
  boolean/float/string/null rejection, row order preservation.
- **Events:** required object + all four keys, bounds, integer-only types,
  unknown keys ignored.
- **Feeds:** 1–50 rows, 50/51 boundary, name trim/1–50/uniqueness, balance and
  used_today bounds `0..10,000,000`, at most 2 decimals (`4.123` rejected,
  `4.500`/`4.0` accepted and canonicalised), strict numbers (booleans, strings,
  null, NaN/Infinity rejected), missing row keys.
- **Payload/JSON:** 64 KiB byte cap at the exact boundary (65,536 accepted /
  65,537 rejected; UTF-8 byte counting), missing/malformed/non-object report
  args, mapping accepted, `NaN`/`Infinity` tokens rejected, unknown top-level /
  row / event keys ignored, client `id`/`farm_key`/`totals`/`validation`/
  server fields ignored, unicode round-trip.
- **Canonical shape:** exact key order for report/events/totals/rows, server
  timestamps, validation metadata, server-computed totals (including max
  50×1,000,000 livestock and 50×10,000,000 feed totals), stable opaque ids per
  farm+date (no farm key embedded), error aggregation and path prefixes.
- **Save engine:** first-save farm auto-provision (code = key, no members/users),
  invalid/stale writes never store or create the farm, newer-timestamp replace,
  idempotent equal-timestamp resend (stored report unchanged, no extra write),
  equal-timestamp changed-content replace, stale older write (returns current
  canonical report, `errors: []`, nothing modified), stale-with-invalid-other-
  fields, backdated-day acceptance, invalid newer/equal writes do not modify,
  blank reporter keeps farm owner, farm display follows latest `report_date`,
  concurrent auto-provision race, concurrent report-insert race (older/newer
  concurrent report), write/farm-create/farm-display failure rollback (farm and
  report both rolled back, savepoint), no commit on failures.
- **Pull engine:** unknown valid key / invalid key / missing key → `found:
  false` with `error`; found shape + key order; sorted ascending; canonical
  round-trip equal to save responses; farm with no reports → `found: true, []`;
  farm isolation; cap at 1000 most recent (1005 seeded → 1000, oldest dropped,
  ascending); resend/update returns one current report.

### 2. Live HTTP checks against a running site (verified: 76 v0.1 + 18 v0.2)

**v0.1 sync API — 76 checks.** `farma/tests/live_api_check.py` is stdlib-only
and uses the same transport as the Android client. It creates a fresh farm with
random ids each run (it leaves that test farm on the site — use a throw-away
site or delete the farm from Desk). Create three users with API keys (one to own
the test farm, one to join it, one outsider), then:

```bash
cd frappe
FARMA_URL=http://127.0.0.1:8001 \
FARMA_OWNER_KEY=... FARMA_OWNER_SECRET=... FARMA_OWNER_USER=owner@example.com \
FARMA_WORKER_KEY=... FARMA_WORKER_SECRET=... FARMA_WORKER_USER=worker@example.com \
FARMA_OUTSIDER_KEY=... FARMA_OUTSIDER_SECRET=... FARMA_OUTSIDER_USER=outsider@example.com \
python3 farma/tests/live_api_check.py
```

(Or pass `--url`, `--owner-key`, `--owner-secret`, … as flags.) The v0.1 check
now expects `ping.version == "0.2.0"`. It checks: guest ping shape; auth
requirement; unknown join code (404); first push creates the farm + Owner;
contract-exact farm and all 10 entity payloads (keys, order, values, nulls,
arrays, titles); LWW older/newer/equal; stock move duplicate no-op + never
overwritten + new append; invalid record handling with batch continuation;
unknown entity; server-managed member; 101 rejected / 100 accepted;
double-encoded and malformed `records`; unknown-farm push; join (lowercase
code) + idempotency; Worker pull; non-member 403 for pull/push; isolation of a
second farm (read/write/hijack); Worker cannot change farm settings but can
push ordinary records; unchanged farm record accepted; `list_members`;
Owner-only role management; Manager farm edits; last-Owner protection; remove →
403 → rejoin; `retry_bridge` gating.

**v0.2 simple daily-report API — 18 checks.** `farma/tests/live_report_check.py`
is stdlib-only, guest-only (no token), form-urlencoded POSTs, generates fresh
random farm keys per run (leaves test farms/reports on the site; delete
`Farma Daily Report` rows and `Farma Farm` rows with `code LIKE 'FRM-%'` on a
throw-away bench afterwards):

```bash
cd frappe
python3 farma/tests/live_report_check.py --url http://127.0.0.1:8001
# Live daily-report checks: 18 passed, 0 failed against http://127.0.0.1:8001
```

It checks (HTTP 200 + exact envelope shapes + canonical key order):

- guest `ping` still works and reports `version: "0.2.0"` (v0.1 regression);
- pull unknown valid key → `found: false`, `reports: []`, normalized `farm_key`,
  error, `server_time_ms`; pull invalid/missing keys → `found: false` with
  `farm_key:` error;
- save missing/malformed params, invalid farm keys, aggregated invalid report
  (matching the contract's exact `feeds[1].used_today` wording), date/limit/
  duplicate/type/NaN violations, 51-row limits, and the 64 KiB cap (65,537
  rejected, 65,536 accepted) — all HTTP 200 `invalid` envelopes, nothing
  stored/farm not created;
- first valid save: auto-provision, canonical shape/totals/row order/trims,
  server timestamps, `server_updated_at == server_time_ms`, client forged
  ids/totals/unknown keys ignored, pull equals the save response;
- equal-timestamp identical resend (idempotent, no duplicate, timestamps
  unchanged), equal-timestamp changed content (same id, same `updated_at`,
  server timestamps bumped, totals recomputed), newer timestamp overwrite;
- stale older write (exact stale envelope, current canonical report returned,
  `errors: []`, stored data unchanged) and stale-with-invalid-fields;
- invalid newer/equal writes rejected and stored data unchanged;
- multiple dates (including a backdated day) sorted ascending; each report keeps
  its own `farm_name`; pull `farm_name` = latest report; farm display does not
  regress on backdated saves;
- farm-key isolation (farm B key cannot read farm A; both pulls only their own);
- 50 livestock + 50 feed rows accepted in order with exact totals and
  round-trip;
- blank/missing reporter and zero counts accepted; farm name follows the latest
  report while owner name is kept when the latest reporter is blank.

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
# OK: 17 DocType JSON files valid
```

DocType JSON was also exercised for real by Frappe's `migrate` / `install-app`
(Frappe validates fields, links, permissions, naming rules, `title_field`,
`search_fields`, child tables, etc.). Regenerating with
`python3 dev/generate_doctypes.py` leaves the v0.1 DocType files unchanged and
emits the three v0.2 report DocTypes.

### 4. Live Frappe checks performed in this environment

See [VERIFICATION.md](VERIFICATION.md) for the exact environment, commands and
results, including Desk-edit behaviour, append-only enforcement, permissions,
ping settings, and bridge-disabled / ERPNext-missing behaviour.

---

## Verification status

**Verified live** on a local bench: Frappe **16.69.1** (Python 3.14.7),
MariaDB **11.8.9**, Redis; sites `farma.test` (upgraded 0.1.0 → 0.2.0),
`farma2.test` (upgraded 0.1.0 → 0.2.0) and `farma3.test` (fresh v0.2.0
install); app version **0.2.0**; HTTP checks against `bench serve --port 8001`.
Exact commands/results are in [VERIFICATION.md](VERIFICATION.md).

v0.2 daily-report evidence:

- **Upgrade 0.1.0 → 0.2.0:** `bench migrate` on `farma.test` and `farma2.test`
  created the 3 new DocTypes/tables and left 17 Farma DocTypes total; roles
  unchanged; v0.1 data untouched; `ping` reports `0.2.0`.
- **Fresh v0.2.0 install:** brand-new `farma3.test` + `install-app farma`
  created 17 Farma DocTypes, the 3 report tables and the 4 roles; a direct
  engine save/pull round-trip worked; 2 users / 0 members (no reporter users).
- **152 pure-Python unit tests pass** (92 v0.1 + 60 v0.2), including every
  validation rule/limit, farm-key format, auto-provision, upsert, idempotent
  equal timestamp, stale older write, invalid/stale never stored, pull
  found/not-found/cap, canonical shape/totals/order, races and rollback.
- **18 v0.2 live guest HTTP checks pass** (0 failed): no token/cookies, exact
  HTTP 200 envelopes, canonical key order, 64 KiB boundary, auto-provision,
  idempotent resend, equal-timestamp replace, newer overwrite, stale
  (including stale with invalid fields), invalid writes not modifying data,
  multi-date sorting/backdated day, farm-name semantics, cross-farm isolation,
  50+50 rows, blank reporter/zero counts.
- **76 v0.1 live HTTP checks pass** (0 failed) after the upgrade — existing
  endpoints/auth/membership/LWW/append-only/management/bridge gating unchanged;
  only the test's expected `ping` version was updated to 0.2.0.
- **DB/Desk verification:** auto-provisioned `Farma Farm` records have
  `name = code = farm_key`, farm name/owner follow the latest report; report
  rows store ordered child rows, event counts and server-computed totals;
  `payload_json` equals the canonical pull report; `Farma Member` rows for
  simple farms = **0** and total users stayed **6** (no users/API keys created);
  `frappe.get_all`/`frappe.get_doc` queries and Desk list filters work;
  System Manager can read reports, desk-less Worker cannot; a Desk edit
  recomputed totals/title/`payload_json`, bumped `server_updated_at`, preserved
  client `updated_at`, and the next HTTP pull reflected the edit; pull for a
  farm with no reports returns `found: true, reports: []`; repository
  `list_reports(limit=2)` returns the 2 most recent ascending.
- Test data created by the live checks was removed from `farma.test` afterwards
  (v0.1 test farms remain on the throw-away bench).

v0.1 existing evidence (unchanged, re-run on 0.2.0):

- App installs and migrates: 14 v0.1 DocTypes (+3 v0.2 = 17), roles
  `Owner/Manager/Worker/Viewer`, module definition; `bench migrate` idempotent.
- Desk-side edit of a v0.1 item bumps `updated_at` and rebuilds payload/title;
  editing an existing stock move is refused (append-only); System Manager lacks
  write/delete permission on Farma Stock Move; desk-less API users can call the
  API but have no Desk read permission.
- Guest `ping` works with no auth; Farma Settings release fields are returned
  immediately; API key/secret token auth works for users whose only role is a
  desk-less Farma role.
- Bridge enabled while ERPNext is **not** installed: `sync_push` still returns
  200 with records accepted/committed/pullable; `Farma Bridge Log` records the
  error; `retry_bridge` returns a clear `417`; Worker gets `403`.

**Not verified live** (state honestly, do not assume):

- **Remote deployment to `farma.bantoo.app` / `~/bench-casa`:** not performed
  from this session (the lead deploys). The README documents the exact upgrade
  steps verified locally; the remote site still has to be upgraded and checked
  there. The public site's live state was not queried here.
- **A real Android device running the v0.2 simple app against this backend** —
  Android workstream; the server was exercised with the same form-encoded
  guest transport, JSON strings and response envelopes the app uses.
- **ERPNext mirroring itself** (v0.1 bridge): ERPNext was not installed on the
  test bench; only the "enabled but ERPNext missing" degradation path was
  exercised live. Daily reports are not mirrored to ERPNext (v0.2 non-goal).
- **1000-report pull cap over HTTP:** the engine cap is unit-tested with 1005
  seeded rows, and the Frappe repository's `limit`/ordering was verified live
  with `list_reports(limit=2)` on a 3-report farm; a live 1001-report HTTP
  fixture was not created (would require 1001 warm saves).
- **Real concurrent multi-worker writes:** covered by unit tests with simulated
  races (concurrent farm creation, concurrent report insert with older/newer
  stored report) and DB unique document names; no true parallel HTTP load test
  or multi-process stress was run.
- **Fresh-install v0.2 via `bench get-app`:** verified by manual copy +
  `install-app` on `farma3.test` (as documented); `bench get-app` against the
  monorepo subdirectory is still not applicable (see Install).
- Frappe versions other than 16.69.1, PostgreSQL, and `bench run-tests` (pure
  suite + HTTP scripts are the tested paths).
- Production hardening: rate limiting, HTTPS termination, backups, log
  rotation and key-leak response procedures are site/bench operations, not
  shipped by this app. The farm key is a bearer capability by design; there is
  no per-reporter audit trail or key rotation endpoint in v0.2.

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

**`daily_report_save` / `daily_report_pull` return 404 "method not found" after
upgrading.** The new Python module is not loaded or the DocTypes are missing.
Run `bench --site <site> migrate`, then `bench restart` (web/worker), and check
`bench --site <site> list-apps` shows `farma 0.2.0` and
`frappe.get_all("DocType", filters={"module": "Farma"})` has 17 entries
(`Farma Daily Report` + the two child tables). If `install-app` was never run
on the site, run it first.

**`daily_report_save` returns HTTP 200 with `accepted: false`.** This is normal
domain feedback, not a server error. `reason: "invalid"` → show `errors` (each
is path-prefixed, e.g. `feeds[1].used_today: …`, `farm_key: …`); the report was
not stored and no farm was created. `reason: "stale"` → a newer report is
already stored for that farm+date; adopt `message.report` (the current canonical
report) and mark the local report clean. Only non-2xx responses are transient
server/network failures to retry.

**`daily_report_pull` returns `found: false`.** Either the key is malformed
(`error` begins `farm_key:`; format `FRM-XXXX-XXXX-XXXX`, no `I/O/0/1`) or no
farm exists for that key yet (`No farm found for this farm key.`) — farms are
auto-provisioned only by the first valid save; a pull alone never creates one.
Check the key was copied completely, the site URL/HTTPS is correct, and that
the save actually returned `accepted: true`. Lowercase/spaces are normalised;
wrong characters are not.

**`daily_report_pull` returns `reports: []` with `found: true`.** A `Farma Farm`
with `code = farm_key` exists (e.g. created in Desk) but no valid report has
been saved for it yet. Save the first report or check the save responses for
`invalid`/`stale`.

**Reports are missing from Desk.** Only users with **System Manager** (or
Administrator) can read `Farma Daily Report` (same policy as v0.1 DocTypes);
desk-less Farma roles and simple-app reporters have no Desk permission. Give
the back-office user System Manager, or query via server-side code/API.

**Test data left by `live_report_check.py` / `live_api_check.py`.** Both
scripts leave their test farms on the site (by design, no delete endpoint).
On a throw-away site remove `Farma Daily Report` rows and `Farma Farm` rows
whose `code` starts with `FRM-` for the v0.2 script; v0.1 test farms can be
deleted from Desk/console. Never run cleanup against production.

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

### v0.2 simple-app client notes (verified against the implementation)

These are implementation facts that matter for the single-page client; the
contract in [`docs/REPORT_SYNC_CONTRACT.md`](../docs/REPORT_SYNC_CONTRACT.md)
remains authoritative.

1. **No auth, no registration.** `daily_report_save` / `daily_report_pull` are
   guest whitelisted POSTs; send only `farm_key` and `report` (JSON-encoded
   string) as form fields. No `Authorization` header, cookies, login or join
   step. The first valid save for an unknown key creates the farm silently. The
   app should still warn the owner that anyone with the key can read/write the
   farm, and keep the key only in the farm profile.
2. **Farm key normalisation.** The server trims and uppercases `farm_key`
   before validating/storing/returning it; canonical responses always contain
   the uppercase key. Keep generating keys as `FRM-XXXX-XXXX-XXXX` (32-symbol
   alphabet excluding `I/O/0/1`); invalid keys get `accepted: false, reason:
   "invalid"`, `errors[0]` starting `farm_key:`.
3. **Dates and timestamps.** `report_date` must be a real `YYYY-MM-DD` between
   `2000-01-01` and **server UTC date + 1 day**; compute dates in UTC (or
   otherwise stay inside that window). `updated_at` is an integer epoch-ms
   client edit timestamp ≥ 0. Bump it on each edit and persist it locally: an
   incoming `updated_at` lower than the stored one for the same farm+date gets
   `reason: "stale"` with the server's canonical report; equal is idempotent
   (same content → unchanged stored report; changed content → replaces while
   keeping `updated_at`). Resending after a network timeout is safe.
4. **Canonical numeric types.** Integral feed numbers are returned as JSON
   integers (`4.0` → `4`) and non-integral values with at most 2 decimals
   (`4.500` → `4.5`); `count`, event values and `updated_at` are strict JSON
   integers. Compare numbers numerically when checking round-trips. Client
   `totals` are ignored; the server recomputes `totals` from the rows/events.
   Unknown top-level keys and unknown row/event keys are ignored on input and
   never returned.
5. **Row order.** Livestock and feed rows are returned in the order sent;
   species/feed names are trimmed and must be unique case-insensitively. The
   server preserves the order across upserts.
6. **Errors and retries.** HTTP 200 + `accepted: false` is normal domain
   feedback (show `errors` for `invalid`; adopt `report` for `stale`). Only
   non-2xx/unparseable responses are transient failures to retry; retrying the
   same report is idempotent. A malformed/oversize (>65,536 UTF-8 bytes)
   `report` also comes back as an `invalid` envelope with a `report:` error.
7. **Pull semantics.** `reports` covers the whole farm (up to the 1000 most
   recent, sorted by `report_date` ascending); `farm_name` is the latest stored
   report's name (or the farm record's). A valid key with no reports yet returns
   `found: true, reports: []`; invalid/unknown keys return `found: false,
   reports: [], error, ...` with HTTP 200. A key only ever sees its own farm.
8. **`id` format.** Canonical `report.id` is opaque `FR-<20 hex>` (same for a
   farm+date across retries/updates). Do not parse it or derive the farm key
   from it; persist it locally only as the server identity of that report.
9. **Reporter name.** `reporter_name` may be omitted, blank or null → `""`;
   `farm_name` is required (1–80 chars after trimming). Server farm display
   data follows the latest report by `report_date`; a backdated save never
   overwrites a newer day's farm name, and blank reporters do not wipe the
   stored owner name.
10. **No Frappe users/members are created** for simple reporters; the simple
    app must not expect `join_farm`, `sync_pull`, API keys or Desk access to
    work for its users. The v0.1 endpoints remain available for the v0.1 app
    and desk-managed teams only.

---

## License

GPL-3.0-only. See [LICENSE](LICENSE) (identical to the repository root `LICENSE`).
