#!/usr/bin/env bash
# The films that the TV app's tests play on the emulator, made anew in CI: every kind of picture and sound we could think of.
# usage: make-tv-clips.sh <folder>
# Three seconds of red, then three of blue, over a tone of 440 Hz, so that a test sees and hears whether it really plays.
# The name is <picture>.<sound>.<container>, and FilmsForTheTv.kt reads from it what is inside.
set -euo pipefail

folder=${1:?usage: make-tv-clips.sh <folder>}
mkdir -p "$folder"

films=(
  h264.aac.mp4 h264.aac.flv h264.aac.ts h264.ac3.mkv h264.ac3.ts h264.alac.mp4 h264.dts.mkv h264.eac3.mp4 h264.eac3.ts
  h264.flac.mkv h264.mp3.avi h264.opus.mkv h264.pcm.mkv h264.truehd.mkv h264.vorbis.mkv h264ten.flac.mkv
  hevc.aac.ts hevc.ac3.mp4 hevcten.eac3.mkv
  vp8.vorbis.webm vp9.opus.webm av1.opus.webm
  mpeg2.ac3.ts mpeg2.mp2.mpg xvid.mp3.avi
)

picture() {
  case "$1" in
    h264) echo "-c:v libx264 -preset veryfast -bf 0 -pix_fmt yuv420p" ;;
    h264ten) echo "-c:v libx264 -preset veryfast -bf 0 -pix_fmt yuv420p10le" ;;
    hevc) echo "-c:v libx265 -preset ultrafast -pix_fmt yuv420p -x265-params log-level=error" ;;
    hevcten) echo "-c:v libx265 -preset ultrafast -pix_fmt yuv420p10le -x265-params log-level=error" ;;
    vp8) echo "-c:v libvpx -deadline realtime -b:v 300k -pix_fmt yuv420p" ;;
    vp9) echo "-c:v libvpx-vp9 -deadline realtime -b:v 300k -pix_fmt yuv420p" ;;
    av1) echo "-c:v libaom-av1 -usage realtime -cpu-used 8 -b:v 300k -pix_fmt yuv420p" ;;
    mpeg2) echo "-c:v mpeg2video -b:v 800k -pix_fmt yuv420p" ;;
    xvid) echo "-c:v mpeg4 -vtag XVID -q:v 5 -pix_fmt yuv420p" ;;
    *) echo "no such picture: $1" >&2; return 1 ;;
  esac
}

sound() {
  case "$1" in
    aac) echo "-c:a aac -b:a 96k -ac 2" ;;
    ac3) echo "-c:a ac3 -b:a 384k -ac 6" ;;
    eac3) echo "-c:a eac3 -b:a 256k -ac 6" ;;
    alac) echo "-c:a alac -ac 2" ;;
    dts) echo "-c:a dca -strict -2 -b:a 768k -ac 2" ;;
    truehd) echo "-c:a truehd -strict -2 -ac 2" ;;
    flac) echo "-c:a flac -sample_fmt s16 -ac 2" ;;
    mp2) echo "-c:a mp2 -b:a 192k -ac 2" ;;
    mp3) echo "-c:a libmp3lame -b:a 128k -ac 2" ;;
    opus) echo "-c:a libopus -b:a 96k -ac 2" ;;
    vorbis) echo "-c:a libvorbis -b:a 96k -ac 2" ;;
    pcm) echo "-c:a pcm_s16le -ac 2" ;;
    *) echo "no such sound: $1" >&2; return 1 ;;
  esac
}

for film in "${films[@]}"; do
  IFS=. read -r kind track container <<< "$film"
  read -ra shows <<< "$(picture "$kind")"
  read -ra sounds <<< "$(sound "$track")"
  as=()
  if [ "$container" = mp4 ]; then as=(-movflags +faststart); fi
  if [ "$container" = mpg ]; then as=(-f vob); fi
  if [ "$film" = hevc.ac3.mp4 ]; then as+=(-tag:v hvc1); fi
  speakers="stereo|c0=c0|c1=c0"
  if [ "${sounds[-1]}" = 6 ]; then speakers="5.1|c0=c0|c1=c0|c2=c0|c3=c0|c4=c0|c5=c0"; fi
  ffmpeg -nostdin -v error -y \
    -f lavfi -i "color=red:size=320x180:rate=25:duration=3" -f lavfi -i "color=blue:size=320x180:rate=25:duration=3" \
    -f lavfi -i "sine=frequency=440:sample_rate=48000:duration=6" \
    -filter_complex "[0:v][1:v]concat=n=2:v=1:a=0[v];[2:a]volume=12dB,pan=${speakers}[a]" -map "[v]" -map "[a]" \
    "${shows[@]}" -g 25 "${sounds[@]}" ${as[@]+"${as[@]}"} "$folder/$film"
  echo "$film $(stat -c %s "$folder/$film") bytes: $(ffprobe -v error -show_entries stream=codec_name,profile -of csv=p=0 \
    "$folder/$film" | paste -sd+)"
done
