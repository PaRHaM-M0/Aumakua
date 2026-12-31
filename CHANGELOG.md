# 3.2.0-beta.3 (code 41) — isolated feedback candidate

- Include the bounded Pinterest board-counter refresh with independent widget identity confirmation; mismatching identities still fail closed.
- Package as isolated trial `com.aumakua.app.trial.b41` so it can coexist with earlier installs.
- This candidate has green unit/build and API 29/33 emulator regression evidence, but no new live-provider acceptance or physical-device tester results. YouTube/Instagram/Pinterest upstream gates and music metadata/quality checks remain explicitly unaccepted; this beta is for further testing, not a completion claim.

# 3.2.0-beta.2 (code 40) — feedback candidate, isolated install

- Preserve story coauthor details and exact dotted-handle public search fallback; improve the localized collaborator detail row and narrow-width layout coverage.
- Add bounded SoundCloud/Deezer music discovery without presenting a Deezer preview as a full-track download; keep SoundCloud transfer/source-quality checks strict.
- Expand opt-in Android acceptance probes for real public profile posts and covers, independent Reels, reported stories/highlights, external downloads and full-track music. The diagnostic run `49792068655` did **not** pass all live gates: SoundCloud full-track transfer and YouTube samples were blocked, and profile-post/cover, Apple search, Reels and reported-Nazanin acceptance were not established. Ordinary CI is green, but is not live acceptance.
- APK uses isolated package `com.aumakua.app.trial.b40`, version `3.2.0-beta.2-debug`, code 40; it can coexist with earlier builds. This is an experimental phone-feedback beta, not a production/signed release. Native 16 KB compatibility remains unproven (five ELF alignment failures in the static audit).

# 3.1.0-beta.31 (code 33) — Pinterest public-board recovery and compact media grids

- Compare beta25 profile/feed/cover code instead of assuming every failure is upstream. Fix the stale signed-in post-detail operation: current shortcode web-info query and its items envelope, with an Android contract regression. This does not establish successful real-account profile timelines.
- Resolve small public Pinterest boards through the independent public embed when board identity/path and count coverage are verified; keep all valid pins when the board counter lags its listing. Never silently substitute RSS for a full mixed-media board.
- Request one same-hash Pinterest CDN original before the served photo renditions, with actual transfer/error fallback and no fabricated dimensions or guaranteed-original label. One real sampled original transferred/decoded at 768×1365 instead of 564×1002; other sampled originals were unavailable.
- Use compact three-column external media grids with separate selection/detail interaction, retained caption/thumbnail/quality/export controls, and full-span headers. Archive is also always a three-column grid, retaining identity labels and tap-to-detail access.
- Add exact user-reported Blue! board and YouTube Short live transfer tests, grid interaction coverage, and auditable per-case device summaries. A mutable image-board regression now transfers/decodes every current item instead of hardcoding a historical pin count.
- Isolated trial package `com.aumakua.app.trial.b33`. **Experimental, not a universal fix:** live Instagram post/cover acceptance and the exact YouTube verification failure remain unresolved. Detailed checklist and final run/artifact evidence: `docs/maintenance/beta31-regression-and-media-checklist.md`.

# 3.0.0-beta.28 (code 30) — unified discovery and personal library

- Replace the duplicate signed-in search box with one home input for account lookup and link preview; preserve guest username lookup, signed-in debounced account search, paste and keyboard submission. Full web account search uses the reviewed current PolarisSearchBoxRefetchableQuery contract inside the verified login browser, not the obsolete native search URL.
- Keep account tray/profile/feed reads in verified same-origin Chromium. Approved account profile feeds provide complete image candidates to the existing decoding/fallback grid pipeline; no username-specific workarounds, native cookie replay, or transport fallback after refusal. Surface the current Account/Guest mode directly on profiles with the existing explicit account consent choice.
- Add local multi-category favorites: long-press the profile star, select categories immediately, create with +, close with ×. Rounded rows include member counts and an avatar from the earliest membership. No network, image-loading completion or disk fsync is awaited to save a selection; persist only changed profile rows.
- Favorites title dropdown filters by category. Four persistent sort choices cover newest/oldest and A–Z/Z–A; category date order uses the time added to that category, not the original favorite date.
- Add versioned JSON personalization export/import through Android document pickers, with size/schema validation and replacement confirmation. Include appearance, language/calendar/timezone, download/notification preferences, favorite sorting, profiles, category memberships and dates. Never export/import cookies, account identity, account-use consent, download payloads or media.
- Avatar preview downloads stay in place with the existing thin progress-border button, without navigating to Downloads.
- Advance to 3.0.0-beta.28 at the user's request; code30 / isolated trial b30. Both artifact ZIP and contained phone APK include the version. This is still a feedback beta: real-account request acceptance on the user's phone, the previously unresolved maneliaygani provider failure, and native16KB readiness are not inferred from synthetic fixtures or a successful build.

# 1.2.0-beta.27 (code 29) — slow-network and phone-feedback candidate

- Same-number revision requested by the user: use bundled Damion Regular only for the home application-name wordmark, leaving global typography unchanged.
- Retract pull-to-refresh automatically after completion, including cached/synchronous/no-loader refreshes; reset the indicator on navigation without recreating page content. Add real gesture/lifecycle regressions and home font assertions.

