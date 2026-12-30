# Farma landing page

Static, single-page site for Farma. No build step, no dependencies, no remote fonts, no
CDNs, no analytics or trackers. Open `index.html` directly from disk or serve the folder
with any static host.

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
| `app.js` | Small progressive enhancements: mobile menu, copy-sample-report, interactive stepper demo. |
| `favicon.svg` | Crop-green rounded tile with a white F and leaf mark (font-independent). |
| `logo.svg` | White "Farma" wordmark on crop-green `#16A34A` (use for social/repo assets). |
| `README.md` | This file. |

## Project links

- Repository: <https://github.com/dawoodjee/farma>
- Android MVP v0.1.0 release (APK asset `farma-android.apk`):
  <https://github.com/dawoodjee/farma/releases/latest>
- Plan: `docs/IMPROVEMENTS.md` (linked via `blob/main` on GitHub)
- Sync contract: `docs/SYNC_CONTRACT.md` (GitHub link)
- Licence: `LICENSE` (GPL-3.0, GitHub link)

The docs/licence links use the GitHub `blob/main` URLs so the page works whether it is
opened locally or hosted from `web/` alone. If the default branch or repository path
changes, update those links (search for `github.com/dawoodjee/farma` in `index.html`).
The in-page navigation links are plain `#anchors`.

## Honest status (keep it that way)

- The page says **Android MVP v0.1.0 is available as an APK (`farma-android.apk`) on
  GitHub Releases**, and the app works standalone with configuration in app settings —
  no server or loose scripts needed.
- **Frappe server sync is not live yet.** The Frappe v16 backend source and sync
  contract are included in the repository for a later release. Farm-code join, roles and
  sync are marked "needs a Frappe site / not live yet"; don't present the backend as a
  running service.
- It states there is **no hosted demo, no Play Store/App Store listing**, and no invented
  download counts, users, testimonials or ratings.
- The report section is labelled a **proposed layout**: items tagged *In MVP* are in the
  build; items tagged *Next* (readable date + as-of time, feed check, verified zeros,
  farm-code footer) are post-demo improvements from `docs/IMPROVEMENTS.md`.
- The farm ("Chisamba Piggery") and all counts/feed numbers are **sample data**; the
  phone mockup and WhatsApp-style chat are built in HTML/CSS, not screenshots of live data.
- Read-aloud, voice, audio notes, local languages, QR/deep-link invites, in-app role
  management, photo upload to Frappe, shareable templates, public farm pages and
  leaderboards are listed as **not built yet / later** — don't move them into "built".
- The download buttons point to the real GitHub Releases page (`releases/latest`); keep
  the label honest — direct APK for v0.1.0, not "Play Store". If the release is ever unpublished,
  remove the download buttons rather than leaving dead links.

## Design

- Brand: white **Farma** wordmark on crop green `#16A34A`; warm off-white canvas
  `#F8F5EE`; deep moss `#12301F` and `#1F4A34`; sage tints; rounded cards; calm type.
- System font stacks only (rounded display stack falls back gracefully). No font files.
- Phone mockup, WhatsApp-style chat, architecture diagram and all icons are HTML/CSS/SVG.
- Visual hierarchy: hero → what it does → daily report → low-literacy design (with a live
  stepper) → offline + Frappe → team → open source → roadmap → honest status → footer.

## Accessibility & behaviour notes

- Semantic landmarks (`header`, `nav`, `main`, `section` with labelled headings,
  `footer`), one `h1`, logical heading order, skip link, visible `:focus-visible` rings.
- Text contrast checked against the palette; white-on-crop-green is used only for large
  bold brand/display text and cards use dark ink on off-white. Colour cues always carry
  text (`LOW`, `CHECK`, `OK`, `In MVP`, `Next`).
- Decorative phone mockup and SVG art are `aria-hidden` with a text description; the
  report sample is real selectable text (`<pre>`); the stepper has labelled buttons and
  an `aria-live` result.
- Works without JavaScript: content and report remain readable, mobile nav links wrap
  under the logo, stepper buttons/presets and copy button hide. With JS: mobile menu,
  copy-to-clipboard (with legacy fallback), and the stepper demo (low / OK / negative
  states; never blocks going negative).
- `prefers-reduced-motion` respected; print styles collapse dark bands.
- No horizontal overflow at 390 px (verified in headless Chrome); tested at 1440, 768,
  390 and 320 px widths.

## Editing tips

- Update the report sample in **two** places: the `<pre id="report-text">` in
  `index.html` and the proposed sample in `docs/IMPROVEMENTS.md` — they should match.
  The "Copy report text" button copies exactly what is in the `<pre>`.
- Stepper demo numbers (opening 32, reorder at 5, day usage 30) match the report sample;
  keep them consistent if you edit the sample.
- No numbers on the page are performance claims or user counts; keep it that way.
