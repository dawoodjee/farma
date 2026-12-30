# Farma — product, growth & launch plan

Companion to [`docs/SYNC_CONTRACT.md`](SYNC_CONTRACT.md). This document covers the product
layer around the sync contract: the daily WhatsApp report, low-literacy UX, growth loops,
trust/data quality, the roadmap, and the demo/launch checklist. The landing page in
[`web/`](../web/index.html) implements the public-facing version of this story.

Public repository: <https://github.com/dawoodjee/farma> · Android MVP v0.1.0 release
(APK asset `farma-android.apk`):
<https://github.com/dawoodjee/farma/releases/latest>.

**Status labels used throughout**

| Label | Meaning |
| --- | --- |
| **Built now** | In the current MVP build: the Android app (`android/`), the Frappe v16 app (`frappe/`), and the sync contract. Confirmed by the lead against the build. |
| **Recommended next** | Small-to-medium follow-up after the demo. Most of these only need data the MVP already captures. |
| **Later** | Needs new models, server features, or field validation. |

Confirmed MVP status at the time of writing (Android MVP v0.1.0): local no-account start
and account switching; WhatsApp-ready text report with a copy button and Android's
system share sheet (WhatsApp is the primary target, with the chooser as fallback — not
a guaranteed direct-to-WhatsApp hand-off); big +/- steppers, common value presets,
icon/photo-first tabs and piggery routine cards; report attention alerts with a toggle;
built-in APK updater; photos captured and attached locally. Built in the app/backend
but **requiring a Frappe v16 site that is not live yet**: farm-code join via token auth
(server URL + API key/secret + code, joining as Worker), Owner/Manager/Worker/Viewer
gating and sync itself. Not built yet: readable-date/as-of timestamp, feed
reconciliation, missing-vs-zero analytics, read-aloud/voice, audio notes,
local-language UI, QR/deep-link onboarding, in-app role management (roles are edited in
Frappe Desk), template sharing, public farm pages, leaderboards.

**Release state:** the offline-first Android MVP v0.1.0 is released as
`farma-android.apk` on GitHub Releases (installable without an app store). **Frappe
server sync is not live yet** — the Frappe v16 backend source and sync contract are
included for a later release. All configuration lives in the app's settings, so the
app works standalone with no server and no loose scripts.

---

## The short version (what to tell the user)

1. **The MVP report already improves on the manual one** — farm name and section headers,
   clean plain integers (no `Goat:09`), every feed item listed with explicit zeros, an
   attention block (low stock, due/overdue activities, follow-ups, active withdrawals)
   with a toggle, an optional Farma signature, a copy button and Android share-sheet
   sharing. The next report upgrades are a readable date + "as of" time, a `FEED CHECK`
   for wastage/missing feed, and verified zeros.
2. **Feed reconciliation is the next big trust win.** The MVP derives balances from the
   append-only stock ledger and raises low-stock alerts. `FEED CHECK` (recommended next)
   closes the gap between book and physical stock so wastage and missing feed become
   visible — the old manual report showing `0` balance on every feed after using 36.5
   bags is exactly what that check is for.
3. **Low-literacy UX is the product, not a theme.** Big +/- steppers, common value
   presets, icon/photo-first tabs, piggery routine cards, forgiving edits and offline-first
   are in the MVP. The next wins are read-aloud/voice, audio notes, local-language UI, a
   guided sample-farm first run, "same as yesterday", explicit sync status and colour +
   text status cues.
4. **The growth loop is usefulness, shared.** A genuinely good daily report gets forwarded
   in the WhatsApp group it already belongs in; farm-code invites (code + owner-assisted
   credentials) bring workers in. Shareable ration/operation templates, public farm pages
   and leaderboards are later, opt-in loops. No spam, no fabricated proof, no referral
   payouts.
5. **Trust is the moat.** Stock derived from append-only moves, audit trail, visible
   conflicts, export/backup, roles, withdrawal/follow-up alerts, an updater with a real
   release channel, and an honest "not a vet" disclaimer. Launch to a small pilot before
   calling it launched.
6. **The release is real and open.** Android MVP v0.1.0 is released as
   `farma-android.apk` on GitHub Releases at
   <https://github.com/dawoodjee/farma/releases/latest>; source, the Frappe v16 backend
   source and this plan are in <https://github.com/dawoodjee/farma> under GPL-3.0.
   **Server sync is not live yet**; the phone works standalone with settings in the app.

---

## (a) The daily WhatsApp report

The report is the product's daily "aha" moment and its main distribution channel. The
user already sends it by hand; the app should produce it faster and make it more useful
without asking anyone in the WhatsApp group to learn a new format.

### Keep what already works

- **The exact section names.** `LIVESTOCK COUNT`, `FEED BALANCE`, `FEED BAGS USED TODAY`.
- **Plain text in one message.** Works on every phone, forwardable, printable, searchable.
- **The species list and feed names the farm already uses** (`Pig`, `V.chicken`,
  `No. 3`, `W. Pellet`). These are the farmer's vocabulary; do not "correct" them.
