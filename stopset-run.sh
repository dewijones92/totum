#!/bin/bash
set -u
export TOTUM_RECEIVER_OUT=$PWD/seen; mkdir -p seen film
second="drawbox=x=0:y=240:w=142:h=240:t=fill:color=0xFF00FF,drawbox=x=1136:y=240:w=142:h=240:t=fill:color=0xFF00FF"
for bit in 0 1 2 3 4 5 6; do x=$((142 + bit * 142)); second+=",drawbox=x=$x:y=240:w=142:h=240:t=fill:color=0x0000C8,drawbox=x=$x:y=240:w=142:h=240:t=fill:color=0xDCDC00:enable='gte(mod(floor(t/$((1 << bit))),2),1)'"; done
ffmpeg -y -loglevel error -f lavfi -i "color=0x007800:size=1280x720:rate=25,$second" -f lavfi -i sine=frequency=440 -t 60 \
  -c:v libx264 -preset veryfast -pix_fmt yuv420p -g 25 -c:a aac -b:a 128k -ac 2 -f hls -hls_time 1 -hls_playlist_type vod -hls_list_size 0 film/film.m3u8 < /dev/null || exit 1
. tools/ci/receivers/castbay.sh
start_receiver || { adb logcat -d > seen/logcat.txt; exit 1; }
timeout 1200 python3 stopset.py seen film "$1" "$2" 2>&1 | tee seen/report.txt
