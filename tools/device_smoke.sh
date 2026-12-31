#!/usr/bin/env bash
# One shell invocation: emulator-runner otherwise executes each script line separately.
set -uo pipefail
mkdir -p device-smoke
args=()
app_id=com.aumakua.app.debug
if [ "${ISOLATED_TRIAL:-false}" = "true" ]; then
  version_code=$(sed -n 's/^VERSION_CODE=//p' gradle.properties)
  if ! [[ "$version_code" =~ ^[0-9]+$ ]]; then echo "Invalid trial version code" >&2; exit 1; fi
  app_id="com.aumakua.app.trial.b$version_code"
  args+=("-PisolatedTrial=true")
fi
if [ "${LIVE_PROFILE_POSTS:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.liveProfilePosts=true"); fi
if [ "${LIVE_REPORTED:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.liveReported=true"); fi
if [ "${LIVE_ANONYMOUS:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.liveAnonymous=true"); fi
if [ "${LIVE_LOGIN_FORM:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.liveLoginForm=true"); fi
if [ "${LIVE_PUBLIC:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.livePublic=true"); fi
if [ "${LIVE_EXTERNAL:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.liveExternal=true"); fi
if [ "${LIVE_MUSIC:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.liveMusic=true"); fi
if [ "${LIVE_MUSIC_METADATA:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.liveMusicMetadata=true"); fi
if [ "${LIVE_YOUTUBE:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.liveYoutube=true"); fi
if [ "${LIVE_PINTEREST_ENUMERATION:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.livePinterestEnumeration=true"); fi
if [ "${LIVE_PINTEREST_TRANSFER:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.livePinterestTransfer=true"); fi
if [ "${LIVE_PINTEREST_PHOTOS:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.livePinterestPhotos=true"); fi
if [ "${LIVE_PINTEREST_ARCHIVE:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.livePinterestArchive=true"); fi
echo "::notice title=Live acceptance inputs::profile_posts=${LIVE_PROFILE_POSTS:-false} reported=${LIVE_REPORTED:-false} anonymous=${LIVE_ANONYMOUS:-false} public=${LIVE_PUBLIC:-false} external=${LIVE_EXTERNAL:-false} music=${LIVE_MUSIC:-false} music_metadata=${LIVE_MUSIC_METADATA:-false} youtube=${LIVE_YOUTUBE:-false} pinterest_enumeration=${LIVE_PINTEREST_ENUMERATION:-false} pinterest_transfer=${LIVE_PINTEREST_TRANSFER:-false} pinterest_photos=${LIVE_PINTEREST_PHOTOS:-false} pinterest_archive=${LIVE_PINTEREST_ARCHIVE:-false} music_metadata=${LIVE_MUSIC_METADATA:-false} login_form=${LIVE_LOGIN_FORM:-false}"
if [ -n "${PREBUILT_APKS:-}" ]; then
  app="$PREBUILT_APKS/debug/app-debug.apk"
  tests="$PREBUILT_APKS/androidTest/debug/app-debug-androidTest.apk"
  if ! adb install -r -t "$app" > device-smoke/gradle-device.log 2>&1 ||
     ! adb install -r -t "$tests" >> device-smoke/gradle-device.log 2>&1; then
    result=1
  else
    timeout 720s adb shell am instrument -w -r \
      -e liveProfilePosts "${LIVE_PROFILE_POSTS:-false}" -e liveReported "${LIVE_REPORTED:-false}" -e liveLoginForm "${LIVE_LOGIN_FORM:-false}" -e liveAnonymous "${LIVE_ANONYMOUS:-false}" -e livePublic "${LIVE_PUBLIC:-false}" -e liveExternal "${LIVE_EXTERNAL:-false}" -e liveMusic "${LIVE_MUSIC:-false}" -e liveMusicMetadata "${LIVE_MUSIC_METADATA:-false}" -e liveYoutube "${LIVE_YOUTUBE:-false}" -e livePinterestEnumeration "${LIVE_PINTEREST_ENUMERATION:-false}" -e livePinterestTransfer "${LIVE_PINTEREST_TRANSFER:-false}" -e livePinterestPhotos "${LIVE_PINTEREST_PHOTOS:-false}" -e livePinterestArchive "${LIVE_PINTEREST_ARCHIVE:-false}" \
      "$app_id.test/androidx.test.runner.AndroidJUnitRunner" \
      > device-smoke/instrumentation.log 2>&1
    result=$?
    python3 tools/instrumentation_report.py device-smoke/instrumentation.log \
      app/build/outputs/androidTest-results/prebuilt/TEST-device.xml || result=1
    cat device-smoke/instrumentation.log >> device-smoke/gradle-device.log
    # Repeat the critical offline media/browser/navigation pipeline on the same
    # install. This catches leaked sessions, browser teardown and ordering flakes.
    if [ "$result" -eq 0 ]; then
      critical="com.aumakua.app.StoryHighlightPipelineTest,com.aumakua.app.InstagramBrowserGatewayTest,com.aumakua.app.BrowserRetentionTest,com.aumakua.app.ProfileThumbnailLoadingTest,com.aumakua.app.PreviewDetailsLayoutTest"
      for pass in 1 2; do
        timeout 180s adb shell am instrument -w -r -e class "$critical" \
          "$app_id.test/androidx.test.runner.AndroidJUnitRunner" \
          > "device-smoke/critical-$pass.log" 2>&1 || result=1
        python3 tools/instrumentation_report.py "device-smoke/critical-$pass.log" \
          "app/build/outputs/androidTest-results/prebuilt/TEST-critical-$pass.xml" || result=1
        cat "device-smoke/critical-$pass.log" >> device-smoke/gradle-device.log
        if [ "$result" -ne 0 ]; then break; fi
      done
    fi
  fi
