# beta34–35 verification and runtime correction

## Instagram transport changes

- Persist the anonymous Instagram cooldown separately from account state. Honor
  Retry-After delta seconds and HTTP dates without shortening long server waits.
  Recreating the client or refreshing a profile must not erase the deadline.
- Recognize structured HTTP-200 throttling failures without searching captions.
- Coalesce successful guest feed pages for 60 seconds; bounded 32-entry cache,
  256,000-character per-page limit, defensive JSON copies, explicit invalidation.
  Authenticated feed responses are not included in this cache.
- Delay throttled downloads with WorkManager, preserving durable payload and
  staging. Do not turn login/challenge/YouTube-verification refusals into retries.
- Account retry deadlines also accept HTTP dates and retain longer existing waits.

These are request-discipline/recovery fixes, **not evidence that an upstream
401, verification requirement or public-feed refusal has been bypassed**.

## Actual beta34 results

Source 21c7d2c, run 49467166725; exact device XML inspected by run 49468404875,
with offline failure stacks inspected by run 49468504448:

| Device | Tests | Failures | Errors | Skips |
| --- | ---: | ---: | ---: | ---: |
| API 29 | 122 | 4 | 0 | 13 |
| API 33 | 122 | 5 | 0 | 13 |

All six Pinterest live checks, including full Blue transfer and unique-media ZIP,
passed on both APIs. Both YouTube samples failed `youtube-verification` on both.
Instagram public feed failed RateLimited on API 29 and public-feed HTTP 401 on
API 33. The new worker test failed because its test builder received ContextImpl
instead of Application; a527142 fixes that test construction.

API 33 also exposed the previous runtime failure again. Its full assertion was
`Possibly unhandled promise rejection: InternalError: out of memory` while
converting a large BigInt to String. This is not correctly dismissed as missing
initialization: the test already uses production initialization/environment.

## Corrected runtime investigation

The wrapper ships QuickJS version **2025-04-26** (verified in the actual upstream
x86_64 binary), and registers it with yt-dlp. The earlier statement that it was
missing was wrong. However, registration alone does not establish correctness.

Upstream documented a matching BigInt-to-string defect with Clang 20: undefined
leading-zero counting could randomly produce an out-of-memory exception for
values beyond signed 64-bit range. The Bellard fix postdates the bundled binary:

- https://github.com/quickjs-ng/quickjs/issues/1105
- https://github.com/quickjs-ng/quickjs/pull/1110
- https://github.com/bellard/quickjs/commit/638ec8ca5e1d4aed002a9fb3ef3358e2a6bc42ab
  (2025-05-29, `js_limb_safe_clz` in `js_bigint_to_string1`).

Beta35 source 576acd3 builds hash-pinned QuickJS-NG v0.18.0 from source with the
Android NDK. It **replaces the existing `libqjs.so` path**, rather than inventing a
second runtime or overriding wrapper arguments. The binary is built with 16-KB
linker page alignment; this does not fix unrelated native libraries. Build-ID
comparison rejects an APK if JNI merging silently picks the old dependency
binary. The device test additionally requires the replacement version, then
runs the original modern JS/BigInt assertion without weakening it.

Strict beta35 run **49468772370**, inspected from actual XML by run
**49470087771**, job 152287984083:

| Check | API 29 | API 33 |
| --- | --- | --- |
| Suite totals | 122 tests / 3 failures / 0 errors / 13 skips | 122 tests / 3 failures / 0 errors / 13 skips |
| Fixed runtime version + modern JS/BigInt | Passed | Passed |
| Durable cooldown worker/staged bytes | Passed | Passed |
| All six Pinterest live tests, including complete Blue ZIP | Passed | Passed |
| Both YouTube live samples | Failed: rate-limit | Failed: youtube-verification |
| Real guest Instagram posts/covers | Failed: RateLimited | Failed: public-feed-http-401 |

Build, unit tests, and ARM64/x86_64 replacement-runtime build-ID audits passed.
The same three real-access gates remain failed; the offline runtime correction
is not being represented as YouTube download success. The new worker test was
executed, not skipped (the only 13 skips are the existing opt-in cases).

Experimental phone build:
https://github.com/PaRHaM-M0/Aumakua/actions/runs/49468772370/artifacts/16845179492

- File: `Aumakua-3.1.0-beta.35-arm64-v8a.apk`
- Source: `576acd3d635f957d97d41ef0d19bcc5e6020458f`
- Application ID: `com.aumakua.app.trial.b37`, code 37
- Size: 129,412,011 bytes (APK before artifact compression)
- SHA-256: `54ce608dd790786fb19b657b516749402f92e33f6e4a3f158445073264f845e3`
- Installs alongside earlier trial version codes. Not a final release.

Python tooling tests: 29 passed locally. Android builds/tests ran in CI, not in
the Java-less local sandbox.

## Ordinary-browser YouTube investigation

Run 49466629019: the official logged-out page for AVgcB5JUAAA returned player
status OK and one muxed URL, but Python's actual transfer failed HTTPError. That
is not successful playback/download. Follow-up 49467038089 used ordinary browser
playback/in-page transfer observation, but the official player returned
LOGIN_REQUIRED, so the probe stopped without a transfer or identity tricks.
Neither result is an accepted download, and no browser fallback was shipped.

No account cookies, proxies, CAPTCHA services or invented tokens were added.
Final release is not authorized by these partial results.
