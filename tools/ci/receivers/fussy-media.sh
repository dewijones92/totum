#!/bin/bash
# Makes the small files EverythingPlaysOnAFussyReceiverTest plays, and a few bad ones it must see through: fussy-media.sh <folder>
set -eu
cd "$1"
make() { ffmpeg -y -hide_banner -loglevel error "$@" < /dev/null; }
seconds=6
picture=(-f lavfi -i testsrc2=size=320x240:rate=25)
tone=(-f lavfi -i sine=frequency=440:sample_rate=48000)
film() { make "${picture[@]}" "${tone[@]}" -t $seconds -ac 2 "$@"; }
song() { make "${tone[@]}" -t $seconds -ac 2 "$@"; }
h264=(-c:v libx264 -preset veryfast -pix_fmt yuv420p -g 25)

film "${h264[@]}" -c:a aac h264-aac.mp4
make -i h264-aac.mp4 -c copy h264-aac.mkv
make -i h264-aac.mp4 -c copy h264-aac.ts
make -i h264-aac.mp4 -c:v copy -c:a ac3 h264-ac3.mkv
make -i h264-aac.mp4 -c:v copy -c:a dca -strict -2 h264-dts.mkv
make -i h264-aac.mp4 -c:v copy -c:a truehd -strict -2 h264-truehd.mkv
make -i h264-aac.mp4 -c:v copy -c:a pcm_s16le h264-pcm.mov
film -c:v libx264 -preset veryfast -pix_fmt yuv420p10le -g 25 -c:a aac h264-10.mkv
film -c:v libx265 -preset ultrafast -pix_fmt yuv420p -g 25 -x265-params log-level=error -c:a aac hevc-aac.mkv
film -c:v mpeg2video -b:v 1M -c:a mp2 mpeg2-mp2.ts
film -c:v mpeg4 -b:v 1M -c:a libmp3lame mpeg4-mp3.avi
film -c:v wmv2 -b:v 1M -c:a wmav2 wmv.wmv
film -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -b:v 500k -c:a libopus vp9-opus.webm
song -ar 96000 -c:a flac studio.flac
song -c:a libopus song.opus
song -c:a libmp3lame song.mp3
song -c:a pcm_s24le song.wav

# White and a beep for the second half of every second, with both beginning at the same moment.
half='between(mod(t,1),0.5,0.99)'
make -f lavfi -i "color=black:size=320x240:rate=50,drawbox=color=white:t=fill:enable='$half'" \
    -f lavfi -i "aevalsrc='sin(2*PI*440*t)*$half':s=48000" -t $seconds \
    -c:v libx265 -preset ultrafast -x265-params log-level=error -c:a aac in-step.mkv
make -i hevc-aac.mkv -an -c copy silent-hevc.mkv

make -f lavfi -i color=red:size=320x240:rate=25 "${tone[@]}" -t $seconds "${h264[@]}" -c:a aac bad-still.mp4
make "${picture[@]}" -f lavfi -i anullsrc=sample_rate=48000 -t $seconds "${h264[@]}" -c:a aac bad-silent.mp4
make -i h264-aac.mp4 -an -c copy bad-no-sound.mp4
make -t 3 "${picture[@]}" "${tone[@]}" -t $seconds "${h264[@]}" -c:a aac bad-half-a-picture.mp4
make "${picture[@]}" -t 3 "${tone[@]}" -t $seconds "${h264[@]}" -c:a aac bad-half-a-sound.mp4
ls -l
