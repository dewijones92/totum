#!/bin/sh
# Makes the small films of ThePhoneConvertsAPictureTest: red, green, blue, yellow, cyan and magenta for a second each, with
# a white band along the top. Needs an ffmpeg with x265. They are kept in the repo, so this runs only to make them anew.
#   tools/ci/make-odd-films.sh core/playback/src/androidTest/assets
set -eu
to="$1"

colours() { # width height
  n=0 in= names=
  for colour in red lime blue yellow cyan magenta; do
    in="${in}color=c=${colour}:s=$1x$2:r=25:d=1[c${n}];" names="${names}[c${n}]" n=$((n + 1))
  done
  echo "${in}${names}concat=n=6,drawbox=x=0:y=0:w=iw:h=24:color=white:t=fill"
}

make() { # name video-options...
  name="$1"
  shift
  ffmpeg -hide_banner -loglevel error -y "$@" "${to}/${name}"
}

hevc="-c:v libx265 -tag:v hvc1 -preset fast"
sound="-f lavfi -i sine=440:d=6:r=48000"

# shellcheck disable=SC2086 # the options are meant to be split
{
  make odd-hevc.mp4 $sound -filter_complex "$(colours 320 180),format=yuv420p[v]" -map '[v]' -map 0:a \
    $hevc -x265-params log-level=error -c:a aac
  # One grey of 100 nits, as HDR10 writes it: 0.508 of the way from black to white. VP9, because the emulator has no
  # decoder for HEVC in 10 bits.
  make odd-hdr10.webm $sound -filter_complex "color=c=gray:s=320x180:r=25:d=6,format=yuv420p10le,geq=lum=509:cb=512:cr=512,\
setparams=range=tv:color_primaries=bt2020:color_trc=smpte2084:colorspace=bt2020nc[v]" -map '[v]' -map 0:a \
    -c:v libvpx-vp9 -profile:v 2 -b:v 100k -deadline good -cpu-used 4 \
    -color_range tv -color_primaries bt2020 -color_trc smpte2084 -colorspace bt2020nc -c:a libopus
  # Shot upright: the picture lies on its side in the file, and the file says how to turn it.
  make odd-lying.mp4 $sound -filter_complex "$(colours 180 320),transpose=2,format=yuv420p[v]" -map '[v]' -map 0:a \
    $hevc -x265-params log-level=error -c:a aac
  mv "${to}/odd-lying.mp4" "${to}/odd-lying-untold.mp4"
  make odd-lying.mp4 -display_rotation:v:0 -90 -i "${to}/odd-lying-untold.mp4" -map 0 -c copy
  rm "${to}/odd-lying-untold.mp4"
  make odd-mpeg4.avi $sound -filter_complex "$(colours 320 180),format=yuv420p[v]" -map '[v]' -map 0:a \
    -c:v mpeg4 -vtag XVID -q:v 4 -c:a libmp3lame
  make odd-mpeg2.mpg $sound -filter_complex "$(colours 320 180),format=yuv420p[v]" -map '[v]' -map 0:a \
    -c:v mpeg2video -bf 2 -q:v 4 -c:a mp2 -f vob
  "$(dirname "$0")/three-two.py" "${to}/odd-mpeg2.mpg" "${to}/odd-three-two.mpg"
  # The same picture as a TV broadcast is recorded, smaller because only its end is looked at.
  make odd-mpeg2.ts $sound -filter_complex "$(colours 160 90),format=yuv420p[v]" -map '[v]' -map 0:a \
    -c:v mpeg2video -bf 2 -q:v 12 -c:a mp2 -b:a 64k -f mpegts
  # Dolby sound as a DVD has it, with four bytes of the DVD before each piece. It rises, so that no two frames are alike.
  make odd-dvd-dolby.mpg -f lavfi -i 'aevalsrc=0.3*sin(2*PI*(200*t+50*t*t)):s=48000:d=6' \
    -filter_complex "$(colours 160 90),format=yuv420p[v]" -map '[v]' -map 0:a \
    -c:v mpeg2video -bf 2 -q:v 12 -c:a ac3 -ac 2 -b:a 192k -f vob
  # Taken in two halves: every other line is of another moment, here a dark one.
  make odd-halves.mpg $sound -filter_complex "$(colours 352 288),format=yuv420p,\
geq=lum='if(mod(Y,2),16,lum(X,Y))':cb='cb(X,Y)':cr='cr(X,Y)',setfield=tff[v]" -map '[v]' -map 0:a \
    -c:v mpeg2video -flags +ildct+ilme -q:v 2 -c:a mp2 -f vob
  # The picture stops while the sound goes on: red for two seconds, nothing until the tenth, then blue for one.
  make odd-stands.mp4 -f lavfi -t 80 -i anullsrc=r=48000:cl=mono -filter_complex "color=c=red:s=320x180:r=25:d=2[a];\
color=c=blue:s=320x180:r=25:d=1[b];[a][b]concat=n=2,setpts='if(lt(T,2),PTS,PTS+8/TB)',format=yuv420p[v]" \
    -map '[v]' -map 0:a -fps_mode vfr $hevc -x265-params log-level=error -c:a aac -b:a 32k
  make odd-h264-10bit.mp4 $sound -filter_complex "$(colours 320 180),format=yuv420p10le[v]" -map '[v]' -map 0:a \
    -c:v libx264 -preset fast -c:a aac
}
