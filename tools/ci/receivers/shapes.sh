#!/bin/bash
# The ten minutes ShapeBenchTest plays, in every shape: shapes.sh <the folder media.sh filled>
set -eu
here=$(dirname "$(realpath "$0")")
cd "$1"
mkdir -p shapes/ts shapes/map
make() { ffmpeg -y -hide_banner -loglevel error "$@" < /dev/null; }
apart=(-c copy -movflags +empty_moov+default_base_moof+dash+global_sidx)
make -stream_loop 9 -i video.mp4 -c copy -t 600 shapes/long.mp4
cd shapes
make -i long.mp4 -map 0:v "${apart[@]}+frag_keyframe" picture.mp4
make -i long.mp4 -map 0:a "${apart[@]}" -frag_duration 5000000 sound.m4a
both=(-i picture.mp4 -i sound.m4a -map 0:v -map 1:a -c copy)
make "${both[@]}" -movflags +faststart whole.mp4
python3 -I "$here/onefile.py" picture.mp4 sound.m4a onefile.mp4
make "${both[@]}" -f hls -hls_time 4 -hls_playlist_type vod ts/index.m3u8
make "${both[@]}" -f hls -hls_time 4 -hls_playlist_type vod -hls_segment_type fmp4 -hls_fmp4_init_filename init.mp4 map/index.m3u8
map=$(grep EXT-X-MAP map/index.m3u8)
sed -i -e '/EXT-X-MAP/d' -e "s|^#EXTINF|$map\n&|" map/index.m3u8
head -12 map/index.m3u8
ls -l
for at in 0 300 597; do
    ffmpeg -hide_banner -ss "$at" -i onefile.mp4 -t 3 -f null - 2>&1 < /dev/null | grep -E "Duration|Stream|frame=|rror" | tail -6
done
