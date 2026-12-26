#!/bin/bash
# Runs RealKodiTest against a real Kodi on a virtual screen, with media made here: real-kodi.sh <folder for what was seen>
set -u
export DISPLAY=:99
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
    ffmpeg -y -loglevel error -display_rotation 270 -i "$media/flat.mp4" -c copy -tag:v hvc1 "$media/camera-hevc.mp4" ||
        make_media -i "$media/flat.mp4" -c copy -tag:v hvc1 -metadata:s:v:0 rotate=90 "$media/camera-hevc.mp4"
    make_media $(picture 1280x720 20) -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -g 60 -c:a libopus "$media/vp9.webm"
    make_media $(picture 1280x720 20) -c:v libsvtav1 -preset 12 -g 60 $sound "$media/av1.mp4"
    make_media -i "$media/video.mp4" -map 0:v $apart+frag_keyframe "$media/apart-picture.mp4"
    make_media -i "$media/video.mp4" -map 0:a $apart -frag_duration 5000000 "$media/apart-sound.m4a"
}

cat > ~/.kodi/userdata/guisettings.xml <<'XML'
<settings version="2">
  <setting id="services.upnp">true</setting>
  <setting id="services.upnprenderer">true</setting>
  <setting id="services.webserver">true</setting>
  <setting id="services.webserverport">8080</setting>
  <setting id="services.webserverauthentication">false</setting>
  <setting id="services.devicename">Living room Kodi</setting>
</settings>
XML
echo '<advancedsettings version="1.0"><loglevel>1</loglevel></advancedsettings>' > ~/.kodi/userdata/advancedsettings.xml

Xvfb :99 -screen 0 1280x720x24 +extension GLX > "$out/xvfb.log" 2>&1 &
pulseaudio --start --exit-idle-time=-1
LIBGL_ALWAYS_SOFTWARE=1 kodi --standalone > "$out/kodi-out.txt" 2>&1 &
ping='{"jsonrpc":"2.0","id":1,"method":"JSONRPC.Ping"}'
curl -sSf --retry 60 --retry-delay 1 --retry-all-errors -H 'Content-Type: application/json' -d "$ping" \
    http://127.0.0.1:8080/jsonrpc > "$out/ping.txt" 2>&1 || { echo "::error::Kodi did not start"; tail "$out/kodi-out.txt"; exit 1; }

TOTUM_KODI_IP=$(hostname -I | awk '{print $1}')
export TOTUM_KODI_IP TOTUM_REAL_KODI=1 TOTUM_KODI_OUT="$out" TOTUM_KODI_MEDIA="$media"
./gradlew :cli:test --tests '*.RealKodiTest'
code=$?
cp ~/.kodi/temp/kodi.log "$out/"
rm -rf "$out/work"
ran=$(cat cli/build/test-results/test/TEST-*.RealKodiTest.xml | grep -c '<testcase')
if [ "$code" -eq 0 ] && grep -q '<skipped' cli/build/test-results/test/TEST-*.RealKodiTest.xml; then
    echo "::error::the real Kodi tests were skipped"
    exit 1
fi
echo "dewidebug real-kodi: $ran tests, result $code"
exit "$code"
