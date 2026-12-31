# SoundCloud: strict 256 kbps minimum and genuine 320 kbps sources

## Decision

A filename, an MP3 encoder target, or an advertised `320 kbps` setting is not evidence that the incoming audio source is 320 kbps. The app accepts only a creator-authorized lossless original or a source whose advertised/measured bitrate is at least 256 kbps; 320 kbps and lossless are preferred. It now rejects every sub-256 source, including explicitly requested choices, and the live test no longer downloads a lower-tier candidate as a fallback.

SoundCloud documents standard streaming at up to 160 kbps AAC and Go+ HQ at 256 kbps AAC. It says HQ eligibility depends on the uploaded source; enabling creator downloads serves the uploaded original instead of a streaming transcode. That is the only general route to a genuine 320 kbps MP3 file: the creator must have uploaded a 320 kbps MP3 (or better/lossless) and enabled its download, or provide that source directly under a license/permission that allows saving it. A 320 kbps re-encode of a 160 kbps stream is not accepted.

References:
- [SoundCloud: High Quality Streaming](https://help.soundcloud.com/hc/en-us/articles/360051838074-High-Quality-Streaming)
- [SoundCloud: Upload a Track, EP, or Album](https://help.soundcloud.com/hc/en-us/articles/46021990888219-Upload-a-Track-EP-or-Album-on-SoundCloud)
- [SoundCloud API Terms](https://developers.soundcloud.com/docs/api/terms-of-use)

## Open-source tools inspected

| Tool | What the code/docs actually do | Result for this requirement |
| --- | --- | --- |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Its SoundCloud extractor exposes the creator-enabled original as format ID `download`; ordinary HLS formats are separate. Format listing (`-F`) lets the user inspect the actual sources. | Recommended for a creator-authorized original. Requesting `-f download` is strict: it does not silently substitute a lower stream. A real 320 file is possible only when the uploaded original is actually 320 or better. |
| [imthaghost/scdl](https://github.com/imthaghost/scdl) (MIT) | Source ranks the plain HLS `audio/mpeg` transcoding labelled `hq` above `sq`; its README describes Go+ HQ as 256 kbps. It accepts a SoundCloud OAuth token and forwards it to SoundCloud endpoints. | Evidence that an OSS implementation can obtain the 256 kbps HQ path for an entitled account; it is not a 320 kbps source. Not integrated: it relies on session-token handling/private page hydration rather than an approved integration, and SoundCloud's API terms say Go-only content requires a separate agreement. No DRM/encrypted-stream code from this project is used. |
| [cainky/SoundcloudDownloader](https://github.com/cainky/SoundcloudDownloader) (AGPL-3.0) | Wraps yt-dlp and can convert output to MP3 at 320 kbps. Its README says `best` keeps the input stream, while MP3 output is encoded at a selected target. | A 320 kbps *output file* is not proof of 320 kbps input. Its conversion path is not accepted as a way to upgrade source quality. The repository also documents proxying geo-restrictions; that path is deliberately not used. |
| [r2ality/coil](https://github.com/r2ality/coil) (MIT) | UI around yt-dlp/FFmpeg with selectable output bitrates. | Output encoder setting only; it does not create a higher-quality SoundCloud source. |

A concrete creator-authorized probe was found: TowLive's track [I Won't Be Your Drug Anymore](https://soundcloud.com/towlivemusic/i-wont-be-your-drug-anymore-free-download) is marked CC BY-NC-SA 3.0 and its description links a WAV as a free download. The live test inspected that exact URL, but like the other candidates its SoundCloud formats exposed no native original and no source above 160 kbps. The page's linked WAV may be a valid lossless source, but this environment could not fetch that Google Drive file, so its encoding/bitrate is not independently verified. If the creator's direct WAV remains available, it is the correct source to inspect and decode before use.

**Example of the 320-output mode (not a 320-source mode):** the AGPL project documents `--audio-format mp3`; its source sets FFmpeg's preferred MP3 quality to `320` when an OAuth token is supplied, but also labels the underlying entitled stream as 256 kbps AAC. That produces a 320-kbps MP3 encoding of a 256-kbps source, not newly recovered 320-kbps source audio. Its token workflow is not integrated here. SoundCloud's API terms limit Go-only access to authorized applications with a separate agreement.

For a creator-provided WAV/lossless original that you are allowed to use, a genuine MP3 320 output can be made without starting from a low-bitrate stream:

```sh
ffmpeg -i 'ARTIST_ORIGINAL.wav' -map_metadata 0 -c:a libmp3lame -b:a 320k 'TRACK-320.mp3'
```

This is a lossy encode from the lossless original, not a claim that the SoundCloud stream itself was MP3 320. Verify the source file first and the result with `ffprobe`; never run this on a 160/192-kbps stream and treat the larger bitrate label as recovered quality.

No DRM plugin, geo-block proxy, challenge workaround, hidden endpoint, or copied session token has been added to Aumakua.

## Reproducible method for a track you own or are authorized to download

Install current `yt-dlp` and FFmpeg from their official packages. First inspect formats; this is metadata inspection, not a download:

```sh
yt-dlp --no-config --no-playlist -F 'https://soundcloud.com/ARTIST/TRACK'
```

Only continue if the track exposes an allowed full-length source that meets the threshold. For the artist-enabled original, request that format explicitly so there is no lower-quality fallback:

```sh
yt-dlp --no-config --no-playlist -f download \
  -o '%(title)s.%(ext)s' 'https://soundcloud.com/ARTIST/TRACK'
```

If `download` is unavailable, this command should fail; do not replace it with `best`, `bestaudio`, or a conversion target when a 320/lossless original is required. Inspect the resulting file, not the extension or site label:

```sh
ffprobe -v error -select_streams a:0 \
  -show_entries stream=codec_name,bit_rate,sample_rate,channels \
  -show_entries format=duration -of json 'TRACK_FILE'
```

Accept a measured MP3 source at 320 kbps or higher, or verify a lossless source independently. Compare duration with the full SoundCloud track and decode it fully. An estimated bitrate from file size and duration is only a candidate filter; the downloaded audio must still be inspected. For an original whose bitrate is not reported, file size/duration alone does not prove losslessness or a particular encoding.

## Additional creator-enabled download probe

The SoundCloud page for [Ding Dong Merrily on High — Audiartist.com](https://soundcloud.com/boo-moo-shoo/ding-dong-merrily-on-high-8) explicitly tells listeners to use the track's SoundCloud Download option and identifies a CC BY-NC-SA 3.0 license. This is a better permission-path probe than a stream-only track, but its actual uploaded format/bitrate has **not** been measured. The exact track URL is now included in `MusicSearchLiveTest`; it is only accepted if the normal live path confirms creator-enabled download, transfers the full track, measures at least 256 kbps (or verifies lossless), and passes duration/decode/tag checks. The license is non-commercial/share-alike and must be respected; this is a test sample, not a blanket reuse grant.

## Live probe result (2026-12-18)

The instrumented Android probe checked 50 search results plus the specific CC BY-NC-SA URL above (51 total) on API 29 and API 33. Both runs found **0** eligible originals/lossless sources and **0** sources at or above 256 kbps. Exposed source bitrate counts were 160 kbps for 44 entries, 128 for one, 96 for one, and 0/unreported for two; 48 entries were rejected for quality, and three were extractor refusals. The live test therefore fails by design instead of claiming acceptance or transferring a sub-256 source.

## Aumakua behavior

The SoundCloud UI and transfer path enforce a hard 256 kbps floor. Lossless originals and 320+ sources are selected first; otherwise, the best verified source at or above 256 kbps may be used. Preview formats are excluded. If metadata or the downloaded result cannot prove the minimum, the app refuses the download rather than silently choosing 160/192 kbps or up-encoding it. The live acceptance test now fails unless an authorized full-track candidate meets that bar.


## Third creator-authorized download probe

The exact SoundCloud page for [Chiwaloco — Puentes (Original Mix)](https://soundcloud.com/chiwaloco/006-puentes-320kbps-mp3) identifies it as the creator's own original, says it is being left available as a download, advertises 320 kbps MP3, and lists CC BY-NC-SA 3.0. Those statements make it a useful permission-path probe, not proof of the delivered audio's quality. It has been added as a direct-URL live test candidate; acceptance still requires an uploader-enabled original transfer, measured bitrate of at least 256 kbps or confirmed losslessness, full duration, successful decode, and tags. Non-commercial/share-alike conditions apply.

## Follow-up live run (2026-12-18, CI run 50351943712)

Added the exact Chiwaloco URL above as a third direct-URL probe and reran the manual `live_music=true` workflow on API 29 and API 33. Unit tests and the debug APK build passed. The full-track acceptance test still did not pass: API 29's instrumentation report was explicit — `searched=53`, `metadata_refused=53`, `extractor_refused=3`, `download_disabled=0`, `formats_missing=0`, `source_quality_missing=50`, `quality_originals=0`, `quality_previews=4`, and no missing-media entries. Advertised ABR observations were 44 at 160 kbps, two at 128, two at 96, and two unreported; none met the threshold. Thus no audio file was downloaded and there is no duration/decode/tag result to claim. API 33's job also failed the device regression step, but GitHub did not expose its instrumentation assertion in the check annotation; the downloaded log/artifact endpoint returned EOF. The run is [available here](https://github.com/PaRHaM-M0/Aumakua/actions/runs/50351943712).

This is not evidence that all creators' originals are low quality: the extractor returned zero `download` originals even for candidate pages that describe creator-provided downloads. SoundCloud's official download instructions require a signed-in web session; this workflow intentionally supplies no SoundCloud account/session and does not use a third-party extractor path to circumvent that requirement. The current result is therefore **unverified/incomplete**, not an accepted transfer. A valid completion still needs a creator-authorized file obtained through the official allowed route and independently checked for source quality, full duration, decode, and tags. Do not substitute an up-encoded stream or a credential/DRM workaround.


## Streamrip SoundCloud integration

The app bundles the hash-locked yt-dlp engine and Streamrip v2.2.0's upstream `SoundcloudClient`/base `Client` source. The build fetches Streamrip's pinned GPL-3.0 source archive, verifies its SHA-256, and packages only those SoundCloud client modules with a small Android CPython bridge. Other Streamrip providers, its unrelated crypto/decryption modules, and its HLS stream downloader are not packaged or called. The Streamrip bridge only resolves SoundCloud tracks and offers a transfer when SoundCloud reports `downloadable=true`, `has_downloads_left=true`, streamable policy, and no DRM marker. It requests Streamrip's creator-original download endpoint and preserves the uploaded bytes; it does not invoke the public HLS fallback. HTTPS redirects are restricted to SoundCloud and its `sndcdn.com` media hosts. No account cookie or password is used.

For selection, an uploader-enabled original surfaced by Streamrip is tried first, then its transferred file is measured. If it does not meet 256 kbps, the app discards it and tries the highest known yt-dlp source at or above 256 kbps. A source estimate, filename, or 320 kbps re-encode is not accepted as quality proof. The output is tagged by FFmpeg stream-copy only (no audio re-encode), then goes through the existing audio/duration/decode acceptance path. The app still refuses to publish a file whose actual audio bitrate cannot meet the existing threshold. The app's in-app Legal notices prominently limits use to media users own or are authorized to download/use and warns against unauthorized copying, DRM-protected/encrypted content, removing protection, or circumventing technical restrictions.
