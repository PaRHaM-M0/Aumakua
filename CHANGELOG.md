# 1.2.0-beta.25 (code 27) — login viewport fix, honest story results, resilient public collection routes

> Independent-branch numbering: 1.2.0-beta.23 (code 25, package `trial.b25`) and 1.2.0-beta.24 (code 26) are already taken by the main line's isolated-verification and beta24 builds, so this branch's release is numbered beta.25 (code 27, package `com.aumakua.app.trial.b27`). It contains beta.22 plus this branch's fixes only — not the main line's beta23/beta24 work.

- Login root cause: the sign-in WebView was created without layout params, so Compose measured it wrap-content and Instagram's login screen — sized by 100vh/100dvh — resolved its viewport to 0 and laid the whole form into a 0px box: logo, then a black shell. The view is now pinned to MATCH_PARENT inside the AndroidView factory (same fix as an independently reported identical defect in another app, verified there on an emulator). The blank-page detector now also fires when a form exists in the DOM but no control is visible, so Retry/desktop-page recovery surfaces instead of a silent black screen. Phone confirmation is still pending.
- Exact story links now report the real outcome: a provider response that resolves the profile but not the media, or HTTP 404 from the story endpoint, maps to the existing expired-story message instead of the generic public-access paragraph. A foreign profile tray is still a hard refusal, and the tray never substitutes for the requested link.
- Opening an exact highlight no longer depends on one provider's health: when the owner-scoped section route refuses or fails, the same exact collection is requested from the independent reviewed provider, without inventing an owner identity; a healthy owner route never visits the second provider.
- Profile stories no longer share the highlight tray's section route: tray pagination failures fail closed for highlights only, leaving the story section already returned on the profile page usable on its own.
- Public-access refusals append their internal stage (for example `[collections-http-502]`) to the localized message, so a screenshot identifies the exact failure instead of only the generic sentence.
- A transient upstream gateway refusal on a collection request is retried exactly once: an explicit `Retry-After` (1–60s) from the provider is honored — its 502s were observed instructing exactly `Retry-After: 60` while the same targets succeeded minutes later — and 502/504 without the header get a short fixed pause. Bare 503 without an instruction, refusals, challenges and rate limits never retry, and sustained failures fail closed.
- Evidence: new and updated unit suites (story expiry/tray rejection, tray-pagination isolation, guest-highlight fallback, login blank detection) run in CI on this branch, plus the existing live profile-button and reported-highlight transfer tests re-run against real providers. Acceptance on the user's phone for login and the reported links remains open until tested there.

# 1.2.0-beta.22 (code 24) — real collection UI route corrections; reported new links/login unresolved

- Phone feedback rejects beta21 highlight/profile acceptance. Find and remove stale logged-out highlight login gates in PreviewViewModel and profile access policy; replace the unit assertion that incorrectly required anonymous highlights to log in. Preserve signed-in consent/privacy boundaries.
- Connect profile stories to the public profile transport and consume its already-returned story section instead of issuing a redundant request. The new real button-click test caught503 on both APIs before this fix. Honor at most one explicit local_busy503/Retry-After retry, not refusals/challenges/rate limits.
- Add actual Compose category/tile-click tests with unusable official profile metadata and no account; require populated story/highlight collections and no login callback. Test the registered-highlight PreviewViewModel path too. CI now fails if either live UI method is missing, skipped or failed, and emits their acceptance before Actions' notice cap.
- Final run49265364256/source87eaa42 passed full API29/API33 suites and repeat gates; both new application-path methods explicitly verified executed and passing on each API. Earlier helper-only evidence did not cover these gates.
- Preserve reported new link semantics. nealsoltani4051165640632907614 still returns404 and highlight17924033100182948 still returns502 from the provider; neither target is substituted or claimed fixed. A narrow official-login UA compatibility adjustment is unverified on the phone, not a login fix claim.
- Isolated trial b24; APK identity, exact tested scope and limitations: `research/beta22-delivery.fa.md`.

# 1.2.0-beta.21 (code 23) — experimental exact public story and highlight browsing

- Independently implement the source-reviewed public viewer profile/section protocol without Instagram cookies or credentials. Browse the returned highlight tray, open its collections, exhaust explicit cursors and use existing all/selective download controls. Preserve username binding when restoring the browser.
- Extract the supplied direct story link through a dedicated single-item, owner-scoped request, never a current-tray substitution. The invalid-ID negative control returned404. The provider does not independently echo the original numeric ID; do not claim independent Instagram/bot-file identity verification.
- Decode the service's documented image-preview fallback locally to allowlisted original HTTPS CDN URLs; no requests to arbitrary decoded targets. The stronger live thumbnail-address gate caught the initial defect and remains enabled.
- Remove duplicate top Stories controls and redundant anonymous explanatory UI; keep the original bottom row and rename Highlights / هایلایت.
- Final live run49188084096 (attempt2), sourcee1efc78, passed build/unit and full API29/API33 suites plus repeated critical gates. Actual exact-story and highlight video transfers/MediaExtractor track checks executed on both APIs, not mocked or skipped. Maven429 stopped attempt1; one delayed retry passed.
- The old supplied direct highlight18149629162594703 still returns502 and is not substituted. Original phone login/grid and production/16KB acceptance remain unresolved. Delivery/identity: `research/beta21-delivery.fa.md`.