- **No login for readers.** The report goes to the group the team already reads.
- **Short.** It is skimmed in about ten seconds, usually on a phone.

### Where the MVP report already stands

The MVP already moves the report on from the hand-typed example, and those wins should
not be given back:

- **Farm name + section headers** in the message, so it is clear in a group or forward
  which farm and which report it is.
- **An attention section** at the top: low stock, due/overdue activities, treatment
  follow-ups and active withdrawals. The report screen has an alerts toggle, so an owner
  can share a clean version when they want one.
- **Consistent plain integers** — no `Goat:09` / `Culled:02` / `Pig:649` mix.
- **Every feed item is listed for "used today", with explicit zeros**: a feed that was
  not used shows `0`, so absence is visible instead of ambiguous.
- **An optional Farma signature** at the end.
- **Copy button + Android share sheet**: the report is WhatsApp-ready text; WhatsApp is
  the primary target in the share chooser, with the chooser as fallback. It is generated
  on the phone, so no server round-trip or WhatsApp API is involved. (It is not a
  guaranteed direct-to-WhatsApp hand-off without the chooser.)

### What still needs work (recommended next)

1. **The date is ambiguous and has no snapshot time.** `06/10/2026` could be 6 October or
   10 June; forwarded the next day there is no way to tell when it was true. Propose
   `Tue 06 Oct 2026` and `as of 18:40`. (The MVP does not add an as-of timestamp yet.)
2. **No feed reconciliation.** Opening stock, received feed, feed taken for mixing,
   wastage/spillage and adjustments are invisible. "Used today" and "balance" cannot be
   tied together, so missing feed never shows up. A `FEED CHECK` block fixes this.
3. **Zero vs missing analytics.** Explicit zeros for feed items are in the MVP, but the
   report cannot yet tell "confirmed zero" from "not recorded" for movements. Add a
   daily close confirmation and an `—` marker for unrecorded values.
4. **No units or totals.** "Bags" is assumed; the bag weight from farm settings
   (`feed_bag_kg`) is not stated; there is no total to check a delivery or a mistake.
5. **Inline low/negative stock flags.** Low stock appears in the attention block; adding
   `(LOW)` / `(CHECK)` next to the feed balance line makes the balance itself readable
   at a glance. Negative balances are allowed by design and should be visible.
6. **PDF / image report cards** for owners who want a printable or pretty share — later
   than text because text is faster, lighter and works in any group.

What the hand-typed report showed that is now fixed or queued: the old all-zero balance
next to 36.5 bags used (ledger-derived balances + low-stock alerts now; `FEED CHECK`
next), inconsistent number formatting (fixed), no farm name (fixed), nothing actionable
at the top (attention block added). Keep the rest of this section as the checklist for
the next report iteration.

### Proposed improved sample report

Illustrative sample data for the same day as the current report (fictional farm
"Chisamba Piggery"; the totals reconcile: `68 + 0 − 36.5 − 2.5 = 29`).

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

This is the proposed *next* layout. The MVP already includes the attention block, farm
name, plain integers, explicit zeros for feed items and the optional Farma signature.
The lines that are still next: the `as of` time and readable day name, the unit note and
totals, `(LOW)` inline flags, the `FEED CHECK` block, verified zeros, and the farm code
in the footer. The MVP signature is just "Farma" (optional). If a farm-code footer is
added later (recommended next), treat it as opt-in: the join code is sensitive, so
include it only in the team group the owner chooses.

### What changed, and why

| # | Change | Why it matters | Status |
| --- | --- | --- | --- |
| 1 | Keep the three familiar section names | Zero relearning; old and new reports stay comparable | **Built now** (baseline) |
| 2 | `Daily report · Tue 06 Oct 2026 · as of 18:40` | Removes date ambiguity; makes late updates and forwards safe | **Recommended next** (the MVP has no as-of time yet; proposed readable date format) |
| 3 | Farm name in the header | Identifies the farm in groups and forwards; no cost to add | **Built now** |
| 4 | `NEEDS ATTENTION` block at the top | Turns a log into a to-do list: withdrawal, follow-up, overdue task, low stock | **Built now** (low stock, due/overdue activities, follow-ups, active withdrawals; alerts toggle in the report screen) |
| 5 | Normalise numbers; `0` only when counted, `—` when not recorded | Makes values trustworthy and comparable; stops `0` doing two jobs | **Built now** for plain integers and explicit zeros on all feed items; **Recommended next** for missing-vs-zero (`—` / daily close) |
| 6 | `(1 bag = 50 kg)` and `Total:` lines | Explicit units; totals catch a mistyped entry instantly | **Recommended next** (`feed_bag_kg` exists in farm settings) |
| 7 | `FEED BALANCE` shows actual stock from the ledger, flags `LOW` and negatives | Balance becomes "what's left", which can drive reorder decisions | **Built now** for the ledger-derived balance and low-stock alert; **Recommended next** for inline `(LOW)` / `(CHECK)` flags in the balance block |
| 8 | New `FEED CHECK` block | Exposes wastage, mixing and count differences so missing feed is caught | **Recommended next** |
| 9 | Order: alerts → counts → movements → feed used → balance → check | Most actionable first; the familiar order stays intact inside the report | **Built now** for alerts-first; section order within the feed block to confirm against the build |
| 10 | Optional footer `— Farma · farm code ABC12345` | The invite hook sits inside the group that already reads the report | **Built now** for the optional Farma signature; **Recommended next** for the farm code in the footer (opt-in; see guardrail) |
| 11 | Daily close confirmation so `0` is verified | Makes a zero a fact, not a maybe | **Recommended next** |
| 12 | Copy button + Android share sheet (WhatsApp primary, chooser fallback) | The report is ready to send without leaving the phone or needing a server | **Built now** |
| 13 | PDF / image report card | A printable or visual version for owners who want one | **Recommended next** |
| 14 | Compact mode, per-section toggles, translated labels | Fits different farms, groups and languages | **Later** |