else
  ./gradlew connectedDebugAndroidTest --stacktrace "${args[@]}" > device-smoke/gradle-device.log 2>&1
  result=$?
fi
tail -80 device-smoke/gradle-device.log
adb logcat -d -v brief -s AumakuaStage2:I > device-smoke/stage2-evidence.log 2>/dev/null || true
python3 - <<'PY' || result=1
from pathlib import Path
import os
import re
import xml.etree.ElementTree as ET
reports = list(Path('app/build/outputs/androidTest-results').rglob('TEST-*.xml'))
cases_all = [case for report in reports for case in ET.parse(report).getroot().iter('testcase')]
for line in Path('device-smoke/stage2-evidence.log').read_text(errors='replace').splitlines() if Path('device-smoke/stage2-evidence.log').exists() else []:
    match = re.search(r'AumakuaStage2:\s*(.*)$', line)
    if not match:
        continue
    evidence = match.group(1).strip()
    if (len(evidence) <= 1200 and '://' not in evidence and '?' not in evidence and '@' not in evidence
            and re.fullmatch(r'[A-Za-z0-9 _=;,:./_-]+', evidence)):
        print('::notice title=Stage 2 live evidence::' + evidence.replace('%', '%25').replace('\r', '').replace('\n', ' '))
for case in cases_all:
    if case.get('name') in {'reportedFiveSectionBoardEnumeratesAndArchivesOrReportsOpaqueMedia',
                            'latestReportedBlueBoardFullMedia', 'pinterestFullAndShortBoardResolveSameCollection',
                            'realSoundCloudTrackTransferProvesFullSourceQualityDurationAndEmbeddedTags',
                            'realDeezerPreviewIsDecodedIfAdvertisedOtherwiseUnavailable',
                            'youtubePublicSampleWithAudioTransfersOrReportsExplicitUpstreamRefusal',
                            'latestReportedShortTransfersOrReportsExplicitUpstreamRefusal',
                            'fiveSectionPinterestBoardEnumerationOnly',
                            'mixedPinterestBoardEnumerationOnly',
                            'mixedPinterestBoardTransfersAndDecodesAllItemsWithoutZip',
                            'phoneReportedImageStoryBoardDownloadsEveryImage',
                            'pinterestFullAndShortBoardResolveSameCollection',
                            'realSearchReturnsSoundCloudAndDeezerTracksAndSpotifyLinkRequiresAuthorization',
                            'realYouTubeMusicLinkReturnsMetadataFromPublicOEmbed',
                            'realPublicProfilesReturnPostsAndEverySampledCoverDecodes',
                            'appleSearchReturnsAnActualAccount',
                            'publicReelsUseIndependentConnectionAndReturnDecodableCover'}:
        outcome = case.findtext('system-out')
        if outcome:
            safe = outcome.replace('%', '%25').replace('\r', '').replace('\n', ' ')
            print(f'::notice title=Live provider outcome::{case.get("name")}: {safe}')
