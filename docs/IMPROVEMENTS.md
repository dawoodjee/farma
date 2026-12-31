# Farma — product, growth & launch plan

Companion to the v0.2 [`docs/REPORT_SYNC_CONTRACT.md`](REPORT_SYNC_CONTRACT.md); the earlier
[`docs/SYNC_CONTRACT.md`](SYNC_CONTRACT.md) still describes the v0.1 endpoints. This document
covers the product layer around the sync contract: the daily WhatsApp report, low-literacy
UX, growth loops, trust/data quality, the roadmap and launch notes. The landing page in
[`web/`](../web/index.html) implements the public-facing version of the v0.2 story.

Public repository: <https://github.com/dawoodjee/farma> · Android releases:
<https://github.com/dawoodjee/farma/releases/latest> (v0.2.0 is released; v0.1.0 stays in
Releases history).

> **Read this first.** The v0.2 section below is the current product. Sections (a)–(f)
> after it are the detailed v0.1-era thinking and the later roadmap; they are kept because
> most of the ideas still apply, but where they say "built now", "in the MVP" or "in the
> app", read that as the v0.1.0 multi-module build unless the v0.2 section says otherwise.
> The modules cut in v0.2 are listed explicitly below.

---

## v0.2: the single-page reset

**Status at the time of writing.** Farma v0.2.0 is released: the signed single-page Android
APK is on GitHub Releases, the Frappe v0.2.0 backend (`daily_report_save` /
`daily_report_pull`) is deployed at <https://farma.bantoo.app>, and hosted sync was verified
end-to-end before release (new-farm auto-provision, edit → validated sync, pull from a
second setup with the farm key, invalid rejection and stale-write protection). Android JVM
tests: 112 pass. Backend: 60 new + 92 existing unit tests pass, with 18 new live guest HTTP
checks. The release replaces v0.1.0 at the same GitHub latest-release URL; v0.1.0 remains in
Releases history. Nothing here is a claim that a hosted demo, Play Store listing, user count
or testimonial exists.

### What was cut, and why

v0.1.0 was a broad piggery app: tabs, herd groups and individual tags, a stock catalogue and
ledger, feed mixing/rations, piggery routines and a calendar, health/treatments with
withdrawals, weigh-ins/samples, photos and a team roles UI. That was a lot of surface area
to learn, test and keep trustworthy. The job the farm actually does every day is smaller:
count the animals, note what changed, record feed and send the report.

So v0.2 removes, from the app UI:

- tabs/dashboard and every screen beyond the one scrollable page;
- herd groups, individual animals and tags;
- the stock catalogue, medicines/chemicals, stock ledger and any feed-mixing/ration UI;
- calendar, routines and reminders;
- health, treatments, follow-ups and withdrawal periods;
- weigh-ins and samples;
- photos and notifications that depended on the removed modules;
- team roles, permissions and account switching (there are no accounts or roles in v0.2).

Cut does not mean deleted from history. The v0.1.0 release stays in Releases history and its
backend endpoints/DocTypes remain in `frappe/` untouched. Some removed ideas may return later
as optional, separate modules (see Roadmap), but none is in v0.2 and none should be described
as current.

### What the v0.2 page captures

One scrollable page, opened straight onto the day's work:

- **LIVESTOCK COUNT** — one row per species with `−` count `+`; tap the number to type it.
  Defaults: Pig, Goat, Sheep, V.chicken, Ducks, Geese, Guineafowl.
- **TODAY'S CHANGES** — four steppers: Births, Mortality, Sold, Culled.
- **FEED** — a row per feed with two steppers: **Left** (balance in bags) and **Used today**.
  Recording use lowers the balance; adding feed received is `+` on the balance. Defaults:
  Maize, No. 3, Weaner, Grower, W. Pellet. Left is the balance the report prints as
  `FEED BALANCE`; there is no opening/purchase/wastage ledger in v0.2.
- **Edit list** — a sheet to add or remove species and feed rows (the defaults are only a
  starting point).
- **DAILY REPORT** — a live preview that rewrites on every tap, with **Share on WhatsApp**
  and **Copy** above it.
- Sync status and settings: farm name, your name, farm key copy/share invite, sync now,
  optional self-hosted server, check for updates, start over.

First run offers **Start a new farm** (farm name, your name → a farm key is generated on the
phone; the seeded report is saved and syncs if online) or **Join with a farm key** (pull;
needs a reachable server and an existing farm). Each new day is seeded from the previous
report: counts and balances carry, used/events reset. Data is stored locally in SQLite. On
the page, the Used `+` waits when Left is below 0.5 ("Add feed first"), and share is disabled
until the report is valid.

The v0.2 report (exact sample; also on the landing page):

```text
FARMA DAILY REPORT
Mwamba Piggery
30/12/2026

LIVESTOCK COUNT

Pig: 649
Goat: 9
Sheep: 35
V.chicken: 4
Ducks: 36
Geese: 9
Guineafowl: 4

Births: 0
Mortality: 0
Sold: 0
Culled: 2

FEED BALANCE

Maize: 0
No. 3: 0
Weaner: 0
Grower: 0
W. Pellet: 0

FEED BAGS USED TODAY

Maize: 4
No. 3: 30
Weaner: 1
Grower: 1
W. Pellet: 0.5

— Recorded with Farma
```

- Date is `dd/MM/yyyy` on the report (`report_date` is `YYYY-MM-DD` in the sync payload).
- Row order is the user's order; defaults are as above.
- Numbers are compact (0, 4, 0.5, 0.25; integers have no `.0`); no `bag` suffix on numbers —
  the heading carries the unit.
- The message always ends with `— Recorded with Farma`. There is no `ATTENTION` section, no
  toggle, no `FEED CHECK`, no "as of" time and no totals in v0.2. Those remain later ideas in
  section (a).
- The farm name and reporter name are set at setup; the farm name appears in the header, the
  reporter name travels in the payload and stored report (not printed in the message).

### Validation and hosted sync model

**Farm key = capability.** A farm is identified by a high-entropy key `FRM-XXXX-XXXX-XXXX`
(12 random characters from 32 unambiguous symbols = 60 bits; excludes I, O, 0, 1), generated
on the phone with a CSPRNG and stored with the farm profile. There is no account, email,
password or API key in the simple app. The server trims and uppercases keys, rejects invalid
formats and auto-provisions a farm on the first valid save. Anyone holding the key can **view
and edit** that farm's reports — a deliberate bearer capability for a minimal hosted client.
The app warns the owner to share it only with the team. There is no listing of farms by key
and no anonymous cross-farm read. Key rotation, invites/members and an audit trail are not
built yet (see Next).

**Hosted-first, self-host optional.** The default base URL is <https://farma.bantoo.app>.
Self-hosters can override the server in settings; the app then uses that Frappe v16 site with
the same contract. The hosted endpoint is live for v0.2. If the server cannot be reached, a
join or sync fails and the app says so clearly; local recording and the report never depend
on the server.

**Two endpoints, one report per farm per day.**

- `POST {base}/api/method/farma.api.daily_report_save` — form params `farm_key` and `report`
  (JSON string). Guest-accessible; authenticates only by `farm_key`.
- `POST {base}/api/method/farma.api.daily_report_pull` — form param `farm_key`; returns the
  stored reports for the farm (most recent 1,000), sorted by date.
- Identity is (`farm_key`, `report_date`). Incoming `updated_at` (client epoch ms) is
  compared with the stored timestamp: older → `stale` (the response carries the current
  canonical report; nothing is modified); equal or newer → validate, store and return the
  canonical report (equal is idempotent). A newer edit wins; an old phone cannot overwrite it.
- Accepted, invalid and stale results are HTTP 200 with a structured `message` envelope
  (`accepted: true|false`, `reason`, `errors`, canonical `report`, `server_time_ms`), so the
  app can show clear messages and keep working offline. Network/server failures are transient
  sync errors; the local report stays dirty until a sync succeeds.
- Validation (the phone mirrors it; the server is the final authority): `report_date` is a
  real date, `YYYY-MM-DD`, not before 2000-01-01 and not more than one day after the server's
  UTC date; `farm_name` 1–80 chars trimmed; `reporter_name` 0–80; 1–50 unique species rows
  (case-insensitive), species 1–40 chars, count integer 0–1,000,000; `events` has all four
  integer keys (births, mortality, sold, culled) 0–1,000,000; 1–50 unique feed rows, name
  1–50 chars, `balance` and `used_today` numbers 0–10,000,000 with at most 2 decimals;
  `updated_at` integer ≥ 0; payload ≤ 64 KiB. Booleans, strings, nulls, NaN and infinities
  are invalid.
- Server-computed `totals` (livestock, births, mortality, sold, culled, feed_used,
  feed_balance) are never trusted from the client. Row order is preserved.

**Structured storage for further processing.** Accepted reports are stored as a Frappe
`Farma Daily Report` parent record with child tables `Farma Daily Report Livestock` and
`Farma Daily Report Feed`, linked to the farm key, with farm
name, reporter name, totals, validation metadata (`status: valid`, version, validated_at) and
both timestamps. One record per farm key + date, idempotent upsert. Reports are listable and
viewable in Frappe Desk like any DocType, and the read API returns the canonical JSON. That is
the read surface for later work: CSV export, feed reconciliation, owner reporting, co-op
dashboards and other server-side processing can be built without touching the phone. v0.1's
token-auth endpoints and DocTypes stay unchanged for the v0.1 app and desk-managed teams; the
simple app does not call them.

**Security notes.** The farm key is the only secret and it is a bearer capability: treat it
like a shared team password. Do not put it in the printed report, a public page or a forwarded
screenshot. Anyone with the key can view/edit the farm's reports, so share deliberately until
rotation exists. Use HTTPS on self-hosted sites. The server does not create a Frappe user for
simple reporters; Desk access stays with administrators.

### Deliberately simple vs next improvements

**Deliberately simple in v0.2:** one page, one report, one shared key; no roles, no history
UI, no ledger, no catalogue; last-write-wins per day; no account recovery beyond the key
itself; no export; only what is on the page appears in the report. This is a deliberate reset:
the daily habit has to be easy before anything is added back.

**Next improvements (rough order; none are in v0.2):**