### Formatting rules for the generator

These make the report deterministic and easy to test.

- **Plain text, no Markdown.** Uppercase section headers, `- ` bullets, simple ASCII
  hyphens for numbers (`-`, not `−`). No emoji, no `*bold*` by default: forwarded reports
  should read correctly in every app. (WhatsApp bold can be an opt-in setting later.)
- **Date and time (proposed next).** Report day as `EEE dd MMM yyyy` (e.g.
  `Tue 06 Oct 2026`) in the farm's local time; `as of HH:mm` in 24-hour time. Stored
  dates remain `YYYY-MM-DD`. "Day" means the farm's local day, matching how `date` is
  stored in the contract.
- **Numbers.** No leading zeros, no thousands separators, no trailing spaces, one space
  after the colon. Up to two decimals only when needed (`0.5`, `0.25`); round for display
  only. Keep integers plain (`649`, not `649.0`).
- **Units.** Put them in the header (`bags`, `1 bag = 50 kg`), not on every line. Feed
  items in kg belong in their own unit section (or are converted using `feed_bag_kg` and
  labelled) — never silently mixed into a "bags" list.
- **Zero vs missing.** The MVP already lists every feed item with an explicit `0` when
  none was used. The next step is the wider rule: `0` means counted and confirmed zero,
  `—` means not recorded; never print `0` because data is absent. A negative balance is
  allowed by design (recording is never blocked) and must be shown explicitly, e.g.
  `No. 3: -3 (CHECK)`, with an alert.
- **Species list.** Only the species the farm actually keeps (configurable species
  counts), in the familiar order: `Pig, Goat, Sheep, V.chicken, Ducks, Geese,
  Guineafowl`, then any custom species alphabetically. Keep the existing order and names.
- **Alerts.** Maximum five, each on one line, ≤ ~60 characters, in this priority order:
  1. withdrawal in force or ending soon, 2. treatment follow-up due/overdue, 3. due or
  overdue operations, 4. low or negative stock, 5. missing records. If there are more
  than five, show the top five and `+N more in Farma`. If there are none and every check
  ran (reorder levels set, follow-ups enabled), print `No alerts today`; if checks could
  not run, say nothing rather than claiming all-clear.
- **Ordering.** Alerts → livestock count → births/mortality/sold/culled → feed used →
  feed balance → feed check → footer. The MVP already leads with the attention block;
  confirm the feed-section order in the build. Alerts and the main counts sit first so
  they stay visible if a long message is collapsed by the phone.
- **Length.** Default target ≤ ~40 lines / ~900 characters. `FEED CHECK` can be omitted
  when there is nothing to reconcile and no count was taken; compact mode can hide totals.
- **No money by default.** The current report has no prices or costs; keep it that way
  so the report is safe to read in a worker group. A separate owner/manager view can add
  costs later.
- **Optional `Notes:` line.** One short human note from the owner at the end, if a day
  needs context ("Water pump down, troughs filled by hand"). Keep it out of the default
  layout until asked for; `Later`.

### Feed balance: the missing-feed problem

Stock is **derived from append-only stock moves** (`Opening`, `Purchase`, `Feed`, `Mix`,
`Treatment`, `Adjustment`, `Return`, `Other`), so the balance always matches the recorded
moves. But matching the records is not the same as matching reality:

- If opening stock or purchases are never entered, the balance is incomplete — this is
  the most likely reason the old hand-typed report read `0` on every feed. The app should
  mark feed items whose opening balance has never been set, rather than presenting `0`
  as fact. The MVP already raises low stock from `reorder_level`; onboarding should make
  opening stock and purchases easy to enter so the alert is meaningful.
