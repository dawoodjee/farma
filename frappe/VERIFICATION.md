# Verification log — Farma Frappe app 0.1.0

This file records **what was actually run** for this delivery, the results, and
what was **not** verified. Nothing here is aspirational.

## Environment

| Component | Value |
|---|---|
| Date | 2026-12-30 |
| Host | macOS (darwin, arm64), sandboxed agent session |
| Python | 3.14.7 (Homebrew) |
| Frappe | **16.69.1** (branch `version-16`, commit from `frappe/frappe` `version-16`) |
| MariaDB | **11.8.9** (Homebrew `mariadb@11.8`, separate data dir, port 3307) |
| Redis | 7.x instances on ports 13100 (cache) / 11100 (queue), started for this bench |
| Bench | throw-away bench at `/tmp/farma-bench` (outside the repo; created for verification only) |
| Site (main) | `farma.test` (created with `bench new-site`, Frappe install via bench CLI) |
| Site (fresh-install test) | `farma2.test` (clean second site) |
| App under test | copy of `frappe/` installed editable into `/tmp/farma-bench/apps/farma` |
| HTTP server | `bench serve --port 8001` (Flask dev server, Frappe 16.69.1) |
| Test users | `owner@farma.test` (Owner), `manager@farma.test` (Manager), `worker@farma.test` (Worker), `outsider@farma.test` (Viewer) — all desk-less (`desk_access=0`) with API keys |

`/tmp/farma-bench`, `/tmp/farma-live.env` etc. are temporary verification
artifacts and are **not** part of the deliverable. The repository deliverable is
`frappe/` only.

## 1. Install / migrate

Commands (abridged; mirrors the README Install section):

```bash
cd /tmp/farma-bench
uv pip install -e apps/farma --python env/bin/python      # package install (editable)
printf 'farma\n' >> sites/apps.txt
bench --site farma.test install-app farma
bench --site farma.test migrate
```

Findings and results:

- **First attempt failed** with `ModuleNotFoundError: No module named 'farma'`
  because the package had not been installed into the bench env — fixed by
  `pip install -e apps/farma` (documented in README).
- **Second attempt** printed `Installing farma...` and exited 0, but no Farma
  DocTypes were created. Root cause: `modules.txt` / `patches.txt` had been put
  inside `farma/farma/` (module folder) instead of the package root `farma/`.
  After moving them to the package root, `get_module_list("farma")` returned
  `['Farma']`.
- On the already-used site `farma.test`, `bench --site farma.test install-app
  farma --force` still did not register the DocTypes (most likely a stale
  in-process module map), but `bench --site farma.test migrate` synced
  everything. Results after `migrate`:
  - Farma DocTypes: **14** (`Farma Farm, Farma Member, Farma Item, Farma Stock
    Move, Farma Livestock, Farma Livestock Event, Farma Ration, Farma Mix Batch,
    Farma Feeding, Farma Operation, Farma Treatment, Farma Sample, Farma
    Settings, Farma Bridge Log`)
  - tables: **13** `tabFarma …` tables (+ `Farma Settings` in `tabSingles`)
  - roles: `Owner, Manager, Worker, Viewer`, all `desk_access = 0`
  - `Module Def`: `Farma` → app `farma`
- **Fresh-install path verified on a brand-new site `farma2.test`:** `bench
  new-site farma2.test …` then `bench --site farma2.test install-app farma`
  (no `--force`, no manual `migrate`) produced:
  `FRESH_DOCTYPES: 14`, `FRESH_ROLES: 4`, `FRESH_INSTALLED: ['frappe', 'farma']`.
- `bench --site farma.test migrate` was also run after install and is clean
  (no errors; `after_migrate` ensures roles idempotently).
- `/tmp/farma-bench/apps/farma` has the final code (editable install).

## 2. Pure-Python unit tests (no site)

```bash
cd frappe
PYTHONPATH=. python3 -m unittest farma.tests.test_sync_engine
# Ran 92 tests in 0.051s — OK
```

Coverage summary: see `README.md` → Testing. Includes farm auto-create + Owner,
join/idempotency/reactivation, membership enforcement and cross-farm isolation,
record-id collisions across farms, LWW (newer/older/equal + envelope-authoritative
timestamps), append-only stock moves (duplicates, same-batch duplicate, tamper
attempt, adjustments), validation of envelopes/entities/fields/enums/dates/
sample/livestock-event rules, tolerant coercions, null/blank preservation,
`components_json` array/text, batch 100/101, JSON argument variants (list, JSON
string, BOM, double-encoded, bytes, broken JSON), farm settings role rules, farm
code immutability, member management incl. last-Owner protection and soft
removal, injected repository failures with per-record rollback + batch
continuation, simulated farm-creation race, title building and column round-trip.

