# Beta26 phone-feedback validation

## Scope and evidence boundaries

This iteration addresses the beta25 phone report: slightly thicker rounded avatar inset; persistent Favorites and navigation; editable profile-capsule keyboard submission; nazanin.aygani story/highlight discovery; and web-login session recognition. A synthetic authenticated response is never evidence of successful real-account authentication.

## Public collection root cause

The reported profile page serves `v-bind:user-info-prop=[]`. The site's reviewed app.js (`131d8f7377800d047368`) calls `/mystorysaver-data/get-user-profile` with `userName` when that placeholder is present. Its response supplies `found`, `isPrivate`, and `accountInfo`. The app previously tried to parse the placeholder as a profile object, blocking otherwise available collections.

The production implementation now requires explicit `found=true`, `isPrivate=false`, matching username and a valid numeric owner before requesting any collection. Embedded profile metadata retains its original privacy/owner gates. No owner suffix from a supplied URL is used as a production privacy or identity fallback. There is no evidence that collaboration caused the error.

Diagnostic run 49348721197 confirmed the lazy response's matching public account metadata. Earlier run 49347607233 found nine stories including exact 4052080003335373681, fifty highlights including 18045354923250558, and forty-five direct-highlight items. Exact-story JPEG prefix transfer succeeded; all story owner IDs and available poster identity checks matched. These diagnostics alone are not full Android transfer evidence.

## Android acceptance

Run 49350600775, source ebba3e710e79bea0ee6fe1aef5a313cc2f345888: unit tests/build/native audit and API29/API33 suites succeeded. Both APIs explicitly passed the opt-in reported-nazanin gate: verified public identity, profile story/highlight listings, named highlight, exact story PreviewViewModel resolution and full image transfer decoded by Android. Both APIs also reported FavoritesAndCapsuleTest (2), BrowserLoginVerifierTest (10) and LoginCaptureIntegrationTest (2) passing without skips. The login tests use synthetic responses only.

Later validation adds the exact user-supplied highlight share through PreviewViewModel, original requested item identity, an upper-corner favorite placement assertion, and exact tracker-removal tests. Final-source results are recorded below when completed. Do not substitute an older successful artifact for that source.

## UI and state

- Avatar inner inset: 6dp; image corners: 6dp inside a 12dp rounded surface. Centered Download, physical-right close and outside/backdrop dismissal remain.
- Favorites: SharedPreferences-backed local storage independent of logout; home red star; profile outline/filled toggle; three equal grid columns with circular avatar, divider and username; internal profile navigation.
- Profile capsule: Search/Go/Done/Send submit edited text; retained profile state is invalidated when requested username changes.
- Profile star has a dedicated upper-corner slot rather than competing with profile text width.

## Login changes and remaining verification

Use authenticated web edit-form identity first, with current_user fallback only for unsupported 404/405 endpoints. If the authenticated form provides username but no numeric ID, bind its username to server profile metadata and require that numeric ID to match ds_user_id. Public metadata or a cookie alone never establishes the acting viewer. Reverify rotated session IDs and persist only stable, verified cookies. Read cookies from the actual allowed Instagram origin. Do not retry rate-limit or challenge responses through alternative endpoints.

No real account is available to this test environment. Successful phone authentication, persistence after restart and account-authorized downloads remain phone acceptance items; no CI success is presented as proof of those items.

## Test infrastructure findings

- Existing offline account gateway fixtures still intercepted current_user after production moved to web_form_data. Updated fixtures to the actual production contract rather than weakening identity verification.
- API29 occasionally failed the offline native-window fixture waiting for onPageFinished after stopLoading/loadData. The test now waits for actual visible username/password control readiness instead of that unreliable callback.
- Python tooling: 25 tests passed; Python diagnostic compilation and git diff whitespace checks passed.

## Final source / artifact

- Final production/test source: `dbb4c5ddadcc31510fa9f43c6bcb3e6fbaaad75d`.
- Final required live run: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49356333506 — **success**, including unit tests, native audit, APK/test compilation, API29/API33 suites and repeated offline critical pipelines.
- Both API29 and API33 explicitly report the final expanded nazanin acceptance as executed, not skipped: public identity, profile story/highlight listings, named and exact user-supplied shared-highlight previews, original selected item retained, full selected-highlight transfer, Android media decoding, MediaStore hash readback, exact story preview and full Android-decodable image transfer.
- Both APIs explicitly pass FavoritesAndCapsuleTest (2), BrowserLoginVerifierTest (10) and LoginCaptureIntegrationTest (2), with zero failures/skips. BrowserRetentionTest upper-corner placement and back-stack regression are included in the passing full suite and repeated critical gates.
- Avatar/action controls geometry and interactions remain in the passing offline suite. No new physical-phone screenshots were supplied or inferred from CI.
- APK: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49356333506/artifacts/16789909971
- Application ID: `com.aumakua.app.trial.b28`; version `1.2.0-beta.26-debug`, code 28; ABI `arm64-v8a`.
- APK size: 127020475 bytes. SHA-256: `a5ee168e6ed0eac5a7e2d963a13aaf14e3e810519a80ae29abeb4cd1d3267ca6`.
- Signer SHA-256: `368f205d4fedd0b02db55cdd4159c2d24ff1c9a26e957d6c4b959edcdd460814`.
- APK identity is from the build's structured annotation; sandbox artifact downloads redirect to an unavailable external blob host. Do not claim local APK inspection.
- Corresponding ordinary PR run 49356346967 also completed successfully: unit/build/native audit and API29/API33 full suites plus repeated critical gates. It does not enable the live gate; the separate successful dispatch above does.
- Actual real-account login and phone acceptance are still unverified; do not describe the fixture results as successful Instagram authentication.
