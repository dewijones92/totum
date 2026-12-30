#!/bin/bash
# run.sh <folder for what was seen> [rounds] [castbay|kodi-android]: the installed Totum plays to a real receiver app on the emulator that is up.
set -u
here=$(dirname "$(realpath "$0")")
export TOTUM_RECEIVER_OUT; TOTUM_RECEIVER_OUT=$(realpath -m "$1")
mkdir -p "$TOTUM_RECEIVER_OUT"
since() { echo "dewidebug $(date +%T) $*"; }
evidence() {
    adb exec-out screencap -p > "$TOTUM_RECEIVER_OUT/last-screen.png"
    adb logcat -d > "$TOTUM_RECEIVER_OUT/logcat.txt"
}
trap evidence EXIT
since "the emulator is up"
# "System UI isn't responding" on a slow machine would lie over both apps.
adb shell settings put global hide_error_dialogs 1
"$here/media.sh" media > /dev/null || exit 1
"$here/hands/build.sh" hands.apk || exit 1
since "film and hands are made"
until [ -e build-done ]; do sleep 1; done
[ "$(cat build-done)" = 0 ] || { tail -60 build.log; exit 1; }
since "Totum is built"
adb root > /dev/null; sleep 2; adb wait-for-device
adb install -g hands.apk && adb install -g app/build/outputs/apk/debug/app-debug.apk || exit 1
# shellcheck source=/dev/null
. "$here/../receivers/${3:-castbay}.sh"
install_receiver || { echo "::error::the receiver could not be installed"; exit 1; }
since "$TOTUM_RECEIVER_VERSION is installed"
adb logcat -G 16M
TOTUM_APK=$(realpath app/build/outputs/apk/debug/app-debug.apk)
export TOTUM_APK
python3 "$here/driver.py" "$TOTUM_RECEIVER_OUT" media "${2:-1}" "${3:-castbay}"
result=$?
since "played"
exit "$result"
