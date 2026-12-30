#!/bin/bash
# Kodi as an Android TV or a phone runs it. It is built for ARM only; the emulator's image translates it.
. "$(dirname "${BASH_SOURCE[0]}")/android.sh"
. "$(dirname "${BASH_SOURCE[0]}")/kodi-settings.sh"
kodi=org.xbmc.kodi
kodi_data=/sdcard/Android/data/$kodi/files/.kodi
kodi_from=https://mirrors.kodi.tv/releases/android/arm64-v8a

install_receiver() {
    local apk=kodi-21.3-Omega-arm64-v8a.apk made owner file
    [ "${RECEIVERS:-pinned}" = newest ] &&
        apk=$(curl -sSfL $kodi_from/ | grep -oE 'kodi-[0-9.]+-[A-Za-z]+-arm64-v8a\.apk' | sort -uV | tail -1)
    export TOTUM_RECEIVER_VERSION="Kodi for Android, ${apk%-arm64-v8a.apk}"
    fetch "$kodi_from/$apk" kodi.apk || return 1
    checked kodi.apk 34e7526705a038fa12f70161d0c1cc38f10deb0fee305b46fbd46ff015d05b44 || return 1
    adb install -g --abi arm64-v8a kodi.apk || return 1
    adb shell appops set $kodi MANAGE_EXTERNAL_STORAGE allow
    adb shell am start -W -n $kodi/.Splash
    for _ in $(seq 1 60); do
        adb shell "ls $kodi_data/temp/kodi.log" > /dev/null 2>&1 && break
        sleep 2
    done
    sleep 20
    adb shell am force-stop $kodi
    sleep 2
    made=$(mktemp -d)
    kodi_settings "$made"
    owner=$(adb shell stat -c %u:%g $kodi_data/userdata | tr -d '\r')
    for file in "$made"/*.xml; do
        adb push "$file" $kodi_data/userdata/
        adb shell "chown $owner $kodi_data/userdata/${file##*/}; chmod 660 $kodi_data/userdata/${file##*/}"
    done
    adb forward tcp:18080 tcp:8080
    adb forward tcp:11806 tcp:1806
    export TOTUM_KODI_RPC=http://127.0.0.1:18080/jsonrpc TOTUM_RECEIVER_DESCRIPTION=http://127.0.0.1:11806/
}

start_receiver() {
    prepare_android
    install_receiver || return 1
    adb shell am start -W -n $kodi/.Splash
    kodi_answers
}

stop_receiver() {
    adb pull $kodi_data/temp/kodi.log "$TOTUM_RECEIVER_OUT/kodi.log"
    adb shell am force-stop $kodi
    keep_log
}
