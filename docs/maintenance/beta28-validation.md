# 3.0.0-beta.28 — account-use and personal-library feedback candidate

## Final source, validation and APK

- Validated production/test source: `49f164019c9111f4b9b3d2a8e711ec481c6a1cc6`.
- Required dispatch: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49406140987 — **success** (unit/build, API29 and API33 full device suites, repeated critical pipelines, enabled reported-nazanin live acceptance).
- Ordinary PR run: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49406153716 — **success** on the same source.
- Phone artifact: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49406140987/artifacts/16816230801 . ZIP and contained APK are version-named. Extract `Aumakua-3.0.0-beta.28-arm64-v8a.apk`.
- Android version: `3.0.0-beta.28-debug`; code30; ARM64; isolated package `com.aumakua.app.trial.b30`, label Aumakua beta28. It coexists with older trials; Android does not import their credentials or preferences automatically. This version's export/import enables subsequent personalization transfers without copying credentials.
- APK bytes:127276812; SHA-256:`5da0e6321390c6b3919cac2ea974e2e49fdbd4389a31df85742b8c2b5d0ca4cf`.
- Signer SHA-256:`fc24584a52c689e1a73c3da76afc58e9d8131ee35f9467abe61a586c2807c008`. Identity is from CI's structured APK annotation, not a local APK inspection. Debug signers differ between runs; do not promise in-place updates over differently signed debug APKs.
- Artifacts: API29 evidence16816186945; API33 evidence16814823995; unit report16816420505; device APKs16815917811.
- Initial complete validation on source32fea89 also passed dispatch49404386284 and PR49404403482. Those artifacts are superseded by the final source above.

## Phone evidence and authentication boundaries

The user explicitly reports that real login worked for the first time in beta27. Do not discard that evidence or continue describing their login as unproven. Their screenshots also demonstrate that a successful login did NOT establish working account requests: home discovery errored and corvette's profile header loaded while its posts did not.

The app previously replayed captured cookies through native HTTP for account search and the following-story tray. Those discovery requests were separate from the verified login browser, and search used an old endpoint. The implementation now uses the browser for these account operations:

- Web search uses the source-reviewed `PolarisSearchBoxRefetchableQuery` contract, doc27706427925724183, with search session/rank fields and hasQuery. Runtime Relay parameters/providers supersede the pinned contract when available. Source reviewed: `subzeroid/instagrapi` commit `1cfc2879f9a65214ace9769b808fe3dbc7b8adbc`, `instagrapi/mixins/fbsearch.py`, `web_search_users`. No Python dependency or foreign session implementation was imported.
- Read-only profile metadata, following-story tray and numeric-owner profile feed requests execute through same-origin Chromium fetch after acting-viewer verification. Only reviewed read paths are accepted; unrelated origins, logout, inbox and story-viewer navigation are rejected before browser creation.
- Explicit public-account consent remains identity-bound. Profiles now display an Account/Guest chip that opens the existing consent choice and reloads the current tab. Merely storing a session does not silently switch public browsing to account mode. Private access still requires own/followed-private permission.
- Refusals are typed, and rate/challenge/login refusals remain recorded. There is no automatic switch to another transport after refusal, no challenge/TLS bypass, and no sending Instagram cookies to third-party viewers or thumbnail requests.

The browser's own network/protocol acceptance for the user's signed-in Instagram account must still be tested on their phone. No real account was available to the agent. Passing synthetic account reads are NOT presented as successful live signed-in posts/search/tray downloads.

## Unified home search and post previews

There is now one home text input before and after login. It accepts usernames/account queries and Instagram links, preserves keyboard Go and explicit paste, and feeds the debounced result section instead of rendering another field there. Signed-out lookup resolves an exact valid public username; richer signed-in search uses the account web operation. URLs do not trigger account autocomplete or misleading no-account-results messages. Following-story results remain a separate non-input section when signed in.

The account profile/feed path supplies native media-node image candidates to the existing post-grid pipeline. The added integration fixture exercises search, tray, matching public profile, profile posts and nonempty preview candidates while rejecting any native cookie replay. Existing Android thumbnail coverage decodes an actual served fallback image after the first rendition returns403, and repeated critical pipelines include this test. These fixtures cannot prove CDN availability or that every account's live feed now works. Signed-out public feed provider limits are not erased by this account-path change.