- If feed is taken but not recorded (spillage, a bag split between pens, a batch mixed for
  a neighbour), the ledger cannot know until a physical count or adjustment.
- `FEED CHECK` closes that gap: **opening + received − fed − other = closing**, shown next
  to the physical count when one was taken. `Other` covers wastage, spillage and count
  adjustments recorded as moves, so it is visible rather than buried.
- **Recommended routine** (and onboarding guidance): set opening stock once per feed item;
  record purchases and returns; feeding deducts automatically; record wastage as it
  happens (e.g. "0.5 bag spilled"); do a physical stock count weekly (daily for expensive
  feed) and let the app compare counted vs book and log the adjustment. Because moves are
  append-only, every bag has a traceable reason.
- **Mix transfers net out** across feed items in the same unit (ingredients out, mixed
  ration in). If ingredients are tracked in kg and output in bags, run the check at item
  level or convert with `feed_bag_kg`; if a unit cannot be reconciled, say
  `not checked` rather than printing a false `OK`.
- When a feed does not reconcile, make the alert concrete:
  `Feed check: Maize 1.5 bags short - count 29, book 30.5` (Recommended next).

### Zero, missing, and the 20-second "daily close"

Explicit zeros for feed items are already in the MVP. The next step is the wider rule:
the report is only as honest as its zeros. Add a short close-out prompt on the report
screen: *"Anything to confirm for today? No births, deaths, sales or culls."* One tap
confirms all four zeros; the report then prints `0`. Until then, the report prints `—`
for unrecorded movement lines, optionally with `Not confirmed today: movements` in the
attention block. This is a small UI addition with an outsized effect on trust — an owner
should never be told "Mortality: 0" when nobody looked. **Recommended next.**

### Rollout for the report

- **Built now:** WhatsApp-ready text report generated on the phone from the day's counts,
  events, feed usage and stock balances; farm name + section headers; attention section
  (low stock, due/overdue activities, follow-ups, active withdrawals) with an alerts
  toggle; consistent plain integers; every feed item listed with explicit zeros; optional
  Farma signature; copy button; Android share sheet with WhatsApp as primary target and
  the chooser as fallback.
- **Recommended next (cheap, high value):** readable date + as-of time, `FEED CHECK` and
  wastage reconciliation, missing-vs-zero analytics + daily close, inline `(LOW)` /
  `(CHECK)` flags, units + totals, farm code footer (opt-in), PDF/image report card.
  Most use data already in the contract.
- **Later:** compact mode, per-section settings, translated labels, read-aloud of the
  report.

---

## (b) Low-literacy UX, ranked by impact vs effort

Low literacy is the design constraint, not an afterthought: the user may read little
English, share a phone, wear gloves, stand in bright sun, and work with no signal. Rank
below: **impact** on a first-time low-literacy user, **effort** to build and test. Labels
follow the status key above.

