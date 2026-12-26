#!/bin/bash
# Runs RealKodiTest against a real Kodi on a virtual screen, with media made here: real-kodi.sh <folder for what was seen>
set -u

out=$(realpath -m "$1")
media=$(mktemp -d)
mkdir -p "$out" ~/.kodi/userdata

make_media() { ffmpeg -y -hide_banner -loglevel error "$@" || { echo "::error::ffmpeg could not make $*"; exit 1; }; }
picture() { echo "-f lavfi -i testsrc2=size=$1:rate=30:duration=$2 -f lavfi -i sine=frequency=440:duration=$2"; }
sound="-c:a aac -b:a 128k -ac 2"
h264="-c:v libx264 -preset veryfast -pix_fmt yuv420p -g 60"
apart="-c copy -movflags +empty_moov+default_base_moof+dash+global_sidx"
# shellcheck disable=SC2046,SC2086 # the options are words
{
    make_media $(picture 1280x720 40) $h264 $sound "$media/video.mp4"
    make_media $(picture 1280x720 6) $h264 $sound "$media/short.mp4"
    make_media -f lavfi -i sine=frequency=330:duration=30 $sound "$media/song.m4a"
    make_media $(picture 1920x1080 20) -c:v libx265 -preset ultrafast -pix_fmt yuv420p -tag:v hvc1 -g 30 \
        -x265-params log-level=error $sound "$media/flat.mp4"
    make_media -display_rotation 270 -i "$media/flat.mp4" -c copy -tag:v hvc1 "$media/camera-hevc.mp4"
    make_media $(picture 1280x720 20) -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -g 60 -c:a libopus "$media/vp9.webm"
    make_media $(picture 1280x720 20) -c:v libsvtav1 -preset 12 -g 60 $sound "$media/av1.mp4"
    make_media -i "$media/video.mp4" -map 0:v $apart+frag_keyframe "$media/apart-picture.mp4"
    make_media -i "$media/video.mp4" -map 0:a $apart -frag_duration 5000000 "$media/apart-sound.m4a"
}

ways() { bash tools/ci/probe/ways.sh "$media/long.mp4" "$media/ways" && cp "$media/vp9.webm" "$media/ways/"; }
make_media $(picture 1280x720 60) $h264 $sound "$media/long.mp4"
make_media $(picture 1280x720 60) -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -g 60 -c:a libopus "$media/vp9.webm"
ways || exit 1

adb wait-for-device root; sleep 3; adb wait-for-device
adb shell getprop ro.product.cpu.abilist
curl -sSfL --retry 3 -o kodi.apk https://mirrors.kodi.tv/releases/android/arm64-v8a/kodi-21.3-Omega-arm64-v8a.apk
adb install -g --abi arm64-v8a kodi.apk || adb install -g kodi.apk
adb shell appops set org.xbmc.kodi MANAGE_EXTERNAL_STORAGE allow
settings() {
cat <<'XML'
<settings version="2">
  <setting id="services.upnp">true</setting>
  <setting id="services.upnprenderer">true</setting>
  <setting id="services.webserver">true</setting>
  <setting id="services.webserverport">8080</setting>
  <setting id="services.webserverauthentication">false</setting>
  <setting id="services.devicename">Living room Kodi</setting>
</settings>
XML
}
settings > guisettings.xml
echo '<advancedsettings version="1.0"><loglevel>1</loglevel></advancedsettings>' > advancedsettings.xml
echo '<upnpserver><UUID></UUID><Port>1805</Port><MaxReturnedItems>0</MaxReturnedItems><UUIDRenderer></UUIDRenderer><PortRenderer>1806</PortRenderer></upnpserver>' > upnpserver.xml
data=/sdcard/Android/data/org.xbmc.kodi/files/.kodi
adb shell am start -W -n org.xbmc.kodi/.Splash
shot() { adb exec-out screencap -p > "$out/$1.png"; }
for i in $(seq 1 40); do adb shell "ls $data/userdata 2>/dev/null" | grep -q . && break; sleep 3; done
sleep 25; shot first-start
adb shell ls -la $data $data/userdata $data/temp
adb shell am force-stop org.xbmc.kodi; sleep 2
owner=$(adb shell stat -c %u:%g $data/userdata | tr -d '\r')
for f in guisettings advancedsettings upnpserver; do adb push $f.xml $data/userdata/$f.xml; adb shell chown "$owner" $data/userdata/$f.xml; adb shell chmod 660 $data/userdata/$f.xml; done
adb shell am start -W -n org.xbmc.kodi/.Splash
adb forward tcp:18080 tcp:8080; adb forward tcp:11806 tcp:1806
ping='{"jsonrpc":"2.0","id":1,"method":"JSONRPC.Ping"}'
curl -sSf --retry 90 --retry-delay 2 --retry-all-errors -m 5 -H 'Content-Type: application/json' -d "$ping" http://127.0.0.1:18080/jsonrpc; echo
sleep 5; shot started
adb shell ss -ltn
curl -sS -m 10 http://127.0.0.1:11806/ | head -c 1500
export TOTUM_WAYS=1 TOTUM_KODI_IP=10.0.2.2 TOTUM_KODI_RPC_PORT=18080 TOTUM_KODI_DESCRIPTION=http://127.0.0.1:11806/ TOTUM_KODI_OUT="$out" TOTUM_KODI_MEDIA="$media"
timeout 1500 ./gradlew :cli:test --tests '*.ScratchWaysTest'
code=$?
adb pull $data/temp/kodi.log "$out/kodi.log"
adb logcat -d > "$out/logcat.txt"
grep '=>' "$out/report.txt"
exit $code