# 1.2.0-beta.20 (code 22) — experimental anonymous stories; live Android CI passed, phone acceptance pending

- Review no-user-login OSS at source level; identify the public viewer Socket.IO protocol rather than assuming that stories require the user's Instagram login. Bounded live requests transferred and ffprobe-validated a 3,999,128-byte MP4 and 47,370-byte JPEG for the supplied username.
- Add a cookie-free anonymous stories client and correct the logged-out preview/browser login gates. Disclose the third-party service, allow username story browsing when the unrelated Instagram profile lookup failed, and set the reviewed media proxy referer in grid/download requests.
- Treat service labels as provider identities, not Instagram IDs. Preserve stable local content selection without fake canonical media links. Explain exact linked-ID limitations and never silently substitute unrelated content in previews/batches.
- Add real opt-in Android media acceptance: fetch the public story video and verify Android MediaExtractor video tracks. The initial gate correctly caught an opaque-ID parser error that mocked fixtures missed; final run49179326814 passed the full API29/API33 suites, including the live gate on both devices and two critical-class repetitions per API. Add bounded schema/credential-origin/protocol regressions.
- Detect blank login DOM with bounded aggregate inspection and offer safe mobile/desktop WebView recreation. Do not claim this fixes the phone login or original profile-grid image failure; device rendering is still not phone acceptance.
- No verified anonymous highlight transfer yet. Preserve the existing explicitly authorized account route; no default broken highlight endpoint, copied signing keys, TLS bypass or fabricated empty success.
- Build source0b8a830; isolated trial package `com.aumakua.app.trial.b22`. Exact artifact identity/limitations: `research/beta20-delivery.fa.md`; source audit: `research/anonymous-story-oss-audit.md`.

# 1.2.0-beta.19 (code 21) — experimental; rejected by phone acceptance

- Subsequent phone feedback reports blank login, missing grid thumbnails and failing stories/highlights. Offline success below does not establish a working phone fix.
- Keep account media GraphQL in the login browser's Chromium cookie store and UA; use current runtime operation IDs/providers when available and keep native identity/media fallback out of this path.
- Resolve canonical ownerless highlights safely; complete search hits missing privacy metadata; check followed-private permission through browser profile data; retain the full highlight when a linked item is missing.
- Correct simple/composite story-ID matching, media rendition validation, grid image fallbacks and completion feedback; use a shared glass header and a single-row details action layout.
- Test browser-to-file story/highlight image and H264 video pipelines through media validation and MediaStore using intercepted responses. These are not live Instagram account tests.
- CI 49171100568 passed unit tests, ARM64 APK/signature audit and API29/API33 device suites, with two extra passes of critical browser/media/navigation tests per device.
- Isolated trial package `com.aumakua.app.trial.b21`; sign in within this build and explicitly approve account media access. Exact APK identity, artifact and evidence boundaries: `research/beta19-delivery.fa.md`.

# 1.2.0-beta.18 (code 20) — experimental; authenticated phone acceptance pending

- Preserve semantic Instagram highlight/story-media and carousel slide parameters; reject malformed reserved routes and validate shared-highlight owner hints.
- Preserve loaded browser/external preview state and selections across post/download navigation; explicit Home resets and Back restores the previous page.
- Correct full-width profile-grid header overlap; move thumbnail download into wrapping details actions with task-backed capsule progress.
- Fix Pinterest story-image `image.images` renditions and use only served alternative renditions when advertised originals return 403/404/410. Both phone-reported boards passed live Android tests, including decoding all seven images in the second board.
- Verify the acting current user within the login WebView, not an id-keyed public profile lookup; narrowly bounded alternative identity endpoint, with no cookie-derived server identity fallback.
- Add bounded credential-free discovery of linked operation metadata and improve archive continuation handling. Live authenticated stories/highlights and large account archives remain unverified, not implied by offline tests.
- Final offline CI 49161601991 passed ARM64 build/audit, unit tests and API29/API33 devices. Live CI 49161594178 passed Pinterest regressions; only the existing YouTube verification failure remains on both APIs.
- Isolated trial package `com.aumakua.app.trial.b20`; no automatic session/data migration. See `research/beta18-delivery.fa.md` for exact artifact identity and limitations.

