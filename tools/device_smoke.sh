#!/usr/bin/env bash
# One shell invocation: emulator-runner otherwise executes each script line separately.
set -uo pipefail
mkdir -p device-smoke
args=()
if [ "${LIVE_PUBLIC:-false}" = "true" ]; then args+=("-Pandroid.testInstrumentationRunnerArguments.livePublic=true"); fi
./gradlew connectedDebugAndroidTest --stacktrace "${args[@]}" > device-smoke/gradle-device.log 2>&1
result=$?
tail -80 device-smoke/gradle-device.log
python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
for report in Path('app/build/outputs/androidTest-results').rglob('TEST-*.xml'):
    root = ET.parse(report).getroot()
    for case in root.iter('testcase'):
        problems = list(case.findall('failure')) + list(case.findall('error'))
        for problem in problems:
            text = (problem.text or problem.get('message') or 'Test failure')[:4000]
            text = text.replace('%', '%25').replace('\r', '%0D').replace('\n', '%0A')
            print(f'::error title={case.get("name", "Device test")}::{text}')
    print(f'::notice title=Device test report::{root.get("name")} — tests={root.get("tests")} failures={root.get("failures")} errors={root.get("errors")} skipped={root.get("skipped")}')
PY
if [ "$result" -ne 0 ]; then
  echo "::error::Device tests failed; inspect the device-smoke artifact"
  python3 - <<'PY'
from pathlib import Path
lines = Path('device-smoke/gradle-device.log').read_text(errors='replace').splitlines()
errors = [s for s in lines if s.startswith('e: ') or 'FAILED' in s or 'What went wrong' in s or 'Execution failed' in s]
for offset in range(0, min(len(errors), 60), 10):
    text = '\n'.join(errors[offset:offset+10]).replace('%', '%25').replace('\r', '%0D').replace('\n', '%0A')
    print('::error title=Device build::' + text)
PY
fi
# Must run before emulator-runner terminates the device; bounded even if ADB is gone.
timeout 20s adb pull /sdcard/Android/data/com.aumakua.app/files/smoke device-smoke/ || true
# Small offline screenshots are also available as check annotations. This lets restricted
# workspaces inspect the actual app without accessing GitHub's separate blob-storage host.
python3 - <<'PYIMG'
from pathlib import Path
import base64
for image in sorted(Path('device-smoke').rglob('home-33-*.jpg')):
    data = base64.b64encode(image.read_bytes()).decode('ascii')
    parts = [data[i:i+12000] for i in range(0, len(data), 12000)]
    for index, part in enumerate(parts):
        print(f'::notice title=VISUAL|{image.name}|{index}|{len(parts)}::{part}')
PYIMG
timeout 20s adb logcat -d > device-smoke/logcat.txt || true
exit "$result"
