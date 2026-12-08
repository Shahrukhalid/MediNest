#!/usr/bin/env bash
# Runs instrumented tests on the CI emulator and writes failures (test names and messages) to the log and job summary.
set -o pipefail
if ./gradlew --no-daemon connectedDebugAndroidTest 2>&1 | tee connected.log; then
  exit 0
fi
failures=$(python3 - <<'PY'
import glob, xml.etree.ElementTree as ET
for path in glob.glob('app/build/outputs/androidTest-results/connected/**/*.xml', recursive=True):
    for case in ET.parse(path).getroot().iter('testcase'):
        for f in list(case.findall('failure')) + list(case.findall('error')):
            text = (f.get('message') or f.text or '').strip().splitlines()
            print(f"FAILED {case.get('classname')}.{case.get('name')}")
            for line in text[:12]:
                print('    ' + line)
PY
)
echo "$failures"
{
  echo '### Instrumented test failures'
  echo '```'
  echo "$failures"
  grep -E 'What went wrong|^e: ' connected.log | head -20
  echo '```'
} >> "$GITHUB_STEP_SUMMARY"
exit 1