| Idea | Why it earns its place | Notes / depends on |
| --- | --- | --- |
| **Report corrections, versioning and audit** | v0.2 keeps one current report per day; a mistaken sync is corrected by editing and syncing a newer report, which overwrites the old one with no trail. History/audit is needed before reports are used for money or compliance. | Server-side version rows, "last edited by/at", a corrections log; consider keeping superseded reports in history. |
| **Feed received and wastage reconciliation** | Left is maintained directly and can drift; "used 30 with 0 balance" hides whether feed was received, spilled or lost. A simple received/wastage/count check makes the balance trustworthy. | Could be a lightweight "received / used / wastage / counted" block before any full ledger returns. |
| **CSV/export and downstream processing** | Reports are already structured in Frappe; an export or simple report view lets owners, co-ops and accountants use them. | Start from Desk or the read API; needs a privacy/consent decision for sharing beyond the team. |
| **Per-species changes** | v0.2 records one set of births/mortality/sold/culled for the farm; mixed farms may want allocation per species or batch for useful analysis. | Keep the simple total default; make allocation optional. |
| **Farm-key rotation and team invites** | A bearer key cannot be un-shared; a leak currently means starting a new key/farm. Invites via WhatsApp would help teams join. | Rotation/re-key and a migration path; member list; optionally revocable or device-bound tokens later. |
| **Offline join** | Joining needs a reachable server because it pulls the farm; entering a key offline should still work and pull when online. | Cache key/profile; clear "will pull when online" state. |
| **Read-aloud and local languages** | The page and report are text; low-literacy users benefit from hearing them. Local-language labels and report headings come after. | Android TTS offline where a voice is installed; agree terms with farmers first. |
| **Same as yesterday / quick presets** | Repeating unchanged counts and usual feed amounts cuts taps further. | Low risk; keep it optional. |
| **Guided demo farm** | A sample farm lets a new team try the page before entering real numbers. | v0.2 first run is Start/Join with a farm key. |

Other ideas from the v0.1-era sections below (health, calendar, stock catalogue, weigh-ins,
rations, teams UI, public pages, leaderboards) are **later** candidates, not current or
committed. They would return only as optional modules if farms ask for them after the simple
core is trusted.

### How to read the rest of this document

- **Sections (a)–(f)** retain the detailed v0.1-era thinking: report improvements, the
  low-literacy audit, growth loops, trust work, phases and checklists. Much of it remains
  useful and has been kept rather than rewritten away.
- Status labels there have been adjusted where they would contradict v0.2: code that was
  v0.1-only is marked **v0.1 only — cut in v0.2**; the v0.2 report sample above is
  authoritative where an older proposed report differs.
- Anything described as "built now", "in the MVP" or "in the app" in those sections refers to
  the **v0.1.0 build** unless this section says it is in v0.2.
- The growth, trust and launch sections are a menu of later work. Treat them as a roadmap,
  not a description of what ships in v0.2.

---

**Status labels used in the v0.1-era sections below**

| Label | Meaning |
| --- | --- |
| **In v0.2** | In the current single-page app / hosted sync model (see the v0.2 section above). |
| **v0.1 only — cut in v0.2** | Existed in the v0.1.0 multi-module build; removed from the v0.2 app. Kept as an idea for later. |
| **Recommended next** | A follow-up for the v0.2 product, after the single-page reset lands. |
| **Later** | Needs new models, server features or field validation — not committed. |

> **Historical note.** The paragraphs and tables below were written against Android v0.1.0
> (the multi-module piggery app) and the v0.1 token-auth sync contract. v0.1.0 is still
> available in Releases history and its backend remains in `frappe/`, so this material is
> not discarded — but it is not a description of the v0.2 app.

---

## The short version (v0.2 — what to tell the user)

1. **Farma v0.2 is one scrollable page.** Livestock counts by species, today's changes
   (births, mortality, sold, culled), feed Left and Used today, and a live WhatsApp-ready
   `FARMA DAILY REPORT` with Share on WhatsApp and Copy. No tabs, no health, no calendar, no
   stock catalogue, no weigh-ins, no feed mixing and no team roles UI. The v0.1.0
   multi-module app stays in Releases history.
2. **Sync is part of the deal, and it is hosted-first.** Offline SQLite capture on the phone;
   sync defaults to <https://farma.bantoo.app> (self-host override in settings). A farm key
   `FRM-XXXX-XXXX-XXXX` is generated on the phone and shared with the team; no account,
   email, password or API keys. Reports validate on the phone and again on the server (the
   server is the final authority) and are stored as structured `Farma Daily Report` records
   in Frappe — usable in Desk and readable through `farma.api.daily_report_pull`.
3. **The farm key is a bearer capability.** Anyone holding it can view and edit that farm's
   reports. Share it only with the team; it is not printed in the report. Rotation, invites
   and an audit trail are next, not built.
4. **Trust in v0.2 is deliberately thin and visible.** Local-first writes; one current report
   per farm key + date; newer edits win with explicit stale protection; invalid reports are
   surfaced and never stored. Report corrections/version history, feed received/wastage
   reconciliation, CSV/export and backup are the next trust items — not v0.2.
5. **The growth loop is usefulness, shared.** A genuinely good, short daily report gets
   forwarded in the WhatsApp group it already belongs in; the invite is the app link plus the
   farm key. Shareable templates, public farm pages and leaderboards are later, opt-in loops
   with consent first. No spam, no fabricated proof, no referral payouts.
6. **The release is real and open, with honest status.** Android v0.2.0 is released, the
   Frappe v0.2.0 backend is deployed, and hosted sync at farma.bantoo.app was verified
   end-to-end before release. v0.2.0 replaced v0.1.0 at the same
   <https://github.com/dawoodjee/farma/releases/latest> URL (v0.1.0 stays in history). No
   Play Store listing, no hosted demo, no invented numbers. Source, backend and this plan
   are in <https://github.com/dawoodjee/farma> under GPL-3.0.

---

## (a) The daily WhatsApp report

> **v0.1-era report thinking, kept as the later report menu.** The v0.2 report is the simple
> format in the top section: the page's counts, changes, feed balance and feed used, ending
> `— Recorded with Farma` — no ATTENTION, no FEED CHECK, no as-of time and no totals. This
> section is the checklist for what could come after v0.2. Where it says "MVP" or "built
> now", read the v0.1.0 build unless a line is tagged **In v0.2**.

The report is the product's daily "aha" moment and its main distribution channel. The user
already sends it by hand; the app should produce it faster and make it more useful without
asking anyone in the WhatsApp group to learn a new format.

### Keep what already works

- **The familiar section names.** `LIVESTOCK COUNT`, `FEED BALANCE`, `FEED BAGS USED TODAY`;
  v0.2 adds today's changes under the count and keeps the same plain header.
- **Plain text in one message.** Works on every phone, forwardable, printable, searchable.
- **The species list and feed names the farm already uses** (`Pig`, `V.chicken`, `No. 3`,
  `W. Pellet`). These are the farmer's vocabulary; do not "correct" them. In v0.2 the rows
  are editable and keep the user's order.
- **No login for readers.** The report goes to the group the team already reads.
- **Short.** It is skimmed in about ten seconds, usually on a phone. The v0.2 sample is 36
  lines.

### Where the v0.2 report stands

The wins that matter are in the single-page build and should not be given back:

- **Farm name, date and section headers** in the message, so it is clear in a group or a
  forward which farm and which day it is.
- **A live preview** that rewrites on every tap — no separate report screen, no retyping.
- **Consistent plain integers** — no `Goat:09` / `Culled:02` / `Pig:649` mix — and compact
  quantities (`0`, `4`, `0.5`, `0.25`).
- **Every feed row is listed** for both `Used today` and `Left`, with explicit zeros, so
  absence is visible instead of ambiguous. Row order is the user's.
- **Share on WhatsApp and Copy** above the preview: WhatsApp-ready text; generating it needs
  no server. (Share opens Android's share sheet; it is not a guaranteed direct-to-WhatsApp
  hand-off without the chooser.)
- **The `— Recorded with Farma` footer** is always present (v0.2 has no signature toggle).
- **Not in v0.2:** the `ATTENTION` block (low stock, due/overdue activities, treatment
  follow-ups, active withdrawals) and its toggle, ledger-derived balances, feed check,
  verified zeros, totals, `(LOW)` flags and a readable date/as-of time. Those depended on
  modules v0.2 cut (treatments, routines, stock catalogue/ledger) or remain next ideas
  below. The v0.2 report contains **no ATTENTION section** — do not describe one as current.

### What still needs work (recommended next)

1. **The date is day-first and has no snapshot time.** `30/12/2026` is the familiar
   `dd/MM/yyyy`, but `06/10/2026` could be 6 October or 10 June, and a forwarded report has
   no "as of" time. Propose `Wed 30 Dec 2026` and `as of 18:40` in the farm's local time.
   (v0.2 keeps `dd/MM/yyyy`; no as-of timestamp yet.)
2. **No feed reconciliation.** v0.2's `Left` is a directly maintained balance: feed received
   is added with `+`, use lowers it, and a day is seeded from the previous report. There is
   no record of opening, received, wastage or adjustments, so "Used today" and "Left" cannot
   be tied together and missing feed never shows up. A lightweight `FEED CHECK` (received /
   used / wastage / counted) is the next trust win — see "Feed balance" below.
3. **Zero vs missing analytics.** Explicit zeros for feed rows are in v0.2, and the four
   changes default to 0 without a confirmation, so the report cannot yet tell "confirmed
   zero" from "not recorded" for movements. Add a daily close confirmation and an `—` marker
   for unrecorded values.
4. **No units or totals.** "Bags" is carried only by the `FEED BAGS USED TODAY` heading; bag
   weight is not stated and there is no total to check a delivery or a mistake. A unit note
   (`1 bag = 50 kg`) and `Total:` lines are next.
5. **No attention/low-stock flags.** v0.2 keeps balances non-negative (the Used `+` waits
   when Left is below 0.5 — "Add feed first") and raises no low-stock alert. Inline
   `(LOW)` / `(CHECK)` flags only make sense once a reconciliation check returns; keep them
   on the later list with it.
6. **PDF / image report cards** for owners who want a printable or pretty share — later than
   text because text is faster, lighter and works in any group.

The old hand-typed report showing `0` balance on every feed after 36.5 bags used is still the
clearest argument for feed reconciliation. v0.2 deliberately keeps the balance simple and
direct while the daily habit is proven; the received/wastage check is queued as the next
trust improvement. Keep the rest of this section as the checklist for the next report
iteration.

### Sample reports

**v0.2 — current.** The exact message is in the top section (`FARMA DAILY REPORT` /
`Mwamba Piggery` / `30/12/2026` / `LIVESTOCK COUNT` / changes / `FEED BALANCE` /
`FEED BAGS USED TODAY` / `— Recorded with Farma`). It is the one the app and the landing
page show, and it is the regression sample for the Android `ReportBuilder` tests.

**Earlier v0.1 proposal — NOT in v0.2; kept as a later direction.** Illustrative sample for
a fictional "Chisamba Piggery" (the totals reconcile: `68 + 0 − 36.5 − 2.5 = 29`). It assumes
modules v0.2 removed (treatments, routines, a stock ledger), so it can only return alongside
a reconciliation/alert design that fits the simple page:

