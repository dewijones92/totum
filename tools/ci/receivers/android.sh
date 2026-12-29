#!/bin/bash
# What the Android receivers share. The emulator sees this machine at 10.0.2.2; here that is one more address of our own, so
# the test and the receiver use the same links.
prepare_android() {
    adb wait-for-device root
    sleep 3
    adb wait-for-device
    adb shell wm size 1280x720
    adb shell wm density 160
    adb shell settings put secure immersive_mode_confirmations confirmed
    ip addr show dev lo | grep -q 10.0.2.2 || sudo ip addr add 10.0.2.2/32 dev lo
    export TOTUM_RECEIVER_SEES_US_AT=10.0.2.2
    if hear_android; then export TOTUM_RECEIVER_EAR=17880; else echo "::warning::this Android's sound cannot be heard"; fi
}

# A small app of ours that may hear what other apps play, and gives it to whoever connects.
hear_android() {
    local here=totum.ear
    [ -f /tmp/ear.apk ] || bash "$(dirname "${BASH_SOURCE[0]}")/ear/build.sh" /tmp/ear.apk || return 1
    adb install -r -g /tmp/ear.apk || return 1
    adb shell appops set $here PROJECT_MEDIA allow
    adb shell am start -W -n $here/.Ear
    adb forward tcp:17880 localabstract:totum-ear > /dev/null
    for _ in $(seq 1 10); do
        adb logcat -d -s TotumEar | grep -q 'hears' && return 0
        sleep 1
    done
    adb logcat -d -s TotumEar
    return 1
}

fetch() { curl -sSfL --retry 3 -o "$2" "$1"; }

checked() {
    [ "${RECEIVERS:-pinned}" = newest ] || echo "$2  $1" | sha256sum -c -
}

keep_log() {
    adb logcat -d > "$TOTUM_RECEIVER_OUT/logcat.txt"
    adb logcat -c
}
