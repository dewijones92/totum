#!/usr/bin/env bash
set -euo pipefail

# Every test clip in the repo is made with ffmpeg: its test cards (testsrc, testsrc2) or a plain colour, and a sine tone.
# The ones below are made by this script. The others are older and were made by hand, looked at again on 26 Dec 2026:
# - app/src/androidTest/assets: clip.mp4 is 90 s of black with silence. gaps.* are 24 s of a 440 Hz tone with silences between,
#   gaps.mp4 over plain greys, and gaps-quiet.mp3 is the same tone very quiet.
# - core/cast/src/test/resources/cast: av1-*, vp9-*, hev1-*, hvc1-*, avc.mkv and hevc-audio-first.mkv are testsrc2, the two MKVs with a
#   300 Hz tone. avc-bframes-* and avc-fragmented-sidx.mp4 are testsrc, the first two with a 440 Hz tone.
# - core/playback/src/androidTest/assets: keyframes-every-5s* are testsrc2 with a 440 Hz tone, five-point-one.m4a and subtitled.mkv are
#   tones, tone-* are made for the bundled decoders, and mp3-cut-across-frames.avi comes from tools/avi/unaligned-mp3-avi.py.
#   speech-* are a computer voice reading a few sentences written for the test, again and again, and then a tone.
# No test clip is cut from a film, a show or a song. The preview clip in core/playback/src/main/res/raw is from LibriVox (public domain).

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
PHONE="$ROOT/core/playback/src/androidTest/assets"
CAST="$ROOT/core/cast/src/test/resources/cast"

make() { ffmpeg -v error -y "$@"; }

BIG=(-f lavfi -i "testsrc2=size=320x180:rate=25:duration=5")
SMALL=(-f lavfi -i "testsrc2=size=160x90:rate=25:duration=1")
TONE=(-f lavfi -i "sine=frequency=440:sample_rate=48000:duration=5")
BLIP=(-f lavfi -i "sine=frequency=440:sample_rate=48000:duration=1")
H264=(-c:v libx264 -preset veryfast -crf 34 -g 25 -bf 2 -pix_fmt yuv420p)
AAC=(-c:a aac -b:a 64k -ac 2)

make "${BIG[@]}" "${TONE[@]}" "${H264[@]}" "${AAC[@]}" -f mpegts "$PHONE/recording.ts"
make "${BIG[@]}" "${TONE[@]}" "${H264[@]}" -c:a wmav2 -b:a 64k -ac 2 "$PHONE/wma-sound.mkv"
make "${BIG[@]}" "${TONE[@]}" "${TONE[@]}" -map 0:v -map 1:a -map 2:a "${H264[@]}" \
  -c:a:0 wmav2 -b:a:0 64k -c:a:1 aac -b:a:1 64k -ac 2 \
  -disposition:a:0 default -disposition:a:1 0 "$PHONE/wma-then-aac-sound.mkv"

make "${SMALL[@]}" "${BLIP[@]}" "${H264[@]}" "${AAC[@]}" -f mpegts "$CAST/picture.ts"
make "${SMALL[@]}" "${BLIP[@]}" "${H264[@]}" "${AAC[@]}" -f mpegts -mpegts_m2ts_mode 1 "$CAST/picture.m2ts"
make "${SMALL[@]}" "${BLIP[@]}" "${H264[@]}" "${AAC[@]}" -f flv "$CAST/picture.flv"
make "${SMALL[@]}" "${BLIP[@]}" -c:v mpeg2video -b:v 200k -c:a mp2 -b:a 64k -f mpeg "$CAST/picture.mpg"
make "${SMALL[@]}" "${BLIP[@]}" -c:v wmv2 -b:v 200k -c:a wmav2 -b:a 64k -f asf "$CAST/picture.wmv"
make "${SMALL[@]}" "${BLIP[@]}" -c:v mpeg4 -vtag XVID -q:v 10 -c:a libmp3lame -b:a 64k -f avi "$CAST/picture.avi"
make "${BLIP[@]}" "${AAC[@]}" -f mpegts "$CAST/radio.ts"
make "${BLIP[@]}" -c:a wmav2 -b:a 64k -f asf "$CAST/song.wma"
make "${BLIP[@]}" -c:a libmp3lame -b:a 64k -f mp3 "$CAST/song.mp3"

for clip in "$PHONE"/{recording.ts,wma-sound.mkv,wma-then-aac-sound.mkv} "$CAST"/{picture.*,radio.ts,song.*}; do
  echo "$(basename "$clip") $(stat -c %s "$clip") bytes:" \
    "$(ffprobe -v error -show_entries stream=codec_name -of csv=p=0 "$clip" | sort -u | paste -sd+)"
done
