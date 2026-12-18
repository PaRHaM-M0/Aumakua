# beta33 verification

Historical results only. See [beta34–35 verification](beta35-verification.md)
for the subsequently identified BigInt defect in the bundled runtime and its
source-built replacement. Runtime presence/configuration was verified here;
that did not prove the old binary was defect-free.

## Production changes

- Cache only successful, same-provider public short-link resolutions (five-minute,
  bounded LRU). Repeated preview/thumbnail/download operations do not repeatedly
  dereference the same shortener. Internal redirect endpoints and cross-provider
  targets are rejected, not cached as content.
- Canonicalize Pinterest content tracking URLs and the bare .com host alias.
  Metadata lookup and fetch now share one mutex, including the cache recheck.
  Short/full URLs of a board reuse the same successful listing, rather than
  independently resolving it after simultaneous cache misses.
- Keep RSS-photo mode distinct from full-board metadata.
- Archive detail refresh is provider-aware; missing optional live metadata must
  not erase a stored caption, counts or tags. External archive identities are
  checked before accepting refreshed details.

## Investigation correction

The initial theory that the Android package lacked a JavaScript runtime was
wrong. Wrapper 0.18.1 already bundles and configures QuickJS. The attempted extra
native build was removed, including its generated-native source configuration
and workflow steps. No duplicate runtime or runtime download remains. The new
offline test executes the already-bundled runtime with async functions, optional
chaining and BigInt, not just arithmetic. Passing it is not YouTube live-access
proof.

## Live results from source 54a18a0

Run 49458752480, inspected from its actual device XML by run 49459928655:

| Check | API 29 | API 33 |
| --- | --- | --- |
| Mixed Pinterest board: full/short equivalence, all attachments, ZIP/readback | Passed | Passed |
| Reported mixed-board transfer | Passed | Passed |
| Reported image/story board: every returned image decoded | Passed | Passed |
| Blue board metadata + first actual image transfer (older, narrower test) | Passed | Passed |
| Pinterest public sample | Passed | Passed |
| RSS images | Passed | Passed |
| Bundled modern JavaScript execution | Passed | Passed |
| Reported YouTube Short | Failed: verification at metadata | Failed: verification at metadata |
| Other YouTube sample | Failed: verification at metadata | Failed: verification at metadata |
| Real guest Instagram posts/covers | Failed: rate limit | Failed: public-feed HTTP 401 |

Each device suite: 121 tests, 3 failures, 0 errors, 13 skips. The opt-in
Instagram/YouTube checks listed above executed and failed; they were not skipped.
The earlier Blue test downloaded only the first image, so that result must not be
misrepresented as a complete Blue-board download.

## Stronger follow-up

Source 9c66656 added a stronger full Blue-board gate, but incorrectly assumed
that every returned attachment was an image. It failed on both APIs. The
follow-up uses each attachment's served media type: decode photos, validate
video tracks, and never replace a video with its cover.

Run 49462223205, source 8aa80c3, was inspected via run 49463582174. The full
Blue-board gate **passed on both API 29 and API 33**: at least the previously
observed 47 attachments, every returned file transferred and validated, then
ZIP media-entry count equal to unique SHA-256 hashes. All six Pinterest live
cases passed on both APIs. This is stronger than the first-image-only result.
The two YouTube verification failures and Instagram feed denial remained.
One API 33 standalone JavaScript test failed. Its invocation did not configure
the production environment; the follow-up initializes wrapper packages and
uses the same native library path as production. That test failure was not reclassified
as YouTube success.

Final code source 39c98d6, run 49463625689: unit tests and APK build passed.
Actual device XML was inspected by run 49464839042. Both API 29 and API 33
reported 121 tests, 3 failures, 0 errors, 13 skips. All six Pinterest cases,
including the complete Blue ZIP, passed on both APIs. The modern JavaScript
runtime test also passed on both APIs with the production environment.
Remaining failures: both YouTube samples required verification; Instagram
public posts returned rate limit on API 29 and public-feed HTTP 401 on API 33.
No test was removed to make this run green: the live run remains FAILED.

Experimental phone APK artifact:
https://github.com/PaRHaM-M0/Aumakua/actions/runs/49463625689/artifacts/16843671838

- File: `Aumakua-3.1.0-beta.33-arm64-v8a.apk`
- Application ID: `com.aumakua.app.trial.b35`, code 35
- APK size (uncompressed): 127,560,435 bytes
- SHA-256: `873953ec699369f5e47ce38bd69bd08e19c033af3737098a212de4a3b52249e1`
- Installs beside earlier version-code trials; not an in-place release upgrade.

These results do not authorize a final release or an all-requirements-complete
claim. Known native compatibility/source-release gates also remain unchanged.

Independent run 49458350424 navigated ordinary Chromium to NASA's official
Instagram page and reached a login/challenge destination, not usable public post
covers. Run 49460078574's official public-feed probe returned HTTP 429. Its
third-party feed-source review returned HTTPError, so no guessed third-party
post endpoint was added. A different source returned valid story/highlight
schemas, but also returned the wrong username for one account; existing strict
identity validation correctly rejects that response.

This build is experimental. Neither successful Pinterest tests nor offline tests
resolve Instagram's denied guest feed or YouTube's verification requirement.
No credentials, proxies, CAPTCHA solving, cookie exports, token services or
hidden authenticated fallbacks were introduced. Do not advertise all outstanding
requirements as complete or proceed to a final release on these results.
