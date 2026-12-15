# beta32 verification record

## Scope

- Batch previews use three columns of **posts**, not one tile per carousel slide.
  Each post has a cover, carousel indicator, owner, input-link ordinal and
  independent thumbnail action. Opening a card shows its post details.
- Batch bundles stage Instagram and external media before publishing one ZIP.
  Profile archives also publish one ZIP; ZIP is the default, with a shared
  separate-files opt-out. A profile archive is not split at a fixed post count.
- ZIP media entries are deduplicated by SHA-256 bytes. Multiple manifest items
  can reference the same canonical file without losing their post metadata.
- Preview grid height follows its actual square tiles. Engagement and clickable
  Instagram owner follow the grid; caption copying is above thumbnail download.
- Archive cards open stored details immediately and attempt a metadata refresh.

## Executed verification

- `python3 -m unittest discover -s tools -p 'test_*.py'`: 29 passed locally.
- Actions run `49455169481`, source `134f587`: unit tests and APK build passed;
  API 29 device suite passed. API 33 reported 120 tests and one failure in the
  new batch layout test (no Compose hierarchy), not in ZIP publication.
- Both device runs exercised the offline mixed-provider ZIP publication test:
  actual Room task and MediaStore output, two Instagram-owner PNGs plus a
  Pinterest duplicate, one ZIP URI, two distinct image entries and three
  manifest posts. These are fixtures, **not live provider download proof**.
- The new standalone Compose tests were moved off MainActivity to avoid its
  notification-permission lifecycle. Visual inspection additionally found
  batch header children overlaid inside a single grid item. They now live in
  a Column, with a production-screen non-overlap assertion.
- Corrected source `2ea2cc9`: run `49456329480` passed the unit-test/APK
  build and device smoke jobs on **both API 29 and API 33**, including the
  independent batch-card controls, compact 12-slide preview geometry, and
  mixed-provider single-ZIP publication test. Live-provider tests were not
  enabled in this offline regression run.
- The corrected API 33 batch screenshot was inspected: editor, link count and
  preview button now occupy separate rows with no overlap.
- APK artifact: `16839954927`,
  `Aumakua-3.1.0-beta.32-arm64-v8a-apk` (source `2ea2cc9`).
  This is an experimental build, not an all-requirements-complete release.

## Live-provider investigation — still unresolved

Run `49455537146` used yt-dlp `2026.12.12` with its supported `android_vr`
client for the reported YouTube Short `AVgcB5JUAAA`. A real transfer followed
by ffprobe track validation was required, not just metadata extraction.
The service required verification before a transfer; the probe stopped and
reported `unavailable-stopped / verification`. No production client change
was justified by this failed probe. No cookies, proxies or token services
were used.

The previously recorded Instagram rate limits, Pinterest live refusals and
YouTube verification failures are not resolved by the offline ZIP/UI changes.
Real profile-cover coverage and 16 KB device compatibility are also not proven.
The static APK native audit found five alignment failures in the initial
beta32 artifact. This version must not be represented as satisfying all
outstanding live-access or native compatibility acceptance criteria.
