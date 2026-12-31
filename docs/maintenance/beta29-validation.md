# 3.1.0-beta.29 validation

## Scope and acceptance boundary

The user's beta28 phone report confirms actual login/account attachment and the following-story tray, **not** story opening, profile posts/thumbnails, Monitor lookup or saved collections. Logging out restored public profile metadata but did not restore posts. Those reports supersede earlier synthetic acceptance claims.

This release changes content transport and adds requested personalization/discovery controls. No user credentials were requested or used in CI. Synthetic account fixtures are not proof that the user's account content now works. Physical-phone verification remains necessary.

## Implementation

- Known following-tray owners go directly to account reel media; they no longer take a guest metadata/collection detour. Reel ownership remains checked.
- Account profile lookup uses the source-reviewed current search operation rather than the obsolete search contract. Exact identity resolution is separate from the fifteen-result discovery ranking. Profile identity/story pinned operation IDs were refreshed; the verified browser still resolves current runtime Relay parameters when available.
- Account profile posts use the posts-tab Relay connection rather than native-style numeric feed reads. Saved collection/list reads remain in the verified same-origin browser. Native-cookie replay is not introduced.
- Each browser operation uses a transient verified WebView which is destroyed on success and failure/cancellation. A proposed reuse optimization was conservatively withdrawn during repeated-device regression investigation; the first full pass alone was not accepted. The actual repeated hang was localized to Home cache state locking across browser IO. State locks now exclude network/browser work, with a latch-based regression ensuring application-entry/cache reads cannot wait on that IO. Queued obsolete search requests are superseded.
- Guest profile pages retain the opaque Relay ID even when the timeline is deferred; the first deferred page uses the current logged-out feed operation. OpenGraph-only headers do not silently count as complete identity/privacy metadata.
- Profile browsing requests one visible page per explicit action, rather than crawling one hundred posts before enabling tiles.
- Search normalizes Unicode, Arabic/Persian letter variants, whitespace and punctuation into phrases. Signed-in web search and credential-free guest web search accept names, not just exact usernames. Results are deduplicated, follower-ranked and limited to fifteen. Unknown counts remain unknown (`—`), with no fifteen-profile enrichment storm. Keyboard Go retains the unmodified exact username/link path. Debouncing, bounded caching and refusal cooldowns reduce duplicate work; these are not rate-limit immunity.
- Home places the story tray above its one search input. Long press offers Hide / Open profile / Download all. Hidden owners are filtered locally and managed below Account in Settings.
- Home story metadata and successful refresh time persist locally: explicit refresh, hourly refresh while Home is visible, and a fifteen-minute threshold on application entry. Navigation between Home tabs does not reset the clock. Monitor scheduling is unchanged.
- Personalization import offers Merge / Replace. Merge combines same-name categories, handles ID collisions and retains existing favorites and hidden profiles. Appearance settings from the imported backup apply in either mode. Export filenames include date/time to milliseconds. Backup is below App storage.
- Favorites initially shows uncategorized profiles, with explicit All and named categories. Follower sorting uses known cached metadata; opening a favorite updates a returned follower count without crawling every favorite.
- Monitor Analytics uses a separate `PublicInstagramClient`, never the attached account. Foreground ViewModel task state supports stop/continue, at most twenty pages per action and at least three seconds between pages. It deduplicates posts/cursors, stops on refusal, applies a fifteen-minute local pause after 429 and labels partial scope. Likes/views/comments are ranked only when returned. It cannot guarantee exhaustive scans or anonymous access on all pages.
- Damion remains Home-heading-only, category picker/avatar download and existing slow-transfer behavior were not replaced.

## Automated evidence

- Current source: `689b26d9b6fcef8d204dac9e1797d1b7c484197f`.
- Final dispatch: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49430908284
- Final PR checks: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49430918044
- Earlier source `0569645` full pass completed 110 tests on each API, including new content and backup cases, but both repeated pipeline gates failed with an incomplete runner. Run https://github.com/PaRHaM-M0/Aumakua/actions/runs/49427252280 was **not accepted**.
- Local Python suite: 29 passed. Resource XML parsed and duplicate names checked; `git diff --check` passed.
- Unit tests and APK build: passed, job `152155750464`. Added phrase normalization/ranking, unknown metrics, untruncated exact identity, deferred guest Relay feed and metadata parsing coverage.
- **Final full dispatch and PR checks both passed.** API29 job `152157149860` and API33 job `152157149772` completed successfully, including the main suite and both repeated critical pipeline passes. The Home-cache concurrency regression is included in the built instrumentation APK.
- Live reported public story/highlight listing, exact selection and full transfer/Android decode/MediaStore checks passed on both APIs. These are not public-profile-post or real-account-content checks.
- Device evidence artifacts: API29 `16829995741`, API33 `16829965945`; unit report `16829166602`; instrumented APKs `16828987432`.
- Failed intermediate source `7ab7801` is not accepted either. Bounded artifact inspection run https://github.com/PaRHaM-M0/Aumakua/actions/runs/49430721050 showed the repeated run stopped in `BrowserRetentionTest`, with no fatal/ANR/renderer signal. This led to the Home-cache lock fix and explicit concurrency regression above.
- Expanded device fixtures cover tray-story details with public-account opt-in off, browser saved collections/posts, account profile post thumbnails, reviewed browser read allowlists, and backup merge/replace with follower persistence. These are synthetic/offline tests, not real-account acceptance.

## Install artifact

- Artifact: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49430908284/artifacts/16829431475
- Contained APK: `Aumakua-3.1.0-beta.29-arm64-v8a.apk`.
- Application ID: `com.aumakua.app.trial.b31`.
- Version: `3.1.0-beta.29-debug`, code `31`.
- ABI: ARM64. APK size: 127,420,004 bytes.
- SHA256: `210e38a0128987c5e293728d14d4916d103c30d6ecb624e0bc9a665082a86a6a`.
- Signer SHA256: `98e72045cbf0f083f148f065e35da21e886b49865900645ea2dd9f8fe7e35c75`.
- This isolated trial package is distinct from beta28's b30. Export personalization from the previous build and import it here. Do not uninstall the previous build as a migration step: its local data would be lost.

## Live upstream limitations — do not hide these

- Credential-free official public-feed diagnostic: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49426970356 returned an unavailable login-wall/size-limited surface; the second bounded check https://github.com/PaRHaM-M0/Aumakua/actions/runs/49427122621 received HTTP429 and stopped. Consequently **live anonymous profile-post/cover loading and Analytics rankings are not validated by these runs**.
- Existing public provider story/highlight schema checks still returned the requested realrudy/nazanin owners. The previously reported maneli lookup still returned another owner and was rejected. No username-specific workaround was added.
- Live public story/highlight device transfer acceptance is separate from live public profile-post acceptance.
- Static native audit: 257 ELF files, five 64-bit PT_LOAD alignment failures. No 16KB-device readiness claim.
- Authentication tests do not reproduce the user's real account; no account-success claim is made on that basis.
