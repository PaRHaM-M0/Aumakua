# Device feedback round 2 — research before implementation (2026-12-11)

## Evidence and boundaries

The user confirms post downloading worked on their device; username profile lookup still demanded login. This is device evidence, not evidence every public endpoint works. Their Settings screenshot shows the fourth quality chip compressed into a tall empty control: a non-wrapping Row gives the final child insufficient width.

### Modern glass, implementation references actually inspected

- Apple HIG Materials https://developer.apple.com/design/human-interface-guidelines/materials : separate functional glass layer; do not glass every content card; regular glass for legibility, clear for rich media. Keep backgrounds neutral.
- https://github.com/Kyant0/AndroidLiquidGlass : README, LiquidBottomTabs example, and `artworks/catalog_app.jpg` downloaded and **visually viewed**. Its catalog demonstrates lens edges, sharp foreground glyphs, and restrained translucency; not evidence our app has its performance characteristics. Apache-2.0. No wholesale dependency/toolchain upgrade just for a visual effect.
- https://github.com/chrisbanes/haze and https://chrisbanes.me/posts/haze-2.0.0/ : source-backed blur and glass, shared capture, explicit performance policy, skip capture without consumers, unchanged-source caching. Published benchmarks describe their samples, not Aumakua. Glass API is experimental.

Decision: retain current neutral design user likes; narrower glass capture only when root navigation is visible and API supports blur; cache drawing work, reduce blur radius and chromatic sampling, keep sharp content, subtler edge. No claim of Apple private compositor or measured real-device speedup without measurements.

### Public profile and maximum returned avatar

- https://github.com/subzeroid/instagrapi/blob/master/instagrapi/mixins/user.py read: www web-profile request plus doc-id search/profile; v2 path injects session when available. Not universal anonymous success.
- Local defect: `prepare(/username/)` fetches HTML but `profile()` discards public structured profile data in it. Extract script JSON/escaped payloads and OpenGraph avatar from the already received page before restricted APIs. Preserve exact counts only, not rounded/locale-formatted marketing descriptions. Unknown privacy must not become permission to fetch media.
- HD fields: `hd_profile_pic_url_info`, measured `hd_profile_pic_versions`, `profile_pic_url_hd`, regular URL. Largest returned measured dimensions first; do not modify signed CDN URL query/crop segments to invent original resolution. No universal guarantee of original 1080px photo. Metadata/available avatar must remain usable if a later feed request fails.

### Multi-service feasibility — consultation only, NOT added

Sources actually read:
- https://github.com/yt-dlp/yt-dlp README (current): FFmpeg/ffprobe for separate A/V merging, yt-dlp-ejs and JS runtime for full YouTube support; optional browser impersonation support. Main source Unlicense, bundled libraries/builds have their own licenses.
- https://github.com/yt-dlp/yt-dlp/blob/master/yt_dlp/extractor/pinterest.py : Pin resource JSON, videos.video_list / story_pin_data, direct formats and HLS, external embeds delegated to their service. A pin isn't necessarily a directly downloadable video.
- https://github.com/yt-dlp/yt-dlp/blob/master/yt_dlp/extractor/tiktok.py : web/app payloads; play/download URLs, codec/bitrate variants; returned download variants can be watermarked. No promise of no-watermark or universal regional access.
- https://github.com/yausername/youtubedl-android : existing Android Python/yt-dlp/FFmpeg wrapper, GPL-3.0. Cannot silently integrate it into an MIT-labelled distribution without resolving licensing obligations and native ABI/size/runtime/update/security requirements.

Recommendation: provider-based resolver with format list; Pinterest pilot first, TikTok next, YouTube after agreeing native runtime and A/V muxing architecture. Keep current Instagram behavior isolated. On-device vs user-owned backend is a product decision (APK size/offline processing vs hosting/privacy/dependency). Only content the user is entitled to save; no DRM/private-access bypass. No live multi-service validation has been performed here.

## Scope decisions

- Gregorian is the default only; do not overwrite an explicitly selected Jalali preference.
- Media/ZIP destinations: Download/Aumakua/<username>/; sanitize path segments, never use arbitrary path traversal. Unknown owner must be explicit rather than misattributed. Multi-owner ZIP requests split by owner, retaining numbered manifest contract within each archive.
- Batch editor: at least 200 pasted Instagram links, no silent truncation; durable per-link tasks, bounded/serial processing, failure of one does not lose the rest. Retries/cancellation use existing task UI. Extra sites require separate approval.
- Root Home is canonical. Remove save/restore of nested download destination under Home; completing preview download clears preview flow before selecting Downloads; Back from other root destinations goes Home, then system exit.
- Attribution: historical commits `Aumakua Builder <aumakua@users.noreply.github.com>` accidentally associate with unrelated account `aumakua`. Current commit identity is owner's configured identity. Add mailmap clarification, do not claim it necessarily removes GitHub historical contributor cache. Rewriting shared main history is not performed in this task/branch.
