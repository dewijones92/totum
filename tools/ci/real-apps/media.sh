#!/bin/bash
# media.sh <folder>: what the phone app plays to the real receivers. Everything is made here.
# The film writes its own second across its middle: magenta, seven blocks (yellow is 1, blue is 0, the smallest first), magenta.
# Two minutes, because three journeys share it and a slow machine must not reach its end before the last of them.
# So one picture of a screen says that the film is there, how far it is and, with a second one, that it moves.
set -eu
mkdir -p "$1"
cd "$1"
make() { ffmpeg -y -hide_banner -loglevel error "$@" < /dev/null; }
box() { echo "drawbox=x=$1:y=240:w=142:h=240:t=fill:color=$2"; }
second="$(box 0 0xFF00FF),$(box 1136 0xFF00FF)"
for bit in 0 1 2 3 4 5 6; do
    x=$((142 + bit * 142))
    second+=",$(box $x 0x0000C8),$(box $x 0xDCDC00):enable='gte(mod(floor(t/$((1 << bit))),2),1)'"
done
h264=(-c:v libx264 -preset veryfast -pix_fmt yuv420p -g 25)
sound=(-c:a aac -b:a 128k -ac 2)
film() {
    make -f lavfi -i "color=0x007800:size=1280x720:rate=25,$second" -f lavfi -i "sine=frequency=$3" -t "$2" \
        "${h264[@]}" "${sound[@]}" -metadata title="$1" "$1.mp4"
}
song() { make -f lavfi -i "sine=frequency=$3" -t "$2" "${sound[@]}" -metadata title="$1" "$1.m4a"; }
film "Film with seconds" 120 440
# DTS is never sent as it is, so Totum makes this sound itself. It is so quiet that a boost has much to lift.
make -f lavfi -i "color=0x007800:size=1280x720:rate=25,$second" -f lavfi -i "sine=frequency=440,volume=-30dB" -t 120 \
    "${h264[@]}" -c:a dca -strict -2 -b:a 768k -ar 48000 -ac 2 -metadata title="Film with a quiet sound" "Film with a quiet sound.mkv"
song "Song of one note" 60 330
song "First of two" 30 262
song "Song that is gone" 20 294
song "Second of two" 20 392
ls -l
