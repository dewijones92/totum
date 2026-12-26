#!/bin/bash
# Ten minutes whose picture and sound come apart: shapes.sh <the folder media.sh filled>
set -eu
cd "$1"
mkdir -p shapes
make() { ffmpeg -y -hide_banner -loglevel error "$@" < /dev/null; }
apart=(-c copy -movflags +empty_moov+default_base_moof+dash+global_sidx)
make -stream_loop 5 -i video.mp4 -c copy -t 600 shapes/long.mp4
cd shapes
make -i long.mp4 -map 0:v "${apart[@]}+frag_keyframe" picture.mp4
make -i long.mp4 -map 0:a "${apart[@]}" -frag_duration 5000000 sound.m4a
ls -l