## 3. Static checks

```bash
find farma dev -name '*.py' -not -path '*/__pycache__/*' -print0 | xargs -0 python3 -m py_compile
# py_compile OK

python3 - <<'PY'
import glob, json
files = sorted(glob.glob('farma/farma/doctype/*/*.json'))
...
# OK: 14 DocType JSON files valid (field_order matches fields, unique fieldnames)
PY
```

DocType JSON was also exercised for real by Frappe's `migrate` (Frappe validates
fields, links, permissions, naming rules, `title_field`, `search_fields`, etc.).

## 4. Live HTTP API checks — 76 passed, 0 failed

Script: `farma/tests/live_api_check.py` (stdlib only; same form-encoded token
transport as the Android `FrappeClient`). Run from the repo against the bench:

```bash
# credentials for owner@farma.test / worker@farma.test / outsider@farma.test
set -a; source /tmp/farma-live.env; set +a
python3 farma/tests/live_api_check.py --url http://127.0.0.1:8001
# Live API checks: 76 passed, 0 failed against http://127.0.0.1:8001
```

Passing checks (grouped):

- **ping / auth**: guest GET ping 200 with exact 5 contract keys
  (`app=farma`, `version=0.1.0`, blank release metadata); guest `sync_pull`
  rejected; unknown join code → 404 with the code in the message.
- **first push**: farm created, caller becomes Owner; `server_time_ms` present;
  pull role `Owner`, farm keys exactly in contract order, one active Owner
  member, no records.
- **full batch**: farm + all 10 entities (11 records) accepted; pull returns 10
  record envelopes, each with exact contract key order; item values, decimals
  (`qty=0.5`), enums (`meal=Morning`), nullable fields (`completed_at=null`),
  `repeat_days=30`, `scope_id`, weigh-in `avg_weight=61.5`, and
  `components_json` as **arrays** all preserved.
- **LWW**: older write → `accepted:false, newer_on_server` and payload
  unchanged; newer write accepted with payload + envelope timestamp stored;
  equal timestamp accepted (`incoming >= stored`).
- **append-only stock moves**: duplicate id (even with newer timestamp and
  tampered payload) → `accepted:true, reason:"duplicate"`; stored move
  unchanged; new move appends normally.
- **invalid records**: batch of 4 with a bad enum + a good feeding + unknown
  entity + member push → 4 per-record results; bad enum `invalid` with
  `detail` naming `category`; good feeding accepted; unknown entity `invalid`
  ("Unknown entity"); member push `invalid` ("server-managed").
- **batch cap / JSON**: 101 records rejected with a clear message mentioning
  100; exactly 100 records (farm + 99 items) accepted; double-encoded `records`
  accepted; malformed JSON rejected with a 4xx whose message mentions records;
  pushing to an unknown farm without a farm record → "Send the farm record
  first".
- **membership**: Worker joins via lowercase code → role Worker; join
  idempotent; Worker pull returns role Worker and the same snapshot; non-member
  pull and push → 403 `PermissionError`; a second farm (owned by the outsider)
  cannot be pulled, pushed or hijacked by the Worker (all 403).
- **farm settings**: Worker change → `accepted:false, reason:"forbidden"` with
  "Owner or Manager" detail and the farm unchanged; unchanged farm record from a
  Worker → accepted; Worker can push ordinary records; Owner-promoted Manager
  can change farm settings; last Owner cannot be demoted or removed.
- **management**: `list_members` for a Worker; Worker/Manager cannot change
  roles (403); Owner promotes Worker → Manager and the pull role becomes
  Manager; Owner removes Worker (soft delete, `active:0`, still listed); removed
  Worker gets 403 on pull/push; same user rejoins as Worker and is active again.
- **bridge gating**: Worker `retry_bridge` → 403; disabled bridge → clear 417
  (not 500).

Error responses observed in the live checks match the Android client's parser:
non-2xx with `exc_type` (e.g. `ValidationError`/`DoesNotExistError`/
`PermissionError`) and `_server_messages` carrying the human-readable message
(e.g. `No farm exists with join code 'ZZZZ9999'.`).

## 5. Live Frappe / ORM checks (bench console scripts)