| # | Idea | What it looks like | Impact | Effort | Status / phase |
| --- | --- | --- | --- | --- | --- |
| 1 | **Big +/- steppers** | A large number between two thumb-sized buttons; no keyboard for the common case. Hit targets ≥ 48 dp, hold-to-repeat, light haptic tick. This is the core interaction. | High | Low | **Built now** (MVP design) |
| 2 | **One task per screen** | "Record feeding", "Confirm treatment", "Share report" are separate, single-purpose screens with one big primary action. Back always means "not saved / leave". | High | Low–Med | **Built now** (MVP design) |
| 3 | **Icon/photo-first tabs and routine cards, always with a word** | Each piggery operation carries a template key and icon (`deworming`, `farrowing`, `dip`, ...); tabs and routine cards are icon/photo-first. Show icon + short plain label, never an icon alone. | High | Low | **Built now** (icon/photo-first tabs and piggery routine cards); **Recommended next** for custom icon/photo choices on feeds and custom tasks |
| 4 | **Plain words and the farm's own names** | "Feed used today", "Bags left", "Due today" instead of "inventory", "reconciliation", "workflow". Feeds, pens and animals are named the way the farm names them. | High | Low | **Built now** (copy); keep it as a review rule |
| 5 | **Common value presets** | Quick chips (`0.5`, `1`, `2`, `5`) beside the stepper so a usual amount is one tap. Fewer taps, fewer typos. | High | Low | **Built now** |
| 5b | **"Same as yesterday" / repeat last ration** | A `Same as yesterday` button on feeding and a "repeat last ration" shortcut for the dishes and amounts that do not change. | High | Low | **Recommended next** (pairs naturally with presets) |
| 6 | **Forgiving by design** | No scary blocking rules: over-feeding is allowed and shows a negative balance + warning; mistakes are fixed with an `Adjustment` move, never by editing history. Undo where possible instead of "Are you sure?". | High | Low | **Built now** for stock/feeding rules; undo polish **Recommended next** |
| 7 | **Offline-first with an honest status** | Every record saves on the phone first. Show "Saved on this phone" / "Pending sync (3)" / "Last synced 18:20" in plain words, never a blocking spinner. | High | Low–Med | **Built now** (local-first writes per contract); explicit sync status **Recommended next** |
| 8 | **Colour with words and icons** | Green = done, amber = due/low, red = overdue/negative. Always paired with a word or symbol so colour is never the only signal; check contrast in bright sun. | Med–High | Low–Med | **Recommended next** |
| 9 | **Photo labels for feeds, items and tasks** | Camera photo becomes the tile for a feed bag, medicine bottle or custom operation. Recognisable without reading. Photos are already captured and attached locally in the MVP. | Med–High | Medium | **Built now** for attached photos + photo-first tabs/cards; **Recommended next** for photo tiles on feed items and custom tasks (binary photo sync is post-MVP) |
| 10 | **Read aloud ("Listen")** | A speaker button reads the current screen or the daily report using Android's built-in text-to-speech; works offline where a voice is installed; always skippable. Very high value for non-readers. | High | Medium | **Recommended next** (top accessibility follow-up) |
| 11 | **Guided first run with a demo farm** | "Try a sample farm" before entering real data; three guided steps ending in a first shared report. Skip anytime. Local no-account start and account switching are already in the MVP; the guided demo farm is not. | High | Medium | **Recommended next** |
| 12 | **Voice entry for amounts and notes** | "Thirty bags" fills the stepper; the value is shown for confirmation before saving. Only where on-device recognition is reliable; never the only way to enter data. | Medium | High | **Recommended next** (not built; offline/off-language reliability is the main risk, so ship it behind a visible fallback) |
| 13 | **Audio notes** | Record a voice note instead of typing a note; stored locally with the record. Sync/upload follows the post-MVP media work (photo sync is already post-MVP). | High | High | **Recommended next** (not built; local-first audio recording is the cheap first slice) |
| 14 | **Local-language UI** | English at launch; translated labels and report sections once the English flow is stable and the terms are agreed with farmers. | High | High | **Recommended next** (not built; do after read-aloud, which is cheaper and proves the demand) |
| 15 | **Mixed-ration calculator** | Enter the target batch size and the app computes each ingredient from the parts ratio (already the model: `output_qty * parts / sum(parts)`), shown in bags. | Medium | Low–Med | **Built now** for the ratio maths (`mix_batch`); target-size presets **Recommended next** |
| 16 | **One-handed, large-type layout** | Thumb-reachable primary buttons, nothing essential in the top corners, layout survives system font scaling and small screens. | Med–High | Low | **Built now** (MVP design); test at 200% font scale |
| 17 | **Print/QR label for pens and feed bins** | A big QR or icon label on the pen/bin that opens the right record. | Low–Med | Medium | **Later** |

**Top five for the next sprint after the demo:** read-aloud, "same as yesterday" /
repeat last ration, daily close + missing-vs-zero, photo labels for feeds and custom
tasks, and the guided demo-farm first run (with audio notes and local language after
those). Presets, steppers and icon/photo-first cards are already in the MVP.

### First-run & onboarding

- **No login wall — built now.** Standalone mode starts with zero accounts; connecting to
  a Frappe site is optional and can happen later, and accounts can be switched in the
  app. Joining an existing farm needs the server address, API key/secret and farm code
  (owner-assisted), and joins as a Worker — that needs a Frappe v16 site, and server
  sync is not live yet in v0.1.0.
- **The first three minutes should end in a shared report.** Ask only for: farm name
  (optional), species kept (piggery species pre-selected, all seven configurable),
  today's counts, and opening bags for the feeds the farm uses — offer common feed names
  (`Maize`, `No. 3`, `Weaner`, `Grower`, `W. Pellet`) as one-tap presets, editable.
  Then record one feeding and share the first report. That is the moment the product
  proves itself.
- **Offer "Try a sample farm" and "Start my farm"** side by side (not built yet —
  recommended next). Sample data makes the first report meaningful without committing
  real numbers; a reset button lives in settings for demo and training use. The MVP
  currently starts empty, so onboarding copy should carry more weight.
- **Ask for permissions only when needed** (camera on first photo, notifications when
  reminders are enabled, microphone only if voice is added). Never request contacts.
- **Invite workers after the first value**, not before. The MVP path is the farm code plus
  owner-assisted credentials (server URL + API key/secret); QR/deep-link invites and
  in-app role management are not built (roles are edited in Frappe Desk). An "Invite
  your team" explainer card on the report share screen would make the existing flow
  easier — recommended next.
- **First-run checklist (dismissible):** add opening stock → record today's feeding →
  share the report → invite a worker. Progress shown as simple ticks, not percentages.
- **Empty states teach by doing:** "No feed recorded yet today — tap to record Morning
  feed", not an empty table.
- **Activation event to optimise:** first report shared within 24 hours of first open.
  Design the whole first run backwards from that event.

