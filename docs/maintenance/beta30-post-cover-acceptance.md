# beta30 candidate — profile posts and covers acceptance

## User acceptance target

Opening a profile must automatically load its posts, and each displayed post must load a decodable cover. The user requested high confidence (approximately 90% or better), not merely a successful build or mocked response. We do not assign an unsupported probability to a dynamic upstream service.

## Proven defects corrected

1. `BrowserScreen` initially called `fetch("profile")`. That branch loaded/enriched identity only; it never entered the post-list branch. Initial navigation now calls `fetch("posts")`, preserving the one-page request budget and retained back-stack state. This is a concrete UI logic defect independent of upstream availability.
2. The pinned account posts-tab doc ID was outdated. It is updated to `29104886249145907`, reviewed against Instaloader commit `1edcfb49130506d222d53ea283ae94334f99252c`, `instaloader/structures.py:get_posts`. Runtime browser Relay metadata still takes precedence when available.
3. Both browser and guest JSON classification rejected every GraphQL `errors` entry even when the actual post connection and covers were returned. A tightly scoped exception now accepts only errors pointing to an existing feed node's optional `location.profile_pic_url`. Auth/challenge/rate failures, missing nodes, invalid indices, failed status, other fields and unrelated operations remain fatal. Reviewed against TelegramSocialDownloader commit `3ab7a1396acf2d6ead2815591bce4313e3035ff0`, `media_bot/instagram/timeline.py`. No external source code was executed or copied as an executable dependency.

## Tests added

- `ProfileInitialPostsTest`: fresh (not pre-seeded) browser UI opens a fixture profile, requests its real application API first page automatically, and decodes all three fixture covers through Coil. No Posts-tab click. No existing image cache. This is deterministic integration coverage, **not live upstream evidence**.
- `InstagramProfileFeedTest`: optional place-avatar error versus auth/rate/malformed and unrelated errors.
- `PublicProfilePostsLiveTest`: explicit `liveProfilePosts=true` gate. Uses the production guest `SessionApi`, requires actual posts from three public sample profiles and actual downloaded Android-decodable covers for every sampled post. A login wall, empty list, upstream refusal or missing image is a failure, not a skip/pass. At least three posts per profile, up to six covers per profile; no exhaustive-profile guarantee.
- Workflow and device script propagate and explicitly require the live gate when requested. A green PR/default offline run is **not** a live post/cover pass.
- A separate normal headless-Chromium check does not log in, modify fingerprints, use proxies or solve challenges. It stops at a login/challenge surface. This tests reachability, not the Android account path.

## Evidence so far

- Source `8ee31bd18d183ed4db94a38058cc380d6d6944aa`:
  - Offline/default PR run https://github.com/PaRHaM-M0/Aumakua/actions/runs/49434873180 passed, including both APIs and unconditional initial-grid/image regression.
  - Strict live dispatch https://github.com/PaRHaM-M0/Aumakua/actions/runs/49434865311 **failed on both APIs**. API33 explicitly failed the live post/cover test with the upstream GraphQL rejection classified as `RateLimited`; it did not obtain verified covers. This is not an accepted build.
- Normal Chromium diagnostic https://github.com/PaRHaM-M0/Aumakua/actions/runs/49434869113 reached a login/challenge surface on the first sample and stopped. Its diagnostic job exit success means the diagnostic ran; **it is not access success**.
- Bounded official/source diagnostic https://github.com/PaRHaM-M0/Aumakua/actions/runs/49435441567 reported HTTP429 for the public feed and unavailable linked-provider source. No guessed third-party post endpoint was introduced. Existing public story/highlight availability is separate and does not prove profile-post access.
- Final source under strict test: `c192d42e34c5901d6697fe5804b486486cafffb2`.
- Strict dispatch: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49436193406
- Default/offline PR checks: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49436203147
- **Final strict status: FAILED, candidate NOT accepted.** Unit/build job `152173675517` passed. API29 job `152174987457` failed the actual post feed with `public-feed-http-401`; API33 job `152174987530` failed it with a GraphQL rejection classified as `RateLimited`. Both main test runs reported exactly one failure: `PublicProfilePostsLiveTest`. Cover success was not established, and no >90% confidence claim is justified.
- The candidate APK was built, but its artifact `16831737555` is **experimental/not live-accepted**, not a healthy release. Device evidence: API29 `16830659033`, API33 `16832340876`; unit report `16831652591`.
- Final default/offline PR run `49436203147` completed successfully, including API29/API33 and repeated critical regressions. The unconditional fresh-profile/three-decoded-fixture-covers UI test passed as part of these runs. This success does not override the failed live gate.
- Local Python tooling suite: 29 passed; shell syntax and `git diff --check` passed.

## Constraints on claims

No real account credentials were requested or used. A working official-login UI and synthetic account transport tests cannot validate the user's signed-in content. Public Instagram can deny anonymous access even to public profiles. No synthetic percentage, fabricated cover, another profile's posts, login/challenge bypass or hidden retry storm is an acceptable substitute for the requested evidence.

Version candidate: `3.1.0-beta.30`, code 32, isolated package `com.aumakua.app.trial.b32`. Build availability alone does not imply acceptance. Existing beta29 functionality is retained; the remaining live gate outcome must be reported explicitly.
