#!/usr/bin/env bash
# Runs instrumented tests on the CI emulator and writes failures to the job summary.
set -o pipefail
if ./gradlew --no-daemon connectedDebugAndroidTest 2>&1 | tee connected.log; then
  exit 0
fi
{
  echo '### Instrumented test failures'
  echo '```'
  grep -E 'FAILED|Exception|What went wrong|^e: ' connected.log | head -60
  echo '```'
} >> "$GITHUB_STEP_SUMMARY"
exit 1