### Onboarding the farm's existing data (important for the demo and for real users)

The user already has counts and feed names. Ask for them directly rather than making
them discover fields: "Your counts today", "Your feed and how many bags are open now",
"Your usual feeds" — with the existing seven species and the five feed names as presets.
This gives a useful first report the same day and makes `FEED BALANCE` real from day one.

---

## (c) Growth loops

**Principle: the primary loop is usefulness, not virality.** Farma spreads because the
report is worth reading and the app is genuinely good to use. Every growth feature below
is downstream of that; none of them should add friction to recording.

### Primary loop: record → understand → share → join → record more

| Stage | What the user does | What Farma must nail | Signal to watch |
| --- | --- | --- | --- |
| Trigger | Feeds animals in the morning/evening; checks what's due | A reminder that is useful, not noisy; one-tap entry | Daily active farms; recording before 10:00 / after 16:00 |
| Action | Records feed, births, deaths, sales, treatments, tasks | Big steppers, presets, one task per screen, offline-save, ≤ ~2 minutes a day | Records per active farm per day; time-to-first-report |
| Reward | Sees counts, what's left, what needs doing; shares the WhatsApp report | Clear report, low-stock and follow-up alerts, zero reconciliation | Reports shared per active farm per week; D7/D30 retention |
| Investment | Opening stock, rations, worker roles, history | Data accumulates into real value; exportable so it is never a trap | Farms with stock set up; rations saved; members invited |
| Network | A worker, owner, vet or neighbour sees the report and joins | Farm-code join, clean report footer, no-friction onboarding | Invites accepted per farm; new farms from reports/shared templates |

**North-star candidate:** *farms sharing at least one daily report per week* (not
downloads, not registered users). It combines habit, usefulness and organic reach.

**Supporting metrics:** install → first record → first report shared within 24 h;
recording days per week; reports shared per farm per week; worker invites accepted;
template imports; sync success rate; D7 and D30 retention. Collect only with consent and
keep it minimal (see trust section). Any number we publish must be a real measured number.

### Loop 1 — WhatsApp report sharing (the product's natural distribution)

- **Mechanics:** the report is generated on the phone and shared through Android's share
  sheet into whatever WhatsApp group or chat the user already uses. No WhatsApp Business
  API, no bot, no server call needed to generate it. Compose offline; send when signal
  returns. The MVP also has a **copy button** for pasting into a chat manually.
  **Share sheet + copy built now** (WhatsApp is the primary target, with the chooser as
  fallback — not a guaranteed direct-to-WhatsApp hand-off); report upgrades in (a)
  recommended next.
- **The hook:** the report itself is worth forwarding (attention alerts, clean counts,
  feed used and balance, farm name). The MVP has an optional Farma signature; a
  farm-code footer is **recommended next** (opt-in). Recipients ask "what app is that?" —
  that question is the conversion event, so keep any footer small and honest.
