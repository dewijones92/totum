#!/bin/bash
# The ten minutes of sound ShapeBenchTest plays, in every shape: shapes.sh <the folder media.sh filled>
set -eu
here=$(dirname "$(realpath "$0")")
cd "$1"
mkdir -p shapes/ts shapes/adts shapes/timed
make() { ffmpeg -y -hide_banner -loglevel error "$@" < /dev/null; }
cd shapes
make -f lavfi -i sine=frequency=330 -t 600 -c:a aac -b:a 128k -ac 2 -movflags +faststart whole.m4a
make -i whole.m4a -c:a libmp3lame -b:a 128k whole.mp3
make -i whole.m4a -c copy -f hls -hls_time 4 -hls_playlist_type vod ts/index.m3u8
make -i whole.m4a -c copy -f segment -segment_time 4 -segment_format adts -segment_list_type m3u8 -segment_list adts/index.m3u8 adts/%d.aac
python3 -I "$here/timed.py" adts timed
head -9 ts/index.m3u8 adts/index.m3u8 timed/index.m3u8
ls | head -20
ffprobe -hide_banner timed/3.aac 2>&1 | tail -4