# 1.2.0-beta.13 (code 15) — experimental; phone acceptance pending

- Verify login within the signed-in WebView, with a 20-second deadline, stable identity-cookie retry guard and identity-only response schema. No password collection or third-party transport.
- Pinterest guest page/CSRF/app-version bootstrap and ungated feed requests, based on direct public probes. Full-board completeness guard retained: live feed still reports 17/18 pins.
- Attempt missing post-count enrichment even when the avatar is already high resolution.
- Simplify profile-photo button and add Download inside enlarged avatar preview.
- Previous beta12 phone failures remain the acceptance baseline; offline tests alone do not establish completion.

# 1.2.0-beta.12 (code 14) — login capture repair

- Detect WebView SPA session cookies while login is visible, including an already signed-in browser; parse cookie headers independently of semicolon spacing.
- Verify candidate identity with browser-matched web headers before publishing the encrypted app session; reject cookie/API identity mismatches and do not erase an existing verified session on candidate failure.
- Explicit retry after verification failure; refresh Settings and Collections session state on navigation resume.
- beta11 CI 49036554164: ARM64 build, unit tests and API29/API33 offline device tests passed. Live signed-in access remains unverified.

# 1.2.0-beta.11 (code 13) — experimental

- Explicit, default-off, account-bound Instagram public-media consent; modern account stories/highlights and profile enrichment. No third-party backend or automatic guest fallback. Live signed-in behavior remains unverified.
- Separate Pinterest RSS photo export with durable queue mode and visible feed counts/limitations. Full mixed-board extraction remains separate; RSS is not a completeness or original-resolution claim.
- Public RSS probe: requested board returned 18 entries / 17 photos / 1 missing; guide example boards returned 404.
- Synthetic account isolation and RSS parser/security regression coverage. CI/device results recorded separately.

## 1.2.0-beta.10 (12) — 2026-12-11
- Replace legacy guest highlight listing and highlight-item requests with current web GraphQL contracts, complete cursor pagination and strict reel/owner matching.
- Update story reel query; recognize HTTP200 GraphQL rate limit code 1675004 and stop subsequent attempts.
- Use current profile GraphQL enrichment for served avatar/count candidates; no account-cookie fallback or CDN URL rewriting.
- Support Pinterest story videos directly on pages as well as in blocks; preserve the existing single-pin route and add a detailed resource fallback only after 404.
- Independent credential-free diagnostics confirm nonempty story references without media pages and a genuine 403 on detail access; no complete-board success claimed.

## 1.2.0-beta.9 (11) — 2026-12-11
- Treat Pinterest widget story-id/embed-src JSON null placeholders as empty metadata, not real story/video content.
- Keep populated story/embed and is_video guards; add JVM and Android regressions for platform JSON-null differences.
- Beta.8 build/unit tests passed; real Instagram HD/highlight probes were denied with HTTP429 before media measurement. No 1000px success claimed.

## 1.2.0-beta.8 (10) — 2026-12-11
- Reject a terminal profile feed that contains fewer posts than the known metadata count; never queue a known partial scan as a complete profile archive.
- Add explicit regression coverage for preservation of a known 1080-pixel avatar on later low-resolution responses.
- Includes beta.6/.7 profile/archive/embed fixes and live 1000-pixel acceptance probes; live access is not guaranteed by a passing build.

## 1.2.0-beta.7 (9) — 2026-12-11
- Preserve known avatar dimensions across enrichment; surface refusal if no useful enrichment was possible.
- Resolve supported Pinterest embeds from served board data while retaining saved-pin identity and validating extractor destinations.
- Resolve and checkpoint profile-part metadata per post inside the foreground transfer, instead of a 500-request preflight.
- Refresh expired metadata checkpoints; independent ZIP jobs keep their own pause/resume controls.

## 1.2.0-beta.6 (8) — 2026-12-11
- Explicit anonymous profile avatar/count enrichment instead of accepting identity-only HTML as complete metadata.
- Modern anonymous story GraphQL and highlight-tray normalization, with identity and malformed-payload checks.
- Profile preview aggregates up to 100 posts; durable all-profile discovery queues independent 500-post ZIP parts.
- Pinterest distinguishes empty story metadata; full mixed-board success remains unverified.
- No third-party scraping backend, session fallback, CDN URL rewriting or image upscaling.

# Changelog

