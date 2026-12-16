# Phone-feedback 3.2 implementation checkpoint — not acceptance

## Source and version

- Version: `3.2.0-beta.1`, version code 39.
- Runtime changes verified at source `3cce14d`; subsequent source `a54ea5a` adds one section-pagination unit test and improves the diagnostic probe, not runtime behavior.
- This is not a release-completion report. No new APK is presented as accepted.

## Implemented so far

- Batch extracts supported URLs from prose, emoji and Markdown, canonicalizes and deduplicates, and displays an ordered list. Regression cases cover the three reported Reels and share-query removal.
- Shared category-aware Favorites dialog uses circular avatars; Monitor and Analytics use it. Analytics displays three-column ranked posts with likes and opens post previews.
- Posts label is literal Posts; Reels remains separate. Bottom navigation has no selected capsule/halo; labels remain neutral and the icon gets active tint.
- External preview error/reload, RSS controls and shared-caption content are each wrapped in a single layout root to prevent LazyGrid sibling overlap.
- Storage explanation collapses. About and Updates are combined at the end of Settings. Calendar labels are Jalali / جلالی.
- Thumbnail progress border is thicker, with five-second completion hold and 1.5-second fade. A new meteor/glow implementation is NOT complete.
- Glass shader uses restrained normal-based rim lighting and cooler, less opaque tint; physical-device visual acceptance is still outstanding.
- Reels uses the reviewed independent `/graphql/query` contract, initial `data.page_size=12`, and continuation pagination. Browser account transport is adjusted for this Reels operation only. Posts transport is unchanged. Live Cadillac Reels success has NOT been demonstrated.
- Native StoryNavigation structured text now passes through `StoryText.from` instead of being discarded. This does NOT establish recovery of all text/collaboration metadata in the exact reported story.
- Pinterest recognizes Unicode board slugs, bootstraps normal public board cookies/frontend version, enumerates BoardSections and BoardSectionPins with independent cursors, annotates sections, and deduplicates shared pin identities. RSS remains explicitly partial.

## Exact Pinterest diagnostic evidence

Run `49681743301`, public-diagnostics job `153032598955`:

- `66SqBdVxY` -> `api.pinterest.com/url_shortener/66SqBdVxY/redirect/` -> `/estabadesu/من-نمد/`.
- `35bsZ6sJQ` -> `api.pinterest.com/url_shortener/35bsZ6sJQ/redirect/` -> `/estabadesu/ilmstbltitiai/`.
- Both normal landing pages returned 200; both BoardResource calls returned 403 in the first probe. That first probe did not yet match app cookie/bootstrap headers. The updated probe does and needs separate evaluation.
- The Persian slug was a definite app-side redirect-validation defect, not an invalid user link.
- Updated bootstrap-matching probe run `49684541636` successfully identified both exact boards. Persian board: id 753579018839395846, 10 pins, zero sections. Second board: id 753579018837966521, 500 pins, five sections: boots 16, henna 6, face 14, hair 21, nails 64. Normal public cookies and the actual served app version were sufficient for metadata/section listing; no login or challenge workaround was used.
- Full-pagination probe run `49684740609` enumerated all 10 unique pins of the Persian board in one BoardFeed page; six entries had a served image rendition of at least one megapixel. This is enumeration/dimension evidence, not transferred-file validation.
- The 500-pin board still returned HTTP 403 at BoardFeed. Its metadata and five section identities are verified, but full collection enumeration, section pin pagination and media quality remain unproven. The probe stops on refusal; diagnostic job success is not provider acceptance.

## Verification performed

- Local Python tooling: 29 tests passed.
- Source `765ea36`: 329 Kotlin unit tests ran, 328 passed. One failure was the incomplete-board diagnostic losing its page-count field. The implementation restored that field without weakening the assertion.
- Source `3cce14d`, run `49682849260`: unit-test job, arm64 debug APK build, native audit step, and instrumented APK build succeeded. Native audit step success alone is NOT proof that all third-party libraries support 16 KB pages.
- Both API 29 and API 33 strict device jobs FAILED. Annotations show live YouTube failures (verification on API 29, rate limit on API 33) and the required real post-list/cover-decode gate failed or was missing. These are not waived or replaced with fixture success.
- Artifact retrieval through `gh run download` failed with network EOF; no downloaded visual screenshot validation is claimed.
- Source `a54ea5a` adds independent section-cursor and missing-advertised-section regression coverage. Run `49684545782` is the follow-up ordinary CI; run `49684541636` is the updated exact-link diagnostic. Both `a54ea5a` run `49684545782` and `b58ceee` PR run `49684756083` subsequently passed the unit/build jobs. Their device jobs were still in progress at this documentation checkpoint. Ordinary CI is NOT equivalent to strict external/profile live acceptance.

## Still unfinished

- Actual Instagram search success, Cadillac Reels success, exact story native text/mentions/collaboration display, and exact full Pinterest boards/sections/high-quality media validation.
- Home music toggle/results experience and real search for SoundCloud/Deezer/Spotify. Full-track downloads and SoundCloud bitrate/tags/artwork/lyrics acceptance remain unproven. No preview or metadata result is called a full download.
- Physical-device glass, Highlights readability, meteor progress, and comprehensive overlap visual validation.
- Existing Saved custom-folder/login, highest-quality YouTube actual transfer, following selection/details, grouped ZIP/dedup/archive and refresh-policy acceptance backlog remains open.

## Protocol references inspected

- `instaloader/instaloader`, `instaloader/structures.py:get_reels` and `nodeiterator.py:_query_doc_id`: Reels page size, variables, connection and non-web-api transport. No change to working Posts pagination was needed.
- `bstoilov/py3-pinterest`, `py3pin/Pinterest.py:get_board_sections/get_section_pins`: independent BoardSections and BoardSectionPins resources and bookmarks.
- `yt-dlp/yt-dlp`, `yt_dlp/extractor/pinterest.py`: BoardResource identity and BoardFeed pagination.
- `QWEA0/Liquid-Glass-Android` and `styropyr0/PrismalAGSL` READMEs: backdrop refraction, surface-normal edge highlights and graceful fallback. These are third-party descriptions, not direct Apple documentation or proof of optical parity.
- `yt-dlp/yt-dlp`, `yt_dlp/extractor/soundcloud.py`: actual `scsearch` extractor; originals restricted by downloadable/download allowance, and bitrate varies by served format. No fabricated 320 kbps guarantee.
