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

adb wait-for-device root; sleep 3; adb wait-for-device
curl -sSfL --retry 3 -o tv.apk https://github.com/weenas/castbay/releases/download/v1.15.1/CastBay-1.15.1.apk
echo "7c1c4e0d6fe29af74d21e51ca35d57ef041a97cb5625eb952a4dfe791c299b29  tv.apk" | sha256sum -c - || exit 1
adb install -g tv.apk || exit 1
app=com.weenas.castbay
adb shell wm size 1280x720; adb shell wm density 160; sleep 3
adb shell appops set $app SYSTEM_ALERT_WINDOW allow
adb shell pm list packages | grep -i castbay
adb shell am start -W -n $app/com.weenas.castbay.MainActivity
shot() { adb exec-out screencap -p > "$out/$1.png"; }
sleep 20; shot first-start
adb shell ss -ltnp
found=
for i in $(seq 1 30); do
    for p in $(adb shell ss -ltn | awk 'NR>1{print $4}' | sed 's/.*://' | sort -un); do
        case $p in ''|*[!0-9]*|5555) continue;; esac
        adb forward tcp:11900 tcp:$p > /dev/null
        curl -sS -m 3 http://127.0.0.1:11900/description.xml 2>/dev/null | grep -q MediaRenderer && found=$p && break 2
    done
    sleep 2
done
echo "renderer on port ${found:-none}"
[ -n "$found" ] || { adb logcat -d > "$out/logcat.txt"; exit 1; }
curl -sS http://127.0.0.1:11900/description.xml | head -c 1500; echo
export TOTUM_OTHER=1 TOTUM_KODI_IP=10.0.2.2 TOTUM_KODI_DESCRIPTION=http://127.0.0.1:11900/description.xml TOTUM_KODI_OUT="$out" TOTUM_KODI_MEDIA="$media"
timeout 900 ./gradlew :cli:test --tests '*.ScratchOtherRendererTest'
code=$?
adb logcat -d > "$out/logcat.txt"
rm -rf "$out/work"
grep '=>' "$out/report.txt"
echo "--- which screen CastBay chose, and what it drew"
grep -E 'DLNA (video|music):|OnFirstFrame|irst frame|ideo size|refused:' "$out/logcat.txt" | tail -40
echo "test exit $code"
films=$(grep -cE 'DLNA video:' "$out/logcat.txt")
music=$(grep -cE 'DLNA music:' "$out/logcat.txt")
echo "=> $2: sent to the video screen $films times, to the music screen $music times"
[ "$films" -gt 0 ] && [ "$music" -gt 0 ]
