# Releasing Farma

Farma is versioned like Mii and released like Notes: semantic versions (e.g. `0.2.0`), a git tag `v0.2.0`, a GitHub Release with the signed APK, and an in-app updater that checks a small `update.json` manifest. Everything needed at runtime is inside the Android app and the Frappe app — there are no loose setup scripts for users. The current release is **v0.2.0** (single-page app, versionCode 2); v0.1.0 stays in release history.

## Release key (critical)

The built-in updater only installs an APK signed by the **same key** as the installed app. The release key is:

- keystore: `android/keystore/farma-release.jks`
- alias: `farma`
- passwords/store file path: `android/release-signing.properties`
- signer: RSA 4096, `CN=Farma, OU=Farma, O=Farma, L=Lusaka, ST=Lusaka, C=ZM`
- certificate SHA-256: `2f2e5a31ec10c9cbaaed5bf47e19bc1ef7489ff2f57d333faf7897626fff9b4f`

Both files are gitignored and must stay secret. **Back them up now** in a password manager/offline secure location. If they are lost, existing installs cannot update in-app and users would have to uninstall/reinstall a differently signed build (losing local-only data). Do not regenerate the key for normal releases. For CI, store the keystore and property values as repository secrets and recreate `android/release-signing.properties` at build time.

## 1. Prepare the version

1. Update `versionName` and increment `versionCode` in `android/app/build.gradle.kts`.
   - `versionCode` must strictly increase for every published update.
   - `versionName` is what users see (e.g. `0.1.1`).
2. Update the `version`/`version_name`/`version_code` and notes in `dist/update.json` and in `update.json` attached to the release.
3. Update `CHANGELOG`-style notes in the GitHub Release body (see `dist/RELEASE_NOTES.md` template).
4. Update `README.md` status/version and the `frappe` version (`frappe/farma/__init__.py`) if the backend changes. Keep versions aligned unless there is a reason not to.

## 2. Test and build

Prerequisites: JDK 17, Android SDK platform 36 + build-tools, `android/local.properties` pointing to the SDK.

```bash
cd android
./gradlew testDebugUnitTest
./gradlew assembleDebug       # debug APK (applicationId app.farma.android.test)
./gradlew assembleRelease     # signed release APK when release-signing.properties is present
```

Verify the artifact before publishing:

```bash
$ANDROID_HOME/build-tools/36.0.0/apksigner verify --verbose --print-certs \
  android/app/build/outputs/apk/release/app-release.apk
$ANDROID_HOME/build-tools/36.0.0/aapt2 dump badging \
  android/app/build/outputs/apk/release/app-release.apk | grep -E '^package:|^sdkVersion|^targetSdkVersion'

cp android/app/build/outputs/apk/release/app-release.apk dist/farma-android.apk
cp android/app/build/outputs/apk/release/app-release.apk dist/farma-0.2.0.apk
shasum -a 256 dist/farma-android.apk
```

Confirm the certificate SHA-256 matches the key above. The release APK for v0.2.0 is 2.3 MB (2,381,136 bytes) with SHA-256 `ca7e7818fc9c7596a9425d783b0088ab1fe7ca3e4c0719fbf4173a3f3fb7edce`; re-check after every rebuild. v0.2.0 builds on the same signing key as v0.1.0 (certificate `2f2e5a31…f9b4f`), so v0.1.0's in-app updater can install it.