```text
Farma · Chisamba Piggery
Daily report · Tue 06 Oct 2026 · as of 18:40

NEEDS ATTENTION
- Withdrawal until 09 Oct: Pig 14-07 (meat)
- Follow-up due today: Sow 21 (treatment review)
- Overdue 2 days: Deworming - Grower pen
- Low stock: No. 3 - 2 bags left (reorder at 5)

LIVESTOCK COUNT
Pig: 649
Goat: 9
Sheep: 35
V.chicken: 4
Ducks: 36
Geese: 9
Guineafowl: 4

Births: 0
Mortality: 0
Sold: 0
Culled: 2

FEED BAGS USED TODAY (1 bag = 50 kg)
Maize: 4
No. 3: 30
Weaner: 1
Grower: 1
W. Pellet: 0.5
Total: 36.5

FEED BALANCE (bags)
Maize: 9.5
No. 3: 2 (LOW)
Weaner: 8
Grower: 6
W. Pellet: 3.5
Total: 29

FEED CHECK (bags)
Opening 68 + Received 0 - Fed 36.5 - Other 2.5 = 29
Counted 29: matches book (2.5 wastage logged)

— Farma
```

The earlier proposal's readable `as of` day/time, unit note and totals, inline `(LOW)`
flags, `FEED CHECK`, verified zeros and attention block are all **Recommended next** (or
**Later**), not v0.2. **Do not add a farm-key footer to the report:** the v0.2 farm key is a
bearer capability — anyone holding it can view and edit the farm's reports — so printing it
in a message that might be forwarded would hand out edit access. The old v0.1 "farm code in
the footer" idea is superseded; if a shareable invite is ever printed, use the app link only.

### What changed, and why

Status column updated for v0.2: what ships in the single-page app is **In v0.2**; ideas that
depended on modules cut in v0.2 are **v0.1 only — cut in v0.2** or **Recommended next**.

| # | Change | Why it matters | Status |
| --- | --- | --- | --- |
| 1 | Keep the familiar section names | Zero relearning; old and new reports stay comparable | **In v0.2** (baseline) |
| 2 | `Daily report · Tue 06 Oct 2026 · as of 18:40` | Removes date ambiguity; makes late updates and forwards safe | **Recommended next** (v0.2 keeps `dd/MM/yyyy`, no as-of time) |
| 3 | Farm name + date + section headers | Identifies the farm and day in groups and forwards | **In v0.2** |
| 4 | `NEEDS ATTENTION` block at the top | Turns a log into a to-do list: withdrawal, follow-up, overdue task, low stock | **v0.1 only — cut in v0.2** (it depended on treatments, routines and the ledger); revisit only with a light alert/reconciliation design |
| 5 | Normalise numbers; `0` only when counted, `—` when not recorded | Makes values trustworthy and comparable; stops `0` doing two jobs | **In v0.2** for plain integers and explicit zeros on feed rows; **Recommended next** for missing-vs-zero (`—` / daily close) |
| 6 | `(1 bag = 50 kg)` and `Total:` lines | Explicit units; totals catch a mistyped entry instantly | **Recommended next** |
| 7 | `FEED BALANCE` shows what is left | Balance becomes "what's left", which can drive decisions | **In v0.2** as the Left balance from the page (directly maintained, never negative); derived ledger/low-stock alert were **v0.1 only**; reconciliation flags **Recommended next** |
| 8 | New `FEED CHECK` block | Exposes wastage and missing feed so the balance can be trusted | **Recommended next** |
| 9 | Order: counts → changes → balance → used → footer | Keeps the familiar reading order; the v0.2 message has no alerts or check | **In v0.2** for the simple order; check/alert placement is **Recommended next** |
| 10 | Footer `— Recorded with Farma` | A small, honest signature on a forwarded report | **In v0.2** (always on). A farm-key footer is **not recommended** — the key is a bearer capability |
| 11 | Daily close confirmation so `0` is verified | Makes a zero a fact, not a maybe | **Recommended next** |
| 12 | Share on WhatsApp + Copy | The report is ready to send without leaving the phone or needing a server | **In v0.2** |
| 13 | PDF / image report card | A printable or visual version for owners who want one | **Recommended next** |
| 14 | Compact mode, per-section toggles, translated labels | Fits different farms, groups and languages | **Later** |

### Formatting rules for the generator

These make the report deterministic and easy to test. The v0.2 rules come first; the later
bullets describe where the format can go next.

- **Plain text, no Markdown.** Uppercase section headers, no bullets in the v0.2 layout, no
  emoji, no `*bold*` by default: forwarded reports should read correctly in every app.
  (WhatsApp bold can be an opt-in setting later.)
- **Header.** `FARMA DAILY REPORT`, farm name, then the report date. v0.2 prints the date as
  `dd/MM/yyyy` (`30/12/2026`); `report_date` stays `YYYY-MM-DD` in the payload.
- **Sections, in order.** `LIVESTOCK COUNT` (species rows), the four changes (`Births`,
  `Mortality`, `Sold`, `Culled`), `FEED BALANCE` (feed rows), `FEED BAGS USED TODAY` (feed
  rows), then `— Recorded with Farma`. A blank line follows the title/farm/date, each section
  heading, the species block, the four changes, the balance block and before the footer. Row
  order is the user's order.
- **Numbers.** No leading zeros, no thousands separators, no trailing spaces, one space
  after the colon. Up to two decimals only when needed (`0.5`, `0.25`); round for display
  only. Keep integers plain (`649`, not `649.0`). No `bag` suffix on numbers — the heading
  carries the unit.
- **Units.** v0.2 assumes bags; the heading says `FEED BAGS USED TODAY`. A unit note
  (`1 bag = 50 kg`) and totals are **Recommended next**; never silently mix kg into a bags
  list.
- **Zero vs missing.** v0.2 lists every feed row in both parts with an explicit `0` when
  none was used or none is left, and the four changes print `0` for the default. The next
  rule is wider: `0` means counted and confirmed zero, `—` means not recorded; never print
  `0` because data is absent. v0.2 keeps balances non-negative; if a future reconciliation
  allows over-use, show it explicitly (e.g. `No. 3: -3 (CHECK)`) with an alert.
