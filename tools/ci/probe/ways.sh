#!/bin/bash
# ways.sh <film.mp4> <folder>: the same film and song in every kind of stream that could be sent
set -eu
film=$(realpath "$1"); mkdir -p "$2"; cd "$2"
ff() { ffmpeg -y -hide_banner -loglevel error "$@"; }
cp "$film" film.mp4
ff -i film.mp4 -vn -c copy song.m4a
ff -i film.mp4 -vn -c:a libmp3lame -b:a 128k song.mp3
ff -i film.mp4 -c copy -movflags +empty_moov+default_base_moof+dash+global_sidx+frag_keyframe frag.mp4
hls="-f hls -hls_playlist_type vod -hls_time 4 -hls_list_size 0 -hls_segment_type fmp4"
mkdir -p fs fv ts tv ad
ff -i film.mp4 -vn -c copy $hls -hls_segment_filename fs/s%d.m4s -hls_fmp4_init_filename init.mp4 fs/a.m3u8
ff -i film.mp4 -an -c copy $hls -hls_segment_filename fv/s%d.m4s -hls_fmp4_init_filename init.mp4 fv/v.m3u8
piece() { cat "$1/init.mp4" "$1/s$2.m4s" > piece.mp4; }
for f in fs/s*.m4s; do n=${f//[^0-9]/}; piece fs $n
    ff -copyts -i piece.mp4 -c copy -muxdelay 0 -muxpreload 0 -f mpegts ts/s$n.ts
    ff -copyts -i piece.mp4 -c copy -f adts ad/s$n.adts; done
for f in fv/s*.m4s; do n=${f//[^0-9]/}; piece fv $n
    ff -copyts -i piece.mp4 -c copy -muxdelay 0 -muxpreload 0 -f mpegts tv/s$n.ts; done
python3 - <<'P'
import re
def again(src, dst):
    t = open(src).read(); m = re.search(r"#EXT-X-MAP.*\n", t)[0]
    open(dst, "w").write(t.replace(m, "").replace("#EXTINF", m + "#EXTINF"))
again("fs/a.m3u8", "fs/again.m3u8"); again("fv/v.m3u8", "fv/again.m3u8")
def pieces(src, dst, end):
    t = re.sub(r"#EXT-X-MAP.*\n", "", open(src).read())
    open(dst, "w").write(re.sub(r"s(\d+)\.m4s", r"s\1." + end, t))
pieces("fs/a.m3u8", "ts/a.m3u8", "ts"); pieces("fv/v.m3u8", "tv/v.m3u8", "ts"); pieces("fs/a.m3u8", "ad/a.m3u8", "aac")
at = 0.0
for i, d in enumerate(re.findall(r"#EXTINF:([\d.]+)", open("fs/a.m3u8").read())):
    body = b"com.apple.streaming.transportStreamTimestamp\0" + int(at * 90000).to_bytes(8, "big"); at += float(d)
    frame = b"PRIV" + len(body).to_bytes(4, "big") + b"\0\0" + body
    tag = b"ID3\x04\0\0" + bytes([0, 0, len(frame) >> 7, len(frame) & 127]) + frame
    open(f"ad/s{i}.aac", "wb").write(tag + open(f"ad/s{i}.adts", "rb").read())
def master(name, v, a):
    open(name, "w").write(f'#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="s",NAME="T",DEFAULT=YES,AUTOSELECT=YES,URI="{a}"\n#EXT-X-STREAM-INF:BANDWIDTH=2000000,CODECS="avc1.64001f,mp4a.40.2",AUDIO="s"\n{v}\n')
master("today.m3u8", "fv/v.m3u8", "fs/a.m3u8"); master("again.m3u8", "fv/again.m3u8", "fs/again.m3u8")
master("ts-ts.m3u8", "tv/v.m3u8", "ts/a.m3u8"); master("ts-adts.m3u8", "tv/v.m3u8", "ad/a.m3u8")
P
rm -f piece.mp4; ls
