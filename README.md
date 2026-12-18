# Aumakua — اوماکوا

**Native Android app for downloading Instagram posts & Reels** with carousel
multi-select, ZIP export with manifest, profile monitoring, custom schedules,
auto-download, Persian/English UI (full RTL) and a GitHub Releases in-app
updater.

> این اپلیکیشن یک برنامهٔ اندرویدی بومی برای دانلود پست‌ها و ریلز اینستاگرام
> است؛ توضیح کامل فارسی در [README.fa.md](README.fa.md).

## Features

- **Link intake**: paste box, auto-clipboard detection, and share-to-app
  (Instagram → Share → Aumakua).
- **Preview & multi-select**: every carousel item shown in a gallery grid;
  long-press multi-select, select-all/clear, one-tap download of the selection.
- **Details**: expandable caption (copy), publication time, real stats (likes /
  comments / views), location, tags, hashtags, open post/profile links.
- **Quality**: highest / ≤1080p / ≤720p / ≤480p — with honest fallback to the
  closest available variant and a `quality_fallback` notice. Photos are always
  fetched at the best available resolution.
- **Output**: context-based — 1 item → single file, >1 item → ZIP with
  numbered caption files, `manifest.csv`, `manifest.json`; folder
  `Download/Aumakua/Aumakua_<date>_<page>_<id>/` via Scoped Storage.
- **ZIP batches**: profile and saved-collection feeds are paginated without an app-imposed post-count cap. Numbered media and caption files stay paired, including empty captions.
- **Monitoring**: per page — new posts, active stories, highlights; behavior per
  page = notify-only or auto-download; baseline recorded on first add (no
  notification flood); check-now button; separate notification channels.
- **Schedules**: exact hour + days-of-week, all pages or one page, notify or
  auto-download, enabled toggle; next-run preview in the list.
- **Archive**: metadata-only (caption, links, stats), 5-field search, filters,
  received/published/page/type sorting (asc/desc), list & grid views,
  long-press multi-select delete, JSON export to `Download/Aumakua/`.
- **Downloads**: rich statuses (queued/running/progress/done/failed/canceled),
  newest/oldest, filter chips, cancel, retry, open, clear finished.
- **Login**: official Instagram login page inside a WebView — **the app never
  handles your password**; cookies are stored encrypted (Keystore) and validated
  immediately; logout wipes everything.
- **Update**: GitHub Releases check (manual + once/day on open), SHA-256
  checksum verification **and** APK signer verification before install.
- **Bilingual**: Persian (RTL, Persian digits in FA mode) and English; theme =
  system default with light/dark; Material You dynamic color on Android 12+.

## Privacy

- **Zero telemetry.** No analytics, no ads, no third-party SDKs.
- Only two kinds of network traffic: Instagram (as requested by you) and the
  public GitHub API (update checks for this repository).
- Session cookies stay on-device, encrypted; `allowBackup=false`.
- Logs are local and generic (no tokens, no URLs with session data).

## Build

Requirements: JDK 17, Android SDK (compileSdk 35). Gradle wrapper is included.

```bash
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # debug APK
```

Versioning lives in a single place: `gradle.properties`
(`VERSION_NAME=1.1.0`, `VERSION_CODE=2`).

## Release (maintainers)

1. Bump `VERSION_NAME` / `VERSION_CODE` in `gradle.properties` and add a
   CHANGELOG entry.
2. Commit, then tag and push:

   ```bash
   git tag v1.0.0
   git push origin v1.0.0
   ```

3. The `Release` workflow runs unit tests, builds the **signed** APK using the
   `RELEASE_KEYSTORE_*` secrets, computes a SHA-256, and publishes a GitHub
   Release with `Aumakua-vX.Y.Z.apk` + `Aumakua-vX.Y.Z.apk.sha256`.