- Keep Instagram media transfers alive without read/total deadlines, including a tested 128-byte/second stream; resume supported partial downloads and requeue classified transient connection failures. Public collection metadata transports follow the same no-read/total-deadline policy. Connection establishment, upstream refusals, expired media and server-side protocol limits can still fail; native external-service extraction retains separate limits.
- Recover public collections through independently verified owner metadata and a reviewed alternate transport only for semantic payload failures. Reject foreign usernames, unconfirmed privacy and unproven exact-story IDs. No username-specific production fixes. Live maneliaygani acceptance remains unresolved; never replace it with another account's content.
- Prefer usable medium post thumbnails, support structured image candidates and add a corner retry control that does not intercept tile open/selection.
- Recognize named acting-viewer modules in the login WebView, prefer current runtime identity and reject conflicting numeric IDs. Remove blanket signed-in collection gates while preserving explicit account opt-in and per-target private permission checks. Synthetic tests do not prove real-account login on a phone.
- Add internal @username biography navigation, smaller external biography links, a Favorites picker for monitoring and a Favorites archive filter. Align light-mode accents and the home star with the dark-red/maroon theme.
- Isolated trial package `com.aumakua.app.trial.b29`; no credentials are imported from an older beta. Final CI/artifact evidence is recorded separately in `docs/maintenance/beta27-validation.md`.

# 1.2.0-beta.26 (code 28) — phone-feedback candidate

- Resolve empty lazy public-profile placeholders with the source-reviewed profile endpoint before listing stories/highlights; retain strict username, numeric owner and privacy checks. Exact reported nazanin story/image transfer and highlight listing pass the opt-in Android gate, not inferred from a successful build.
- Add persistent local Favorites with profile star, home shortcut and three-column cards; preserve favorites independently of account logout.
- Handle keyboard Go/Done/Send in editable profile capsules and invalidate stale retained profile state when the requested username changes.
- Slightly increase avatar inset to 6dp and round its image corners; preserve centered Download, right close and outside dismissal.
- Verify login with the authenticated web edit form first, bind numeric identity to its authenticated username when needed, and reverify rotated session cookies. Ten browser identity fixtures and capture/persistence integration tests are synthetic evidence, NOT proof of successful real-account login.
- Isolated trial package `com.aumakua.app.trial.b28`; no credentials or previous-beta sessions are imported. Real-account verification on the user's phone remains required.

# 1.2.0-beta.23 (code 25) — isolated phone verification candidate

- Use the verified current public user-page protocol for anonymous profile stories and highlight browsing, keeping Instagram account cookies out of third-party requests and verifying owner/privacy before media access.
- Recover original highlight item IDs from allowlisted CDN poster cache keys. The supplied highlight17924033100182948 now identifies the exact selected item3970819258341071671 rather than treating a content hash as an original ID.
- Strict live source5d3b2d0/run49296554319 passed actual profile buttons, direct highlight preview and all28 reported-highlight downloads/Android validation/MediaStore readback on both APIs; API33 passed80/81 tests. Exact nealsoltani4051165640632907614 remains a failing acceptance test; no substitute story is returned.
- Add a real production Android WebView official-login-form gate, separate from synthetic cookie-capture tests and from actual account authentication. Form rendering passed on API33 in that run but has also encountered upstream/transport refusals. Successful account login must be verified by the account owner, never inferred from the form.
- Isolated package com.aumakua.app.trial.b25, label Aumakua beta23; does not overwrite beta22 or reuse its stored session. This is a phone-test candidate, not a declaration of complete story/login acceptance.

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

## 3.1.0-beta.30 candidate (code 32) — NOT live-accepted

- Automatically request the first post page on initial profile navigation instead of loading identity only. Add an unseeded Compose regression that decodes all three fixture covers without tapping Posts.
- Refresh the account posts-tab operation from reviewed current upstream source. Retain actual posts when only an optional place-avatar field errors; keep authentication, challenge, rate and unrelated field errors fatal.
- Add a mandatory opt-in live post-list plus downloaded/Android-decoded-cover gate and a separate normal Chromium reachability check. Do not equate green offline fixtures with real public access.
- Strict live acceptance failed on both APIs (401/rejection/rate-limited surface). APK build availability is not healthy-release acceptance, and no 90% confidence claim is made. [Exact evidence](docs/maintenance/beta30-post-cover-acceptance.md).

## 3.1.0-beta.29 (code 31)

- Preserve the working official login flow while repairing tray-owner story routing, current account profile/search/feed contracts and browser-backed saved collections.
- Keep deferred guest profile Relay identity for posts and covers; browse one page per action. Distinguish incomplete OpenGraph metadata from usable profile identity.
- Phrase/name discovery with Unicode and punctuation normalization, fifteen follower-ranked results, physical-right returned follower counts, debounce/cache and exact keyboard Go navigation. Unknown upstream counts are not invented.
- Put the signed-in story tray above the single Home search; add Hide / Open profile / Download all, hidden-profile settings below Account, and persistent Home-only entry/hourly refresh policy.
- Add merge/replace personalization import, precise timestamped export filenames and backup below App storage. Favorites defaults to uncategorized, with All, named categories and cached-follower sorting.
- Add credential-free, stoppable incremental Monitor Analytics with bounded pages, request pauses, partial-result labels and refusal cooldowns. No rate-limit immunity or universal anonymous-access promise.
- Fix a Home cache lifecycle/browser lock inversion found by repeated on-device regression; retain transient browser teardown and add a blocking-network concurrency regression.
- Final unit/build, Android API29/API33 main and repeated critical pipelines, and enabled public story/highlight live transfer checks passed on source `689b26d9b6fcef8d204dac9e1797d1b7c484197f`. Real signed-in content still needs phone acceptance. Official anonymous feed probes encountered a login wall / HTTP429, so live public post/cover and Analytics-ranking success is **not** claimed.
- Validation and exact APK identity: [beta29 report](docs/maintenance/beta29-validation.md).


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