- **Guardrails:** the user initiates every share — never auto-post to groups, never
  auto-DM, no bulk sending, no scraping numbers from contacts, no WhatsApp automation
  outside the official share sheet/API. Treat the farm code as sensitive: joining also
  needs valid server credentials (server URL + API key/secret), so the code alone is not
  enough to read a farm, but a code in a forwarded report still helps someone who has
  credentials. Any farm-code footer should be opt-in and off for reports that leave the
  team. No tracking pixels or shortened links in messages; when a share link is added,
  make it a plain link to the public project
  (<https://github.com/dawoodjee/farma>) or its releases page
  (<https://github.com/dawoodjee/farma/releases/latest>) and say what it is.
- **Later:** a small read-only report web view or PDF attachment for owners who want a
  printable copy; bilingual report option; read-aloud.

### Loop 2 — Worker / farm-code invites

- **Mechanics:** local start needs no account; to join an existing farm the owner shares
  the short farm code and helps set up the Frappe server URL + API key/secret. The
  worker joins as `Worker` via the `join_farm` endpoint; records then flow to the farm
  and the owner's report includes the worker's entries. Accounts can be switched in the
  app. **Built now**: farm code, token auth, `join_farm`, Owner/Manager/Worker/Viewer
  gating. **Not live yet:** server sync — the app/backend support is built, but a
  Frappe v16 site is needed and the backend is included for a later release; treat this
  loop as ready-but-not-live for v0.1.0. **Not built**: QR/deep-link onboarding, in-app
  role management or member management (roles are edited in Frappe Desk).
- **Why it grows:** one owner brings several workers; a worker who learns Farma on one
  farm may use it on their own small holding later. Reports reaching workers are also
  product demos.
- **Guardrails:** farm codes and API credentials are shared deliberately and never printed
  on public pages or in reports sent outside the team; membership is server-managed and
  visible in Frappe Desk; explain plainly what a Worker can and cannot do; rotate the
  code/credentials when someone leaves; keep a join log/rate limit server-side. Because
  `join_farm` adds a Worker immediately and role/member management lives in Frappe Desk,
  **approval-before-join, member deactivation and role management from the phone are
  recommended next** — important as soon as a farm has more than a handful of people.
  Never allow joining by creating a farm with an existing code (the client already
  rejects that per the contract).

### Loop 3 — Shareable ration and operation templates (Later)

- **Mechanics:** rations already exist (`ration`: name + parts + output) and mix maths is
  **built now**. The sharing loop is **Later** (not built): "Share ration" exports a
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

For a first pilot of 3–5 farms over 2–4 weeks, set targets like: ≥ 80% of onboarded
farms share a report within 24 hours; ≥ 60% record on at least 4 days/week by week 3;
≥ 30% invite a worker within 7 days; ≥ 90% of sync attempts succeed without data loss;
every farm has at least one export/backup. Write down real numbers after the pilot;
until then, claim none.

---

## (d) Trust & data quality

Trust is what makes farmers enter real numbers and keep entering them. Much of it is
already structural in the sync contract; the rest is presentation and follow-up.

### Already structural — built now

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

### Audit trail — built now at data level; history UI recommended next

- Every stock move and record already keeps creator and timestamps. Add a simple
  per-item **history view**: "4 bags fed to Grower pen — 18:20 by Mwansa", "Adjustment
  −2.5 wastage — 17:05 by Owner". Show the reason on every adjustment and require a short
  note for `Adjustment`/`Other` moves so the trail is readable later.
- Never show stock as directly editable. If a user tries to fix a balance, the UI should
  explain "add a stock count or adjustment" in plain words.
- Keep deletes soft (`archived`) for items and livestock where the contract provides it;
  show archived records in history.

### Conflicts — built now; make them visible (recommended next)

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

### Updates & releases — updater built now; harden before public launch

- The built-in updater (`ping` release metadata / standalone manifest, APK download and
  install) is in the MVP. Before broad distribution: serve update metadata and APKs over
  HTTPS only; sign every release with the same protected keystore (never commit it);
  validate version codes so a downgrade or malformed manifest is rejected; show the
  version and a plain "What changed" before installing; keep a manual "check for updates"
  path; document self-hosted manifests; and test on a device with the previous version
  installed. A compromised update channel is the fastest way to lose farmer trust, so
  review it like any other write path. **Built now** for the updater; hardening is
  **Recommended next** before public launch.

### Backups & export — sync is not a backup

- The server snapshot is a mirror, not a backup: if the owner deletes their Frappe site or
  a phone is lost before syncing, data is gone. **Recommended next:** an Export button
  producing (a) a full JSON snapshot compatible with the sync payloads and (b) CSV files
  per entity (stock moves, feedings, livestock, treatments, operations) with a README
  line; plus an Import/Restore path and a "before you change phones" prompt. Schedule
  automatic server backups as part of Frappe deployment and document a restore drill in
  the install notes. **Later:** scheduled encrypted local backup to a file provider/SD.
- Keep exports in plain formats (JSON/CSV) so a farmer can leave with their data. This is
  both a trust feature and a GPL-spirit feature.

### Roles & permissions — built now; management polish recommended next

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

### Vet disclaimers & withdrawal periods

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
  active withdrawals appear in the daily report's attention block (**built now**). Warn
  when an animal under withdrawal is being recorded as sold or culled (**recommended
  next**; warn, don't hard-block: never stop a farmer from recording reality; require a
  short reason to override and keep it in the audit trail).
- **Recommended next:** medicine expiry alerts (`expiry_date`, `batch_no` already exist),
  and a simple "withdrawal cleared" check in the animal view. Vet/extension disclaimer
  text should be reviewed by someone qualified; keep the wording in one place so it can
  be localised later.

### Privacy & data ownership — built now in principle; policies before public features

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

### Trust risk register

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

Order: **Piggery MVP → Poultry & crops → Web portal & co-ops → iOS.** Web/co-ops comes
before iOS because co-ops, vets and buyers create pull for shared dashboards and public
pages, while the first users are on low-cost Android phones; iOS is expensive to build and
maintain and should follow proven retention.

### Phase 0 — Piggery MVP (Android MVP v0.1.0 on GitHub Releases; Frappe sync included, not live yet)

- Offline Android app; Frappe v16 app and sync API (`join_farm`, `sync_push`,
  `sync_pull`, `ping`); stock ledger, feed, rations/mix, feeding; livestock and events;
  piggery operations, treatments + follow-ups, samples/weigh-ins; photos captured and
  attached locally, calendar and reminders; local no-account start and account switching;
  team-lead settings in the app; big +/- steppers, presets, icon/photo-first tabs and
  routine cards; WhatsApp-ready daily report with attention alerts, copy button and
  Android share sheet; built-in APK updater; this landing page and improvement plan.
  Farm-code join, Owner/Manager/Worker/Viewer gating and the Frappe v16 sync API are
  built in the app/backend for the Frappe-backed sync release — **server sync is not live
  in v0.1.0**.
- **Release:** the offline-first Android MVP **v0.1.0** is released as
  `farma-android.apk` on <https://github.com/dawoodjee/farma/releases/latest>. The
  Frappe v16 backend source in `frappe/` is included for later sync. All configuration
  lives in app settings, so the app is usable standalone with no server or loose
  scripts.
- **Exit criteria:** the v0.1.0 APK installs from GitHub Releases on the user's phone and
  the demo works with airplane mode on; report can be generated and shared from the
  phone; updater downloads and installs a newer signed release from HTTPS; on a local
  Frappe bench (not a live service), a clean Frappe v16 install syncs a farm both ways
  without data loss; a 2–4 week pilot with 3–5 farms; export/backup exists; top friction
  fixed.

### Phase 1 — Harden, iterate, report v2 (immediately after demo)

- Report improvements in (a) that are still next: readable date + as-of, `FEED CHECK`
  and wastage reconciliation, missing-vs-zero + daily close, inline `LOW`/`CHECK` flags,
  units + totals, opt-in farm-code footer, PDF/image report card.
- Low-literacy quick wins: read-aloud, "same as yesterday" / repeat last ration, audio
  notes, custom photo labels, guided sample-farm first run, colour + text status cues,
  local language after read-aloud proves demand.
- Trust/ops: export/restore, sync status + conflict notice, in-app member/role management
  and QR/deep-link invites, approval-before-join, updater hardening; pilot feedback
  fixes; privacy note/terms; honest public launch with real pilot results only.
- **Exit criteria:** ≥ 4 weeks of pilot use, no data-loss incidents, backup restore
  drill passed, report v2 live, top 3 friction items fixed.

### Phase 2 — Poultry & crops (next)

- Poultry: deepen beyond the species count already in the MVP — egg production, brooding/
  batch lifecycle, vaccination schedules, feed phases, hatch and cull records; species
  presets for V.chicken, ducks, geese and guineafowl; adapted reports.
- Crops: field/plot records, planting and input applications, harvest, simple season
  view — reusing the item/stock-move foundations where sensible.
- **Gate:** piggery farms recording consistently for 4+ weeks and asking for the next
  species; don't start until the piggery core is boring and reliable. Keep the same
  offline-first core and report engine; add species-specific templates rather than
  forking the app.

### Phase 3 — Web portal & co-ops

- Browser portal (on the Frappe v16 site) for owners/managers: farm dashboard, reports,
  stock and livestock views, member management, exports; read-only logins for vets,
  extension officers and buyers; co-op view across consented member farms; opt-in public
  farm pages and leaderboards with the guardrails in (c); shareable ration/operation
  templates (the later loop in (c)); optional ERPNext bridge for native Items, Warehouses
  and Stock Entries when a farm or co-op uses ERPNext.
- **Gate:** enough farms and a co-op partner willing to pilot; privacy/consent tooling
  built first; data quality checks before any public ranking.

### Phase 4 — iOS

- Share the sync contract and Frappe API; choose native Swift or a shared cross-platform
  core based on what the Android build and pilot teach; offline-first must match Android;
  reminders via local notifications; App Store privacy requirements.
- **Gate:** strong Android retention, portal validated, and a clear user base asking for
  iPhone. Keep the Frappe API stable so iOS is a client, not a fork.

### Explicitly not now

Marketplace/livestock trading, payments, loans/credit scoring, AI diagnosis, hardware/
sensors, WhatsApp Business API bots, global public leaderboards, paid tiers or ads,
referral payouts, full accounting (leave to ERPNext), non-English UI in the first
release, cloud photo/audio sync (media sync is post-MVP per the contract). Reason: each
adds surface area, risk or cost before the core habit is proven. Revisit only with
evidence from the pilot. (Shareable templates, public pages and leaderboards are "later",
not "never" — they belong after the portal/consent groundwork.)

---

## (f) Demo & launch checklist

### Tomorrow's demo (30 minutes, offline-capable)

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

### MVP launch checklist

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

1. Is a "daily close" confirmation acceptable soon after the demo, or should movement
   zeros stay implicit until the pilot?
2. Public pages and leaderboards: which partner (co-op, buyer, vet) is the first design
   partner, and who owns consent/moderation?
3. Report footer farm code (recommended next): default on for Owner shares or strictly
   opt-in? It is sensitive; joining also needs server credentials.
4. How soon should in-app member/role management + QR invites replace the owner-assisted
   "server URL + API key/secret + code" flow? It is the main onboarding friction for
   workers.
5. Which local language should follow English first, and who can review translations
   and the vet disclaimer wording?
6. Play Store / App Store later, or keep GitHub Releases + the built-in updater as the
   main channel? This affects privacy policy, data-safety forms and update flow.
