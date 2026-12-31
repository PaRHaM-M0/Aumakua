# Beta25 candidate validation

## Source and binary

- Branch source: `8efc5fc9941c1a1104fb34c3353599672d39d899`.
- Successful CI: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49333047408
- Phone artifact: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49333047408/artifacts/16776734762
- PR checkout/build commit: `aa11c44fc17421b6027ba8ef640a2c5e009feab0`. Fetched and compared locally: its complete tree is identical to the branch source above.
- Package `com.aumakua.app.trial.b27`; version `1.2.0-beta.25-debug`, code 27.
- ARM64 APK: 126972995 bytes.
- APK SHA-256: `086099074ae091678778b18ec3a026ae3b1efb562999d97e5fb5d734a16ffa26`.
- Signer SHA-256: `25921a2f75066294adb020768e0787d6fbad315fb1530af61fff12a6213d9a9b`.
- Binary identity is taken from the CI APK identity annotation; sandbox artifact downloads redirect to a network host unavailable here.

## Requested UI

- Avatar: title removed; 4dp inner image inset; viewport-constrained image/dialog width; centered Download action and physical-right close icon. Outside/backdrop dismissal is retained and tested; image taps do not dismiss.
- Select/clear: 18dp icons in compact 40dp controls.
- Browser ZIP, separate-file, select-all and clear actions share one row. Both download buttons divide the remaining width; icon controls have fixed, non-overlapping width.
- Regression tests exercise 280dp/360dp widths, 1.5 font scale, LTR/RTL, all four callbacks, avatar image/footer bounds, close, and outside dismissal.

## Login architecture

- Production login now launches a dedicated, non-exported native Activity, outside the Compose/glass/pull-refresh hierarchy.
- The official WebView has an opaque light background, disabled algorithmic/forced darkening, and software rendering to avoid a device-specific black accelerated surface.
- Insets account for system bars, display cutouts and keyboard. Activity recreation does not launch duplicate login windows.
- Shared WebView factory retains HTTPS/navigation restrictions, normal isolated cookies, and strict SSL cancellation. No credentials are read or supplied by app code.
- Existing browser-side viewer verification and encrypted session persistence are retained. Native success returns to the existing public-account access choice.
- A bounded blank-DOM fallback tries the alternate official desktop rendering once; challenges/consent pages are not automatically replaced. HTTP429 is surfaced as a rate limit, not hidden behind an endless blank page.

## Verification and limits

- Final unit/build/native audit and device regression jobs succeeded on API29 and API33.
- Offline native-window fixture test passed: software layer, attached/visible WebView, usable unclipped bounds and visible synthetic login controls. This fixture is explicitly not official authentication evidence.
- Avatar/action screenshots are preserved in device artifacts. Their publication as check annotations exceeded the job annotation capacity; they were not visually inspected in this sandbox. Geometry and interaction assertions passed.
- Local Python tooling: 25 tests passed. XML parsing and patch whitespace checks passed.
- Required live native-window run 49325944529 received actual main-document HTTP429 from Instagram on both APIs. It was recorded as failed, not skipped or relabeled as successful authentication. It was not repeatedly retried to work around the limit.
- The final ordinary CI does not enable the live-login-form test. Successful ordinary CI is not proof of successful account login.
- Actual authenticated login on the user's physical phone remains unverified. This is a test candidate, not an assertion that all release acceptance criteria are complete.
- Anonymous story/highlight resolution and transfer paths were not changed in this iteration.
