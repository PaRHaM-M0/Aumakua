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
if [ -n "${PREBUILT_APKS:-}" ]; then
  app="$PREBUILT_APKS/debug/app-debug.apk"
  tests="$PREBUILT_APKS/androidTest/debug/app-debug-androidTest.apk"
  if ! adb install -r -t "$app" > device-smoke/gradle-device.log 2>&1 ||
     ! adb install -r -t "$tests" >> device-smoke/gradle-device.log 2>&1; then
    result=1
  else
    timeout 720s adb shell am instrument -w -r \
      -e liveProfilePosts "${LIVE_PROFILE_POSTS:-false}" -e liveReported "${LIVE_REPORTED:-false}" -e liveLoginForm "${LIVE_LOGIN_FORM:-false}" -e liveAnonymous "${LIVE_ANONYMOUS:-false}" -e livePublic "${LIVE_PUBLIC:-false}" -e liveExternal "${LIVE_EXTERNAL:-false}" \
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
python3 - <<'PY' || result=1
from pathlib import Path
import os
import xml.etree.ElementTree as ET
reports = list(Path('app/build/outputs/androidTest-results').rglob('TEST-*.xml'))
if os.environ.get('LIVE_LOGIN_FORM') == 'true':
    login = [case for report in reports for case in ET.parse(report).getroot().iter('testcase')
             if case.get('classname') == 'com.aumakua.app.OfficialLoginFormLiveTest'
             and case.get('name') == 'productionWebViewRendersOfficialUsernameAndPasswordControls']
    if len(login) != 1 or any(login[0].find(tag) is not None for tag in ('failure', 'error', 'skipped')):
        print('::error title=Official Android login form::Required production WebView form test missing, skipped or failed')
        raise SystemExit(1)
    print('::notice title=Official Android login form::Visible official username and password controls in production WebView; this is not account authentication proof')
if os.environ.get('LIVE_PROFILE_POSTS') == 'true':
    cases = [case for report in reports for case in ET.parse(report).getroot().iter('testcase')
             if case.get('classname') == 'com.aumakua.app.PublicProfilePostsLiveTest'
             and case.get('name') == 'realPublicProfilesReturnPostsAndEverySampledCoverDecodes']
    if len(cases) != 1 or any(cases[0].find(tag) is not None for tag in ('failure', 'error', 'skipped')):
        print('::error title=Live profile posts and covers::Required real post-list and downloaded-cover decode gate missing, skipped or failed')
        raise SystemExit(1)
    print('::notice title=Live profile posts and covers::Three real public profiles returned posts and every sampled cover transferred and decoded on Android; guest only, not account proof')
    search = [case for report in reports for case in ET.parse(report).getroot().iter('testcase')
              if case.get('classname') == 'com.aumakua.app.PublicProfilePostsLiveTest'
              and case.get('name') == 'appleSearchReturnsAnActualAccount']
    if len(search) != 1 or any(search[0].find(tag) is not None for tag in ('failure', 'error', 'skipped')):
        print('::error title=Live apple search::Required real search missing, skipped or failed')
        raise SystemExit(1)
    print('::notice title=Live apple search::Modern guest search returned the actual apple account')
if os.environ.get('LIVE_REPORTED') == 'true':
    cases = [case for report in reports for case in ET.parse(report).getroot().iter('testcase')
             if case.get('name') == 'newlyReportedNazaninListsExactStoryAndSharedHighlightAndTransfersImage']
    if len(cases) != 1 or any(cases[0].find(tag) is not None for tag in ('failure','error','skipped')):
        print('::error title=Reported nazanin Android acceptance::Exact story/listing/transfer test missing, skipped or failed')
        raise SystemExit(1)
    print('::notice title=Reported nazanin Android acceptance::Verified public identity, profile story/highlight listings, named and exact shared highlight previews, selected highlight full transfer/Android decode/MediaStore readback, exact story preview and full Android-decodable image transfer; skipped=False failures=0')
for classname in ('FavoritesAndCapsuleTest', 'BrowserLoginVerifierTest', 'LoginCaptureIntegrationTest'):
    cases = [case for report in reports for case in ET.parse(report).getroot().iter('testcase')
             if case.get('classname') == 'com.aumakua.app.' + classname]
    if cases and all(not any(c.find(tag) is not None for tag in ('failure','error','skipped')) for c in cases):
        print(f'::notice title=Focused offline regression::{classname}: tests={len(cases)} failures=0 skipped=0; synthetic fixtures, not real-account authentication')
if os.environ.get('LIVE_ANONYMOUS') == 'true':
    expected = {
        'profileButtonsFetchStoriesThenHighlightsThenOpenCollectionWithoutLogin',
        'directHighlightPreviewDoesNotStopAtLoginGate',
        'reportedSharedHighlightTransfersAllItemsThroughPreviewAndMediaStore',
        'reportedExactNealsoltaniStoryLoadsWithoutSubstitutionAndTransfersMedia',
    }
    cases = [case for report in reports for case in ET.parse(report).getroot().iter('testcase')
             if case.get('classname') == 'com.aumakua.app.PublicCollectionsUiLiveTest' and case.get('name') in expected]
    names = {case.get('name') for case in cases}
    passed = names == expected and len(cases) == len(expected) and all(
        not any(case.find(tag) is not None for tag in ('failure', 'error', 'skipped')) for case in cases)
    if not passed:
        print('::error title=Live collection UI acceptance::Required actual profile-button and preview tests missing, skipped or failed')
        raise SystemExit(1)
    # Emit before per-case notices: Actions caps notices per step, hiding later classes.
    print('::notice title=Live collection UI acceptance::PublicCollectionsUiLiveTest: all required profile/preview/reported-highlight transfer tests executed, skipped=False, failures=0')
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
