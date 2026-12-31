# Farma

**One page. Count the animals, record the feed, share the report.**

Farma is a deliberately minimal Android app for daily piggery reporting. It captures the numbers a farm already sends on WhatsApp — livestock counts, today's births/mortality/sold/culled, feed balances and feed used today — validates them, syncs them to the hosted Frappe service by default, and turns them into a shareable daily report.

Free and open source under **GPL-3.0**. Android app in [`android/`](android/); Frappe v16 backend in [`frappe/`](frappe/).

> **Release status — v0.2.0 (single-page Daily Report), released**
> - **Android:** [GitHub Releases](https://github.com/dawoodjee/farma/releases/latest) — signed `farma-android.apk` (2.3 MB, SHA-256 `ca7e7818fc9c7596a9425d783b0088ab1fe7ca3e4c0719fbf4173a3f3fb7edce`, versionCode 2). v0.2 replaces the multi-feature v0.1 app with one page. v0.1.0 remains tagged/released in history.
> - **Hosted sync (default):** `https://farma.bantoo.app` — live, routed to the bench-casa Frappe site, public `ping` returns Farma 0.2.0. The app needs no server setup; self-hosters can override the server in Settings.
> - **Backend:** Farma v0.2.0 adds `daily_report_save` / `daily_report_pull` and structured `Farma Daily Report` storage (`Farma Daily Report Livestock`, `Farma Daily Report Feed`); see [Daily reports on the server](#daily-reports-on-the-server).
> - **Previous release:** v0.1.0 was the full offline-first piggery app (herd groups, stock catalogue, health, calendar, weigh-ins, teams/sync, feed mixing). Those modules are no longer in the Android app; their backend/API code remains in [`frappe/`](frappe/) and git tag `v0.1.0`.

### Verified for v0.2.0

- Android: **112 JVM tests pass**; signed release APK verified by `apksigner` with the same certificate as v0.1.0 (`2f2e5a31…f9b4f`), versionCode 2 / versionName 0.2.0.
- Emulator (Android 17 image): new farm created and synced to hosted (**Synced · validated**, key `FRM-YR9J-BC53-YKW6`); hosted pull confirmed the farm + 7 species + 5 feeds; changed Pig to 649, added 4 bags to Maize, recorded 4 used (Left went to 0), and hosted pull showed **Pig 649 / Maize balance 0 / used 4 / totals livestock 649, feed_used 4**; Share opened Android's chooser; Start over → Join with farm key pulled the farm and showed Pig 649.
- Hosted API (`https://farma.bantoo.app`): public `ping` = 0.2.0; public save/pull tests passed for accepted, invalid (path-prefixed errors), stale (server copy preserved), and pull found/not-found.
- Backend: **60 new + 92 existing = 152 unit tests pass**; **18 new + 76 existing live HTTP checks pass** on a local bench; upgrade migrate and fresh install verified locally.
- Phone: v0.2.0 APK installed over v0.1.0 on the Samsung SM-G991B (Android 15) and launched without a crash.

---

## The single page

Open Farma and you are on the day's report. Nothing else is on the main path.

1. **Livestock count** — a row for each species (defaults: Pig, Goat, Sheep, V.chicken, Ducks, Geese, Guineafowl), with big `−` / `+` buttons and tap-to-type. Counts are what you have now.
2. **Today's changes** — Births, Mortality, Sold and Culled counters, entered as today's totals.
3. **Feed** — a row for each feed (defaults: Maize, No. 3, Weaner, Grower, W. Pellet). **Left** is the balance on hand; **Used today** is today's use. Tapping `+` on Used moves that quantity out of Left; `+` on Left records feed coming in. Tap any value to type it. Left cannot be pushed below zero by a use.
4. **Share** — **Share on WhatsApp** (opens WhatsApp if installed, otherwise Android's share sheet) and **Copy** sit above the report preview. The preview is the exact text that gets shared.
5. **Edit list** — a small sheet adds or removes species and feed rows.

A new date starts from the most recent earlier report: species rows and counts, and each feed's closing balance, carry forward; today's changes and Used today start at zero. Past dates can be reopened and corrected; future dates are not allowed.

### The report format

```text
FARMA DAILY REPORT
Sample Farm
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

The report is generated on the phone, so it can still be copied or shared with no network.

### Not in v0.2

No tabs or dashboards; no herd groups/individual tags; no medicine or health treatments; no calendar or routines; no stock catalogue beyond feed rows; no weigh-ins or general photos; no feed-mixing/ration UI; no team roles UI. Those were v0.1 features. A read-aloud/local-language layer, feed receipts/wastage reconciliation, report corrections/audit, CSV/export views and per-species change allocation are candidate next steps (see [`docs/IMPROVEMENTS.md`](docs/IMPROVEMENTS.md)).

---

## Hosted sync, validation and farm keys

**Sync is required and hosted-first.** The default server (`https://farma.bantoo.app`) is built into the app. A self-hoster can change it in Settings; syncing then uses their own Farma Frappe site.

### Start or join

- **Start a new farm:** enter a farm name and your name. Farma generates a high-entropy **farm key** in the form `FRM-XXXX-XXXX-XXXX` (12 random characters from a 32-symbol alphabet, with a check that excludes ambiguous characters), saves the farm locally, and creates today's report. The first sync auto-creates the farm on the hosted server; this works from an offline start and happens as soon as the phone gets a connection.
- **Join with a farm key:** enter the key and your name. Farma pulls the farm's reports from the server; joining requires the hosted service to be reachable and the farm to exist (synced at least once). There are separate messages for an invalid key, a farm that doesn't exist yet, and a network failure.
- No account, email, password, Frappe API key or API secret is needed in the app. The **farm key is the capability**: anyone who has it can read and edit that farm's reports. Share it only with your team. It is shown with Copy and Share-invite actions in Settings, and Settings warns about sharing it.

### What happens on sync

1. Every local edit is saved immediately in SQLite and marked pending. All dates with pending changes are pushed with `farma.api.daily_report_save`. A report is only stored server-side if it passes validation; invalid input returns field-by-field errors, which the app shows while keeping the local report.
2. If another device already saved a newer report for that date, the server rejects the older push as `stale` and returns the newer canonical report; the app adopts it.
3. Farma then pulls the farm's validated reports with `farma.api.daily_report_pull` and merges them: clean local rows take a newer server version, while local pending edits remain until they are pushed; an equal timestamp resend is idempotent.
4. Sync runs automatically shortly after edits, on opening/resuming the app, and by tapping the sync status/Sync now. If it is offline or fails, pending reports stay queued and a one-time WorkManager retry runs when the network is available.
5. The sync pill on the page shows **Synced · validated**, **Syncing…**, **Offline · N waiting**, or an error to retry. Settings shows the last sync time and pending count.

Validation runs in both places: the app checks before sharing or syncing, and the server re-validates and is the final authority. Rules include: a real report date not in the future beyond one day; 1–50 unique non-blank livestock rows with whole counts 0–1,000,000; Births/Mortality/Sold/Culled whole numbers 0–1,000,000; 1–50 unique non-blank feed rows with balances and used amounts 0–10,000,000 and at most two decimals; bounded names and payload size. The full contract is [`docs/REPORT_SYNC_CONTRACT.md`](docs/REPORT_SYNC_CONTRACT.md).

---

## Daily reports on the server

Every accepted daily report is stored in Frappe as structured data and is available for further processing:

- **Desk:** the `Farma Daily Report` DocType (with child rows for livestock and feed) is listable and viewable; totals and validation metadata are server-computed.
- **API:** `farma.api.daily_report_save` (idempotent upsert by farm key + date) and `farma.api.daily_report_pull` (all validated reports for a farm key, canonical JSON).
- **Further processing:** read reports from the DocType in server-side jobs or call `daily_report_pull` with the farm key. A typical read from a script or integration:

```bash
curl -s -X POST https://farma.bantoo.app/api/method/farma.api.daily_report_pull \
  -d 'farm_key=FRM-XXXX-XXXX-XXXX'
```

The response's `reports[]` entries use the canonical shape in [`docs/REPORT_SYNC_CONTRACT.md`](docs/REPORT_SYNC_CONTRACT.md): `report_date`, `farm_name`, `reporter_name`, `livestock[]`, `events`, `feeds[]`, server-computed `totals`, `updated_at`, `server_updated_at` and `validation`.

The v0.1 token-auth sync API (`/sync_push`, `/sync_pull`, `/join_farm`) and its DocTypes remain in the Frappe app for the previous app and desk-managed teams; the simple app does not use them. The optional ERPNext bridge likewise remains a v0.1 feature and was not verified with ERPNext installed.

**Security note:** simple-app writes are guest endpoints authenticated only by the `farm_key` capability. The key is 60 bits of randomness and there is no endpoint to list farms, but it is a bearer secret: anyone who obtains it can read and write that farm's reports. Do not put farm keys in public reports or screenshots. Backups/restore, key rotation and per-device revocation are sensible next hardening steps.

---

## Install and update

1. Open [github.com/dawoodjee/farma/releases/latest](https://github.com/dawoodjee/farma/releases/latest) on an Android 10+ phone and download **`farma-android.apk`**.
2. Open the download and allow installs from your browser/file manager when Android asks; tap **Install**.
3. Open Farma; choose **Start a new farm** or **Join with a farm key**.
4. **Updates:** Settings → **Check for updates** checks your connected server, a custom manifest, and the built-in GitHub release manifest, downloads the APK, verifies it is signed by the same Farma key, then hands it to Android's installer. v0.1.0 users can update in-app to v0.2.0 when the v0.2.0 release is published as `latest`; v0.1 data is not carried into the new single-page app (v0.2 uses a fresh local database).

Release signing uses `android/release-signing.properties` + `android/keystore/farma-release.jks` (both gitignored). **Back up both**; losing the key breaks in-app updates for existing installs. Steps are in [`docs/RELEASING.md`](docs/RELEASING.md).

---

## Repository layout

```text
android/                 Kotlin + Jetpack Compose single-page app (v0.2.0)
  app/src/main/...       one Daily Report screen, setup/settings sheets, SQLite reports,
                         hosted report client + sync engine, validator, report formatter,
                         one-time WorkManager retry, built-in updater
  app/src/test/...       JVM unit tests (keys, validation, formatting, seeding, merge)
frappe/                  Frappe v16 app (`farma` 0.2.0): simple report API + DocTypes,
                         plus the retained v0.1 sync API and DocTypes
docs/
  REPORT_SYNC_CONTRACT.md   v0.2 simple report API contract (source of truth)
  SYNC_CONTRACT.md          v0.1 full sync contract (retained)
  IMPROVEMENTS.md           product thinking and next steps
  RELEASING.md              versioning, signing, updater, deployment, checklists
web/                     Static landing page for the single-page Farma
dist/                    Release assets (not committed): farma-android.apk, update.json
```

### Build and test Android

Prerequisites: JDK 17 and Android SDK platform 36/build-tools with `android/local.properties`.

```bash
cd android
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleRelease       # signed with the Farma release key
```

Current release: v0.2.0, versionCode 2, package `app.farma.android`, minSdk 29, targetSdk 36, APK SHA-256 `ca7e7818fc9c7596a9425d783b0088ab1fe7ca3e4c0719fbf4173a3f3fb7edce`. Runtime QA evidence is recorded above and in the v0.2.0 release notes.

### Build and deploy the Frappe backend

The installable app is [`frappe/`](frappe/) (a complete Frappe app root, not the monorepo root). See [`frappe/README.md`](frappe/README.md) for API details, DocType names, validation, security notes, installation and verification evidence.

For the hosted site:

```bash
ssh dev
cd ~/bench-casa
git clone https://github.com/dawoodjee/farma /tmp/farma-src   # or git -C /tmp/farma-src pull --ff-only
rm -rf apps/farma && cp -R /tmp/farma-src/frappe apps/farma
bench pip install -e apps/farma
bench --site farma.bantoo.app migrate
bench restart
```

All Farma configuration stays in the app and in **Farma Settings** in Desk — no bench config files or loose scripts are needed by app users. `farma.bantoo.app` is served from the bench-casa nginx config; the hosted `ping`, report save and report pull endpoints are public HTTPS. If the bench regenerates its nginx config, keep the `farma.bantoo.app` server_name on bench-casa. Hosting details and backups are in [`docs/RELEASING.md`](docs/RELEASING.md).

---

## Roadmap

1. **Now:** v0.2.0 single-page app + hosted report capture/validation/read; install/update on the phone; verify sync and farm-key join end-to-end.
2. **Next:** report corrections/history and audit, feed receipts + wastage reconciliation, CSV/export and downstream views, per-species change allocation, farm-key rotation/invites and backups, read-aloud/local-language prompts, self-hosted setup guide.
3. **Later:** poultry/crops templates; richer Frappe web portal; iOS; optional historical v0.1 modules (health, routines, weigh-ins) as separate add-ons rather than main-page clutter.

## License

Farma is free software under the **GNU General Public License v3.0** — see [`LICENSE`](LICENSE). It comes with no warranty. Reminders and recorded data are farm record-keeping aids, not veterinary advice; follow product labels and your veterinarian. v0.2's single page does not provide treatment advice.
