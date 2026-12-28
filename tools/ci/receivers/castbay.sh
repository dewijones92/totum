#!/bin/bash
# CastBay, a free AirPlay and DLNA receiver for Android TV: github.com/weenas/castbay
. "$(dirname "${BASH_SOURCE[0]}")/android.sh"
castbay=com.weenas.castbay

install_receiver() {
    local version=1.15.1
    [ "${RECEIVERS:-pinned}" = newest ] && version=$(gh api repos/weenas/castbay/releases/latest -q .tag_name | tr -d v)
    export TOTUM_RECEIVER_VERSION="CastBay $version"
    fetch "https://github.com/weenas/castbay/releases/download/v$version/CastBay-$version.apk" castbay.apk || return 1
    checked castbay.apk 7c1c4e0d6fe29af74d21e51ca35d57ef041a97cb5625eb952a4dfe791c299b29 || return 1
    adb install -g castbay.apk || return 1
    adb shell appops set $castbay SYSTEM_ALERT_WINDOW allow
}

start_receiver() {
    local port
    prepare_android
    install_receiver || return 1
    adb shell am start -W -n $castbay/.MainActivity
    export TOTUM_AIRPLAY_PORT=17000
    adb forward tcp:$TOTUM_AIRPLAY_PORT tcp:7000 > /dev/null
    for _ in $(seq 1 45); do
        for port in $(adb shell ss -ltn | awk 'NR>1{print $4}' | sed 's/.*://' | grep -x '[0-9]*' | grep -vx 5555 | sort -un); do
            adb forward tcp:11900 "tcp:$port" > /dev/null
            if curl -sS -m 3 http://127.0.0.1:11900/description.xml 2> /dev/null | grep -q MediaRenderer; then
                export TOTUM_RECEIVER_DESCRIPTION=http://127.0.0.1:11900/description.xml
                return 0
            fi
        done
        sleep 2
    done
    return 1
}

stop_receiver() {
    adb shell am force-stop $castbay
    keep_log
}
