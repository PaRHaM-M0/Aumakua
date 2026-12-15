# beta33 verification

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

Source 9c66656 adds a full Blue-board gate: require at least the previously
observed 47 pins, transfer and decode every image, then write a ZIP and compare
its media-entry count against the unique SHA-256 file hashes. Run 49459931952
is the corresponding live run; results must be recorded after completion.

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
