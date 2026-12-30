# Farma sync contract (MVP, v1)

This is the contract between the Android app and the Frappe v16 app in `frappe/`.
It is deliberately small: the phone is always the source of truth for what the user
just recorded; the server stores, reports and mirrors. The app works with no server.

## Transport and auth

- Base: `{site_url}/api/method/farma.api.<method>`
- Auth header for every call except `ping`: `Authorization: token <api_key>:<api_secret>`
- POST bodies are `application/x-www-form-urlencoded`; JSON values are passed as JSON
  strings (e.g. `records=[...]`, `farm_code=ABC12345`).
- Errors: non-2xx HTTP, or a JSON body with `exc` / `message` explaining the failure.
  Successful custom methods return `{"message": {...}}`.
- Site URLs are normalised without a trailing slash. HTTPS is strongly recommended;
  HTTP is allowed only for local testing.

### `ping` (guest allowed)

`GET|POST farma.api.ping`

```json
{
  "app": "farma",
  "version": "0.1.0",
  "release_url": "https://github.com/OWNER/farma/releases/latest",
  "apk_url": "https://github.com/OWNER/farma/releases/latest/download/farma-android.apk",
  "release_notes": "What changed in this update."
}
```

`release_url`, `apk_url` and `release_notes` may be blank; the client then uses its
built-in defaults. The client also accepts a standalone JSON update manifest at any
URL (same shape plus `version_code`), for self-hosters.

### `join_farm`

`POST farma.api.join_farm` with `code`.

Adds the authenticated user as a `Worker` member of the farm with that code (if not
already a member) and returns:

```json
{"farm": { ...farm payload... }, "role": "Worker", "members": [ ...member payloads... ]}
```

Unknown code → clear error. This endpoint is only usable with server credentials;
standalone users never need it.

### `sync_push`

`POST farma.api.sync_push` with `farm_code` and `records` (JSON array).

Each record:

```json
{"entity": "feeding", "record_id": "<uuid>", "payload": { ... }, "updated_at": 1790000000000}
```

- The **farm record is always sent first**. If the farm code does not exist yet, the
  server creates the farm from that payload and makes the caller its `Owner`. If the
  farm exists and the caller is not a member, the push fails with a permission error.
  Clients must reject joining by creating a farm with an existing code; they should use
  `join_farm`. A locally generated code that collides is reported back as a conflict.
- Batch size: at most 100 records per call. Client sends the farm first, then dirty
  records in dependency-free order.
- Last-write-wins for normal entities: accept when the incoming `updated_at` is
  greater than or equal to the stored client timestamp. Reject older writes with
  `accepted: false`, `reason: "newer_on_server"`; the client will pull the server copy.
- `stock_move` is append-only. A duplicate `record_id` is accepted as a no-op with
  `reason: "duplicate"`; an existing move is never overwritten.
- `member` is server-managed and is never pushed.
- Response:

```json
{
  "results": [
    {"entity": "feeding", "record_id": "<uuid>", "accepted": true},
    {"entity": "item", "record_id": "<uuid>", "accepted": false, "reason": "newer_on_server"}
  ],
  "server_time_ms": 1790000000000
}
```

Accepted records are committed before the response. A server-side validation failure
marks that record `accepted: false` with `reason: "invalid"` and a short `detail`; other
records in the batch continue.

### `sync_pull`

`POST farma.api.sync_pull` with `farm_code`.

Returns the full farm snapshot for a member (MVP is snapshot sync; five years of a
small piggery is still small). The server returns all non-deleted records, including
append-only stock moves, plus server-managed members:

```json
{
  "farm": { ...farm payload... },
  "role": "Owner",
  "members": [ ...member payloads... ],
  "records": [
    {"entity": "item", "record_id": "<uuid>", "payload": { ... }, "updated_at": 1790000000000}
  ]
}
```

