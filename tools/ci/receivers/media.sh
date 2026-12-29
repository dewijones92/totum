#!/bin/bash
# Makes what ReceiverMatrixTest plays: media.sh <folder>. A film is green on the left and moves on the right, so a screenshot can tell.
set -eu
cd "$1"
mkdir -p live
make() { ffmpeg -y -hide_banner -loglevel error "$@" < /dev/null; }
picture="color=0x00A000:size=640x720:rate=30[l];testsrc2=size=640x720:rate=30[r];[l][r]hstack"
sound=(-c:a aac -b:a 128k -ac 2)
h264=(-c:v libx264 -preset veryfast -pix_fmt yuv420p -g 60)
film() { make -f lavfi -i "$picture" -f lavfi -i sine=frequency=440 -t "$1" "${@:2}"; }

film 120 "${h264[@]}" "${sound[@]}" video.mp4
film 10 "${h264[@]}" "${sound[@]}" short.mp4
film 120 -c:v libx265 -preset ultrafast -pix_fmt yuv420p -tag:v hvc1 -g 30 -x265-params log-level=error "${sound[@]}" camera.mp4
make -display_rotation:v:0 -90 -i camera.mp4 -c copy -tag:v hvc1 upright.mp4
make -f lavfi -i sine=frequency=330 -t 120 "${sound[@]}" song.m4a
make -f lavfi -i sine=frequency=330 -t 10 "${sound[@]}" short.m4a
make -f lavfi -i sine=frequency=220 -t 120 -c:a libmp3lame -b:a 128k podcast.mp3
make -f lavfi -i "$picture" -frames:v 1 photo.jpg
apart=(-c copy -movflags +empty_moov+default_base_moof+dash+global_sidx)
make -i video.mp4 -map 0:v "${apart[@]}+frag_keyframe" picture.mp4
make -i video.mp4 "${apart[@]}+frag_keyframe" pieces.mp4
make -i video.mp4 -c copy -movflags +empty_moov+default_base_moof+frag_keyframe noindex.mp4
make -i video.mp4 -map 0:a "${apart[@]}" -frag_duration 5000000 sound.m4a
# For the gap between two items: 12 s each, and a pitch of its own for each.
for n in 1 2; do
    make -f lavfi -i "$picture" -f lavfi -i "sine=frequency=$((440 * n))" -t 12 "${h264[@]}" "${sound[@]}" "gap-$n.mp4"
    make -i "gap-$n.mp4" -map 0:a -c copy "gap-$n.m4a"
    make -i "gap-$n.mp4" -map 0:v "${apart[@]}+frag_keyframe" "gap-$n-picture.mp4"
    make -i "gap-$n.mp4" -map 0:a "${apart[@]}" -frag_duration 5000000 "gap-$n-sound.m4a"
done
ls -l
