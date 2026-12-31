# Phone-feedback 3.2 implementation checkpoint — not acceptance

## Source and version

- Candidate: `3.2.0-beta.2`, version code 40, isolated package `com.aumakua.app.trial.b40`, branch commit `cda7a3f`.
- Beta APK: [CI run 49801343428 artifact 17000787611](https://github.com/PaRHaM-M0/Aumakua/actions/runs/49801343428/artifacts/17000787611), `Aumakua-3.2.0-beta.2-arm64-v8a.apk` (129,773,791 bytes; SHA-256 `a294add28f7032a18cbd1988dcb2d241647f6873f4473354187a705da18828c5`). APK identity reports `3.2.0-beta.2-debug`, code 40, ARM64, package `com.aumakua.app.trial.b40`.
- Run `49801343428` passed unit/build and ordinary API 29/API 33 device smoke. Live flags were disabled; this verifies install/build and offline/device regressions, not external provider acceptance. The prior strict live probe `49792068655` failed on upstream provider blocks and is recorded below; it was not rerun on beta.2. Native 16 KB readiness remains unproven. This is an experimental feedback beta, not an accepted or production-ready release.

## Implemented so far

- Batch extracts supported URLs from prose, emoji and Markdown, canonicalizes and deduplicates, and displays an ordered list. Regression cases cover the three reported Reels and share-query removal.
- Shared category-aware Favorites dialog uses circular avatars; Monitor and Analytics use it. Analytics displays three-column ranked posts with likes and opens post previews.
- Posts label is literal Posts; Reels remains separate. Bottom navigation has no selected capsule/halo; labels remain neutral and the icon gets active tint.
- External preview error/reload, RSS controls and shared-caption content are each wrapped in a single layout root to prevent LazyGrid sibling overlap.
- Storage explanation collapses. About and Updates are combined at the end of Settings. Calendar labels are Jalali / جلالی.
- Thumbnail progress border is thicker, with five-second completion hold and 1.5-second fade. A moving meteor highlight is now integrated into the real capsule-border shader and covered by gradient-stop unit tests; a physical-device screenshot review is still outstanding.
- Glass shader uses restrained normal-based rim lighting and cooler, less opaque tint; physical-device visual acceptance is still outstanding.
- Reels uses the reviewed independent `/graphql/query` contract, initial `data.page_size=12`, and continuation pagination. Browser account transport is adjusted for this Reels operation only. Posts transport is unchanged. Live Cadillac Reels success has NOT been demonstrated.
- Native StoryNavigation structured text now passes through `StoryText.from`; the parser recognizes `story_text_stickers`, and story details can display native `coauthor_producers` separately from text/tag stickers. This does NOT establish recovery of all authored text/collaboration metadata in the exact reported story; both fields still need confirmation on the exact live object.
- Pinterest recognizes Unicode board slugs, bootstraps normal public board cookies/frontend version, enumerates BoardSections and BoardSectionPins with independent cursors, annotates sections, and deduplicates shared pin identities. RSS remains explicitly partial.

## Exact Pinterest diagnostic evidence

Run `49681743301`, public-diagnostics job `153032598955`:

- `66SqBdVxY` -> `api.pinterest.com/url_shortener/66SqBdVxY/redirect/` -> `/estabadesu/من-نمد/`.
- `35bsZ6sJQ` -> `api.pinterest.com/url_shortener/35bsZ6sJQ/redirect/` -> `/estabadesu/ilmstbltitiai/`.
- Both normal landing pages returned 200; both BoardResource calls returned 403 in the first probe. That first probe did not yet match app cookie/bootstrap headers. The updated probe does and needs separate evaluation.
- The Persian slug was a definite app-side redirect-validation defect, not an invalid user link.
- Updated bootstrap-matching probe run `49684541636` successfully identified both exact boards. Persian board: id 753579018839395846, 10 pins, zero sections. Second board: id 753579018837966521, 500 pins, five sections: boots 16, henna 6, face 14, hair 21, nails 64. Normal public cookies and the actual served app version were sufficient for metadata/section listing; no login or challenge workaround was used.
- Full-pagination probe run `49684740609` enumerated all 10 unique pins of the Persian board in one BoardFeed page; six entries had a served image rendition of at least one megapixel. This is enumeration/dimension evidence, not transferred-file validation.
- The exact 500-pin board still returned HTTP 403 at BoardFeed. Its metadata and five section identities are verified, but its full collection enumeration, section pin pagination and media quality remain unproven. The probe stops on refusal.
- Strict device run `49784746730` produced no Pinterest-specific failure in the available safe annotations while exercising its live Pinterest cases, including the 47+-item Blue-board transfer/decode/ZIP gate. The overall device jobs failed on other gates; absence of a Pinterest failure annotation is not promoted to a standalone acceptance report. It does NOT resolve the separate exact 500-pin BoardFeed 403.

## Verification performed

- Local Python tooling: 29 tests passed.
- Source `765ea36`: 329 Kotlin unit tests ran, 328 passed. One failure was the incomplete-board diagnostic losing its page-count field. The implementation restored that field without weakening the assertion.
- Source `3cce14d`, run `49682849260`: unit-test job, arm64 debug APK build, native audit step, and instrumented APK build succeeded. Native audit step success alone is NOT proof that all third-party libraries support 16 KB pages.
- Both API 29 and API 33 strict device jobs FAILED. Annotations show live YouTube failures (verification on API 29, rate limit on API 33) and the required real post-list/cover-decode gate failed or was missing. These are not waived or replaced with fixture success.
- Artifact retrieval through `gh run download` failed with network EOF; no downloaded visual screenshot validation is claimed.
- Source `a54ea5a` adds independent section-cursor and missing-advertised-section regression coverage. Run `b58ceee` PR run `49684756083` passed unit/build and both ordinary API 29/API 33 device jobs; this is not strict live acceptance.
- Branch tip `75be715`: run `49782799888` passed unit/build and API 29 device smoke, but API 33 device smoke failed in `BatchScreenshotLayoutTest.onePostPerTileThreeColumnsAndIndependentOpenSelectThumbnail` with “No compose hierarchies found” at the fixture-thumbnail click; the root cause remains unresolved. Run `49782815263` repeated the same API 33 failure while API 29 passed.
- Commit `82f36c7`, run `49786576620`: unit/build passed; both API 29 and API 33 reached the collaborator detail assertion and failed because `assertTextContains` did not match the actually rendered `Collaborators: @collab.account` string. No other test failure appeared in safe annotations. Commit `e4a6184` changes this to an exact rendered-string assertion; `49788155982` passed unit/build and both API 29/API 33 device smoke jobs. Gate-diagnostics commit `00b9e1d` then passed unit/build and ordinary API 29/API 33 smoke in `49798702330`; live gates were disabled, so this is not strict acceptance.
- Combined live run `49784746730` completed unit/build successfully, but both device jobs failed with two YouTube metadata refusals (`youtube-verification`) and the required real post-list/cover gate missing/skipped/failed. Strict rerun `49789847032` included Reels and full-track music probes, but both device jobs had the same YouTube refusals and profile gate failure; the earlier checker did not report later gates. Updated strict run `49792068655` succeeded at unit/build after a transient Maven Central HTTP 429 interrupted its first attempt. Both API 29 and API 33 device jobs then failed. The new all-gates checker established bounded SoundCloud/Deezer discovery and six Pinterest cases passed, but full-track SoundCloud failed (`external-extractor-or-access`); YouTube public samples failed (`rate-limit` on API 29, `youtube-verification` on API 33). The real-profile post/cover, Apple search, independent Reels, and reported-Nazanin cases were not accepted (checker reported each required testcase missing/skipped/failed; current output does not distinguish these states). The checker now names each required gate and reports a safe XML missing/skipped/failure reason on future runs; this diagnostic-only change does not alter acceptance criteria. APK audit remains ELF=257 with five 64-bit PT_LOAD alignment failures (129,773,791-byte APK), so 16 KB compatibility is unproven. Ordinary CI is NOT equivalent to strict external/profile live acceptance.

## Still unfinished / acceptance gates

- Home music mode is now implemented with provider filters, parallel bounded SoundCloud/Deezer discovery, SoundCloud extractor search, and Spotify's explicit authorization-required state. In live run `49784746730` (`live_external=true`), there was no music-discovery failure in the available device annotations; this test covers SoundCloud and Deezer result discovery only, not transfer or full-track quality. The Deezer API's 30-second preview is never enqueued as a full track; SoundCloud selection proceeds through normal source-quality validation and download guards. A strict SoundCloud transfer test now requires an original/lossless or >=320 kbps source, decoded duration >30 seconds and embedded title/artist/artwork readback. It ran in `49789847032`, but the old aggregate checker stopped at the earlier profile gate and did not report its case result; the follow-up checker will surface it explicitly. No preview or metadata result is called a full download.
- Exact Instagram search success and Cadillac Reels live success remain unproven. A constrained public exact-username HTML identity fallback now runs only after a public search operation is refused; fuzzy results, account-cookie borrowing and refetch loops are explicitly excluded. In live run `49784746730`, the required public posts/cover gate was reported missing, skipped or failed; no Apple search or real post/cover success is claimed. An independent public Reels+cover live test and dotted-handle fallback regression are in commit `82f36c7`; CI run `49788155982` passed unit/build and both ordinary device APIs. Its live result ran under `49789847032`, but was not separately reported by the old checker.
- Exact story native text/mentions/collaboration display and exact full Pinterest board/section/high-quality media validation remain open. The 500-pin board's metadata/sections work, but its BoardFeed 403 still blocks enumeration.
- Meteor progress is implemented and unit-tested; no physical-device screenshot review of glass, Highlights readability, meteor rendering or all overlap states has been accepted.
- Existing Saved custom-folder/login, highest-quality YouTube actual transfer, following selection/details, grouped ZIP/dedup/archive and refresh-policy acceptance backlog remains open. Strict device gate previously failed on live YouTube refusal and real posts/cover requirements; ordinary CI is not a substitute.

## Protocol references inspected

- `instaloader/instaloader`, `instaloader/structures.py:get_reels` and `nodeiterator.py:_query_doc_id`: Reels page size, variables, connection and non-web-api transport. No change to working Posts pagination was needed.
- `bstoilov/py3-pinterest`, `py3pin/Pinterest.py:get_board_sections/get_section_pins`: independent BoardSections and BoardSectionPins resources and bookmarks.
- `yt-dlp/yt-dlp`, `yt_dlp/extractor/pinterest.py`: BoardResource identity and BoardFeed pagination.
- `QWEA0/Liquid-Glass-Android` and `styropyr0/PrismalAGSL` READMEs: backdrop refraction, surface-normal edge highlights and graceful fallback. These are third-party descriptions, not direct Apple documentation or proof of optical parity.
- `yt-dlp/yt-dlp`, `yt_dlp/extractor/soundcloud.py`: actual `scsearch` extractor; originals restricted by downloadable/download allowance, and bitrate varies by served format. No fabricated 320 kbps guarantee.