All notable changes to Aumakua are documented here.
Format: [Keep a Changelog](https://keepachangelog.com/) · versions follow
`gradle.properties`.

## [1.2.0-beta.5] - 2026-12-11

- Distinguish a found-but-incomplete Pinterest board from a missing board; preserve strict
  completeness and try the independent video extractor after a pin image endpoint returns 404.
- Grant notification permission in the standalone API33 download-card UI test before launch.

## [1.2.0-beta.4] - 2026-12-11

- Prevent duplicate anonymous CSRF cookies and keep server-provided tokens ahead of HTML fallbacks.
- Recover widget listings using richer already-served feed renditions, preserving distinct saved
  pins one-to-one and avoiding unnecessary individual pin-page requests that may return 404.
- Fix startup synchronization in the download-card screenshot test; report measured engine and
  transient storage separately in CI. Private-profile cache is limited to 30 seconds.

## [1.2.0-beta.3] - 2026-12-11

- Small incomplete boards may be recovered only from an independent, board-identity-checked
  public widget listing meeting the entire expected count; its 50-pin cap is never pagination.
- Stop displaying stale native speed/ETA during processing. Fix browser fetch cancellation and
  allow downloading all loaded posts when none are selected.
- Offline device tests verify compact completed-download metrics, cleanup preserving paused
  transfers/shared outputs, and publish measured runtime/staging/cache/record sizes.

## [1.2.0-beta.2] - 2026-12-11

### Changed
- Compact download cards with speed/remaining-time tiles and persistent active duration/effective
  average throughput after completion. Paused/queued time excluded; legacy records show unknown.
- Short owner-first filenames without repeated IDs or long timestamps; readable board ZIP names.
- Guest profile browsing loads one page at a time rather than resolving every post before display.
  Summaries must resolve full media before queueing. Public content never silently uses account cookies.
- Storage breakdown and safe cleanup controls; 24 MiB image cache cap, daily/startup cleanup,
  24-hour failed-transfer retention, paused transfers preserved, completed staging removed.

### Fixed
- Preserve Pinterest board cursors from the full response envelope and use board page handler/context.
- Archive is metadata/output references only; no duplicate library copy of completed media.
- Room v3 → v4 migration retains download history and adds summary timing fields.

### Verification
- Live board completeness, guest-network reliability and native 16KB alignment remain explicit gates.
  Phone success for individual Pinterest/YouTube downloads is recorded separately from CI IP refusals.

## [1.2.0-beta.1] - 2026-12-11

### Added
- Ordered batch scan/preview before queueing: all resolved posts and media, per-item video quality,
  selection, ZIP/files and explicit partial/error results. Scanning does not start downloads.
- Download pause/resume with durable staging, validated HTTP ranges, native partial files,
  measured transfer speed, percentage and estimated remaining time. Room v2 → v3 migration.

### Fixed
- Hashtags wrap instead of collapsing into tall zero-width chips; glass toolbar actions centered.
- Guest profiles merge Relay query fragments by numeric `pk`, not opaque page `id`, and read
  `all_media_count`; returned rendition tags help rank avatars without rewriting signed URLs.
- Public Instagram content remains on the isolated guest transport even when signed in;
  private media requires known privacy and verified following (or account ownership).
- Native transfers capture progress output, use four fragment workers, and detect stalled
  subprocesses. Recently resolved external metadata is reused in memory for two minutes.
- AI-edited launcher: white background, exact #550000 ink, symbol 15% narrower than prior APK.

### Verification
- Beta implementation; phone/network success is not implied by compilation. Upstream guest
  denial, unavailable private owner metadata and YouTube verification can still block access.
- HTTP servers without valid range validators safely restart the current partial file;
  already completed staged files are retained. ETA is an estimate, not a promised completion time.

## [1.1.0] - 2026-12-11

### Added
- Home profile/media browser and authenticated saved collections with paginated ZIP/separate download.
- Search → profile preview → editable selective watches: profile metadata, privacy, posts/reels,
  stories, highlight edits/removal and Notes visible to the logged-in account. Room v1 → v2 migration.
- Selectable Liquid Glass with real backdrop blur/refraction on supported Android versions,
  floating capsule navigation, white/wine branding, Barlow Latin + Vazirmatn Persian and AI-selected logo rendition.
- Offline emulator screenshot/startup and actual Room migration checks (API 29/33).

### Fixed
- Public download attempts modern post JSON, embed and logged-out Relay before optional session fallback.
- No profile/collection ZIP count cap; numbered media/caption pairs including empty captions.
- Large task payloads no longer depend on WorkManager's 10 KB Data or Room CursorWindow size.
- Tracking parameters/fragments stripped; Home/Monitor accept profile links and usernames.
- Shared and opened links route immediately from any screen; supported-link VIEW intent handling.

### Limits
- Instagram's share UI and audience restrictions remain outside app control. Trial reels are
  attempted by direct link or saved media, not enumerated from arbitrary profiles.
- Unofficial authenticated endpoints and live public downloads still require real-account/device verification.
- See `research/feedback-implementation.md` and the actual CI run for evidence and caveats.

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