- **Species list.** The rows the farm keeps, in the user's order. Defaults: `Pig, Goat,
  Sheep, V.chicken, Ducks, Geese, Guineafowl`. Keep the farm's names; species are edited by
  the user, not "corrected".
- **Alerts.** Not in v0.2. If an attention block returns, keep it to a maximum of five lines,
  each ≤ ~60 characters, in priority order (withdrawal, follow-up, due/overdue operation,
  low/negative stock, missing records); show `+N more in Farma` beyond five and never claim
  an all-clear when checks could not run.
- **Readable date + as-of (Recommended next).** `EEE dd MMM yyyy` in the farm's local time
  and `as of HH:mm` in 24-hour time; "day" is the farm's local day, matching the contract's
  `report_date`.
- **Length.** Keep the default short: the v0.2 sample is 36 lines. A future `FEED CHECK` can
  be omitted when there is nothing to reconcile; compact mode can hide totals.
- **No money by default.** The report has no prices or costs; keep it that way so it is safe
  to read in a worker group. A separate owner/manager view can add costs later.
- **Optional `Notes:` line.** One short human note at the end, if a day needs context
  ("Water pump down, troughs filled by hand"). Not in v0.2; **Later**.

### Feed balance: the missing-feed problem

In v0.2, `Left` is a **directly maintained balance**, not a ledger:

- `+` on Left adds feed received; recording `Used today` lowers Left; each new day is seeded
  from the previous report (counts and balances carry, used/events reset).
- Left never goes below zero: when Left is below 0.5, the Used `+` waits with "Add feed
  first". That protects the numbers but also means a physical receipt must be added before
  it can be used.
- If a receipt is never added, Left is too low and recording use stops early. If feed is used
  but not recorded (spillage, a bag split between pens, feed given away), Left is too high
  and the balance only moves when someone records it. There is no record of opening,
  received, wastage or count adjustments, and no audit trail of either.
- The v0.1 stock ledger (`Opening`, `Purchase`, `Feed`, `Mix`, `Treatment`, `Adjustment`,
  `Return`, `Other`) derived balances from append-only moves, but it brought a stock
  catalogue, item setup, feed mixing and a larger UI that v0.2 deliberately cut. It stays in
  the v0.1 release and backend; it is not in v0.2.

A lighter path for the simple app is a **received / used / wastage / counted** block per
feed, which closes the gap without a catalogue:

- `Left carry-in + Received − Used today − Wastage/other = Expected left`; next to it, a
  physical `Counted` value when the team does one. That is the old `FEED CHECK` idea, reduced
  to the four numbers a single-page team can actually maintain.
- **Recommended routine:** add feed received when it arrives; record wastage as it happens
  ("0.5 bag spilled"); do a physical count weekly (daily for expensive feed) and compare.
  With the simple block, every bag has a recorded reason without bringing back a full ledger.
- When a feed does not reconcile, make the flag concrete:
  `Feed check: Maize 1.5 bags short - count 29, book 30.5` (**Recommended next**).
- **Opening/unknown balances:** a new feed starts at 0; a future version should mark a feed
  whose balance was never set as "not set" rather than presenting `0` as a verified count.
- If mixing returns later (it is cut in v0.2), mix transfers would net out across feeds at
  item level; if units cannot be reconciled, say `not checked` rather than printing a false
  `OK`.

### Zero, missing, and the 20-second "daily close"

Explicit zeros for feed rows are in v0.2, and the four changes default to `0`. The next step
is the wider rule: the report is only as honest as its zeros. Add a short close-out prompt on
the page: *"Anything to confirm for today? No births, deaths, sales or culls."* One tap
confirms all four zeros; the report then prints `0`. Until then, the report prints `—` for
unrecorded movement lines, optionally with `Not confirmed today: movements` near the top.
This is a small UI addition with an outsized effect on trust — an owner should never be told
"Mortality: 0" when nobody looked. **Recommended next.**

### Rollout for the report

- **In v0.2 (current):** WhatsApp-ready text generated live on the phone from the page —
  farm name, `dd/MM/yyyy` date, `LIVESTOCK COUNT`, births/mortality/sold/culled,
  `FEED BALANCE`, `FEED BAGS USED TODAY`, and `— Recorded with Farma`; consistent plain
  integers; every feed row with explicit zeros; user row order; Share on WhatsApp + Copy;
  validated on phone and server before/while syncing. No ATTENTION, no toggle, no feed check,
  no totals, no as-of time.
- **Recommended next (cheap, high value):** readable date + as-of time, a lightweight
  received/wastage/counted `FEED CHECK`, missing-vs-zero + daily close, inline `(LOW)` /
  `(CHECK)` flags once reconciliation exists, units + totals, PDF/image report card. Most use
  data the app can capture on the same page.
- **Later:** compact mode, per-section settings, translated labels and report headings,
  read-aloud of the report. A farm-key footer is not recommended (bearer capability); an
  opt-in read-only report link would need a separate design.

---

## (b) Low-literacy UX, ranked by impact vs effort

> **v0.2 note.** The low-literacy core that survived the reset: big steppers, plain words and
> the farm's own names, one scrollable page, an offline-first save and a report that is ready
> as you tap. The v0.2 app has no tabs, photos, routines, rations or demo farm. Rows tagged
> **v0.1 only — cut in v0.2** below are kept as later ideas.

Low literacy is the design constraint, not an afterthought: the user may read little
English, share a phone, wear gloves, stand in bright sun, and work with no signal. Rank
below: **impact** on a first-time low-literacy user, **effort** to build and test. Labels
follow the status key above.

| # | Idea | What it looks like | Impact | Effort | Status / phase |
| --- | --- | --- | --- | --- | --- |
| 1 | **Big +/- steppers** | A large number between two thumb-sized buttons; no keyboard for the common case. Hit targets ≥ 48 dp, hold-to-repeat, light haptic tick. This is the core interaction. | High | Low | **In v0.2** (core interaction: species count, changes, feed Left/Used) |
| 2 | **One task per screen** | "Record feeding", "Confirm treatment", "Share report" are separate, single-purpose screens with one big primary action. Back always means "not saved / leave". | High | Low–Med | **In v0.2** as one scrollable page + edit-list and settings sheets; separate task screens were v0.1 |
| 3 | **Icon/photo-first tabs and routine cards, always with a word** | Each piggery operation carries a template key and icon (`deworming`, `farrowing`, `dip`, ...); tabs and routine cards are icon/photo-first. Show icon + short plain label, never an icon alone. | High | Low | **v0.1 only — cut in v0.2** (no tabs or routine cards); custom/photo labels **Later** if photos return |
| 4 | **Plain words and the farm's own names** | "Feed used today", "Bags left", "Due today" instead of "inventory", "reconciliation", "workflow". Feeds, pens and animals are named the way the farm names them. | High | Low | **In v0.2** (copy: Left, Used today, Today's changes, Add feed first); keep it as a review rule |
| 5 | **Common value presets** | Quick chips (`0.5`, `1`, `2`, `5`) beside the stepper so a usual amount is one tap. Fewer taps, fewer typos. | High | Low | **v0.1 only — cut in v0.2** (one-tap amounts as **Recommended next**) |
| 5b | **"Same as yesterday" / repeat last ration** | A `Same as yesterday` button on feeding and a "repeat last ration" shortcut for the dishes and amounts that do not change. | High | Low | **Recommended next** (pairs naturally with presets) |
| 6 | **Forgiving by design** | No scary blocking rules: over-feeding is allowed and shows a negative balance + warning; mistakes are fixed with an `Adjustment` move, never by editing history. Undo where possible instead of "Are you sure?". | High | Low | **v0.1 only** for the stock ledger; v0.2 keeps non-negative steppers, the "Add feed first" guard and validation; undo/corrections **Recommended next** |
| 7 | **Offline-first with an honest status** | Every record saves on the phone first. Show "Saved on this phone" / "Pending sync (3)" / "Last synced 18:20" in plain words, never a blocking spinner. | High | Low–Med | **In v0.2** (SQLite local-first + sync status: Synced · validated / Syncing… / Offline · N waiting / error); conflict and sync-log detail **Recommended next** |
| 8 | **Colour with words and icons** | Green = done, amber = due/low, red = overdue/negative. Always paired with a word or symbol so colour is never the only signal; check contrast in bright sun. | Med–High | Low–Med | **Recommended next** |
| 9 | **Photo labels for feeds, items and tasks** | Camera photo becomes the tile for a feed bag, medicine bottle or custom operation. Recognisable without reading. Photos were captured and attached locally in v0.1.0. | Med–High | Medium | **v0.1 only — cut in v0.2** (photos are not in the simple app); **Later** if photo labels return |
| 10 | **Read aloud ("Listen")** | A speaker button reads the current screen or the daily report using Android's built-in text-to-speech; works offline where a voice is installed; always skippable. Very high value for non-readers. | High | Medium | **Recommended next** (top accessibility follow-up) |
| 11 | **Guided first run with a demo farm** | "Try a sample farm" before entering real data; three guided steps ending in a first shared report. Skip anytime. v0.2 first run is Start a new farm / Join with a farm key (no accounts); there is no guided demo farm. | High | Medium | **Recommended next** |
| 12 | **Voice entry for amounts and notes** | "Thirty bags" fills the stepper; the value is shown for confirmation before saving. Only where on-device recognition is reliable; never the only way to enter data. | Medium | High | **Recommended next** (not built; offline/off-language reliability is the main risk, so ship it behind a visible fallback) |
| 13 | **Audio notes** | Record a voice note instead of typing a note; stored locally with the record. Sync/upload follows the post-MVP media work (photo sync is already post-MVP). | High | High | **Recommended next** (not built; local-first audio recording is the cheap first slice) |
| 14 | **Local-language UI** | English at launch; translated labels and report sections once the English flow is stable and the terms are agreed with farmers. | High | High | **Recommended next** (not built; do after read-aloud, which is cheaper and proves the demand) |
| 15 | **Mixed-ration calculator** | Enter the target batch size and the app computes each ingredient from the parts ratio (already the model: `output_qty * parts / sum(parts)`), shown in bags. | Medium | Low–Med | **v0.1 only — cut in v0.2** (no feed-mixing/ration UI); revisit only if mixing returns |
| 16 | **One-handed, large-type layout** | Thumb-reachable primary buttons, nothing essential in the top corners, layout survives system font scaling and small screens. | Med–High | Low | **In v0.2** (one scrollable page, big steppers); test at 200% font scale |
| 17 | **Print/QR label for pens and feed bins** | A big QR or icon label on the pen/bin that opens the right record. | Low–Med | Medium | **Later** |

**Top five for the next cycle:** read-aloud, "same as yesterday" / repeat last feed amounts,
daily close + missing-vs-zero, the feed received/wastage check, and the guided demo farm
(with audio notes and local language after those). Steppers, plain words and an offline-first
page are already in v0.2; presets, photos and icon-first cards were v0.1.

### First-run & onboarding

- **No account wall — in v0.2.** There are no accounts, emails, passwords or API keys. The
  first run offers **Start a new farm** (farm name + your name → a farm key is generated on
  the phone) or **Join with a farm key** (pull; needs a reachable server and an existing
  farm). v0.1's farm-code + server URL + API-key join, account switching and roles are gone;
  v0.1.0 remains in Releases history.
- **The first three minutes should end in a shared report.** In v0.2 the page opens with
  seven species and five feeds already seeded; ask only for farm name and your name, let the
  team adjust counts and Left balances, then share the first report. That is the moment the
  product proves itself.
- **Offer "Try a sample farm" and "Start a new farm"** side by side (**Recommended next**).
  Sample data makes the first report meaningful without committing real numbers; v0.2 starts
  with editable defaults, not a demo farm.
- **Ask for permissions only when needed.** v0.2 needs the network for sync; there is no
  camera, microphone or notification module to ask for. Never request contacts.
- **Invite the team after the first value**, not before. The v0.2 invite is the farm key plus
  the app link (the app can share a short invite text: "Join our Farma daily report / Farm
  key: … / App: releases/latest"). The farm key is a bearer capability: share it only with
  the team, never in a public group or a forwarded report. QR/deep-link invites, key
  rotation and member management are **Recommended next**.
- **First-run checklist (dismissible):** check counts → record today's changes and feed →
  share the report → share the farm key with the team. Progress shown as simple ticks, not
  percentages.
- **Defaults teach by doing:** the page opens with the seven common species and five common
  feeds and the report already populated — "change what is different", not an empty form.
- **Activation event to optimise:** first report shared within 24 hours of first open.
  Design the whole first run backwards from that event.

### Onboarding the farm's existing data (important for the demo and for real users)

The user already has counts and feed names. The v0.2 page opens with the seven default
species and five default feeds; the team should change what is different rather than fill an
empty form: "Your counts today", "How many bags of each feed are left" (Left balances; add
received feed with `+`), "Your usual feeds". The edit list adds or removes rows. This gives
a useful first report the same day and makes `FEED BALANCE` real from day one.

---

## (c) Growth loops

> **v0.2 note.** The loop is now: a useful single-page daily report → forwarded in the team's
> WhatsApp group → a teammate installs the app and enters the farm key. There are no roles,
> accounts or farm-code + API-key join in v0.2; the farm key is the shared capability and must
> be treated as sensitive. Public pages, leaderboards, templates and shareable rations are
> later and opt-in, as below.

**Principle: the primary loop is usefulness, not virality.** Farma spreads because the
report is worth reading and the app is genuinely good to use. Every growth feature below
is downstream of that; none of them should add friction to recording.

### Primary loop: record → understand → share → join → record more

| Stage | What the user does | What Farma must nail | Signal to watch |
| --- | --- | --- | --- |
| Trigger | Feeds animals in the morning/evening | One page that opens on the day's work; big steppers; no setup wall | Daily active farms; recording before 10:00 / after 16:00 |
| Action | Counts animals, notes today's changes, records feed | Big steppers, editable rows, offline SQLite save, ≤ ~2 minutes a day | Records per active farm per day; time-to-first-report; sync success rate |
| Reward | Sees the day's report ready; shares it on WhatsApp | Clear, short report, ready as they tap; no retyping and no server needed to generate it | Reports shared per active farm per week; D7/D30 retention |
| Investment | Counts and balances carry into the next day; reports store on the server | Continuity that makes the daily habit worth it; export next so it is never a trap | Farms recording 4+ weeks; days seeded; reports stored and validated |
| Network | A worker, owner or neighbour sees the report and joins with the farm key | Farm key + app-link invite, clear Start/Join first run | Team members active per farm; new farms from shared reports |

**North-star candidate:** *farms sharing at least one daily report per week* (not
downloads, not registered users). It combines habit, usefulness and organic reach.

**Supporting metrics:** install → first record → first report shared within 24 h;
recording days per week; reports shared per farm per week; team members active per farm;
sync success rate; reports validated/stored per active farm; D7 and D30 retention. Collect
only with consent and keep it minimal (see trust section). Any number we publish must be a
real measured number.

### Loop 1 — WhatsApp report sharing (the product's natural distribution)

- **Mechanics:** the report is generated live on the phone and shared through Android's
  share sheet ("Share on WhatsApp") into whatever WhatsApp group or chat the user already
  uses. No WhatsApp Business API, no bot, no server call needed to generate it. Compose
  offline; send when signal returns. v0.2 also has **Copy** for pasting into a chat manually.
  **Share + Copy are in v0.2** (the share sheet is not a guaranteed direct-to-WhatsApp
  hand-off without the chooser); report upgrades in (a) are recommended next.
- **The hook:** the report itself is worth forwarding — clean counts, today's changes, feed
  used and Left, farm name and the familiar sections. v0.2 always ends with
  `— Recorded with Farma`. Recipients ask "what app is that?" — that question is the
  conversion event, so keep the message small and honest. **Do not add a farm-key footer:**
  the key is a bearer capability, and printing it would let anyone who sees the report view
  and edit that farm. Share the key separately, with the team only.
- **Guardrails:** the user initiates every share — never auto-post to groups, never auto-DM,
  no bulk sending, no scraping numbers from contacts, no WhatsApp automation outside the
  official share sheet/API. Treat the farm key as sensitive: anyone holding it can view and
  edit the farm's reports, so it is shared deliberately with the team, never printed on
  public pages or in reports, and rotated when someone leaves (rotation is **Recommended
  next**). No tracking pixels or shortened links in messages; when a share link is added,
  make it a plain link to the public project (<https://github.com/dawoodjee/farma>) or its
  releases page (<https://github.com/dawoodjee/farma/releases/latest>) and say what it is.
- **Later:** a small read-only report web view or PDF attachment for owners who want a
  printable copy; bilingual report option; read-aloud.

### Loop 2 — Team / farm-key invites (v0.2)

- **Mechanics:** the owner starts a farm and the app generates a `FRM-XXXX-XXXX-XXXX` key on
  the phone. To join, a teammate installs the app and enters the key ("Join with a farm
  key"); joining pulls the farm's reports and needs a reachable server. The app can share a
  short invite text: `Join our Farma daily report / Farm key: FRM-… / App:
  releases/latest`. There are no roles, accounts or per-user credentials: **the key is the
  membership.** v0.1's farm code + server URL + API key/secret + `join_farm` + Owner/
  Manager/Worker/Viewer flow stays in the v0.1 release and backend; the simple app does not
  call it.
- **Why it grows:** one owner brings several workers and family members; a worker who learns
  Farma on one farm may use it on their own small holding later. Reports reaching workers
  are also product demos.
- **Guardrails:** the farm key is a bearer capability — anyone holding it can view and edit
  that farm's reports. Share it only with the team and never print it in a report, a public
  page or a forwarded screenshot. Explain this plainly in the app before sharing. **Key
  rotation/re-key, an optional member list and revocable per-device tokens are Recommended
  next** and become important as soon as a farm has more than a handful of people or a
  member leaves. There is no listing of farms by key and no anonymous cross-farm read.
  Never allow joining by creating a farm with an existing key.

### Loop 3 — Shareable ration and operation templates (Later)

- **Mechanics:** rations and mix maths existed in v0.1 (**v0.1 only — cut in v0.2**: there
  is no feed-mixing/ration UI in the simple app). The sharing loop is **Later** (not built):
  if rations return, "Share ration" exports a
  plain-text card (`Farma ration — Grower: Maize 60, No. 3 25, ...`) and/or a QR/link;
  the recipient imports it with a preview and saves a copy. The same pattern works for
  operation schedules ("Deworming every 90 days", farrowing checklist) and custom
  operation templates. Do it after the portal/co-op groundwork, where link handling and
  consent already exist.
- **Why it grows:** a proven ration or checklist is social currency among farmers;
  sharing it brings the recipient into the app with a reason to open it. Templates spread
  between farms in the same co-op or WhatsApp group.
- **Guardrails:** share only the recipe (name, parts, steps), never the farm's stock,
  prices, mortality or history; the recipient sees "shared by [name]" and can edit before
  saving; never "vet-approved" unless a qualified vet actually reviewed it; no dosages or
  prescription templates without veterinary review; no paid template marketplace; no
  auto-import without a confirmation screen; attribution only with consent.

### Loop 4 — Opt-in public farm pages (Later)

- **Mechanics:** a farmer-owned page (farm name, district/region, species kept, a few
  production highlights, chosen photos, maybe a short story and a contact route) that the
  farmer publishes and shares with buyers, vets, co-ops or on social media. Default is
  private; every field is opt-in and previewable before publishing; revocable at any
  time. **Later** — needs new server models, consent tooling and moderation.
- **Why it grows:** farmers share their page to attract buyers and recognition; keeping
  it current means keeping records current; a page viewed by a neighbouring farmer is a
  product demo. Co-ops can curate member farms with member consent.
- **Guardrails:** explicit opt-in per field, a preview of exactly what is public before
  publishing, easy unpublish/delete; never publish location, phone numbers, owner/staff
  names, health or treatment records, financials, or animal-level data by default; only
  the farmer's own verified records, never inferred or fabricated stats; no auto-publish
  from reports; public pages must not expose the farm join code; take-down/consent
  process; comply with applicable data-protection law (for Zambia, the Data Protection
  Act No. 3 of 2021 — confirm with counsel, this is not legal advice); no selling or
  brokering of farm data.

### Loop 5 — Opt-in leaderboards (Later)

- **Mechanics:** start with co-op or district cohorts, not a global ranking. Rank
  *consistent daily recording* first; production metrics (e.g. feed efficiency, weaning
  weight) only with enough data, a stated period, and context (feed type, breed, scale).
  Farmers opt in and can hide themselves; co-op admins can run private boards with
  member consent. **Later** — after public pages and enough data density.
- **Why it grows:** recognition and friendly co-op competition drive complete records;
  a co-op board is a reason for the whole group to join; sharing a placement brings new
  farmers to the app.
- **Guardrails:** no shaming by mortality or size; don't rank on absolute numbers that
  simply reward big farms; show sample size and period; no pay-to-rank, no paid boosts,
  no prizes that reward entering false numbers; minimum data thresholds and outlier
  checks; self-reported data labelled as such; opt-in and reversible; never used to deny
  credit, insurance or services; no public farm-level data without consent.

### What we will not do

- No fabricated social proof: no invented farmer counts, testimonials, logos, ratings or
  "trusted by" claims. Publish real pilot results only when they exist and are consented.
- No referral rewards, cash/airtime bounties or multi-level schemes: they create spam and
  fake accounts, and they don't fit a free GPL tool. The reward is the product.
- No spammy WhatsApp automation, bulk messaging, unsolicited DMs, or joining groups
  uninvited. User-initiated shares only; respect WhatsApp's terms.
- No dark patterns: no fake countdowns, no "10 farmers are viewing this", no forced
  login, no holding data hostage.
- No default-public farm data, no selling data, no ads.
- No leaderboard or public page that could encourage unsafe practices (e.g. pushing
  weight gain or hiding mortality). Health and withdrawal safety come first.

### Pilot targets (to validate, not guarantees)

For a first v0.2 pilot of 3–5 farms over 2–4 weeks, set targets like: ≥ 80% of onboarded
farms share a report within 24 hours; ≥ 60% record on at least 4 days/week by week 3;
≥ 30% bring a teammate in with the farm key within 7 days; ≥ 90% of sync attempts succeed
without data loss; every farm's reports are stored and validated on the server. Export/backup
is not in v0.2, so make a backup plan (or ship export first) before a pilot that depends on
it. Write down real numbers after the pilot; until then, claim none.

---

## (d) Trust & data quality

> **v0.2 note.** The v0.2 trust model is deliberately small and is described in the top
> section: local-first SQLite, validation on phone and server, one current report per farm
> key + date, newer-edit-wins with stale protection, invalid reports never stored, structured
> Frappe storage and a read API, and a shared bearer farm key with no roles. The material
> after the v0.2 model below is the v0.1-era trust thinking (stock ledger, append-only moves,
> roles, token auth, audit trail, updater, backups), retained as the roadmap for what to add
> back. Its "built now" statuses refer to v0.1.0.

### The v0.2 trust model — what is structural now

- **Local-first capture.** Every tap writes to SQLite on the phone and the report builds
  there. A failed sync or no signal never loses the day's edits. A report stays dirty until a
  sync succeeds; the app shows Synced · validated / Syncing… / Offline · N waiting / Sync
  error.
- **Two-sided validation.** The phone checks the report before sharing or syncing, and the
  server validates the same rules again and is the final authority. Invalid input (nothing
  stored, farm not created), stale writes and accepted reports come back as structured
  results with human-readable errors. The app surfaces errors and does not silently discard
  an invalid report; share is disabled until the local report is valid.
- **One current report per farm key + date, last write wins with protection.** Identity is
  (`farm_key`, `report_date`). A newer `updated_at` replaces the stored report; an equal
  timestamp is an idempotent resend; an older one is rejected as `stale` and the response
  returns the current canonical report so the app can catch up. There is no history table in
  v0.2 — the current report is the record.
- **Server-computed totals.** `totals` (livestock, births, mortality, sold, culled,
  feed_used, feed_balance) are computed by the server, never trusted from the client; row
  order round-trips.
- **Farm key capability, no accounts.** A 60-bit key generated on the phone is the only
  credential. Anyone holding it can view and edit the farm's reports; there is no farm
  listing by key, no anonymous cross-farm read, no separate Frappe user for reporters, and
  auto-provisioning happens on the first valid save. This is a deliberate minimal-hosted
  trade-off, not a permissions model.
- **Structured storage and a read surface.** Accepted reports become `Farma Daily Report`
  parent + livestock/feed child rows in Frappe, with canonical JSON returned by save/pull,
  listable in Desk and usable by server-side jobs without the phone. v0.1's DocTypes and
  token-auth endpoints stay untouched.
- **Honest limits (v0.2).** No report corrections/history/audit trail; no roles, permissions
  or member removal; no key rotation; no CSV/export or backup tooling; no photos/attachments;
  no per-species changes. A lost phone before sync loses that day's unsynced edits, and the
  server is a mirror, not a backup. Device clock skew can affect which edit wins. These are
  the next trust items.

**v0.2 trust risk register (current):**

| Risk | Why it matters | Mitigation in v0.2 | Next |
| --- | --- | --- | --- |
| Farm key leaks | Anyone with the key can view and edit that farm's reports | 60-bit key generated on the phone; app warns to share only with the team; never print it in the report; no listing of farms by key | Rotation/re-key, member list, revocable device tokens, audit trail |
| Hosted server unavailable | Joining and syncing fail; the team cannot pull or save | Offline capture and report still work; local dirty state persists; clear sync status; self-hosted override available | Health check/status page, retry/queue polish, deployment runbook |
| Lost phone or lost server | Unsynced edits lost; stored reports gone if the site is lost | Sync keeps a server copy; one report per day limits loss to the current day | Export/backup, scheduled Frappe backups, tested restore drill |
| Correcting a synced mistake overwrites silently | No trail of who changed what; bad numbers can replace good ones | Stale protection stops an older edit; server returns the canonical report; validation blocks invalid input | Report corrections/versioning/audit before money or compliance use |
| Feed balance drifts | Left is maintained by hand; unrecorded receipt or use makes it wrong | Used `+` waits below 0.5; report shows the balance explicitly; validation keeps numbers non-negative | Received/wastage/counted reconciliation, opening-balance handling |
| Clock skew / late sync | An older edit can look newer and win | `server_time_ms` returned; stale check compares client timestamps | Warn on clock skew; server-side ordering or version history |
| Invalid or stale write overwrites | Trust in the report drops | Server validates and rejects invalid; stale rejected with the current report; invalid never stored | Visible conflict notice and sync log in the app |
| Shared phone, same key | Anyone on the phone can edit; no attribution beyond reporter name | `reporter_name` travels with the report; the key is shared only with the team | Per-device tokens, optional PIN/biometrics, audit trail |

> **v0.1-era trust material below.** These subsections describe the v0.1.0 app/backend
> (stock ledger, roles, token auth, photos, updater, backups) and are retained as later
> roadmap. They are not a description of v0.2.

### v0.1-era structural properties — stock ledger, roles, token auth (not in v0.2)

These are properties of the app and the sync contract. The sync mechanics
(`sync_push`/`sync_pull`, `join_farm`, roles) are implemented in the app/backend but
need a Frappe v16 site; **server sync is not live in v0.1.0**.

- **Stock is derived, not typed.** Items carry no stock field; stock on hand = sum of
  signed `stock_move` deltas. Applies to feed, medicine, chemicals and other inputs.
- **Append-only stock moves.** A move is never edited or overwritten. Mistakes are fixed
  with an `Adjustment` move. Duplicate `record_id`s are no-ops, so retrying a sync can
  never double-count stock. This is the backbone of trustworthy balances.
- **Feed and mix write moves automatically.** Recording a feeding creates a `Feed` move
  (`delta = -qty`); a mix batch writes ingredient-out and output-in moves together. The
  user records the event once; the ledger does the rest.
- **Local-first writes.** Every record succeeds on the phone even with no stock, no
  signal or no server, and is marked dirty for sync. A failed sync never discards a
  record; failures are non-blocking with a retry.
- **Who did what.** Records carry `created_by`, `created_at`, `updated_at`; members are
  server-managed. Audit trail exists at the data level.
- **Roles.** `Owner`, `Manager`, `Worker`, `Viewer`; the server enforces membership and
  permissions, and the client takes its role from the server on every pull. Only
  Owner/Manager may change farm settings in the app. Roles themselves are edited in
  Frappe Desk for now.
- **Local start + farm-code join.** The app starts with no account; accounts can be
  switched. To join an existing farm the owner supplies the server URL, API key/secret
  and farm code; the worker joins as `Worker` via token-auth `join_farm` — this needs a
  Frappe v16 site, and server sync is not live yet in v0.1.0. Farm settings (`currency`,
  `weight_unit`, `feed_bag_kg`, `default_withdrawal_days`, reorder levels) are
  configured by Owner/Manager in the app.
- **Withdrawal dates derived.** `withdrawal_end_date = date + withdrawal_days` when days
  > 0; the default comes from farm settings or the item. `follow_up_date` and
  `next_date`/`repeat_days` drive follow-ups and recurring operations; overdue is derived,
  not stored.
- **Bounded, predictable sync.** Batches of ≤ 100 records, farm first, snapshot pull;
  last-write-wins for normal entities accept equal-or-newer `updated_at`, reject older
  with `newer_on_server`; the client then pulls the server copy.
- **Photos are local.** The MVP captures and attaches photos locally (items, livestock,
  operations, treatments, samples, feedings, mixes); `photo_path` is device-local and
  opaque to the server. Binary upload to Frappe is explicitly post-MVP so recording
  never blocks on a slow connection — say "attached on this phone" rather than "uploaded".
- **Built-in updater.** The MVP includes an in-app version check and APK download/install.
  That is a growth and support win (no store account needed), and a trust surface: keep
  it on HTTPS, sign release APKs with a protected key, and treat the update manifest as
  a trusted input (see the hardening note below).

### Audit trail — absent in v0.2; history UI recommended next

> **Not in v0.2.** The simple app keeps one current report per day; there is no history or per-change audit. The v0.1 ledger/timestamps described here are history. Report corrections/versioning/audit is the top next trust item.

- Every stock move and record already keeps creator and timestamps. Add a simple
  per-item **history view**: "4 bags fed to Grower pen — 18:20 by Mwansa", "Adjustment
  −2.5 wastage — 17:05 by Owner". Show the reason on every adjustment and require a short
  note for `Adjustment`/`Other` moves so the trail is readable later.
- Never show stock as directly editable. If a user tries to fix a balance, the UI should
  explain "add a stock count or adjustment" in plain words.
- Keep deletes soft (`archived`) for items and livestock where the contract provides it;
  show archived records in history.

### Conflicts — LWW is in v0.2; make conflicts visible (recommended next)

> **In v0.2** the report-level last-write-wins and stale protection are live in the contract; the conflict notice/sync log below is next. The v0.1 record-level conflicts described here belong to the older multi-entity sync.

- LWW is the contract; append-only moves reduce stock conflicts to near zero. What can
  still happen: two phones edit the same animal/treatment/farm setting, or a phone's clock
  is wrong and its older edit wins because `updated_at` is a client timestamp.
- Show a plain-language notice when a pulled record replaces a local edit: "Updated on
  another phone — showing the latest version." Keep a small sync log (last success,
  pending count, rejected records with reasons).
- Guard against clock skew: take `server_time_ms` from responses and surface a gentle
  warning if the phone clock is clearly off ("Phone date looks wrong — set it for sync to
  merge correctly"). App time/date should use farm-local time consistently.
- Never silently drop a rejected record; replacement by the pulled version is the only
  overwrite, and the user should be able to see it happened. (Contract rule 2.)

### Updates & releases — updater in v0.2; harden before public launch

> **Kept in v0.2:** the built-in APK updater. The hardening notes below still apply; the v0.1 screens it mentions (stock, feed, etc.) do not.

- The built-in updater (`ping` release metadata / standalone manifest, APK download and
  install) is in the MVP. Before broad distribution: serve update metadata and APKs over
  HTTPS only; sign every release with the same protected keystore (never commit it);
  validate version codes so a downgrade or malformed manifest is rejected; show the
  version and a plain "What changed" before installing; keep a manual "check for updates"
  path; document self-hosted manifests; and test on a device with the previous version
  installed. A compromised update channel is the fastest way to lose farmer trust, so
  review it like any other write path. **Built now** for the updater; hardening is
  **Recommended next** before public launch.

### Backups & export — sync is not a backup (export not built in v0.2)

> **v0.2:** only validated daily reports are stored on the server, so a first export is report JSON/CSV rather than the entity list below. Export/restore and the restore drill are still **Recommended next**.

- The server snapshot is a mirror, not a backup: if the owner deletes their Frappe site or
  a phone is lost before syncing, data is gone. **Recommended next:** an Export button
  producing (a) a full JSON snapshot compatible with the sync payloads and (b) CSV files
  per entity (stock moves, feedings, livestock, treatments, operations) with a README
  line; plus an Import/Restore path and a "before you change phones" prompt. Schedule
  automatic server backups as part of Frappe deployment and document a restore drill in
  the install notes. **Later:** scheduled encrypted local backup to a file provider/SD.
- Keep exports in plain formats (JSON/CSV) so a farmer can leave with their data. This is
  both a trust feature and a GPL-spirit feature.

### Roles & permissions — v0.1 only, cut in v0.2 (later)

> **Not in v0.2.** There are no roles or members: the farm key is shared by the whole team and anyone holding it can view and edit. This subsection is retained for a later optional team/permissions model.

- **Owner / Manager:** record anything, change farm settings (currency, units, bag
  weight, withdrawal defaults, reorder levels). Membership and roles are managed on the
  server in Frappe Desk in the MVP.
- **Worker:** joins with the farm code + owner-assisted credentials (server URL + API
  key/secret); records daily work (feeding, events, operations, treatments, samples) for
  the farm; cannot change settings. The role is enforced server-side on sync and
  refreshed from the server on every pull.
- **Viewer:** read-only — useful for vets, extension officers, co-op staff or a family
  member who only wants the report. (Read-only public views come later.)
- **Not built yet:** QR/deep-link invites, in-app role or member management, approval
  before a join, rotating the farm code from the phone.
- **Recommended next:** clear member list with role and last activity, deactivate/remove
  from the app, approve-before-join for larger farms, rotate farm code, QR invites, and
  an optional device PIN/biometric lock for shared phones (local privacy without
  changing the sync model). Make the app explain, in one line, what each role can do.

### Vet disclaimers & withdrawal periods — not in v0.2 (later if health returns)

> **Not in v0.2.** Health, treatments and withdrawals were cut with the other v0.1 modules. The principle below (Farma is not a vet) still applies whenever health content returns.

- **Farma is a record-keeping and reminder tool, not a veterinarian.** It does not
  diagnose, prescribe or replace a vet or extension officer. State this plainly in
  onboarding/About, near treatment records, and on any public page.
- **No built-in dosages or treatment protocols.** `dose_note` is free text recorded from
  the product label or the vet. Templates (including `Farrowsure`, `Litterguard`,
  deworming and dip schedules) are reminders of what the farm already does — they are not
  medical advice and should not carry invented intervals; let the team lead configure the
  schedule. Product names are references, not endorsements; confirm usage rights before
  featuring brands on the landing page.
- **Withdrawal periods are safety-critical.** Store `withdrawal_days` per medicine/item
  with a farm default; derive `withdrawal_end_date`; show the date on the treatment;
  active withdrawals appeared in the v0.1 report's attention block (**v0.1 only — cut in v0.2**); Warn
  when an animal under withdrawal is being recorded as sold or culled (**recommended
  next**; warn, don't hard-block: never stop a farmer from recording reality; require a
  short reason to override and keep it in the audit trail).
- **Recommended next:** medicine expiry alerts (`expiry_date`, `batch_no` already exist),
  and a simple "withdrawal cleared" check in the animal view. Vet/extension disclaimer
  text should be reviewed by someone qualified; keep the wording in one place so it can
  be localised later.

### Privacy & data ownership — principles hold; the bearer farm key needs care before public features

> **v0.2:** a shared farm key replaces per-user API keys. The bearer-key caveats (anyone with the key can view/edit; never print it; rotate deliberately) and the privacy principles below still apply; the API-key mechanics are v0.1.

- Farm data belongs to the farmer. No ads, no data selling, no brokering. Sync is
  optional and self-hostable; the server only stores what the app pushes.
- Token auth per user (`api_key:api_secret`), HTTPS strongly recommended, API keys
  revocable; no shared server password baked into the app; each self-hoster uses their
  own site. API keys/secrets and the server URL are credentials: the owner enters them
  when setting up a worker's phone; they must never be printed in the report, shared in
  a group, or logged. The report's optional Farma signature and any later footer must
  stay credential-free.
- Before any public farm page or leaderboard: a short, plain-language privacy policy and
  terms, a consent flow with a preview of what will be public, a data export/delete path,
  and a review against applicable data-protection law. Before public distribution: Play
  Store data-safety disclosure accurate to actual behaviour; no analytics/crash reporting
  without consent; collect the minimum.
- Photos: local by default; never uploaded to a public page without explicit choice;
  strip or avoid location metadata if photos are ever uploaded.

### v0.1-era trust risk register (statuses refer to v0.1.0)

> Current v0.2 risks are in the v0.2 trust risk register above.

| Risk | Why it matters | Mitigation | Status |
| --- | --- | --- | --- |
| `0` balance while feed is used | Owner cannot trust "what's left" or reorder alerts | Opening-stock onboarding, `FEED CHECK`, wastage moves, periodic counts, `LOW` flags | **Recommended next** (ledger is built now) |
| Unverified zeros in movements | "Mortality: 0" may mean "not recorded" | Daily close confirmation; `—` when unconfirmed | **Recommended next** |
| Wrong phone clock | LWW might keep the wrong edit | Server time check, warning, sync log | **Recommended next** |
| Lost phone / lost server | Farm history gone | Export/restore, scheduled Frappe backups, tested restore drill | **Recommended next** |
| Farm code leaks | Someone with the code plus valid credentials can join as Worker | Owner-assisted credentials, share deliberately, rotate code, manage members in Frappe Desk, approval-before-join | Token auth, roles and server-managed members are built in the app/backend (need a Frappe site; not live in v0.1.0); member controls **Recommended next** |
| Compromised update channel | Malicious or broken APK installed via the built-in updater | HTTPS-only manifest/APK, protected signing key, version validation, "What changed" before install | Updater **Built now**; hardening **Recommended next** before public launch |
| Shared phone, wrong user | Records attributed to the wrong person / privacy | Per-user login for sync, optional device PIN, role explanation | **Later** (PIN **Recommended next**) |
| Unsafe treatment/withdrawal decisions | Animal welfare, food safety, liability | No invented dosages, vet disclaimer, active-withdrawal alerts, warning on sale under withdrawal | Withdrawal alerts **Built now**; sale/cull warning **Recommended next** |
| Leaderboard gaming or harm | Wrong incentives, misleading public claims | Opt-in, cohort scope, data thresholds, multiple/contextual metrics, no pay-to-rank | **Later** (with leaderboards) |
| Sync failure loses data | Fatal to trust | Local-first, non-blocking retry, pending indicator, conflict notice | **Built now** (local-first); indicator **Recommended next** |

---

## (e) Roadmap

Order: **v0.2 single-page core (now) → harden report and sync trust → poultry & crops → web
portal & co-ops → iOS.** Web/co-ops comes before iOS because co-ops, vets and buyers create
pull for shared dashboards and public pages, while the first users are on low-cost Android
phones; iOS is expensive to build and maintain and should follow proven retention.

### Phase 0 — v0.2 single-page Farma (current)

- One scrollable page: `LIVESTOCK COUNT`, `TODAY'S CHANGES`, `FEED` with Left/Used; edit-list
  sheet; live `FARMA DAILY REPORT` with Share on WhatsApp + Copy.
