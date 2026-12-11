# Changelog

All notable changes to Aumakua are documented here.
Format: [Keep a Changelog](https://keepachangelog.com/) · versions follow
`gradle.properties`.

## [1.0.0] - 2026-12-11

### Added

- Instagram post/Reel/carousel download with a two-layer engine: public embed
  first, official-login session API as fallback (stories & highlights included).
- Preview grid with gallery-style long-press multi-select, select-all/clear and
  one-tap download of the selection.
- Expandable details: caption with copy, publication date (Jalali/Gregorian per
  setting), real stats (likes/comments/views), location, tags, hashtags, open
  post/profile links.
- Quality setting: highest / ≤1080p / ≤720p / ≤480p with honest fallback to the
  closest available variant and an explicit notice.
- Context-based output: single file for one item, ZIP (+ `caption.txt`,
  `manifest.csv`, `manifest.json`) for multiple; 12-post ZIP cap with
  confirmation; Scoped Storage under `Download/Aumakua/`.
- Profile monitoring: new posts, active stories, highlights; per-page behavior
  (notify-only or auto-download); first-add baseline; check-now; separate
  notification channels (posts/stories/downloads/errors).
- Custom schedules: exact hour + days-of-week, all pages or one page, notify or
  auto-download, next-run preview, Doze-safe one-shot WorkManager jobs that
  re-schedule themselves.
- Archive: metadata-only storage, 5-field search, filters, four sort fields
  with direction, list/grid views, multi-select delete, JSON export.
- Downloads: rich statuses, sort, filter, cancel, retry, open, clear finished.
- In-app login through the official Instagram login page (WebView); the app
  never sees the password; encrypted session storage; validated before save;
  logout wipes everything.
- GitHub Releases updater: daily/manual check, release notes, SHA-256 checksum
  verification **and** APK signer verification before install.
- Persian/English bilingual UI with full RTL, Persian digits in FA mode,
  Material You dynamic color with brand fallback, system/light/dark themes.
- Share-intent entry (Instagram → Share → Aumakua) and clipboard auto-detect.
- Zero telemetry; local-only logs; `allowBackup=false`.

### Security

- Release signing: CI-only keystore via GitHub Actions secrets; certificate
  SHA-256 pinned in `signer.sha256` and embedded as
  `BuildConfig.EXPECTED_SIGNER_SHA256`.
