# Revision after real-device feedback: research BEFORE implementation

## What the real-device screenshots establish

- Unscoped Material `Text` in the Home root inherited black LocalContentColor even under the dark palette. A palette-only test cannot catch this.
- Material NavigationBarItem retained default secondary-container (purple) selection, and hiding labels for inactive destinations moved icon baselines.
- A tall, full-width 5-item capsule with a bright outline is not the Music navigation layout.
- Public profile was requested from the mobile host, with no bootstrap context. The profile screen coupled fetching profile and its whole feed. Counters and privacy/HD-avatar-only behavior were absent.

## Visual sources inspected

1. Apple: https://www.apple.com/newsroom/2025/06/apple-introduces-a-delightful-and-elegant-new-software-design/
   Official description of a separate functional control layer, adaptive translucent material and compact-on-scroll navigation. Its text and reference media links were fetched.
2. Apple Music product page: https://www.apple.com/apple-music/ — fetched current page, not proof of a specific installed app version.
3. https://www.macrumors.com/guide/ios-26-beta-3-liquid-glass-changes/ — fetched light/dark Music reference descriptions and image URLs. Explicitly a beta comparison, NOT evidence of the latest shipped build.
4. Images retrieved and actually viewed through image search:
   - https://9to5mac.com/2026/03/31/the-new-adaptive-apple-music-design-draws-complaints-from-dark-mode-users/ — iOS Music screenshot with compact four-destination capsule, consistent glyph/label placement, separate circular search control, neutral black surfaces and red active destination. Used as a visual reference, not pixel measurements or proof of the latest app build.
   - https://www.hifihub.com.br/en/cpt-articles/apple-music-dark-mode-showing-white-background-fix-it — image was Android Music, rejected as the iOS capsule reference.
   Direct downloads of MacRumors images failed in the available tools; don't claim those images were visually reviewed. First image searches were rate limited; later image retrieval succeeded.

Design decisions: neutral white/#F2F2F7 and black/#1C1C1E, white/near-black primary text, neutral secondary labels, restrained Music-like red accent. Glass applies in BOTH light and dark modes. No purple gradient or wallpaper colors. Equal fixed tab hit areas, identical icon/label baselines, explicit neutral selected fill and red foreground, settings separated as a round utility control. Keep every existing destination accessible. Adapt type/spacing for Persian and font scale; do not claim a proprietary iOS component is copied into Android.

## Downloader implementation sources actually read

- cobalt, commit a636575b09de1fc55d9b8cd98cac88f5f2f16b42:
  https://github.com/imputnet/cobalt/blob/a636575b09de1fc55d9b8cd98cac88f5f2f16b42/api/src/processing/services/instagram.js
  Source establishes: oEmbed/media-id discovery; mobile media-info; embed contextJSON; bootstrap web tokens and guest cookie values; shortcode GraphQL; optional SERVER cookies and bearer token. Stories explicitly use server cookies. This is AGPL-3.0 code: do NOT copy its implementation into this MIT app. The network protocol/architectural observations inform an independent implementation.
- https://github.com/imputnet/cobalt/blob/main/docs/run-an-instance.md
  Explains server cookie configuration for services that require authentication even for public content.
- Current instagrapi user.py fetched via GitHub (blob 7bb00df30f6faeee2f22090c42c81b7c0376dedf):
  https://github.com/subzeroid/instagrapi/blob/master/instagrapi/mixins/user.py
  Public web profile endpoint uses www.instagram.com, browser context headers. Alternate username-search and numeric-profile doc-id queries exist. Private transport has a separate authorization path.
- Current yt-dlp Instagram extractor fetched via GitHub:
  https://github.com/yt-dlp/yt-dlp/blob/master/yt_dlp/extractor/instagram.py
  Logged-out Relay query also depends on guest tokens/cookies and can use browser/TLS impersonation.
- Snapgram public page fetched: https://www.snapgram.io/
  Confirms what its UI advertises; does NOT reveal its private backend implementation. Its "no login" marketing cannot establish that the server is session-free. Do not assert an exact proprietary algorithm or invent successful requests.

## Feasibility and explicit boundary

Independent on-device anonymous bootstrap, public web profile and multiple media strategies can be implemented. They do not guarantee Instagram will serve a given IP/device. OkHttp does not become browser-TLS impersonation by changing User-Agent. User-facing login is different from a server-side authorized session. Public-account stories/highlights can still be gated. No third-party service may silently receive a user's cookies or URLs. If reliable server-assisted resolution is required after a real anonymous denial, a user-owned, deployed backend/session is an external dependency—not a fake fallback or an unknown public proxy.

Privacy requirement from feedback: a private profile only exposes its publicly returned profile fields/HD avatar in the browser; no private feed/story/highlight requests should be dispatched there. Missing counts must show unavailable, never invented zero. Highest-returned avatar resolution is not an assurance Instagram exposes the original image.

## Validation plan

Regression tests must cover dark text contrast and non-purple navigation tokens, consistent tab geometry, profile privacy gating, counts/HD-avatar parsing, guest bootstrap cookies/tokens, modern GraphQL envelopes and sanitized error categories. Emulator startup is NOT a live Instagram success test. Add an opt-in live CI probe and preserve its genuine outcome separately. No signed release while this revision is incomplete.

## Implemented revision and measured outcomes (2026-12-11)

- Neutral light/dark Material color roles with explicit readable content colors; glass is shared control material, not a separate wine/purple palette. Four equal, permanently labeled tab targets plus a separate settings control. Home now uses neutral grouped rows.
- Independent guest-cookie jar, HTML bootstrap tokens, browser navigation headers, www web-profile endpoint, independent metadata rendering before feed, profile-search fallback, post HTML/embed/mobile/Relay strategies. This is an independent implementation; no cobalt implementation was copied.
- Public metadata parsing now retains follower/following counts, treats missing counts as unavailable, requires explicit privacy, and selects the largest measured avatar returned. Private browser profiles do not dispatch feed/story/highlight loads and offer available avatar download only.
- Fixture/transport tests check guest CSRF/cookies, explicit denial/rate limits, privacy/count/avatar parsing and palette contrast. Device tests exercise actual title color, fixed tab alignment and navigation; these are offline checks.
- **Actual live probe FAILED** in workflow 48964406167 on commit 822ef71, API 29 and 33: Instagram returned HTTP 429 during the initial anonymous `GET /instagram/` bootstrap. No successful live profile, feed or post request was established. Retries stop on rate limiting; no rate-limit workaround or public proxy was added. This implementation is NOT a verified complete resolution of the device-reported downloader failures.
- PR workflow 48965489915 on d54582a passed unit tests/debug APK and offline device tests API 29/33. The live probe is explicitly skipped there, not counted as a live success.
- Separate offline dispatch 48964975570 failed API 29 while fetching test dependencies from Maven Central (HTTP 429), while its API 33 passed. The earlier API 33 manifest-task failure was not sufficient evidence of an app manifest bug; expanded diagnostics identify dependency-resolution failures at that task.
- Screenshot retrieval now preserves files before Gradle uninstalls the target APK. Annotation chunks must be below GitHub's message truncation limit; visual review must use fully reconstructed files, not truncated JPEGs.
- Release remains paused. Browser/TLS/IP-dependent public access and public stories/highlights remain unverified. A reliable server-assisted path would require an explicitly selected/deployed service and its authorization policy; no such external dependency is silently assumed.
