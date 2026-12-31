# Farma landing page (v0.2.0)

Static, single-page site for Farma v0.2 — the deliberately simple Android app with one
scrollable page, a live WhatsApp-ready daily report, and hosted-first sync using a farm key.
No build step, no dependencies, no remote fonts, no CDNs, no analytics or trackers. Open
`index.html` directly from disk or serve the folder with any static host.

```sh
# open in a browser
open web/index.html

# or serve locally
python3 -m http.server 8000 --directory web
```

## Files

| File | Purpose |
| --- | --- |
| `index.html` | All page content and inline SVG icons. |
| `styles.css` | Design tokens, layout, components, responsive rules, reduced-motion & print styles. |
| `app.js` | Two progressive enhancements: mobile menu and copy-sample-report. No stepper demo any more. |
| `favicon.svg` | Crop-green rounded tile with a white F and leaf mark (font-independent). |
| `logo.svg` | White "Farma" wordmark on crop-green `#16A34A` (use for social/repo assets). |
| `README.md` | This file. |

## Project links

All links point to real artifacts only:

- Repository: <https://github.com/dawoodjee/farma>
- Releases (v0.2.0 on the same latest-release URL; v0.1.0 stays in Releases history):
  <https://github.com/dawoodjee/farma/releases/latest>
- Product plan: `docs/IMPROVEMENTS.md` (linked via `blob/main` on GitHub)
- v0.2 report sync contract: `docs/REPORT_SYNC_CONTRACT.md` (GitHub link)
- Licence: `LICENSE` (GPL-3.0, GitHub link)

The docs/licence links use GitHub `blob/main` URLs so the page works whether it is opened
locally or hosted from `web/` alone. The in-page navigation links are plain `#anchors`.
If the default branch or repository path changes, update those links (search for
`github.com/dawoodjee/farma` in `index.html`).

## Honest status (keep it that way)

The page describes the **v0.2.0 single-page product** and is written to stay honest about
what is live and what is not. v0.2.0 is released and hosted sync is live at
farma.bantoo.app (verified end-to-end before release):

- **What v0.2 is:** one scrollable page — `LIVESTOCK COUNT` rows with − count +, today's
  changes (births, mortality, sold, culled), and feed rows with Left balance and Used today
  (recording use lowers the balance; add feed via + on the balance). An edit-list sheet adds
  or removes species/feed rows. Defaults: Pig, Goat, Sheep, V.chicken, Ducks, Geese,
  Guineafowl; Maize, No. 3, Weaner, Grower, W. Pellet. The live report uses the real
  `FARMA DAILY REPORT` format with farm name, `30/12/2026`-style date, `LIVESTOCK COUNT`,
  changes, `FEED BALANCE`, `FEED BAGS USED TODAY`, and the `— Recorded with Farma` footer.
  **No `ATTENTION` section is shown or claimed** — alerts, low-stock flags, feed checks and
  "as of" times are earlier ideas kept in `docs/IMPROVEMENTS.md` as later work.
- **What sync is:** offline SQLite capture, then required hosted-first sync with a
  farm-key capability (`FRM-XXXX-XXXX-XXXX`) generated on the phone — no account, email,
  password or API keys. Default server `https://farma.bantoo.app`; optional self-hosted
  server override in settings. Reports validate on phone and server, sync through
  `farma.api.daily_report_save` / `daily_report_pull`, and are stored as structured
  `Farma Daily Report` records in Frappe (Desk usable, read API available).
- **Farm key honesty:** the page says plainly that the key is a bearer capability — anyone
  holding it can view and edit that farm's reports, so share it only with the team. It also
  says key rotation is not built yet; don't imply roles, permissions or member management.
- **Release wording:** the page says **v0.2.0 is released**, that the Frappe v0.2.0 backend
  is live at farma.bantoo.app, and that the release replaced v0.1.0 at the same
  `releases/latest` URL while v0.1.0 stays in Releases history. The status paragraph and
  "Not in v0.2 · next" list are marked with a `release status` HTML comment in `index.html`
  for easy updating. The hero pill and roadmap tag say `v0.2.0 — single-page Farma` /
  `This release · v0.2.0`.
- **What is explicitly not in v0.2:** herd groups/individual tags, medicine/health/
  treatments, calendar/routines, stock catalogue, weigh-ins, feed-mixing/ration UI, team
  roles UI. The page says these were v0.1 features, cut in v0.2, and only later candidates —
  don't move them back into "current". The v0.1.0 release itself stays in Releases history.