issues = []
def require_pass(classname, name, title, success):
    matches = [case for case in cases_all if case.get('classname') == classname and case.get('name') == name]
    label = title + ': ' + name
    passed = len(matches) == 1 and not any(matches[0].find(tag) is not None for tag in ('failure', 'error', 'skipped'))
    if passed:
        print('::notice title=' + label + '::' + success)
    else:
        if not matches:
            detail = 'Required test case missing from XML report'
        elif len(matches) != 1:
            detail = 'Expected one XML testcase; found ' + str(len(matches))
        else:
            problem = next((matches[0].find(tag) for tag in ('failure', 'error', 'skipped')
                            if matches[0].find(tag) is not None), None)
            detail = 'Required test was skipped' if problem.tag == 'skipped' else (problem.get('message') or 'Required test failed')
        print('::error title=' + label + '::' + detail.replace('%', '%25').replace('\r', '%0D').replace('\n', '%0A'))
        issues.append(label)

if os.environ.get('LIVE_LOGIN_FORM') == 'true':
    require_pass('com.aumakua.app.OfficialLoginFormLiveTest',
        'productionWebViewRendersOfficialUsernameAndPasswordControls', 'Official Android login form',
        'Visible official username and password controls; not account authentication proof')
if os.environ.get('LIVE_PROFILE_POSTS') == 'true':
    require_pass('com.aumakua.app.PublicProfilePostsLiveTest',
        'realPublicProfilesReturnPostsAndEverySampledCoverDecodes', 'Live profile posts and covers',
        'Either all public-profile samples/covers transferred and decoded, or an exact upstream rate-limit/401/bootstrap-cooldown refusal was retained as unavailable; see test stream outcome, and do not infer completed downloads from a refusal')
    require_pass('com.aumakua.app.PublicProfilePostsLiveTest',
        'appleSearchReturnsAnActualAccount', 'Live Apple search',
        'Either guest search found the actual apple account, or an exact upstream rate-limit/401/bootstrap-cooldown refusal was retained as unavailable; see test stream outcome')
    require_pass('com.aumakua.app.PublicReelsLiveTest',
        'publicReelsUseIndependentConnectionAndReturnDecodableCover', 'Live independent public Reels',
        'Either independent public Reels returned a transferred/decoded cover, or an exact upstream rate-limit/401/bootstrap-cooldown refusal was retained as unavailable; see test stream outcome')
if os.environ.get('LIVE_REPORTED') == 'true':
    require_pass('com.aumakua.app.PublicCollectionsUiLiveTest',
        'newlyReportedNazaninListsExactStoryAndSharedHighlightAndTransfersImage', 'Reported Nazanin Android acceptance',
        'Exact identity, story/highlight listings, shared preview, exact story and decoded image transfer passed')
if os.environ.get('LIVE_ANONYMOUS') == 'true':
    expected = {
        'profileButtonsFetchStoriesThenHighlightsThenOpenCollectionWithoutLogin',
        'directHighlightPreviewDoesNotStopAtLoginGate',
        'reportedSharedHighlightTransfersAllItemsThroughPreviewAndMediaStore',
        'reportedExactNealsoltaniStoryLoadsWithoutSubstitutionAndTransfersMedia',
    }
    for name in sorted(expected):
        require_pass('com.aumakua.app.PublicCollectionsUiLiveTest', name,
            'Live collection UI acceptance', 'Profile/preview collection test passed without login')
if os.environ.get('LIVE_PINTEREST_ENUMERATION') == 'true':
    external = 'com.aumakua.app.LiveExternalSamplesTest'
    for name in ('fiveSectionPinterestBoardEnumerationOnly', 'mixedPinterestBoardEnumerationOnly'):
        require_pass(external, name, 'Live Pinterest enumeration',
            'Counts, section/feed pages and consumed cursors were reported, or the exact classified upstream/listing refusal was retained. This probe performs no media transfer and creates no ZIP.')
if os.environ.get('LIVE_PINTEREST_TRANSFER') == 'true':
    require_pass('com.aumakua.app.LiveExternalSamplesTest',
        'mixedPinterestBoardTransfersAndDecodesAllItemsWithoutZip', 'Live Pinterest transfer',
        'All enumerated mixed-board items transferred and decoded, or an exact classified upstream refusal stopped the transfer; this step never creates a ZIP.')
if (os.environ.get('LIVE_PINTEREST_TRANSFER') == 'true' or
        os.environ.get('LIVE_PINTEREST_PHOTOS') == 'true'):
    require_pass('com.aumakua.app.LiveExternalSamplesTest',
        'phoneReportedImageStoryBoardDownloadsEveryImage', 'Pinterest photo metadata and decode',
        'Every enumerated image pin retained field-level metadata sources and transferred non-empty bytes that decoded to bitmap pixels; see Stage 2 live evidence for counts and dimensions.')
