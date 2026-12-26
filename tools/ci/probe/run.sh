#!/bin/bash
set -u
here=$(dirname "$(realpath "$0")"); w=$PWD/w; mkdir -p $w/m; cd $w/m
ff() { ffmpeg -y -hide_banner -loglevel error "$@" || { echo "::error::$*"; exit 1; }; }
ff -f lavfi -i testsrc2=size=640x360:rate=25:duration=60 -f lavfi -i sine=frequency=440:duration=60 -c:v libx264 -preset veryfast -pix_fmt yuv420p -g 50 -c:a aac -ac 2 film.mp4
ff -i film.mp4 -vn -c copy song.m4a
hls="-f hls -hls_playlist_type vod -hls_time 4 -hls_list_size 0"
mkdir -p fs fv ts tv ad
ff -i film.mp4 -vn -c copy $hls -hls_segment_type fmp4 -hls_segment_filename fs/s%d.m4s -hls_fmp4_init_filename init.mp4 fs/a.m3u8
ff -i film.mp4 -an -c copy $hls -hls_segment_type fmp4 -hls_segment_filename fv/s%d.m4s -hls_fmp4_init_filename init.mp4 fv/v.m3u8
ff -i film.mp4 -vn -c copy $hls -hls_segment_filename ts/s%d.ts ts/a.m3u8
ff -i film.mp4 -an -c copy $hls -hls_segment_filename tv/s%d.ts tv/v.m3u8
ff -i film.mp4 -vn -c copy -f segment -segment_time 4 -segment_format adts -segment_list ad/plain.csv ad/s%d.aac
python3 - <<'P'
import glob, os, re
def again(src, dst):
    t = open(src).read(); m = re.search(r"#EXT-X-MAP.*\n", t)[0]
    open(dst, "w").write(t.replace(m, "").replace("#EXTINF", m + "#EXTINF"))
again("fs/a.m3u8", "fs/again.m3u8"); again("fv/v.m3u8", "fv/again.m3u8")
out = ["#EXTM3U", "#EXT-X-VERSION:7", "#EXT-X-PLAYLIST-TYPE:VOD", "#EXT-X-TARGETDURATION:5", "#EXT-X-MEDIA-SEQUENCE:0"]
for line in open("ad/plain.csv"):
    n, a, b = line.strip().split(",")[:3] if "," in line else (line.strip(), None, None)
    i = int(re.search(r"\d+", n)[0]); a = float(a) if a else i * 4.0; b = float(b) if b else a + 4
    body = b"com.apple.streaming.transportStreamTimestamp\0" + int(a * 90000).to_bytes(8, "big")
    frame = b"PRIV" + len(body).to_bytes(4, "big") + b"\0\0" + body
    tag = b"ID3\x04\0\0" + bytes([0, 0, len(frame) >> 7, len(frame) & 127]) + frame
    d = open("ad/" + os.path.basename(n), "rb").read(); open(f"ad/t{i}.aac", "wb").write(tag + d)
    out += [f"#EXTINF:{b - a:.3f},", f"t{i}.aac"]
open("ad/a.m3u8", "w").write("\n".join(out + ["#EXT-X-ENDLIST", ""]))
def master(name, v, a):
    open(name, "w").write(f'#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="s",NAME="T",DEFAULT=YES,AUTOSELECT=YES,URI="{a}"\n#EXT-X-STREAM-INF:BANDWIDTH=2000000,CODECS="avc1.64001e,mp4a.40.2",RESOLUTION=640x360,AUDIO="s"\n{v}\n')
master("today.m3u8", "fv/v.m3u8", "fs/a.m3u8"); master("again.m3u8", "fv/again.m3u8", "fs/again.m3u8")
master("ts-ts.m3u8", "tv/v.m3u8", "ts/a.m3u8"); master("ts-adts.m3u8", "tv/v.m3u8", "ad/a.m3u8")
P
cp "ad/plain.csv" /dev/stdout | head -2
python3 $here/serve.py $w/m & sleep 1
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
  for m in film.mp4 song.m4a; do printf '%-7s %-9s seeks ' $v $m; timeout 60 ./probe-$v http://127.0.0.1:9000/$m r3 s1 r1 s0 r300 s30000 r100 s10000 r100 s50000 r100 2>/dev/null || echo; done
done
kill %1
