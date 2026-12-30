# Farma

**Your farm, in your pocket.** An offline-first Android app for piggeries that turns a few big taps into a daily report your team already reads on WhatsApp — livestock counts, feed balance, feed used and what needs attention.

Farma is free and open source under **GPL-3.0**. The Android app is in [`android/`](android/); the Frappe v16 backend and sync app is in [`frappe/`](frappe/).

> **Release status — v0.1.0 (offline MVP)**
> - **Android app:** signed release APK published on [GitHub Releases](https://github.com/dawoodjee/farma/releases/latest) as `farma-android.apk`.
> - **Frappe v16 backend:** source included and verified against a throwaway local bench (Frappe 16.69.1): 92 unit tests and 76 live HTTP API checks pass. It is installed on the `bench-casa` bench for `farma.bantoo.app` on the remote host, and Android → Frappe sync was verified **end-to-end against that bench** from the emulator (test farm pushed; server API pull confirmed records and Owner role).
> - **Public URL caveat — one routing decision needed:** the public `https://farma.bantoo.app` domain is currently served from a **different bench** than the one where Farma was installed, and that other bench does not have Farma (and has an unrelated environment issue). The public domain therefore still answers “App farma is not installed”. I did not change nginx or that bench. See [Sync deployment status](#sync-deployment-status-2026-12-30) and the handoff notes for the two safe options.

---

## Install on Android

1. Open [github.com/dawoodjee/farma/releases/latest](https://github.com/dawoodjee/farma/releases/latest) on the phone and download **`farma-android.apk`**.
2. Open the download. Android asks you to allow installs from the app you downloaded it with (Chrome/Files); allow it for that app, then tap **Install**. Android may warn that the app is from outside the Play Store — that is expected for a sideloaded open-source release.
3. Open **Farma**. Tap **Try the sample farm** to explore with the example data, or **Start a farm** to begin with no account, no email and no internet.
4. On Home you can turn on daily reminders. Reminders appear in-app immediately; notifications need Android's notification permission.

**Requirements:** Android 10 (API 29) or newer. No Google account is needed. The app uses no external services in the offline MVP.

**Built-in updater:** Settings → **Check for updates**. Farma checks your connected Frappe server, a custom manifest URL if set, and the built-in GitHub release manifest. Downloads are verified to be signed by the same Farma release key before Android's installer opens. See [`docs/RELEASING.md`](docs/RELEASING.md).

---

## What is in v0.1.0

- **Icon-first, low-literacy UI:** large `+ / −` steppers, common presets, last-used feed suggestions, photo/emoji cues, short labels, and one task per bottom sheet. Calm crop-green and warm off-white design inspired by [Mii](https://mii.bantoo.app) and [Notes](https://notes.casa).
- **Start without an account:** each account holds its own farm and stays on the phone until connected. Switch between farms/accounts from the avatar or **More → Team & accounts**.
- **Herd:** groups, pens or individual animals with a tag; species totals for Pig, Goat, Sheep, V.chicken, Ducks, Geese, Guineafowl and other species. Births, deaths, sales, culling and additions update counts and the daily report. Sample farm: 649 pigs, 746 animals across seven species.
- **Stock that counts itself:** feed, medicine, chemical, seed, product and other items. Stock is an append-only ledger; balances are always derived. Low-stock/reorder reminders, batch/expiry, optional medicine withdrawal days, photos and receipts/corrections.
- **Feed:** record mixing ratios once (parts per ingredient), mix batches (Farma calculates ingredient quantities and moves stock into the output feed), and log daily feeding by group. Feedings deduct stock and count as "bags used today" in the report. Negative stock is allowed but clearly flagged rather than blocking a record in the field.
- **Piggery routines and calendar:** Deworming, Biosecurity, Sampling & weigh-ins, Farrowsure & Litterguard, Dip, Farrowing, Weaning, Tooth-clipping, Tail-docking, plus custom activities. Set activity, scope, date and next date; completing an activity with a next date creates the next reminder. Month calendar with due/follow-up markers, day list, move-one-day and skip.
- **Health:** treatments linked to a stock medicine deduct stock, capture a dose note, set a follow-up and a withdrawal period, and show follow-ups due, active withdrawals and treatment history. Follow-ups can be logged as another treatment (which completes the earlier follow-up) or marked done directly.
- **Weigh-ins & samples:** average weight, number weighed, comparison with the previous weigh-in of the same group, feed/other samples, notes and photos.
- **Daily report built for WhatsApp:** the familiar sections — `LIVESTOCK COUNT`, `FEED BALANCE`, `FEED BAGS USED TODAY` — plus farm name, clean whole numbers, explicit zeros for every feed item, an optional `ATTENTION` block (low stock, due/overdue activities, follow-ups, withdrawals) and an optional "Recorded with Farma" signature. Copy or share via WhatsApp; Android's share sheet is used when WhatsApp is not installed or chosen.
- **Photos:** camera capture stored in app-private storage and attached to stock items, feeds, events, treatments and samples. Photos stay on the phone in v0.1.0; binary photo sync to Frappe is a later release.
- **Frappe connection (experimental in this release):** enter server address, API key and API secret in Settings; first sync creates the farm on Frappe and makes you Owner. Join a team with a farm code plus your own API credentials. The server side works on `bench-casa`; the public `farma.bantoo.app` routing still needs resolving before this is live for everyone (see [Sync deployment status](#sync-deployment-status-2026-12-30)).
- **Roles in the app:** Owner, Manager, Worker and Viewer. Owner/Manager can change farm settings and invite; Viewer is read-only. Roles are changed in Frappe Desk.
- **Built-in updater:** version check, download progress, same-signer verification, Android installer hand-off and an "Open release page" fallback. No loose scripts are needed for updates.
- **Sample farm:** Home → **Try the sample farm** (or add a sample account from Team & accounts). Its numbers recreate the original example daily report, with a clearly labelled sample ration, medicine, follow-up and routine data.

### Not in this release

- Production web portal, public farm pages and leaderboards.
- Read-aloud / spoken prompts, voice notes, local-language UI and audio-first onboarding.
- Reusable custom routine templates, editing already-saved feedings, account deletion and export/restore.
- Photo upload to Frappe, and verified ERPNext mirroring writes (the optional bridge exists; ERPNext was not installed on the test bench).
- iOS.

The full growth, UX and roadmap thinking is in [`docs/IMPROVEMENTS.md`](docs/IMPROVEMENTS.md); the public landing page is [`web/index.html`](web/index.html).

---

## The daily report

The default report keeps the format the team already reads, generated entirely on the phone:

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

ATTENTION

- Low stock: Grower — 0 Bag on hand · reorder at 2
- Due today: Biosecurity — Whole farm · 30/12/2026
- Follow-up due: Sows — Cough · due 30/12/2026
- Withdrawal: Sows — Meat safe from 12/01/2027

— Recorded with Farma
```

Switch **Add alerts & due work** or **Add Farma signature** off in Reports. Reports also includes Stock, Health, Activities and Weigh-ins views; all are generated offline and can be copied or shared.

**Why these changes?** The original requires `+/-` friendly capture and familiar section names; v0.1.0 keeps those and adds what makes the report actionable: farm identity, consistent numbers, explicit zero usage, and an attention block. The top "next" recommendation in [`docs/IMPROVEMENTS.md`](docs/IMPROVEMENTS.md) is a **Feed check** — because an all-zero balance beside 36.5 bags used hides missing feed — followed by an as-of time and verified zeros. Read-aloud and local languages are the next low-literacy priorities.

---

## Repository layout

```text
android/                 Kotlin + Jetpack Compose app (single module, minSdk 29, targetSdk 36)
  app/src/main/java/app/farma/android/
    data/                SQLite schema, repository, models, prefs
    domain/              report builders, formatting, piggery routine templates
    sync/                Frappe token client, sync engine, update checker, APK updater
    notify/              daily WorkManager reminder
    ui/                  theme, onboarding, home, herd, feed, stock, calendar,
                         health, samples, reports, settings, sheets, updater dialog
  app/src/test/          JVM unit tests for reports, ledger, codec and versioning
frappe/                  Installable Frappe v16 app (`farma`); see frappe/README.md
docs/
  SYNC_CONTRACT.md       API and entity contract shared by app and backend
  IMPROVEMENTS.md        Report/UX/growth/trust/roadmap recommendations
  RELEASING.md           Versioning, signing, updater and release checklist
web/                     Static landing page (no build, no remote assets)
dist/                    Release assets (not committed): farma-android.apk, update.json
```

The Android client and the Frappe backend both implement [`docs/SYNC_CONTRACT.md`](docs/SYNC_CONTRACT.md). Stock moves are append-only and identified by client UUIDs, so retries are safe; normal records use last-write-wins with server snapshot merges.

---

## Build and test Android

Prerequisites: JDK 17 (`JAVA_HOME`), Android SDK with platform 36 and build-tools, and the Android SDK path in `android/local.properties` (`sdk.dir=...`). The Gradle wrapper is included.

```bash
cd android
./gradlew testDebugUnitTest          # 12 JVM tests: report text, ledger, codec, versioning
./gradlew assembleDebug              # debug APK, installable beside release via ".test" id
./gradlew assembleRelease            # signed release APK when release-signing.properties exists
```

Release signing is read from `android/release-signing.properties` (gitignored), which points to `android/keystore/farma-release.jks` (also gitignored). **Back up both files securely.** The built-in updater only installs an APK signed by the same key, so losing the key means existing installs cannot receive in-app updates. Never commit either file. Details: [`docs/RELEASING.md`](docs/RELEASING.md).

The release APK produced for v0.1.0:

- file: `farma-android.apk` (2.9 MB), SHA-256 `675d7eea20f8c8d2acc87cbbb4f48034aeeeb6d2a8a07d050db77a1808461a6c` (re-check the final release asset before publishing if anything is rebuilt)
- package: `app.farma.android`, versionCode `1`, versionName `0.1.0`, targetSdk `36`, minSdk `29`
- signer: RSA 4096, `CN=Farma, OU=Farma, O=Farma, L=Lusaka, ST=Lusaka, C=ZM`; verify with `apksigner verify --print-certs`.

### Runtime behaviour verified on the Android emulator (Android 17 / API 37.1 image)

- install of the signed release APK and first launch; onboarding; sample farm; new local farm; account sheet; switch/add account flow.
- sample daily report text via the real UI (Pig 649, Goat 9, Sheep 35, V.chicken 4, Ducks 36, Geese 9, Guineafowl 4; Culled 2; all five feed balances 0; used 4/30/1/1/0.5; attention block; signature).
- feed entry with the compact "who and what" summary, +/− stepper and presets; stock goes negative and is flagged; new-farm quick-add common feeds; Stock list and item ledger; adding an activity as done with next occurrence; opening follow-up treatment; WhatsApp share fallback to Android's chooser; built-in updater manifest check, signature-mismatch rejection, successful same-signer download and Android installer prompt.
- **Android → Frappe sync (remote `bench-casa`):** from Settings → Frappe sync on the emulator (through a temporary SSH-forwarded host-header proxy to the remote site), the test farm connected, first sync created the farm on Frappe as Owner, UI showed “Synced 9 up, 7 down”, and a server-side `sync_pull` confirmed the farm plus 5 feed items, the 20-pig group, the feeding (0.5 Weaner) and the matching stock move. The Android sync path and the backend are compatible end-to-end; only public routing remains.
- No Android crash was observed after the database index fix; the release build's R8 shrinking did not break the exercised flows.

### Release APK installed on the owner's phone

The same signed `farma-android.apk` was installed over wireless ADB on the owner's Samsung SM-G991B (Android 15). Android reported `Success`, the package is present as `app.farma.android` versionName `0.1.0`/versionCode `1`, and `MainActivity` launched with no crash in logcat. The phone screen was off during verification, so no acceptance/screenshot was taken on the phone; the app is ready at its welcome/onboarding screen.

---

## Frappe v16 backend

The installable app is [`frappe/`](frappe/), not the monorepo root. Its README contains architecture, API reference, Desk DocTypes, settings, roles, tests and troubleshooting: [`frappe/README.md`](frappe/README.md). Exact verification evidence is in [`frappe/VERIFICATION.md`](frappe/VERIFICATION.md).

**What was verified on a throwaway local bench** (Frappe 16.69.1, Python 3.14.7, MariaDB 11.8.9):
- clean-site install of 14 DocTypes and 4 roles; `bench migrate` and `install-app`;
- 92 pure sync-engine tests;
- 76 live HTTP checks with real token auth covering guest ping, join (case-insensitive/idempotent), first-push farm creation + Owner, all entity payloads, LWW conflicts, append-only stock-move duplicate handling, batch limits, malformed JSON, Worker/Viewer/Manager permissions, last-Owner protection, farm isolation, member management and optional bridge gating;
- Desk edit → changed timestamp/payload → pull; stock move edits refused;
- ERPNext bridge enabled while ERPNext is **not** installed: sync still succeeds and the failure is logged.

**Also verified after the local bench:** deployment to the remote `dev` host's `bench-casa` site (`farma.bantoo.app`): `bench pip install`, `install-app`, `migrate`, `bench restart`, 14 Farma DocTypes present, and internal `ping` works. End-to-end Android sync verified against that remote site from the emulator (see above).

**Not yet verified:** public access via `https://farma.bantoo.app` (routing goes to bench-e, which lacks Farma — see below); Join-a-team worker sync from the app (backend join/permission checks passed in local live HTTP tests); sync from a physical phone; icon/photo upload; ERPNext mirroring writes (ERPNext was not installed on the test bench); other Frappe patch versions/Postgres/multi-worker load.

### Sync deployment status (2026-12-30)

- **Installed on `bench-casa`:** the Farma app, its DocTypes and `farma 0.1.0` are installed for site `farma.bantoo.app`; the bench's own web listener answers the Farma `ping` and sync API correctly. A backup of the original `sites/apps.txt` was made before registering the app.
- **Public `https://farma.bantoo.app` still answers “App farma is not installed”:** nginx serves that hostname from a different bench, which does not have Farma installed, and whose CLI currently fails on a missing `erpnext` app. I did not touch that bench or nginx. Safe options: (1) point the domain at the bench where Farma is already installed; or (2) repair the other bench's environment and install Farma there.
- **Test data for the E2E check:** a dedicated Farma test user and one “Mwamba Piggery” farm (20 pigs, 5 feed items, one feeding/stock movement) were created on the installed bench. API keys are not committed. They can be removed from Desk after public sync is confirmed; ask for the handoff details if needed.

All configuration lives in **Farma Settings / the app**, not in bench config files. Install summary for the remote host (already executed on `bench-casa`; never run this against `bench-e` until its env is fixed):

```bash
ssh dev
cd ~/bench-casa
git clone https://github.com/dawoodjee/farma /tmp/farma-src   # or git -C /tmp/farma-src pull --ff-only
rm -rf apps/farma && cp -R /tmp/farma-src/frappe apps/farma
bench pip install -e apps/farma
grep -qx farma sites/apps.txt || echo farma >> sites/apps.txt
bench --site farma.bantoo.app install-app farma
bench --site farma.bantoo.app migrate
bench restart
```

Then in Desk: create/enable users, generate API keys/secrets (API Access), and set release URL/APK URL/notes in Farma Settings if desired. Leave the ERPNext bridge off until ERPNext is present. To connect from the app: **Settings → Frappe sync → Connect & sync**. To let a worker join: create their Frappe user + API credentials, share the farm code and server, and have them use **Join a team**.

**Why not `bench get-app https://github.com/dawoodjee/farma`?** The monorepo root is not a Frappe app root; the app lives in `frappe/`. Use the copy sequence above or `bench get-app` pointed at the `frappe/` subtree in a repo layout that supports it.

---

## Growth, brand and next steps

- **[`docs/IMPROVEMENTS.md`](docs/IMPROVEMENTS.md)** — 960 lines of practical recommendations: report upgrades with a proposed layout (FEED CHECK, as-of time, missing-vs-zero, LOW flags), low-literacy UX ranked by impact, the usefulness-first growth loop with WhatsApp sharing, farm invites and later opt-in templates/public pages/leaderboards, trust/data-quality (export/restore, member controls, audit trail), roadmap (piggery → poultry/crops → web portal/co-ops → iOS), demo script and launch checklist.
- **[`web/`](web/index.html)** — static landing page: crop-green Farma wordmark, calm warm surfaces, phone mockup, WhatsApp report example, honest status, no remote fonts/trackers. Open `web/index.html` locally or host it as static files; details in [`web/README.md`](web/README.md).
- **Primary loop:** Farma is shared because it is genuinely easier and more useful, not because of gimmicks. The near-term loops are WhatsApp report sharing and farm-code invites; template/ration sharing, public farm pages and leaderboards should stay opt-in and come later.

### Roadmap

1. **Now / v0.1.x:** resolve the public routing decision (nginx → bench-casa, or repair bench-e and install Farma there); run sync from the physical phone; fix field feedback; export/restore; read-aloud/local-language experiments; FEED CHECK report; binary photo upload.
2. **Next:** poultry/crops production templates; ERPNext bridge verification with ERPNext installed; richer web portal on Frappe; optional public farm pages; reusable custom templates; iOS.
3. **Later:** co-operatives and extension-officer service accounts, leaderboards, rations/template marketplace-style sharing.

---

## License

Farma is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License v3.0** as published by the Free Software Foundation. See [`LICENSE`](LICENSE). It is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY. Farma's reminders and best-practice prompts are record-keeping aids, not veterinary advice; always follow product labels and your veterinarian.