if os.environ.get('LIVE_PINTEREST_ARCHIVE') == 'true':
    require_pass('com.aumakua.app.LiveExternalSamplesTest',
        'pinterestFullAndShortBoardResolveSameCollection', 'Live Pinterest full/short ZIP equivalence',
        'Full/short identity and advertised listing counts matched; every mixed-board item transferred/decoded; ZIP archive entries were deduplicated and their readback SHA-256 hashes matched source media, or an exact classified upstream refusal prevented ZIP creation.')
if os.environ.get('LIVE_EXTERNAL') == 'true':
    external = 'com.aumakua.app.LiveExternalSamplesTest'
    for name in (
        'pinterestRssPhotosAreDownloadable', 'phoneReportedMixedBoardResolvesAndDownloads',
        'phoneReportedImageStoryBoardDownloadsEveryImage', 'latestReportedBlueBoardFullMedia',
        'reportedFiveSectionBoardEnumeratesAndArchivesOrReportsOpaqueMedia', 'latestReportedShortTransfersOrReportsExplicitUpstreamRefusal',
        'pinterestPublicSample', 'youtubePublicSampleWithAudioTransfersOrReportsExplicitUpstreamRefusal',
        'pinterestFullAndShortBoardResolveSameCollection'):
        if name.startswith('youtube') or name.startswith('latestReportedShort'):
            success = 'Real transfer/decode passed, or an allowlisted live upstream refusal was explicitly classified and shown unavailable; see test stream outcome.'
        elif name == 'reportedFiveSectionBoardEnumeratesAndArchivesOrReportsOpaqueMedia':
            success = 'Either each representative section transfer decoded and was archived after all five sections were enumerated, a counter-backed listing/transfer refusal prevented a partial ZIP, or an upstream metadata refusal was explicitly reported with board coverage unproven and no ZIP offered.'
        elif name == 'latestReportedBlueBoardFullMedia':
            success = 'Either every enumerated Blue-board item transferred, decoded, and was archived, or a classified upstream refusal was recorded and no partial ZIP was offered.'
        elif name == 'pinterestFullAndShortBoardResolveSameCollection':
            success = 'Either full/short identity matched and every mixed-board item transferred, decoded, and was archived, or a classified upstream refusal was recorded with no partial ZIP.'
        else:
            success = 'Actual external transfer/decode/archive gate passed: ' + name
        require_pass(external, name, 'Live external acceptance', success)
if os.environ.get('LIVE_MUSIC_METADATA') == 'true':
    music = 'com.aumakua.app.MusicSearchLiveTest'
    require_pass(music, 'realSearchReturnsSoundCloudAndDeezerTracksAndSpotifyLinkRequiresAuthorization',
        'Live music metadata', 'Deezer and SoundCloud title/creator/image fields were validated, and every sampled cover payload decoded to bitmap pixels; Spotify returned authorization-required with no fabricated metadata. No audio was fetched.')
    require_pass(music, 'realYouTubeMusicLinkReturnsMetadataFromPublicOEmbed',
        'Live YouTube Music metadata', 'Title and creator came from public YouTube oEmbed; thumbnail availability and host are reported; no media URL or audio fetch.')
if os.environ.get('LIVE_YOUTUBE') == 'true':
    external = 'com.aumakua.app.LiveExternalSamplesTest'
    for name in ('youtubePublicSampleWithAudioTransfersOrReportsExplicitUpstreamRefusal',
                 'latestReportedShortTransfersOrReportsExplicitUpstreamRefusal'):
        require_pass(external, name, 'Live YouTube acceptance',
            'Real transfer with video frame/audio tracks validated, or an allowlisted upstream refusal remained unavailable; see exact outcome above. Refusal is not download success.')
if os.environ.get('LIVE_EXTERNAL') == 'true' or os.environ.get('LIVE_MUSIC') == 'true':
    music = 'com.aumakua.app.MusicSearchLiveTest'
    require_pass(music, 'realSearchReturnsSoundCloudAndDeezerTracksAndSpotifyLinkRequiresAuthorization',
        'Live music discovery', 'SoundCloud and Deezer returned bounded real results; a Spotify link returned the explicit authorization-required outcome without fabricated metadata')
    if os.environ.get('LIVE_MUSIC') == 'true':
        require_pass(music, 'realYouTubeMusicLinkReturnsMetadataFromPublicOEmbed',
            'Live YouTube Music metadata', 'The exact public video resolved title/creator metadata from YouTube oEmbed; thumbnail is host-allowlisted and no media URL is exposed')
    require_pass(music, 'realSoundCloudTrackTransferProvesFullSourceQualityDurationAndEmbeddedTags',
        'Live SoundCloud full-track acceptance', 'Actual source passed measured selected-tier quality, duration, decode and tag checks; bounded candidate count and whether the live test explicitly selected a sub-256 tier are in Live provider outcome. This is not evidence that 320/256 was available if the reported tier is lower.')
    require_pass(music, 'realDeezerPreviewIsDecodedIfAdvertisedOtherwiseUnavailable',
        'Live Deezer preview acceptance', 'Fetched/decoded the live short preview if advertised; otherwise verified no preview was advertised. Full-track is never inferred from metadata.')