Manual smoke test on a device/emulator before publishing:
- fresh install and first launch; sample farm; start a farm; add animals; add feed stock; Feed now (summary, stepper, picker, save); stock deduction and negative stock warning; daily report text and share; complete an activity and check the next occurrence; mark a follow-up; check for updates (and, if testing a test manifest, that a mismatched signer is rejected and a matching signer reaches Android's installer).
- upgrade install from the previous release (same signing key) and confirm data survives.

## 3. Publish

```bash
git add -A
git status --short                    # verify no keys, secrets, .apk, .avd, .gradle-home, local.properties
git commit -m "Farma 0.2.1: ..."
git push origin main
git tag -a v0.2.1 -m "Farma 0.2.1"
git push origin v0.2.1
```

Update `dist/update.json` so it points at the new version, then publish the release and assets:

```bash
gh release create v0.2.1 \
  --repo dawoodjee/farma \
  --title "Farma 0.2.1" \
  --notes-file dist/RELEASE_NOTES.md \
  --latest \
  dist/farma-android.apk dist/update.json
```

Asset names matter: the built-in updater defaults to:

- `https://github.com/dawoodjee/farma/releases/latest/download/farma-android.apk`
- `https://github.com/dawoodjee/farma/releases/latest/download/update.json`
- release page `https://github.com/dawoodjee/farma/releases/latest`

Release asset `update.json` shape (the updater accepts `version` or `version_name`; `version_code` takes precedence over semantic version comparison when present):

```json
{
  "version": "0.2.1",
  "version_name": "0.2.1",
  "version_code": 3,
  "apk_url": "https://github.com/dawoodjee/farma/releases/latest/download/farma-android.apk",
  "release_url": "https://github.com/dawoodjee/farma/releases/latest",
  "release_notes": "What changed in this update."
}
```

## 4. How the updater decides what to offer

`UpdateChecker` tries sources in this order (first update found wins):

1. **Custom update source** set in Settings → App & updates (advanced), if present.
2. **Connected Frappe server** `farma.api.ping` → `version`, `release_url`, `apk_url`, `release_notes` (and optionally `version_code`).
3. **Built-in GitHub release manifest** `releases/latest/download/update.json`.

An update is offered when `version_code` is higher, or (when no code is supplied) the version is semantically newer than the installed `versionName` (ignoring `-test`). The dialog shows release notes and a download progress bar. Before install, `ApkUpdater` downloads the APK, asks Android to parse it, and compares its signing certificate SHA-256 with the installed app's. A mismatch deletes the download and shows a clear rejection; an unsigned file is rejected. If Android's "install unknown apps" permission is not yet granted, the dialog opens that settings screen and asks the user to retry.

## 5. Server-side update fields (optional)

In Frappe Desk → Farma Settings, set the release URL, APK URL and release notes. `farma.api.ping` returns them to the app. All settings live in Farma Settings/app settings, not site config files. A self-hoster can serve their own `update.json` and set it as the custom update source; the same signer check still applies to APK installs. For the hosted site, update these fields after each release, for example:

```bash
ssh dev 'cd ~/bench-casa && bench --site farma.bantoo.app execute frappe.db.set_single_value --args "[\"Farma Settings\", \"release_url\", \"https://github.com/dawoodjee/farma/releases/latest\"]" && bench --site farma.bantoo.app execute frappe.db.set_single_value --args "[\"Farma Settings\", \"apk_url\", \"https://github.com/dawoodjee/farma/releases/latest/download/farma-android.apk\"]" && bench --site farma.bantoo.app execute frappe.db.set_single_value --args "[\"Farma Settings\", \"release_notes\", \"Farma 0.2.0 — one page for the day, synced to the hosted service.\"]"'
```

## 6. After publishing

- Install the release asset on a phone (sideload) and confirm the in-app update shows a newer test release when one is published.
- Verify `https://github.com/dawoodjee/farma/releases/latest/download/farma-android.apk` and `.../update.json` resolve.
- Keep the release keystore backed up; never rotate it for normal updates.
- Backend deployment is a separate step: follow `frappe/README.md`; install/upgrade on `farma.bantoo.app` via `bench pip install -e apps/farma`, `bench migrate`, `bench restart`. The v0.2 simple report endpoints are `farma.api.daily_report_save` / `daily_report_pull`; verify with a public `ping` and a save/pull round-trip. Do not commit server credentials.
- **Hosted routing:** `farma.bantoo.app` is served from the bench-casa nginx config (`upstream bench-casa-frappe`, port 8006). It was moved there from bench-e; nginx config backups were saved on the server (`bench-e/config/nginx.conf.bak-farma-*`, `bench-casa/config/nginx.conf.bak-farma-*`). If `bench setup nginx` regenerates a config and drops the hostname, re-add `farma.bantoo.app` to the bench-casa server_name lists (port 443 and port 80) and reload nginx. `pay.bantoo.app`/`ex` remain on bench-e and were not changed.

## Release checklist

- [ ] Version bumped (`versionCode` increased), tests pass, release APK signed with `farma-release.jks`.
- [ ] `apksigner verify` and SHA-256 recorded in notes/README.
- [ ] Smoke test passed on device/emulator including new-farm and sample-farm report flows.
- [ ] No secrets in git (`git status` / `git ls-files` check).
- [ ] `update.json` and `farma-android.apk` attached to the GitHub Release; `latest` tag points at the new release.
- [ ] Release page link and download links resolve.
- [ ] Phone install/update confirmed; share the release link with the pilot farm.