Run with `env/bin/python` in `/tmp/farma-bench` after `frappe.init/connect`:

1. **Desk edit → sync**: loaded a synced `Farma Item`, set
   `item_name = "Desk Edited Name"` and saved as Administrator (no sync flags).
   Result: `updated_at` bumped to current epoch ms (`True`), `payload_json`
   rebuilt with the new name (15 keys, exact contract shape), `title` updated to
   `Desk Edited Name · Bag`. An HTTP `sync_pull` afterwards returned the edited
   item with the bumped `updated_at` and preserved `created_at`
   (`1790000000000`). ✔
2. **Append-only stock move**: loading an existing `Farma Stock Move` and saving
   it raised `ValidationError: Farma stock moves are append-only and cannot be
   edited. Append an Adjustment stock move instead.` ✔
3. **Permissions**: `has_permission("Farma Item", "read", user="worker@farma.test")`
   → `False` (desk-less Worker); `has_permission("Farma Item", "read",
   user="Administrator")` → `True`. API access with the desk-less Worker role
   works (see HTTP checks). ✔
4. **Ping settings**: set `release_url`, `apk_url`, `release_notes` in
   `Farma Settings`, saved; guest `GET /api/method/farma.api.ping` immediately
   returned those values. ✔
5. **API users**: users created with only a Farma role (`desk_access = 0`) got
   API keys; token auth succeeded. Note: Frappe stores only a hash of
   `api_secret`; after saving, the field reads back as `***`, so the plaintext
   must be captured when generated (documented in README). ✔
6. **Bridge enabled while ERPNext is NOT installed** (`erpnext_bridge_enabled
   = 1` on this bench):
   - `sync_push` of a new item + stock move → HTTP **200**, both accepted,
     records stored and pullable with exact payloads;
   - `Farma Bridge Log` gained an `Error` row: entity `bridge`, action `check`,
     error "ERPNext is not installed on this site; the Farma ERPNext bridge is
     disabled.";
   - `retry_bridge` as Owner → HTTP **417** `ValidationError` with message
     "The ERPNext bridge is disabled or ERPNext is not installed on this site.
     Enable it in Farma Settings first.";
   - bridge was switched back off afterwards. ✔
   This verifies the "never break sync" requirement, not the ERPNext writes.

## 6. Not verified — be explicit

- **ERPNext mirroring writes** (Item, Item Group, UOM, Warehouse, Batch, Stock
  Entry submit, batch rows, retry flow): ERPNext was **not** installed on the
  verification bench. `farma/erpnext_bridge.py` was written against ERPNext v16
  source (version-16, e.g. 16.37.0) and its gating/degradation paths were tested
  live, but an actual ERPNext mirror run is unverified. First real-world run
  should be on a site with ERPNext + a Company; check `Farma Bridge Log`,
  `erp_error` fields and `retry_bridge`.
- **Remote deployment** to the `dev` host (`~/bench-casa`, site
  `farma.bantoo.app`): not performed from this environment. The local
  `~/bench-casa` path was empty and the remote host was not reachable here;
  `https://farma.bantoo.app/api/method/farma.api.ping` currently answers with
  "App farma is not installed". The README documents the exact steps that were
  verified on the local bench; the remote install itself still has to be run
  there.
- **Real Android device ↔ this server**: the HTTP API was exercised with the
  same transport/JSON shapes and error parsing rules as the Android client;
  the device run is the Android workstream.
- **Frappe versions other than 16.69.1**, PostgreSQL, multi-process concurrent
  pushes (only a simulated create race in unit tests), `bench run-tests`
  harness (pure suite + HTTP script were used), load/performance, rate limiting
  and backups.
- Node/Yarn asset build: the app ships no frontend assets (and the bench's
  `yarn install` for the *frappe* app failed in this offline-ish sandbox; it did
  not affect API or Desk form/list behaviour exercised here, and Farma itself
  has no `package.json`).

## 7. Reproducing the live check on another site

1. Install the app on a Frappe v16 site (see README; make sure `farma` is in
   `sites/apps.txt`, installed into the bench env, `install-app farma` then
   `bench migrate`).
2. Create three enabled users with API keys and any Farma role (or no Desk
   role): owner, worker, outsider. (Owner/Worker/Outsider are just three
   distinct accounts — membership is created by the test itself.)
3. Point the script at the site with `--url` and the keys via flags or
   `FARMA_*` environment variables. The script creates a new farm with random
   ids/codes, so it can be re-run; delete that test farm afterwards if desired.
