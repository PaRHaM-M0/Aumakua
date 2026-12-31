# beta36 phone-feedback acceptance ledger

This is a work ledger, not a release-complete declaration. Seven annotated phone
screenshots supplied with the request are the visual acceptance references.

## Implemented, awaiting final verification

- Preview/archive: remove the full-width blank copy-caption action band; place
  copy beside the caption. Do not stretch the owner link across the stats row.
  Detail capsules wrap their content in a FlowRow instead of forcing three equal
  wide/tall columns. Preserve touch targets and allow wrapping at large font sizes.
- Thumbnail border progress: align its path with Material's visible capsule,
  accounting for reserved touch-target space rather than tracing the outside
  touch bounds. Phone/visual verification is still required.
- Story long-press: compact dialog, centered actions, faint separators, bottom
  username and accessible Close icon. Dialog outside-tap dismissal remains enabled.
- Archive lower owner action navigates internally; upper engagement owner and
  Open Instagram remain external. External-provider archive owners remain external.
- Favorites: persist selected category through navigation using saveable state;
  rename uncategorized display label to Favorites. Follower sort refreshes missing
  metadata, stops on refusal, displays failures instead of inventing zero counts.
- Monitor favorite picker: three-column avatar grid with bounded dialog height.
- Settings: equal-width Check update and GitHub actions.
- Home story refresh: entry freshness one hour, periodic freshness four hours;
  manual requests separately limited to three per rolling minute. Server refusals
  are not overridden by manual refresh.
- Profile load action: target at least 100 posts, publishing each returned page
  progressively; no truncation/discarding the tail of a server page. Requests ask
  for 100, but server limits may necessitate multiple requests. Bound to 20 pages
  per action and retain partial results on a later error.
- Covers: known public post/reel failures reuse Batch's EmbedResolver, with owner
  and shortcode validation, short success-only cache, two concurrent requests,
  coalesced same-key misses, and explicit retry. Never use public extraction for
  a known-private profile.
- Reels: independent reviewed clips connection, not filtering the posts feed.
  Four profile buttons (Posts/Reels/Stories/Highlights); retain successful posts
  and reels separately with their cursors on tab switches. Source contract:
  Instaloader Profile.get_reels, doc 7845543455542541. Live coverage remains unproven.
- Analytics: retain all scanned post records and expose Show results even when
  optional engagement counts are absent; open results in internal Preview. Empty
  scans explicitly report no returned posts rather than implying a ranking exists.
- YouTube/external preview: put sibling grid-item controls inside Columns, fixing
  overlap of Download all and Separate files/ZIP and the quality-note overlap.
  Single-item requests pass the known selection into durable queue creation,
  avoiding redundant pre-queue extraction for an unselected single item.
- Saved collections: render compact folder grid; retain independently reachable
  All saved when loading collection folders fails. This does NOT claim the
  authenticated upstream folder/feed request itself is fixed.
- Logged-in public permalinks: Batch and Preview now share PostResolution. A saved
  login/public-account opt-in no longer bypasses a working public embed request.
  Rate limits/challenges never trigger an extra account fallback. Generic errors
  no longer automatically expand the private-owner form or advertise private
  access as a cure for network failures.

## SoundCloud implementation and limits

- Recognize explicit soundcloud.com track links; playlists/profile links and
  shortened on.soundcloud.com links are not yet supported.
- Enable the existing yt-dlp SoundCloud extractor, parse original and >=320 kbps
  source choices, reject preview/DRM/known low-bitrate formats. No conversion from
  128/256 to fake 320, and no silent lower-quality fallback.
- Prefer original lossless or eligible original audio; unknown original bitrate
  requires output verification. Explicit bitrate choices are shown when returned.
- Request native metadata and artwork embedding, preferring the returned original
  artwork rendition without changing its file extension.
- Automatically embed lyrics only from an explicitly labelled Lyrics / متن آهنگ
  block in source description. Generic Behind the track / Info prose is NOT
  automatically called lyrics. Heuristic candidate review/editing is still pending.
- Validate real audio tracks and >=320 kbps/lossless before publication; unverified
  output fails closed. Audio export MIME types added. Actual source download,
  metadata/lyrics/artwork readback and phone compatibility still need live/device
  proof. Do not advertise this as fully validated SoundCloud support yet.

## Still open / not falsely marked fixed

1. Reproduce and fix real account search failure, including distinguishing a
   missing viewer-verification endpoint from a nonexistent searched account.
2. Real authenticated saved posts AND custom collections listing on the phone;
   folder layout and independent All saved access are not live-data proof.
3. Real independent Reels feed and cover recovery on affected sample pages.
4. YouTube phone retry/480p/latency regressions, plus the existing CI verification
   refusals. Queue/layout fixes alone do not establish successful media transfer.
5. SoundCloud live >=320/original transfer and embedded tag/lyrics/artwork readback;
   lyrics candidate review for unlabelled Info/Behind the track text.
6. Compare annotated screenshots with rendered output, including dynamic font size,
   narrow displays, capsule border progress, Favorites back/category/grid position.
7. Existing full Pinterest grouped-ZIP/dedup and archive-caption gates must remain.
8. Native 16-KB release blockers from earlier verification still apply.

## Verification

- Python tooling: 29 tests passed locally.
- Resource XML parsing and git diff whitespace checks passed locally.
- New JVM tests cover public-first resolution, cover cache identity/TTL/refusals,
  SoundCloud quality rejection, lyrics boundaries and artwork selection.
