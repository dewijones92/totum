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
}

fetch() { curl -sSfL --retry 3 -o "$2" "$1"; }

checked() {
    [ "${RECEIVERS:-pinned}" = newest ] || echo "$2  $1" | sha256sum -c -
}

keep_log() {
    adb logcat -d > "$TOTUM_RECEIVER_OUT/logcat.txt"
    adb logcat -c
}