- Offline SQLite capture; hosted-first sync with a farm-key capability; optional self-hosted
  server override; no account/email/API keys; phone + server validation;
  `daily_report_save` / `daily_report_pull`; structured `Farma Daily Report` storage in
  Frappe, Desk-visible and readable through the API.
- Android v0.2.0 and Frappe v0.2.0 are released; v0.2.0 replaced v0.1.0 at the same
  <https://github.com/dawoodjee/farma/releases/latest> URL (v0.1.0 stays in Releases
  history). Hosted <https://farma.bantoo.app> is live and its sync was verified end-to-end.
- Removed in this phase (still in Releases history as v0.1.0): tabs, herd groups/tags, stock
  catalogue and ledger, feed mixing/rations, calendar/routines, health/treatments, weigh-ins,
  photos, team roles UI.
- **Exit criteria:** the v0.2.0 APK installs over v0.1.0 from the same release URL; first run
  ends in a shared report; offline capture and report generation work in airplane mode; a
  phone joins with a farm key and pulls the farm; a report syncs to the hosted (or
  self-hosted) server, validates, appears in Desk and comes back through `daily_report_pull`;
  invalid and stale reports behave per contract; a 2–4 week pilot with 3–5 farms; the top
  friction fixed.

### Phase 1 — Harden the v0.2 core (next)

