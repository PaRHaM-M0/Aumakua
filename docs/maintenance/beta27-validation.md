# Beta27 phone-feedback validation

## Latest same-number revision — Damion wordmark and pull-to-refresh

This section supersedes the earlier APK link below. At the user's explicit request the version remains `1.2.0-beta.27-debug`, code29, isolated package `com.aumakua.app.trial.b29`. Future beta numbers advance normally unless the user explicitly requests otherwise.

- Validated production/test source: `49d95a5ba33c4470b665fef2f443d0284ebee829`.
- Required live CI: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49389298610 — **success**, unit/build and full API29/API33 device jobs including repeated critical regressions and the enabled reported-nazanin live gate.
- **Latest ARM64 APK:** https://github.com/PaRHaM-M0/Aumakua/actions/runs/49389298610/artifacts/16808990277 . Download the ZIP and extract its APK.
- APK bytes: 127107400; SHA-256: `194b80fe793fa670037cc6538b20b076eaabcef1a61faef666e1afd4392d1dc2`.
- Signer SHA-256: `ff8141f12d6dd5a6e696d83dd83df522292782c5edcfe073b788413ec3c1a7c1`. CI debug signers differ between runs; do not promise in-place updates over differently signed debug APKs. No data migration/uninstall was performed.
- Device evidence: API29 artifact16808965829, API33 artifact16806714398; unit report16806444826; test APKs16809310159. Identity is from the structured CI annotation, not local APK inspection.

Damion Regular is bundled from Google Fonts' pinned source with its SIL OFL license. Only the home application-name Text selects this font, at its native normal weight without synthetic bold. Size, color, placement and global typography remain unchanged. DeviceSmokeTest inspects its actual text layout in all three themes and asserts Damion/normal weight as well as the existing contrast and navigation checks.

The old refresh flag was `pullRequested && busy`: synchronous/cached/no-loader refreshes could remain false throughout, leaving Material's pull offset expanded without a refresh-state completion transition. The new flag acknowledges the gesture independently of loader busy state, then clears after loader completion (with a 250ms idle grace to allow an immediate loader to report busy). A route change hides only the indicator and resets loader registration, without keying/recreating the page composition.

PageControlsTest now has five tests. Added real-touch regressions verify asynchronous completion retracts without an upward swipe and can refresh again, synchronous completion retracts without a busy transition, and switching routes/no-loader pulls cannot leave a stale indicator or invoke the disposed loader. A remembered-content counter also verifies indicator reset does not recreate page content. Existing duplicate-while-busy and capsule tests remain. Both API suites passed on the final source. The first iteration45b1c76 also passed run49387712118; the delivered APK is the later final-source build, not that earlier artifact.

Local Python tooling:29 tests passed; whitespace checks passed. The earlier maneliaygani, real-account phone-login and native16KB limitations below are unchanged by this narrowly scoped UI revision.

## Earlier beta27 build (superseded APK)

## Source and build

Production/test source: `0196dd26f416ad03fe47272347d9009cfccfbb16`.
Required build/device/live run: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49382936850 .
The required run completed successfully: ARM64 APK/unit tests and full API29/API33 device jobs. The APK below is from this exact validated source.

- Version: `1.2.0-beta.27-debug`, code 29.
- Isolated application ID: `com.aumakua.app.trial.b29` (coexists with beta26; does not import its session).
- APK artifact: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49382936850/artifacts/16804872322 . GitHub serves an artifact ZIP containing the APK.
- APK bytes: 127061839; ABI: `arm64-v8a`.
- SHA-256: `e5d5bcc2bdbb28e2bb74ef00a1d6dd3a012b2dd6dc6e4b081384f25e1b6d1e3d`.
- Signer SHA-256: `4f8683134f6de97b82a60671a85835ae37ae4adc5463fd1698d7eb9dc761f57a`.
- Identity comes from the build's structured `apk_identity.py` annotation, not local APK inspection. The sandbox cannot retrieve the artifact blob host.
- Native audit reports 257 ELF components and five 64-bit PT_LOAD alignment failures. This is not 16KB-device acceptance or a production-readiness claim.

## Download behavior and limits

Instagram resumable media downloads remove read/call deadlines even when the supplied client has shorter deadlines. The unit regression streams 128 bytes/second (about 1 kilobit/second), checks complete bytes, and exceeds deliberately tiny inherited read/total deadlines. This is a controlled low-bandwidth test, not a guarantee for every server or network.

The public collection HTTP transports also have no read/call deadline; their connection-establishment timeout is 120 seconds. AnonymousStories no longer has a 90-second overall deadline or 12/15-second read/call deadlines. Its bounded packet exchanges, payload limits, explicit server disconnects and privacy/identity checks remain. Resuming a partial media file requires validated range/content identity; classified transient connection errors requeue rather than becoming permanent failures. Disk, TLS, rate-limit, authorization and server errors are not blindly retried.

External native extraction remains separately bounded (25-second socket timeout, finite retries, metadata deadline and inactivity watchdog). Do not advertise universal arbitrary-slowness support. Loss of connectivity, server session expiration, signed-URL expiration and Android process termination can still interrupt work.

