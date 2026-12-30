#!/bin/sh
# release-starts.sh <apk>: puts the browser, shrunk as a release is, on the tablet that is running and opens it. The other tests
# run on the debug build, and the engine and its settings file find classes by name, which shrinking can break.
set -eu
log=build/ci-logs/release-starts.txt
mkdir -p build/ci-logs
adb uninstall com.dewijones92.totum.browser > /dev/null 2>&1 || true
adb install "$1"
adb logcat -c || true
adb shell am start -W -n com.dewijones92.totum.browser/.app.BrowserActivity
for _ in $(seq 60); do
  adb logcat -d > "${log}"
  if grep -q 'FATAL EXCEPTION' "${log}"; then break; fi
  if grep -q 'Adding prefs from debug config' "${log}" && grep -q 'dewidebug ad blocker ready' "${log}"; then
    echo "The release starts, takes its settings, and uBlock Origin is ready"
    exit 0
  fi
  sleep 2
done
echo "::error::the browser as a release did not start as it should"
grep -E 'AndroidRuntime|dewidebug|DebugConfig|GeckoRuntime' "${log}" | tail -60 || true
exit 1
