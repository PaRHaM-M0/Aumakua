# Feedback implementation: evidence, decisions and limits

## Sources actually inspected

- yt-dlp Instagram extractor, commit `c404ebb1d95c121005dccef65b551abe3b785cca`:
  https://github.com/yt-dlp/yt-dlp/blob/c404ebb1d95c121005dccef65b551abe3b785cca/yt_dlp/extractor/instagram.py
  - Logged-out `/api/graphql`, `PolarisLoggedOutDesktopWWWPostRootContentQuery`, doc ID
    `27130156389949648`, `media_id`, LSD/CSRF anonymous cookies, and `xig_polaris_media.if_not_gated_logged_out`.
  - Important limitation: upstream uses browser impersonation; OkHttp does not promise equivalent TLS fingerprints.
- instagrapi, commit `1cfc2879f9a65214ace9769b808fe3dbc7b8adbc`:
  - https://github.com/subzeroid/instagrapi/blob/1cfc2879f9a65214ace9769b808fe3dbc7b8adbc/instagrapi/mixins/collection.py
  - https://github.com/subzeroid/instagrapi/blob/1cfc2879f9a65214ace9769b808fe3dbc7b8adbc/instagrapi/mixins/note.py
  - https://github.com/subzeroid/instagrapi/blob/1cfc2879f9a65214ace9769b808fe3dbc7b8adbc/instagrapi/mixins/graphql.py
  - Confirms collection pagination, the private GraphQL Notes inbox tray query, note authors and audience restrictions.
- instagram_private_api collection endpoints:
  https://github.com/ping/instagram_private_api/blob/master/instagram_private_api/endpoints/collections.py
  - Independently confirms `collections/list/`, `feed/collection/{id}/`, and the `items[].media` wrapper.
- Android glass implementation alternatives inspected at repository-discovery level only:
  https://github.com/QWEA0/Liquid-Glass-Android
  https://github.com/Mortd3kay/liquid-glass-android
  - Rejected as new runtime dependencies: the existing Compose graphics layer and Android RenderEffect/RuntimeShader can sample the actual screen backdrop without adding an unrelated UI framework or external dependency.

These are third-party, unofficial API implementations, not guarantees from Instagram. No claim about Snapgram's internal architecture or uptime is made; its service was not used as a proxy and receives no links or session data.

## Implemented choices

- Public direct links: post HTML + modern JSON scripts, embed HTML, then logged-out Relay request. Ordinary "Login" links are not treated as proof of a login wall. A generic login-page image or a reel poster is not a successful video download. Stored session fallback remains optional, after public attempts.
- Home: username/profile-link browsing, post/reel list, story/highlight selection, ZIP/separate output, and signed-in saved collections including All saved. Pagination has no application count cap.
- ZIP: numbered post media and UTF-8 text captions, slide sub-numbers, empty caption files and matching manifests. Payload files remove both WorkManager Data and Room CursorWindow size bottlenecks for task metadata. Physical RAM/storage and Instagram availability remain finite.
- Monitor: preview before opting in; editable per-page selections for avatar, biography, all bio links, username, privacy, stories, posts/reels, highlights (including changed content/title/cover and removal), authorized new Notes. Stable numeric profile ID is retained to follow renames. First successful check is a non-notifying baseline; selected endpoint failures do not become empty successful baselines.
- Notes decision UPDATED after further research: an actual inbox-tray query was found in current instagrapi. The checkbox now invokes it, scoped to Notes visible to the signed-in account; it does not discover Notes outside their permitted audience.
- White/wine palette is independent of wallpaper. Barlow Latin and Vazirmatn Persian are merged at build-asset generation time so mixed-script text does not accidentally select a same-weight font and lose the intended Persian shaping/font. Script and both OFL licenses are included; derivative family is named Aumakua Text.
- Liquid Glass is selectable in Appearance. Android 13+ capsule samples the actual screen graphics layer and uses blur, edge refraction/chromatic dispersion, translucency and highlights; Android 12 uses blur; Android 10–11 use translucent fallback. This is an Android implementation inspired by the requested design, not Apple's proprietary compositor or a pixel-identical iOS component.
- Adaptive logo is a vector rendition of the AI-selected dark red mark, on an edge-to-edge white layer. There is no embedded outer white margin or nested rounded tile; the launcher supplies the final mask.
- Shared/opened links navigate directly even if Home was not visible. Android VIEW handling is added without falsely claiming verified ownership of Instagram's domains. Instagram controls its internal share targets; on Android, the user may pin the app in the system share sheet or configure supported-link defaults. Clipboard input remains an alternative.
- Input strips query parameters/fragments and trailing slash (including the exact supplied reel example).

## Trial reels

A known Trial reel link or a reel available in the signed-in account's saved collection can be attempted through the same resolver. It is not necessarily visible on the profile grid. There is no verified supported way here to enumerate every Trial reel from a username, and this feature does not claim to do so. The YouTube-unlisted comparison is a useful analogy, not an assertion that Instagram uses the same access model. Deleted, expired, audience-restricted or gated content remains subject to Instagram's controls.

## Validation boundaries

- JVM regression coverage: current/legacy public JSON fixtures, wrong-post rejection, reel-poster rejection, selected profile changes, first baseline, authorized Notes parsing, no Notes deletion alert, cursor validation, ZIP >12 posts with empty captions, mixed-slide numbering, multi-megabyte payload references, tracking removal/profile inputs.
- CI builds the Android app. Device smoke tests were added for API 29 and 33: real activity startup in light/glass/dark, captured screenshots, and opening a migrated v1 database through Room v2 with existing monitor data. Consult the actual Actions run for results; merely adding tests is not evidence they passed.
- This sandbox cannot reach Instagram. No live no-login download, authenticated collection/Notes access, private-account permissions, or real Instagram share-sheet placement has been tested here. A session cookie from the official login WebView may be insufficient for a private API that expects mobile authorization; those endpoints must surface real errors, not fabricated success.