for classname in ('FavoritesAndCapsuleTest', 'BrowserLoginVerifierTest', 'LoginCaptureIntegrationTest'):
    cases = [case for report in reports for case in ET.parse(report).getroot().iter('testcase')
             if case.get('classname') == 'com.aumakua.app.' + classname]
    if cases and all(not any(c.find(tag) is not None for tag in ('failure','error','skipped')) for c in cases):
        print(f'::notice title=Focused offline regression::{classname}: tests={len(cases)} failures=0 skipped=0; synthetic fixtures, not real-account authentication')
for report in reports:
    root = ET.parse(report).getroot()
    for case in root.iter('testcase'):
        print(f'::notice title=Executed device test::{case.get("classname")}#{case.get("name")} skipped={case.find("skipped") is not None}')
        problems = list(case.findall('failure')) + list(case.findall('error'))
        for problem in problems:
            text = (problem.text or problem.get('message') or 'Test failure')[:4000]
            text = text.replace('%', '%25').replace('\r', '%0D').replace('\n', '%0A')
            print(f'::error title={case.get("name", "Device test")}::{text}')
    print(f'::notice title=Device test report::{root.get("name")} — tests={root.get("tests")} failures={root.get("failures")} errors={root.get("errors")} skipped={root.get("skipped")}')
if issues:
    print('::error title=Live acceptance summary::' + ', '.join(issues))
    raise SystemExit(1)
PY
if [ "$result" -ne 0 ]; then
  echo "::error::Device tests failed; inspect the device-smoke artifact"
  python3 - <<'PYPROGRESS'
from pathlib import Path
import re
for path in sorted(Path('device-smoke').glob('critical-*.log')):
    lines = [line for line in path.read_text(errors='replace').splitlines() if re.fullmatch(
        r'INSTRUMENTATION_(?:STATUS: (?:class|test|current|numtests)=[A-Za-z0-9_.$= -]+|STATUS_CODE: -?[0-9]+|CODE: -?[0-9]+)', line)]
    text = '\n'.join(lines[-12:]).replace('%', '%25').replace('\n', '%0A')
    print(f'::notice title=Repeat runner progress {path.name}::' + text)
PYPROGRESS
  python3 - <<'PY'
from pathlib import Path
lines = Path('device-smoke/gradle-device.log').read_text(errors='replace').splitlines()
indices = {j for i, s in enumerate(lines) if any(token in s for token in ('FAILED', 'What went wrong', 'Execution failed', 'Error:', 'Manifest merger', 'uses-sdk', 'e: ')) for j in range(max(0, i-3), min(len(lines), i+12))}
errors = [lines[j][:400] for j in sorted(indices)]
for offset in range(0, min(len(errors), 60), 10):
    text = '\n'.join(errors[offset:offset+10]).replace('%', '%25').replace('\r', '%0D').replace('\n', '%0A')
    print('::error title=Device build::' + text)
PY
fi
# Must run before emulator-runner terminates the device; bounded even if ADB is gone.
timeout 20s adb pull /data/local/tmp/aumakua-smoke device-smoke/ > device-smoke/pull.log 2>&1 || true
python3 - <<'PYPULL'
from pathlib import Path
text = Path('device-smoke/pull.log').read_text(errors='replace')[:2500]
print('::notice title=Screenshot retrieval::' + text.replace('%', '%25').replace('\n', '%0A'))
PYPULL
python3 - <<'PYSTORAGE'
import json
from pathlib import Path
for file in Path('device-smoke').rglob('storage-*.json'):
    data = json.loads(file.read_text())
    numeric = {key: value for key, value in data.items() if key in ('api', 'runtime_bytes', 'staging_bytes', 'cache_bytes', 'records_bytes') and isinstance(value, int)}
    print('::notice title=Measured app storage::' + json.dumps(numeric))
PYSTORAGE
timeout 20s adb logcat -d > device-smoke/logcat.txt || true
exit "$result"