- **Not built yet / later:** report corrections & versioning/audit, feed received and
  wastage reconciliation, per-species changes, CSV/export and downstream processing,
  farm-key rotation/invites, offline join, read-aloud/voice/audio/local languages, web
  portal/public pages/leaderboards, iOS. Keep these labelled Next/Later.
- **Not invented:** no hosted demo, no Play Store/App Store listing, no download counts,
  users, testimonials or ratings. The farm ("Mwamba Piggery") and all counts/feed numbers
  are **sample data**; the phone mockup and WhatsApp-style chat are built in HTML/CSS, not
  screenshots of live data.
- **Report sample sync:** the `<pre id="report-text">` sample must stay in step with the
  Android `ReportBuilder` in `android/` — a `FARMA DAILY REPORT` header with farm name and
  `dd/MM/yyyy` date, `LIVESTOCK COUNT`, the four changes, `FEED BALANCE`,
  `FEED BAGS USED TODAY`, and `— Recorded with Farma`. The example numbers are the canonical
  v0.2 sample: Pig 649, Goat 9, Sheep 35, V.chicken 4, Ducks 36, Geese 9, Guineafowl 4;
  Culled 2; all feed balances 0; used 4 / 30 / 1 / 1 / 0.5. Do not reintroduce `ATTENTION`
  or `FEED CHECK` into this sample.
- **Download buttons** point to the real GitHub Releases page (`releases/latest`), labelled
  "Get Farma on GitHub Releases"/"Releases on GitHub" rather than "Download v0.2.0 APK"
  until the v0.2.0 APK actually replaces v0.1.0 there. If the release is unpublished later,
  don't leave dead links.

## Design

- Brand: white **Farma** wordmark on crop green `#16A34A`; warm off-white canvas `#F8F5EE`;
  deep moss `#12301F` / `#1F4A34`; sage tints; rounded cards; calm type. The open-source
  section uses a slightly deeper crop-green gradient so white text passes contrast.
- System font stacks only (rounded display stack falls back gracefully). No font files.
- Phone mockup, WhatsApp-style chat, architecture diagram and all icons are HTML/CSS/SVG.
- Much shorter than the v0.1 page (about 15.4k px at 390 px wide vs ~20.3k px before):
  hero → what v0.2 is (with a "deliberately not in v0.2" card) → daily report → sync &
  farm key / architecture → open source → roadmap → status → footer.

## Accessibility & behaviour notes

- Semantic landmarks (`header`, `nav`, `main`, `section` with labelled headings, `footer`),
  one `h1`, logical heading order, skip link, visible `:focus-visible` rings.
- Text contrast checked against the palette; dark headings sit on light cards, the
  open-source band was deepened for white text, and colour cues always carry a word plus a
  symbol/tag (`In v0.2`, `Not in v0.2`, `Live`, `Cut, not hidden`).
- The phone mockup is `aria-hidden` with a full text description in `figcaption`; the report
  sample is real selectable text (`<pre>`, focusable); copy status is an `aria-live` region.
- Works without JavaScript: content and report remain readable, mobile nav links wrap under
  the logo, and the copy button hides. With JS: mobile menu (Escape/outside-click/resize
  close) and copy-to-clipboard (async Clipboard API with `execCommand` fallback).
- `prefers-reduced-motion` respected; print styles collapse dark bands and hide controls.
- No horizontal overflow at 1440, 768, 390 and 320 px; the phone mockup fits at 320 px
  (verified with headless Chrome measurements). Section heights and overflow were measured
  in headless Chrome; the copy button copies exactly the 36-line `<pre>` text, with no
  `ATTENTION` block and ending in `— Recorded with Farma`.

## Editing tips

- Update the report sample in **two** places: the `<pre id="report-text">` in `index.html`
  and the v0.2 sample in `docs/IMPROVEMENTS.md` — they should match. The "Copy report text"
  button copies exactly what is in the `<pre>`.
- The phone mockup numbers match the report sample (Pig 649, Goat 9, Sheep 35, V.chicken 4,
  Ducks 36, Geese 9, Guineafowl 4; Culled 2; balances 0; used 4/30/1/1/0.5). Keep them
  consistent if you edit the sample.
- Keep the cut list in the "Deliberately not in v0.2" card aligned with what is actually cut.
  Don't add old v0.1 modules to the feature cards or status "In v0.2.0" list.
- No numbers on the page are performance claims or user counts; keep it that way.
- Quick checks after edits: `node --check web/app.js`; confirm no duplicate `id`s and that
  every `#anchor` resolves; check CSS braces balance; re-measure at 390/320 px for overflow.