- Report and trust: report corrections/versioning/audit; feed received/wastage reconciliation
  and opening balances; daily close + verified zeros; readable date/as-of and totals; units;
  optional PDF/image report card.
- Data use: CSV/export and downstream processing from the structured Frappe records;
  per-species changes (optional allocation); owner/co-op reports from the read API.
- Team and access: farm-key rotation/re-key, invites, optional member list and revocable
  per-device tokens; offline join; visible conflict/sync log; app clock-skew warning.
- Accessibility: read-aloud, "same as yesterday"/repeat feed amounts, guided demo farm,
  local-language labels and report headings; audio notes if the simple core asks for them.
- Privacy/ops: plain-language privacy note and terms covering the hosted service and farm
  key; scheduled server backups and a restore drill; hosted monitoring and a status/health
  check; honest public launch with real pilot results only.
- **Exit criteria:** ≥ 4 weeks of pilot use, no data-loss incidents, backup/restore drill
  passed, report corrections and feed check live, top 3 friction items fixed.

### Phase 2 — Poultry & crops (after the v0.2 core)

- Poultry: deepen beyond the species rows already configurable in v0.2 — egg production,
  brooding/batch lifecycle, vaccination schedules, feed phases, hatch and cull records;
  species presets for V.chicken, ducks, geese and guineafowl; adapted reports.
