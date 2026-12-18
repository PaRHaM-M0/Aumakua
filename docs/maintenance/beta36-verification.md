# beta36 experimental build verification

## Exact build

- Source: `1c599966cd65f295f7d607533f491eee7f6930d8`.
- CI: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49616413755
- Build/unit/ARM64 packaging/instrumented APK job: `152799548349`, success.
- ARM64 artifact: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49616413755/artifacts/16916831084
- APK: `Aumakua-3.1.0-beta.36-arm64-v8a.apk`.
- App ID `com.aumakua.app.trial.b38`; version `3.1.0-beta.36-debug`, code 38.
- APK bytes: 129607715.
- APK SHA-256: `bbde177b10828267de756fc2c359a529648f921185f855cbe36cdea671b52b93`.
- Signing-certificate SHA-256: `6fa5b86f43b6afee09fa49f27821f30ab39dab065fbf111263627c2c253b0989`.
- These identities come from the build job's APK identity annotation, not a filename assumption.
- Python tooling: 29 tests pass; XML resources parse; whitespace checks pass.

## Important changes since beta35

Compact detail controls/caption copy; actual Material-border progress (no estimated second outline);
compact outside-dismissible story action menu; three-column Following story chooser with short-tap
details/playback and long-press selection; selected media-file counts; native story text/mentions/
hashtags/question/poll/quiz/countdown extraction and caption/archive retention; profile Posts and
Reels independent paging; 100-post load actions; Batch-backed public cover recovery; saved folder
WEB route `/feed/collection/ID/posts/` with cover grid and independent All saved; internal lower-owner
Archive action; category-specific Favorites saved state, follower metadata enrichment; Monitor
favorite grid; analytics results dialog/navigation; Settings GitHub action; one-hour entry/four-hour
periodic/manual-three-per-minute refresh policy; public-first permalink handling with saved login;
modern guest search contract; strict SoundCloud source-quality policy and honest original/320 choices,
metadata/artwork embedding, explicit lyrics and opt-in reviewed inferred lyrics, lossless original FLAC
wrapping, and actual MP3-frame bitrate verification when Android omits bitrate.

## Acceptance limits — not a completed release

- Final device jobs `152802374801` (API33) and `152802374811` (API29) completed.
  Each: **124 tests, 107 passed, 4 failed, 0 errors, 13 skipped**.
  Failures: both YouTube samples `youtube-verification`; public profile feed
  `public-feed-http-401`; real apple search `RateLimited`.
  All other executed cases, including the new native story text/archive conversion
  and Saved-folder web-route/cover fixture, passed. This is fixture proof, not
  signed-in Saved live proof. Full strict workflow conclusion is FAILURE.
  Diagnostics: run `49618486256`, job `152806938616`.
- Reconstructed and inspected actual CI Home light and Settings light screenshots
  from final-device check annotations. These are not screenshots of the Following
  dialog or a live SoundCloud track; do not claim visual proof for those panels.
- Prior exact-source run ee76832: 122 device cases on each API; 3 failures, 13 skips. Two YouTube
  verification refusals and one guest Instagram feed HTTP401 remained. Previous two UI failures
  were fixed and passed there. Superseded/cancelled runs are not current-device acceptance.
- A real `apple` search acceptance case is now enforced independently of the profile-feed test;
  fixture contract success must not be represented as live success.
- User-account Saved/folders/search need real authenticated phone testing. No user's account
  session is present in CI. Correcting the endpoint does not prove successful live retrieval.
- Structured story metadata coverage is not a guarantee that every text drawing layer is served.
- SoundCloud full-track live >=320/original transfer and tag/artwork/lyrics readback are not proven.
  Low-quality streams are refused, not upconverted or mislabeled. Inferred lyrics require opt-in.
- Deezer is not supported: no verified full-track source has been integrated. Metadata/preview
  access alone is not advertised as full-quality support.
- Static native audit still reports 5 64-bit PT_LOAD alignment failures among 257 ELF files.
  This experimental APK is NOT a 16-KB-compatible production-release claim.

See `beta36-phone-feedback.md` for the detailed request/implementation ledger.