The client merges: for normal entities apply remote only when `remote.updated_at` is
newer than the local copy; for stock moves insert missing ids only. The client role is
taken from `role` (or the caller's member row) on every pull.

### Photo upload (post-MVP, not required for the first release)

Captured photos are stored locally and referenced by `photo_path`. Binary upload to
Frappe is deliberately out of scope for v1 so the first release never blocks a record
on a slow connection.

## Entities

Common conventions:

- `id` is a client-generated UUID string. For `farm`, `id` is the farm id.
- All timestamps (`created_at`, `updated_at`) are epoch milliseconds (UTC).
- Dates (`date`, `next_date`, `expiry_date`, `follow_up_date`,
  `withdrawal_end_date`, `completed_at`) are `YYYY-MM-DD` local farm dates.
- Booleans are `0`/`1`; the client accepts `true`/`false` too.
- Numbers are JSON numbers. Round money/quantities only for display.
- `components_json` is a JSON **array** in the payload. The server may store it as JSON
  text internally but must return it as an array.
- `photo_path` is a device-local file path, opaque to the server. It is carried through
  sync only to preserve a record's shape; a portal must not treat it as a URL.

### farm

`id, name, code, production_type, currency, weight_unit, feed_unit, feed_bag_kg, default_withdrawal_days, owner_name, created_at, updated_at`

### member (server-managed, read-only)

`id, farm_id, user, display_name, role, active, updated_at`

Roles: `Owner`, `Manager`, `Worker`, `Viewer`. Id equals `<farm_code>:<user>` or any
stable unique string. Only Owner/Manager may change farm settings in the app.

### item

`id, farm_id, name, category, unit, reorder_level, batch_no, expiry_date, withdrawal_days, supplier, notes, photo_path, archived, created_at, updated_at`

`category`: `Feed | Medicine | Chemical | Seed | Product | Other`.
`unit`: free text, default suggestions `Bag, kg, Litre, Bottle, Dose, Piece`.

Stock is **derived** from stock moves; items do not carry a stock field.

### stock_move (append-only)

`id, farm_id, item_id, item_name, delta, unit, date, reason, ref_type, ref_id, note, created_by, created_at, updated_at`

- `delta` is signed: positive adds stock, negative removes.
- `reason`: `Opening | Purchase | Feed | Mix | Treatment | Adjustment | Return | Other`.
- `date` is the accounting date used for as-of balances (normally today).
- Stock on hand = sum of `delta` for an item (or for an item where `date <= D` for an
  as-of report).
- To correct a mistake, append an `Adjustment` move; never edit a move.

### livestock

`id, farm_id, species, name, category, tag, is_individual, count, photo_path, notes, archived, created_at, updated_at`

- Group/pen/batch: `is_individual = 0`, `count >= 0`.
- Individual animal: `is_individual = 1`, `count` is 0 or 1, `tag` is the identifier.
- `species` values used by the report: `Pig, Goat, Sheep, V.chicken, Ducks, Geese, Guineafowl`; other values are allowed and sorted after these.

### livestock_event

`id, farm_id, livestock_id, species, type, count, date, note, photo_path, created_by, created_at, updated_at`

`type`: `Birth | Mortality | Sold | Culled | Purchase | Adjustment`. `count` is a
positive magnitude. The app applies the sign to the livestock record at save time
(Birth/Purchase +, Mortality/Sold/Culled −, Adjustment signed as stored in count).
The daily report aggregates Births, Mortality, Sold and Culled for the date.

### ration

`id, farm_id, name, output_item_id, output_item_name, components_json, notes, created_at, updated_at`

`components_json`: `[{"item_id": "...", "item_name": "Maize", "parts": 60}]`.
Parts are relative; quantities are computed as `output_qty * parts / sum(parts)`.

### mix_batch

`id, farm_id, ration_id, ration_name, output_item_id, output_item_name, output_qty, output_unit, components_json, date, note, photo_path, made_by, created_at, updated_at`

`components_json`: `[{"item_id": "...", "item_name": "Maize", "parts": 60, "qty": 6}]`.
The app creates the stock moves (`Mix`: negative for ingredients, positive for the
output item) at the same time as the batch.

### feeding

`id, farm_id, livestock_id, livestock_name, date, feed_item_id, feed_item_name, qty, unit, meal, note, photo_path, created_by, created_at, updated_at`

- `qty` is a positive number in the feed item's unit (bags by default; decimals like
  `0.5` are valid).
- `meal`: `Morning | Midday | Evening | Other`.
- Creating a feeding creates a `Feed` stock move with `delta = -qty`.

### operation

`id, farm_id, template_key, activity, icon, scope_type, scope_id, scope_label, date, next_date, repeat_days, status, notes, photo_path, completed_at, created_by, created_at, updated_at`

- `template_key`: e.g. `deworming`, `biosecurity`, `sampling`, `farrowsure`, `dip`,
  `farrowing`, `weaning`, `tooth_clipping`, `tail_docking`, or `custom`.
- `scope_type`: `farm | livestock`; `scope_id` is null for the whole farm.
- `status`: `Pending | Done | Skipped`. Overdue is derived (`Pending` and `date < today`).
- `next_date` is the planned next occurrence. `repeat_days` (nullable) is used to
  prefill the next occurrence's date when completing; completing creates a new pending
  operation at `next_date` when one is set.

### treatment

`id, farm_id, livestock_id, scope_label, diagnosis, medicine_item_id, medicine_name, qty_used, unit, dose_note, date, follow_up_date, follow_up_done, follow_up_of, withdrawal_days, withdrawal_end_date, notes, photo_path, treated_by, created_at, updated_at`

- `qty_used` is deducted from the medicine item in the item's own unit (creates a
  `Treatment` stock move).
- `dose_note` is free text for the per-animal dose, e.g. `2 ml per pig`.
- `follow_up_done` is `1` once a follow-up treatment has been linked.
- Follow-up treatment record sets `follow_up_of` to the parent treatment id.
- `withdrawal_end_date` = `date + withdrawal_days` when days > 0, else blank.

### sample

`id, farm_id, livestock_id, scope_label, type, avg_weight, sample_count, description, date, note, photo_path, created_by, created_at, updated_at`

- `type`: `Weigh-in | Feed sample | Other`.
- For `Weigh-in`: `avg_weight` in kg and `sample_count` > 0.
- For other samples: `description` is required; `avg_weight` may be null.

## Merge and failure rules (client)

1. Local writes always succeed (even with no stock, sync or network) and mark the row
   `dirty = 1`; stock moves are immutable once written.
2. Sync = push dirty rows (farm first, then batches of 100), then pull snapshot and
   merge. A rejected older write is overwritten by the pulled server version.
3. Network/auth/validation failures leave dirty rows untouched and show a clear,
   non-blocking message with a retry action. Nothing recorded is ever discarded because
   sync failed.
4. The app never blocks recording on validation that the farm may not care about; for
   example feeding more than stock on hand is allowed and shows a negative balance and
   low-stock warning instead.
