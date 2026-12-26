#!/bin/bash
set -u
here=$(dirname "$(realpath "$0")"); w=$PWD/w; mkdir -p $w/m; cd $w/m
ff() { ffmpeg -y -hide_banner -loglevel error "$@" || { echo "::error::$*"; exit 1; }; }
ff -f lavfi -i testsrc2=size=640x360:rate=25:duration=60 -f lavfi -i sine=frequency=440:duration=60 -c:v libx264 -preset veryfast -pix_fmt yuv420p -g 50 -c:a aac -ac 2 film.mp4
bash $here/ways.sh film.mp4 $w/m/ways || exit 1; cd $w/m/ways
python3 $here/serve.py $w/m/ways & sleep 1
cd $w; [ -d ff ] || git clone -q --filter=blob:none https://github.com/FFmpeg/FFmpeg ff
for v in n5.1.6 n6.0.1 n6.1.2 n7.1.1 n8.0; do
  (cd ff && git checkout -qf $v && git clean -qfdx && ./configure --prefix=$w/$v --disable-programs --disable-doc --disable-everything --disable-x86asm --enable-network \
    --enable-demuxer=hls,mov,mpegts,aac --enable-protocol=http,tcp,file --enable-parser=h264,aac --enable-decoder=h264,aac --enable-bsf=aac_adtstoasc,h264_mp4toannexb > /dev/null 2>$w/err.txt && make -j4 install > /dev/null 2>>$w/err.txt) || { tail -5 $w/err.txt; continue; }
  PKG_CONFIG_PATH=$w/$v/lib/pkgconfig gcc -w $here/probe.c -o probe-$v $(PKG_CONFIG_PATH=$w/$v/lib/pkgconfig pkg-config --static --cflags --libs libavformat libavcodec libavutil) || continue
  for m in fs/a fs/again ad/a ts/a today again ts-ts ts-adts; do
    for ops in "music-open r3 s1 r1 s0 r300" "kept-place r3 s20000 r200" "seeks r300 s30000 r100 s10000 r100 s11000 r100 s50000 r100"; do
      set -- $ops; n=$1; shift
      printf '%-7s %-9s %-11s ' $v $m $n; timeout 60 ./probe-$v http://127.0.0.1:9000/$m.m3u8 "$@" 2>/dev/null || echo "   (exit $?)"
    done
  done
  for m in film.mp4 frag.mp4 song.m4a; do printf '%-7s %-9s seeks ' $v $m; timeout 60 ./probe-$v http://127.0.0.1:9000/$m r3 s1 r1 s0 r300 s30000 r100 s10000 r100 s50000 r100 2>/dev/null || echo; done
done
kill %1