The offline Home screenshot from the first passing beta28 run was retrieved from structured visual annotations and inspected: one input and the Damion wordmark remain. It includes the emulator keyboard from the smoke navigation sequence; it is not evidence of physical-phone or category-menu visual acceptance.

## Favorites categories and latency

- Long-press the profile star for a local multi-category picker. Normal tap still toggles the favorite. Selecting a category also saves an unsaved profile.
- Rounded dialog with 64dp horizontal rows and a half-row 32dp header; physical-left close and physical-right add, independent of locale layout direction. Each row has name, count, circular cover and selection state.
- Covers derive from the earliest membership timestamp, not the original favorite date. Remote avatar images load asynchronously and never gate saving; URL/image availability is not guaranteed by the local latency test.
- The Favorites title dropdown shows all favorites and named categories with counts/covers. Four sort choices are newest/oldest and username A–Z/Z–A. Date sorting inside a category uses its membership date. Sort preference persists and is backed up.
- One profile can belong to multiple categories. Clearing membership leaves it in all favorites. Local favorites remain independent of logout.
- Storage migrates legacy beta27 arrays/documents on first mutation into indexed preference rows. A selection publishes local state without awaiting network, avatar completion or disk fsync. Only changed profile rows are JSON-encoded/written; unchanged library rows are not reserialized. apply updates preference memory synchronously and queues disk persistence. This is not a guarantee against hardware/process/storage failure.
- Limits:200 categories,60-character names,10000 imported profiles. Blank names and invalid/duplicate IDs/usernames/unknown memberships are rejected. UI prevents category creation beyond the limit.

FavoriteCategoriesTest has two real Android tests: creation/selection/unselection/recreation/backup round trip; and repeated membership changes with1000 profiles, verifying an unrelated persisted row remains unchanged and a conservative emulator p95 action budget below100ms. This is not a universal phone-frame-rate claim or proof of being faster than other applications. The full API29/API33 suites passed these tests. Dedicated category-menu physical screenshots were not inspected.

## Backup scope and safeguards

Settings adds concise Export and Import controls using Android's document picker, not broad filesystem permissions. Versioned UTF-8 JSON includes theme/language/calendar/timezone, statistics, default quality, metadata/notification choices, favorite sorting and profiles/categories/membership dates. It excludes login cookies, account IDs/consent, network cooldowns, update-check state, download payloads, archive media and monitor execution state. It is a personalization backup, not a full device/account archive.

Import reads at most4MiB, checks format/version/schema, typed booleans/enums, timezone, names, profile/category bounds, duplicates and membership integrity before showing replacement confirmation. Both model sections are revalidated before either preference store is touched; malformed inputs do not partially apply. The two stores do not form a crash-atomic database transaction; a process/storage failure between persistence operations is not claimed impossible. Import explicitly replaces personalization rather than silently merging conflicting libraries. Appearance/locale UI is refreshed after import. No credential import is supported.

Five pure backup/model tests cover complete round trip, category membership chronology and ordering, rejection of malformed/sensitive/oversized documents, and exclusion of account consent. Android category coverage also exercises export/restore against real preference stores. External document-provider behavior still merits phone acceptance.

## Avatar downloads

The avatar dialog uses the existing ThumbnailDownloadButton in its centered action slot. It tracks the real queued task, renders the thin border progress/completion feedback and stays in the dialog; it does not invoke browser navigation to Downloads. Existing default dialog geometry controls remain backward compatible. This does not mean the queued task is absent from the Downloads history.

## Other test evidence and remaining release gates

Both final APIs explicitly passed the enabled live reported-nazanin acceptance without skipping: verified owner, stories/highlights listing, named and exact shared-highlight preview, selected highlight full transfer/Android decoding/MediaStore readback, exact story preview and complete Android-decodable image transfer. Each also reports16 synthetic BrowserLoginVerifier fixtures,2 capture fixtures and4 FavoritesAndCapsule fixtures passing. New account browser read and search-to-post paths are synthetic fixtures; the distinction above is intentional.

Local29 Python tool tests, resource XML/name checks and git whitespace checks passed. Local Java/Android execution was unavailable; build/JVM/device evidence comes from CI.

The previously unresolved live maneliaygani foreign-owner metadata/alternate403 issue is not claimed fixed in this iteration. Native audit still reports257 ELF components with five 64-bit PT_LOAD alignment failures; no16KB-device/production-store readiness is claimed. This remains a feedback beta, not the final release.