> Keystore backup: the keystore file and its passwords are **not** in this
> repository. They are stored as GitHub Actions secrets and must be backed up
> offline by the repository owner — losing them means losing the ability to
> publish updates that pass the in-app signer check.

Required secrets (Settings → Secrets and variables → Actions):

| Secret | Meaning |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | base64 of the `.jks` keystore |
| `RELEASE_KEYSTORE_PASSWORD` | keystore password |
| `RELEASE_KEY_ALIAS` | key alias |
| `RELEASE_KEY_PASSWORD` | key password |

The SHA-256 fingerprint of the release certificate is committed in
`signer.sha256` and embedded into the app at build time
(`BuildConfig.EXPECTED_SIGNER_SHA256`); the in-app updater refuses to install
any APK signed with a different certificate.

## Repository layout

```
app/src/main/java/com/aumakua/app/
  core/       errors, settings, locale, Jalali/Gregorian date-time
  data/       Room entities/DAOs, encrypted session store
  engine/     link parser, HTTP, embed resolver, session API,
              quality selector, downloader, ZIP/CSV/JSON packagers
  di/         manual DI container
  work/       monitor/schedule/download workers, notifications,
              planner, launcher, update checker
  ui/         Compose screens (home, preview, downloads, monitor,
              archive, settings, login) + nav + theme
research/     pre-implementation research reports (sources & verdicts)
.github/      CI + release workflows
```

## Feedback update (v1.1.0)

Profile browsing from Home, saved collections, selective identity-based monitoring, authorized
Notes checks, unlimited-count paginated ZIPs with numbered captions, white/wine branding,
Barlow Latin and selectable Liquid Glass are included in v1.1.0.
See [implementation evidence and limits](research/feedback-implementation.md), including
Trial reels, Instagram-controlled sharing, API risks and device test boundaries.

## Tests & honest reports

- Unit tests: Jalali date-time (known Nowruz anchors + roundtrip 1990–2060),
  link parsing, quality selection, ZIP/manifest packagers, schedule planning,
  embed extraction fixtures, update version compare — run in CI on every push/PR.
- CI artifact: `unit-test-report` (HTML) from each run.
- CI includes offline emulator rendering/startup and Room upgrade tests on API 29/33, with
  screenshot/report artifacts. Check the run result; these tests do not authenticate with Instagram.

## Credits & licenses

- Current combined app: GPL-3.0-only; see LICENSE and THIRD_PARTY_NOTICES.md. Prior MIT-licensed revisions retain their original grant.
- Vazirmatn font: SIL Open Font License 1.1.
- Barlow font and Aumakua Text bilingual derivative: SIL Open Font License 1.1.
- OkHttp: Apache 2.0 · Coil: Apache 2.0 · Room/WorkManager/Compose: Apache 2.0.

Instagram is a trademark of Meta Platforms, Inc. This app is not affiliated
with, endorsed by, or connected to Meta.

## Attribution

Maintainer: **PaRHaM-M0**. Development assistance: **Arena.ai Agent Mode**.
Aumakua is the application name, not a separate developer. Historic automation
used an incorrect author address; `.mailmap` documents the corrected attribution.

## Media engine build preparation

Run `python3 tools/prepare_media_engine.py` before Gradle. This bundles hash-locked yt-dlp/EJS packages; the installed app does not download executable updates. See THIRD_PARTY_NOTICES.md for native-source release gates and research/multiservice/README.fa.md for live-validation limits.

### Architecture-specific APKs

Phone-testing artifacts are **arm64-v8a only** (including Galaxy S22 Ultra):
`./gradlew assembleDebug -PtargetAbi=arm64-v8a`.
Device CI builds remain independent so the x86_64 emulators can run.
For final releases, `./gradlew assembleRelease -PreleaseAbiSplits=true` produces
separate `arm64-v8a` and `x86_64` APKs, not a universal multi-architecture APK.
Each release asset has its own checksum; the updater selects the device ABI.
Release publication remains subject to native alignment and source/license gates.