- Account device fixture extended to the independent Reels connection.
- Strict final-source CI dispatched: 49604576086, source 866e752. Pending at writing.
- Earlier 49603867068 caught a Kotlin when-branch trailing comma; corrected in
  72f49eb. Superseded runs are not acceptance evidence.

No final release is authorized by this ledger.

## Additional Following-story screenshot

- Replace the horizontal, tall story strip with a three-column square-card grid
  in a wider responsive dialog with 12-dp content margins and bounded height.
- Footer uses physical left-to-right placement: username left, Download all /
  Download selected center, accessible Close icon right. Outside dismissal remains.
- Short tap always opens the selected story's locally resolved detail view. Long
  press toggles selection; checkboxes appear in selection mode. Selection persists
  when returning from detail view. Download selected queues exactly those stories.
- Details reuse the existing DetailsContent and thumbnail downloader. A video may
  be played in an embedded platform VideoView after an explicit play tap, released
  on dismissal. Opening details neither refetches a story nor sends a seen marker.
- Preserve actual provider caption and text-sticker strings in StoryItem/PostInfo.
  Caption copy and download archive metadata therefore retain supplied text.
- Text burned into image/video pixels without textual metadata is NOT claimed to
  be recognized: multilingual OCR remains a separate unimplemented requirement.
- Deezer: no direct full-track 320 downloader has been added or falsely advertised.
  Optional support still needs a verified permitted full-track source; metadata
  or 30-second previews must not be passed off as the requested full-quality song.

## Continuation after final correction

- Native mention/hashtag fields reviewed against instagrapi extract_story_v1;
  reel_mentions[].user.username and story_hashtags[].hashtag.name now contribute
  to caption text. Ordinary Instagram-authored text needs further schema coverage;
  do not substitute OCR or pretend all sticker structures are already covered.
- Manual selections now show their selected item count in Preview, Batch,
  external preview, Following stories, Browser and Monitor download controls.
- Detail profile/link capsules reduced to a 32-dp visual minimum; main download
  and ZIP / Separate files control dimensions were not changed.
- 866e752 built successfully; devices failed (API33:5 failures, API29:6).
  Two failures concern obsolete UI expectations: monitor favorite label omitted
  @, and details test demanded equal-row/old copy alignment despite the requested
  wrapping/adjacent-caption layout. Restore @ labels; replace obsolete geometry
  assertions with pairwise no-overlap and container-boundary checks, not deletion
  of the test. YouTube verification and Instagram rate-limit failures remain open.
- Viewer-verification 404/405 no longer claims that the user's searched content
  does not exist. This improves error attribution but is not a complete search fix.

## Latest source verification and investigated fixes

- ee76832 device gate: both API29 and API33 ran 122 tests, 3 failures,
  13 skips. The two previous UI regressions now pass; remaining failures are
  two YouTube verification refusals plus a guest Instagram feed HTTP401.
  Diagnostic run 49612818111/job152786526395 preserves exact-case annotations.
- 8b66e0b: Android/unit/ARM64 packaging and instrumented APK compilation passed
  (49613201958/job152787903375). This includes modern guest search fixture,
  actual-border progress brush and conservative reviewable lyric candidates.
- Caption research: reviewed gallery-dl instagram.py _extract_tagged_users and
  ig-helper storyTaggedProfiles.js for modern bloks_sticker.sticker_data.ig_mention.
  Reviewed InstagramKit explore/api-v1-feed-reels_media.json for native question,
  poll, quiz, countdown fields. Added targeted extraction and tests, not recursive
  arbitrary text scraping. This is not a guarantee that every story's plain text
  drawing layer is served as structured text.
- SoundCloud: reviewable likely-lyrics candidate from compact multiline Info;
  opt-in persisted through task payload, disabled by default. Explicit labelled
  lyrics remain eligible automatically. WAV/AIFF original samples may be wrapped
  losslessly as FLAC for reliable artwork/tag support; never lossy upconversion.
  Strict MP3 frame bitrate check is fallback only when Android omits KEY_BIT_RATE;
  artwork filesize is never used as evidence of audio quality.
- Category-specific saveable grid state and true media-file selection counts
  (including carousel slides) added for Browser/Monitor.
- Saved folder investigation: OpenCLI clis/instagram/saved.js uses the WEB
  /api/v1/feed/collection/ID/posts/ route, whereas instagrapi's MOBILE route omits
  posts/. Keep native route unchanged, correct browser route and strict allowlist,
  and update fixtures to reject the previously wrong browser URL. This still needs
  a real account/phone test; public CI has no user's saved-account session.
- SoundCloud layout: square artwork, artist/album, quality choices, separate
  expandable About this track instead of a long description above cover artwork.
- Deezer research: bundled yt-dlp has no deezer.py extractor. No full-track source
  or >=320 transfer has been proven, so Deezer is not advertised as supported.


## Final experimental artifact (not full acceptance)

- Final app source 1c599966cd65f295f7d607533f491eee7f6930d8, beta36/code38.
- Final strict run 49616413755: build/unit/ARM64 packaging and instrumented APK
  compilation succeeded. Both device APIs:124 cases,107 pass,4 fail,13 skipped.
  Remaining failures:two YouTube verification refusals, guest feed401, apple429.
- Saved folders now also preserve provider cover_media / cover_media_list image,
  use actual Material folder/bookmarks icons, and avoid duplicate All saved.
- APK artifact16916831084; SHA256 and exact identities are in beta36-verification.md.
- No green full release, no claim of live account Saved success, no proven live
  SoundCloud full-quality/tag/artwork readback, and no Deezer support.
