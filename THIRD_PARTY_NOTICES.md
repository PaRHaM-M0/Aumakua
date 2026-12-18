# Aumakua licensing and media-engine provenance

The current combined application is distributed under **GPL-3.0-only** (see LICENSE), following the repository owner's explicit approval of GPL Android-wrapper integration. Earlier MIT-licensed Aumakua revisions retain their existing permissions; this change does not revoke rights already granted. Third-party components retain their own copyrights and licenses. A dependency author is not thereby an Aumakua project contributor.

## Locked media components

| Component | Input | License / source |
|---|---|---|
| youtubedl-android library + ffmpeg | Maven `io.github.junkfood02.youtubedl-android:{library,ffmpeg}:0.18.1` | GPLv3 wrapper, https://github.com/yausername/youtubedl-android/tree/d725d5c9a18c3a99a13ee0308bf78275dc310760 (tag 0.18.1) |
| yt-dlp | PyPI wheel 2026.12.12, exact URL/hash in tools/media-engine.lock.json | Unlicense, licenses/yt-dlp-Unlicense.txt; https://github.com/yt-dlp/yt-dlp/tree/c404ebb1d95c121005dccef65b551abe3b785cca |
| yt-dlp-ejs | PyPI wheel 0.9.0, exact URL/hash in lock | Unlicense; licenses/yt-dlp-ejs-LICENSE.txt; https://github.com/yt-dlp/ejs ; bundled astring MIT and meriyah ISC retain their notices |
| Streamrip SoundCloud client | Upstream v2.2.0 SoundCloud client modules; URL/hash in tools/streamrip.lock.json; only `client.py` and `soundcloud.py` are packaged | GPL-3.0-only; build copies the upstream license into in-app notices as `streamrip-GPL-3.0.txt`; https://github.com/nathom/streamrip/tree/v2.2.0 |
| Python / QuickJS / FFmpeg and native dependencies | Packaged by Android wrapper 0.18.1, not downloaded at runtime | See upstream native trees, BUILD_PYTHON.md and BUILD_FFMPEG.md at the pinned wrapper source. Python is PSF-licensed; QuickJS MIT; FFmpeg licensing depends on the bundled configuration and linked libraries. |

The inspected x86_64 native Python archive contains Python **3.12**, despite the wrapper README's stale Python 3.8 description. On-device tests must verify the actual Maven artifact, QuickJS and FFmpeg. No aria2 component, cloud token provider, remote plugin or app-side engine updater is enabled. Native libraries are extracted for Android execution; Python/EJS code is bundled at build time using hash-locked wheels, and the SoundCloud-only Streamrip client source is pinned to an upstream archive with SHA-256 verification. Downloaded/generated engine files stay outside Git under app/build.

## Rebuilding

1. Check out the exact Aumakua commit corresponding to the APK, with JDK17 and the documented Android SDK.
2. Run `python3 tools/prepare_media_engine.py`. Inputs are immutable wheel URLs with SHA-256 checks; the deterministic zip contains their package sources, metadata and license files.
3. Run `./gradlew testDebugUnitTest assembleDebug`. Signing credentials are NOT part of the source and must not be published.
4. For the Android wrapper source use the pinned tag above, not a moving branch.

**Public-release gate:** the upstream generic native build notes do not alone establish a complete, reproducible corresponding-source package for every prebuilt native dependency. Before any public release, inventory the actual resolved AAR/native contents, identify their exact upstream revisions/configuration and notices, and make required corresponding source/build inputs available alongside that release. A link to a current upstream homepage is not a substitute. Release remains paused; this integration is under validation, not a declaration that this audit is complete.

## Existing dependencies

OkHttp and Coil: Apache-2.0. AndroidX Compose/Room/WorkManager and related AndroidX libraries: Apache-2.0 (not the Android SDK license). Barlow/Vazirmatn and the bundled font derivative retain SIL OFL notices in licenses/. Jackson: Apache-2.0; Commons IO: Apache-2.0. Exact resolved transitive artifacts must be included in the release inventory.

## Credentials and reviewability

Public source does not make credentials public. Cookies/tokens/signing keys must never enter Git, extraction payloads for other services, logs or ZIP metadata. The external media engine receives public content links and format choices; Streamrip client identifiers are public app metadata, not user credentials. it does not receive the Instagram session. No backend/proxy is used. Existing Instagram session storage and login WebView still need independent security review; open source is not, by itself, a security guarantee.

## Attribution correction

The unrelated GitHub account shown in Contributors was associated with an erroneously used historical author email. `.mailmap` records the correction to PaRHaM-M0. GitHub's contributor graph is generated from default-branch history and cache, and currently still reports that account. It cannot be honestly claimed removed by editing this document. Rewriting the shared default-branch history requires a separately coordinated repository operation; no such rewrite or force-push is performed by this integration. Legitimate dependency copyright notices must not be removed to alter the graph.

## Home wordmark font

Damion Regular, Copyright 2014 The Damion Project Authors, is bundled unmodified under SIL OFL 1.1; see `licenses/Damion-OFL.txt`. Source: `google/fonts` commit `99c71a05dd6b9e1224bd42d3ecef52ad91f72f65`, `ofl/damion/Damion-Regular.ttf`. It is used only for the home-screen application name; the global typography and other labels are unchanged.