- Crops: field/plot records, planting and input applications, harvest, a simple season view.
- **Gate:** farms recording the simple daily report consistently for 4+ weeks and asking for
  the next species; don't start until the core is boring and reliable. Keep the same
  offline-first core and report engine; add species-specific templates rather than forking.

### Phase 3 — Web portal & co-ops (later; optional modules only if earned)

- Browser portal (on the Frappe v16 site) for owners/managers: reports and exports first;
  stock and livestock views only if those modules return; read-only logins for vets,
  extension officers and buyers; a co-op view across consented member farms; opt-in public
  farm pages and leaderboards with the guardrails in (c); shareable templates; an optional
  deeper ERPNext bridge when a farm or co-op uses ERPNext.
- **Gate:** enough farms and a co-op partner willing to pilot; privacy/consent tooling built
  first; data-quality checks before any public ranking.

### Phase 4 — iOS (later)

- Share the report sync contract and Frappe API; choose native Swift or a shared
  cross-platform core based on what the Android build and pilot teach; offline-first must
  match Android; App Store privacy requirements.
- **Gate:** strong Android retention, portal validated and a clear user base asking for
  iPhone. Keep the Frappe API stable so iOS is a client, not a fork.

### Explicitly not now

Marketplace/livestock trading, payments, loans/credit scoring, AI diagnosis, hardware/sensors,
WhatsApp Business API bots, global public leaderboards, paid tiers or ads, referral payouts,
full accounting (leave to ERPNext), non-English UI in the first release, cloud photo/audio
sync. Reason: each adds surface area, risk or cost before the core habit is proven. Revisit
only with evidence from the pilot.

**About the cut v0.1 modules:** herd groups/tags, stock catalogue and ledger, feed mixing,
calendar/routines, health/treatments, weigh-ins and team roles are not "coming back by
default" — they were cut in v0.2. They return only as optional, separate modules if farms ask
for them after using the simple core. (Shareable templates, public pages and leaderboards are
"later", not "never" — they belong after the portal/consent groundwork.)

---

## (f) Demo & launch checklist

> **v0.1-era checklist, kept for later launches.** The detailed demo script and launch
> checklist after the v0.2 block assume the multi-module v0.1.0 app and an offline-only demo
> (alerts toggle, treatments, routines, stock ledger, farm-code join). They are retained as
> a reference for when those modules return; use the v0.2 block for the current release.

### v0.2 demo (10 minutes; online for sync, offline works for capture)

**Pre-flight:** install the v0.2.0 APK from the latest release (or a local build) on a clean
phone and note the version. Have a second phone (or emulator) ready to join with the farm
key. Confirm the hosted endpoint at farma.bantoo.app is answering for `daily_report_save` /
`daily_report_pull`, or point both phones at a self-hosted test site in settings. Decide that
the demo numbers are sample data.

**Run of show:**
1. Start a new farm: farm name + your name → show the generated farm key
   `FRM-XXXX-XXXX-XXXX` and the seeded page (seven species, five feeds, report populated).
2. Step the counts, changes and feed; show the report updating live and that Used `+` waits
   when Left is below 0.5 ("Add feed first").
3. Tap **Copy** and paste into a WhatsApp test group; tap **Share on WhatsApp** to show the
   Android share sheet. Point out the sections and the `— Recorded with Farma` footer; no
   ATTENTION section in v0.2.
4. Turn on airplane mode, make an edit, show it saved locally and the sync status; turn
   airplane mode off and sync → "Synced · validated".
5. On the second phone, **Join with a farm key** → pull → show the same report; make a newer
   edit and show it replaces the older one on sync.
6. Show the report in Frappe Desk (`Farma Daily Report`) and call `daily_report_pull` to show
   the structured JSON. Explain validation, one report per farm+date and stale protection.
7. Close on what was cut and why, the roadmap (corrections/audit, feed reconciliation,
   CSV/export, key rotation, read-aloud) and honest status: hosted sync live and verified, no
   Play Store listing, no invented numbers.

**Say clearly:** the farm key is a bearer capability (anyone holding it can view/edit) —
share only with the team and never print it in a report; v0.2 has no ATTENTION, health,
calendar, stock catalogue, weigh-ins, feed mixing or roles UI; no account, email or API keys.
Don't present sample data as live farm data or claim users/downloads/testimonials.

### v0.2 launch checklist (current)

**Product**
- [ ] v0.2.0 APK installs over v0.1.0 from the same `releases/latest` URL; the
      `farma-android.apk` asset is updated; v0.1.0 remains in Releases history;
      versionName 0.2.0 / versionCode 2.
- [ ] Clean first run: Start a new farm (farm name, your name → farm key) seeds today's
      report and syncs when online; Join with a farm key pulls and shows clear errors when
      the server is unreachable or the key is unknown/invalid.
- [ ] The one page covers all defaults (seven species, five feeds), edit list adds/removes
      rows, counts accept typed values, Used `+` waits below 0.5 with "Add feed first".
- [ ] Live report matches the v0.2 sample exactly (`dd/MM/yyyy`, sections, compact numbers,
      explicit zeros, `— Recorded with Farma`, no ATTENTION); Copy copies the same text;
      Share opens Android's share sheet; share disabled until valid.
- [ ] Previous report seeds the next day (counts and balances carry; used/events reset);
      local SQLite survives process death; sync status states are accurate; offline edits
      become dirty and sync later; invalid/stale server results are surfaced, never silently
      lost; a stale server copy is merged as the contract requires.
- [ ] Clear behaviour when the server rejects a join or save; no raw server errors shown.
- [ ] Updates: the built-in updater still finds and installs the newer signed release with
      the same signing config; version metadata and "what changed" are accurate.
- [ ] Accessibility on the real UI: hit targets, contrast, large font scale, TalkBack labels;
      no copy claiming removed modules exist.