## General collection recovery

No production account-name special cases were added. The primary transport can recover malformed/foreign provider metadata only through independent, username-bound public identity/privacy metadata. An alternate public transport is allowed for explicitly enumerated semantic payload errors, never to bypass HTTP/privacy/authentication/rate-limit refusal. Exact story links require independently echoed numeric identity or a verified CDN original-media identity; a requested ID is never stamped onto an unrelated result. Video posters are optional and reviewed URL fallbacks are accepted without dropping otherwise valid video items. Malformed highlight trays produce typed errors.

Fresh credential-free diagnostic run: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49381249552 . Its workflow success means the diagnostic ran, not that every requested account works:

- `realrudyreyes`: matching public owner; two video stories, four highlights, zero story-owner mismatches.
- `nazanin.aygani`: matching public owner; nine mixed stories, exact 4052080003335373681 present, fifty highlights, zero story-owner mismatches.
- `maneliaygani`: embedded, lazy and alternate metadata all incorrectly identify `nazanin.aygani`; independent alternate viewer returns HTTP403. Strict rejection remains. The reported exact story 4051570549670178876 and this account's live highlights are NOT accepted as working.

## Login and account access

The login WebView prefers named runtime `PolarisViewer` identity to stale bootstrap data; supports JSON module data, top-level ID with nested username, and named shared-viewer fallback. It rejects conflicting top/nested numeric IDs and requires the authenticated identity to match the cookie candidate. Arbitrary profile JSON cannot authenticate a viewer. Official authenticated web-form/current-user verification remains the fallback; refusals are not bypassed.

Blanket signed-in collection-kind consent gates were removed from preview/browser UI. SessionApi still selects the credential-free public route unless account access is explicitly approved or independently verified own/followed-private permission applies. Presence of a saved session alone does not authorize credential use against public content.

All identity and capture fixtures use intercepted synthetic responses. They are not proof of successful real-account login, persistence or signed-in downloads on the user's phone. No account/password was available to perform that acceptance test.

## UI changes

- Post image selection prefers a useful medium served rendition and accepts structured `uri`/`url`/`src` values. A failed-preview corner retry cannot intercept the tile center's open/long-press action.
- Biography @mentions retain @ semantics and open internal profile browsing; external biography link text is smaller.
- Favorites can populate monitor target selection and filter the archive. Fixture data is cleaned after device tests.
- Light accents and the home Favorites star use the red/maroon theme instead of fixed pink.

## Local tooling and build infrastructure

29 Python tool tests passed; shell syntax, resource XML parsing and `git diff --check` passed. Local Java/Android execution was unavailable; Android/JVM results come from CI.

Earlier source a228c87 build run49380751541 failed Maven dependency resolution with HTTP429, not a demonstrated source/test defect. The CI wrapper now retries only matching dependency-resolution HTTP429 failures, at most three attempts with backoff; it preserves failure status and does not retry ordinary assertion/compilation failures. Four offline tests cover success, no retry for test failure, bounded rate-limit failure, and recovery.

## Failures found during validation

Run49381245353 caught the newly added conflicting-viewer rejection returning `Unknown(HTTP401)` instead of `LoginRequired` on both APIs. The final source reports a typed local identity-conflict stage, which Kotlin maps directly to LoginRequired; it does not fabricate an HTTP status. The same run had an API29 settings-navigation timeout; the parallel PR run on that source had only the viewer-error failure on API29. Final-source navigation results are tracked below, not assumed from the earlier pass.

## Final device acceptance

Run49382936850 completed **successfully**, including full API29/API33 suites and the workflow's repeated critical pipelines. Both APIs explicitly report, without failures/skips:

- BrowserLoginVerifierTest: 16 synthetic identity fixtures, including conflicting IDs and top-level ID fallback.
- LoginCaptureIntegrationTest: 2 synthetic capture/persistence fixtures.
- FavoritesAndCapsuleTest: 4 fixtures including monitor selection, archive filtering and internal biography mention navigation.
- Live reported-nazanin acceptance: verified public identity, story/highlight listings, named and exact shared-highlight previews, selected highlight full transfer, Android decoding and MediaStore readback; exact story preview and full Android-decodable image transfer. This gate executed, not skipped.

The API29 settings navigation smoke test passed on this final run. The parallel ordinary PR run49382954359 exhausted its narrow Maven429 retry budget resolving jsoup/youtubedl dependencies and did not reach source compilation/tests. This does not invalidate the separately completed exact-source dispatch; it is disclosed rather than described as a passing PR check.

Evidence artifacts from the required run: API29 `16804987997`, API33 `16805586393`, unit report `16805032069`, device APKs `16805855271`.

Remaining phone acceptance is explicit: real-account authentication/persistence and actual phone thumbnail behavior are not established by fixtures; maneliaygani live collections remain blocked by foreign upstream metadata/alternate403. The native16KB audit caveat above remains. This is an installable feedback beta, not a declaration that all requested acceptance items are resolved.
