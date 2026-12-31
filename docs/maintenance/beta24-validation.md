# Beta24 validation

## Built source and artifact

- Source: `76bd9006b41134253982c36c1d6d2e2cd02ac600`
- Required live-form CI: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49318293094 — success.
- Ordinary PR CI: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49318313127 — success.
- ARM64 phone artifact: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49318293094/artifacts/16768853040
- Application ID: `com.aumakua.app.trial.b26` (coexists with beta23).
- Version: `1.2.0-beta.24-debug`, code 26.
- APK bytes: 126969267.
- APK SHA-256: `e155695b34fcdfb8c5355f88f1c3a5f6ce36aa731fbdbf0e725c4b4dfc85fd9b`.
- Signer SHA-256: `86be186a0bfcc2fddf6fa8b4bb94e0a6ae26f70ff7da514b5e6053e1cd10aba0`.
- Identity above is from the successful build's APK identity annotation, not a locally downloaded APK.

## Changes

- No permanently mounted floating reload button. Pull indicator is composed only for a pull gesture/request; initial busy state does not activate it. Error screens retain retry controls.
- Transparent preview bottom-action Surface removes its separate rectangular background in light mode.
- Profile privacy below username; avatar outlined download with progress border; equal-width categories; three-column highlight cards with circular covers and title divider.
- Shared right-aligned icon-only selection actions; highlight-dialog actions precede the grid.
- Details account action navigates internally. Actual media links and the profile username below the media open externally, excluding this app from the chooser.
- Separate-file requests produce one task per media item, including deferred batch/external requests. Deferred split rows are written transactionally, and unscheduled queued tasks can recover after process death. Retry payloads remain per-file.
- Carousel archive writes merge paths transactionally rather than replacing earlier files. Original resolved item count survives splitting.
- Known network byte totals reach the manager; unknown totals remain unknown. Initial telemetry and stored completion byte counts are preserved.
- Login readiness inspects visible control geometry, not credentials. A verified empty DOM gets one alternate official desktop rendering attempt. Failed SSL subresources are canceled but no longer mislabeled as a failed main document. Main-document failures remain errors; TLS validation is never bypassed.

## Verification and limits

- Successful unit tests, ARM64 APK build/native audit, and instrumented APK compilation.
- Successful device suites on API 29 and API 33, including repeated critical browser/media/navigation tests.
- Required live official-login-form test passed on both APIs. CI annotations explicitly confirm visible official username/password controls, not account authentication.
- Regression coverage includes gesture refresh with no initial pull indicator, carousel task isolation/JSON round-trip, and preservation of all separately saved archive paths.
- Local Python tool tests: 25 passed. Resource XML parsing and `git diff --check` passed.
- A first device run found an avatar construction crash for profiles without an avatar URL; fixed before the successful run.
- One earlier API29 live check refused the document/transport; this was not counted as successful login. Final required live checks passed on both APIs.
- No real account credentials were entered or read. Successful authenticated login and resolution of the reported black screen on the user's physical phone are not established by these emulator form tests.
- Previously phone-confirmed anonymous stories/highlights paths were retained. No new claim is made about historical exact-story availability.
- Artifact download redirects are outside this sandbox's allowed network hosts; the APK was not downloaded into the workspace. Use the GitHub artifact link above.