**Sync & Frappe backend**
- [ ] `daily_report_save` / `daily_report_pull` deployed to the hosted site behind HTTPS;
      guest-accessible by farm key only; the public farma.bantoo.app actually answers (not
      just the bench's internal listener).
- [ ] Validation matrix, upsert/idempotency, stale-write protection, auto-provision,
      pull/found/not-found and the payload-size cap are covered by tests and live HTTP
      checks; `Farma Daily Report` + child tables are visible in Desk and round-trip
      exactly.
- [ ] v0.1 endpoints/DocTypes unchanged; a v0.1 farm still syncs under the old contract.
- [ ] Backups scheduled and a restore drill run; the browser/app shows the
      share-only-with-the-team warning; no key or secret in logs or reports.

**Launch & honesty**
- [ ] `web/` and this document's status lines match reality at publish time (release URL,
      hosted-sync state); no dead links, no invented counts or testimonials; links only to
      the repo, releases, licence and docs that exist.
- [ ] GitHub release notes for v0.2.0 describe the single-page reset, what was cut vs
      v0.1.0, the farm key as a bearer capability, validation/sync and the known limits.
- [ ] Pilot farms (3–5) recruited with consent; real feedback logged; real numbers only.

---

### v0.1-era demo script (30 minutes, offline-capable)

**Pre-flight (the night before and 15 minutes before):**

- [ ] Install Android MVP **v0.1.0** on the demo phone from a clean state — from the
      GitHub release (<https://github.com/dawoodjee/farma/releases/latest>, APK asset
      `farma-android.apk`) or a local build — and note the version; keep a second
      installed phone (or an emulator) as backup; charge both; disable sleep/notifications.
- [ ] Seed the demo farm with a realistic day and label it *sample data*: the seven
      species and pig counts; feed items with opening balances and one feed below its
      reorder level; one feeding with a low-stock result; one death or cull; one
      treatment with a follow-up due and one animal under withdrawal; one overdue
      deworming; one ration ready to mix; one photo attached. Remember: sample data,
      not live farm data.
- [ ] Confirm the WhatsApp test group is set up (or a personal "message yourself" chat)
      and that the report share works through the Android chooser (WhatsApp first) and
      via the copy button; check how WhatsApp renders the text on the demo phone.
- [ ] Confirm the report's alerts toggle is on for the demo (shows the attention block)
      and know which lines are MVP vs proposed next (as-of time and feed check are next).
- [ ] **Frappe server sync is not live in v0.1.0** — don't present a synced farm, farm-code
      join or roles as working. Demo offline. If you have a local Frappe bench, show it
      separately and clearly labelled as source for a later release (not a live service).
- [ ] Airplane mode tested: recording, report generation and sharing path.
- [ ] Updater tested against a newer signed APK over HTTPS (or a known-good manifest),
      and the current version/update state noted so it does not interrupt the demo.
- [ ] Backup recording (short screen capture or screenshots) in case the phone or network
      fails; known-issues list and honest status slide/paragraph ready.
- [ ] Reset script for the demo farm between runs (so the demo can be repeated).

**Run of show (8–10 minutes of product, then discussion):**

1. Open on Today: counts, what's due, feed left. One line on who it's for.
2. Record a feeding with the big stepper (show the offline "saved on phone" state).
3. Show the stock balance update and the low-stock warning; record a mortality or cull.
4. Show a treatment follow-up and a withdrawal animal; complete an operation.
5. Generate the daily report, toggle alerts if useful, then share via the Android share
   sheet into WhatsApp (or copy and paste); show the message in the group.
6. Show the release/install story (GitHub Releases, in-app updater) and, if asked about
   teams or a server: explain that farm-code join, roles and the Frappe v16 backend are
   built/included for a later sync release, and are not live in v0.1.0.
7. Close on roadmap: piggery now → poultry/crops → portal/co-ops → iOS; state plainly
   what is not built yet.

**Say clearly:** what is in the build vs what is the proposed next step (e.g. as-of
time, feed check and verified zeros are next; read-aloud/voice, audio notes and local
languages are next; QR invites and in-app role management are not built; template
sharing, public pages/leaderboards are later and opt-in; **server sync is not live yet**,
the Frappe v16 backend source is included for later). Sharing is via the Android
share sheet — don't promise a guaranteed direct-to-WhatsApp hand-off. Photos are attached
locally, not uploaded to the server. Don't present mockups or sample data as live usage.
Don't claim downloads, users, testimonials or live URLs that don't exist.

**After the demo:** capture 3 questions and 3 friction points; agree next steps with the
user; update this doc and the report priorities accordingly.

### v0.1-era MVP launch checklist

**Product**

- [ ] First-run flow ends in a shared report in under 5 minutes (local start, no account
      required); optional sample farm if it has been added.
- [ ] All nine piggery operation templates work (deworming, biosecurity, sampling,
      Farrowsure, Litterguard, dip, farrowing, weaning, tooth-clipping, tail-docking);
      custom operations work; next occurrence prefill works.
- [ ] Treatments: follow-up linking, withdrawal end date, medicine stock deduction.
- [ ] Feeding and mix batches write the right stock moves; over-feeding shows negative
      balance and warning without blocking.
- [ ] Daily report generated offline with farm name, section headers, plain integers,
      every feed item with explicit zeros, attention alerts (with toggle) and optional
      Farma signature; copy button works; Android share sheet offers WhatsApp and other
      apps. Report matches the agreed MVP format (as-of/feed check only if shipped).
- [ ] Stock opening setup, low-stock flags, item archive/expiry, history view; ledger
      explains corrections ("adjustment", not edit).
- [ ] Roles visible and enforced (Owner/Manager/Worker/Viewer); farm settings editable by
      Owner/Manager only; account switching works; local start needs no account.
- [ ] Photos capture/attach locally on the entities that support them; app copy never
      says photos are uploaded to the server.
- [ ] Plain-language empty states and error messages; readable at 200% font scale;
      screen reader labels on key controls; contrast checked.
- [ ] Export/backup and restore tested; "before you change phones" prompt.
- [ ] About screen: version, GPL-3.0 licence notice, source link, vet disclaimer,
      privacy note, data export, reset sample data.

**Sync & Frappe backend**

- [ ] Fresh install on Frappe v16 (bench get-app / install-app) documented; migrate works.
- [ ] `ping`, `join_farm`, `sync_push`, `sync_pull` tested end-to-end with real token auth
      and HTTPS; membership/permission errors tested; unknown farm code error clear.
- [ ] Conflict paths tested: older write rejected (`newer_on_server`) and client merges the
      pulled version; stock-move duplicate is a no-op; a 100-record batch boundary tested.
- [ ] `join_farm` cannot be used to hijack an existing code; only Owner/Manager change
      settings; Worker cannot change settings.
- [ ] Optional ERPNext bridge tested both with and without ERPNext installed.
- [ ] Scheduled backups configured; a restore drill has been performed and documented;
      API key rotation procedure documented; logs available for support.
- [ ] Self-host install notes in `frappe/` verified on a clean bench.

**Android release**

- [ ] Signed release APK attached to a GitHub Release with clear install notes; keystore
      and secrets not in the repo; versionCode/versionName set; update manifest
      (`release_url`, `apk_url`, `release_notes`) points to the real HTTPS artifacts
      (GitHub Releases) and carries accurate release notes. No invented download counts.
- [ ] Built-in updater tested: version check, download and install of the new APK from
      the previous version; bad/offline manifest handled without breaking the app;
      downgrade or malformed manifest rejected; "What's new" shown before installing.
- [ ] Tested on a low-end Android phone and a recent one; offline from fresh install;
      process death/kill mid-record keeps the record; low storage and low battery cases;
      date/timezone change; rotation and font scaling.
- [ ] Permissions minimal and requested in context (internet; camera only when used;
      microphone only if voice is added); no contacts, no background location.
- [ ] No analytics/crash reporting without consent; privacy policy and terms linked in
      app and on the landing page; Play Store data-safety form accurate (if distributing
      via Play); GPL-3.0 source availability and third-party licence notices.

**Open source & legal**

- [ ] `LICENSE` (GPL-3.0) present and linked from README, app About and landing page;
      source repository public with install/run docs; CONTRIBUTING/issue template if
      accepting contributions.
- [ ] Trademark/name check for "Farma"; product names (Farrowsure, Litterguard) used as
      references only, no implied endorsement; any third-party icons/assets licensed.
- [ ] Privacy policy and terms of use (plain language) cover sync, data ownership,
      self-hosting, export/delete; data-protection review (e.g. Zambia DPA 2021) before
      sync at scale or any public pages; vet disclaimer reviewed.
- [ ] WhatsApp usage is user-initiated via the share sheet; no unofficial automation;
      review WhatsApp terms if any link/business features are added.

**Pilot & launch**

- [ ] 3–5 pilot farms recruited with consent; onboarding support in person or on a call;
      a real support channel (e.g. a WhatsApp group with a working number) — don't list a
      contact until it exists.
- [ ] Feedback loop: weekly check-in, bug triage, a single place to log issues; success
      metrics defined (pilot targets above) and tracked with consent.
- [ ] Landing page linked to real artifacts only: repository
      (<https://github.com/dawoodjee/farma>), releases
      (<https://github.com/dawoodjee/farma/releases/latest>), licence and docs. No
      placeholder links shown as live; no invented social proof, download counts or fake
      "live" domains. State that the Frappe backend is included for later sync.
- [ ] Post-pilot review: fix data-loss/conflict/withdrawal issues first; then public
      launch; publish only real, consented results.

---

## Open questions for the lead

1. **Hosted operations ownership.** farma.bantoo.app is live for v0.2. Who owns uptime,
   backups and the nginx/bench routing when the bench is reconfigured, and how should the app
   message a hosted outage (retry/offline copy/self-hosted server hint are already in place)?
2. **Farm-key exposure.** The invite text contains the farm key; confirm that it is only ever
   shared in team chats, never in a forwarded report or public page. Do we need a one-time
   "anyone with this key can view and edit" confirmation before the key is first shared?
3. **Report corrections before pilot or after?** v0.2 is last-write-wins per day with no
   history. Is a simple audit/version trail required before any pilot uses numbers for money
   or compliance, or can the first pilot run on LWW?
4. **Feed model next step.** Is received/wastage/counted reconciliation the next feature, or
   is the direct Left balance enough for the first pilot? Who keeps the physical count?
5. **Downstream processing first.** What should the read API / Frappe data feed first — a CSV
   export, owner reports in Desk, a co-op view or feed reconciliation? That decides the first
   export shape and the consent wording.
6. **Per-species changes.** Keep the single farm-level births/mortality/sold/culled total, or
   add optional per-species allocation in the next iteration? What do pilot farms ask for?
7. **Farm-key rotation/recovery.** How should rotation work without losing the farm (new key
   mapped to the same farm?), and what is the recovery path if the only phone with the key is
   lost?
8. **Language and read-aloud.** Which local language should follow English, and who reviews
   the terms and report headings? Is read-aloud (Android TTS) acceptable to field-test?
9. **Release channel.** GitHub Releases + built-in updater only, or Play Store later? This
   affects privacy policy, data-safety forms and the update flow.

Earlier v0.1-era questions about the daily close, a co-op/consent partner for public pages
and the old farm-code footer are either folded into the list above or deferred until those
features return. The farm-code footer is superseded: the v0.2 farm key must never be printed
in a report.
