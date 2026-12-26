"""Puts before each ADTS piece the ID3 tag that says its time, as RFC 8216 3.4 asks: timed.py from to"""
import re
import struct
import sys
from pathlib import Path


def length(n):
    return bytes([(n >> 21) & 127, (n >> 14) & 127, (n >> 7) & 127, n & 127])


def tag(seconds):
    body = b"com.apple.streaming.transportStreamTimestamp\0" + struct.pack(">Q", round(seconds * 90000) & (2 ** 33 - 1))
    frame = b"PRIV" + length(len(body)) + b"\0\0" + body
    return b"ID3\4\0\0" + length(len(frame)) + frame


source, to = Path(sys.argv[1]), Path(sys.argv[2])
playlist = (source / "index.m3u8").read_text()
at = 0.0
for seconds, name in re.findall(r"#EXTINF:([0-9.]+),.*\n(\S+)", playlist):
    (to / name).write_bytes(tag(at) + (source / name).read_bytes())
    at += float(seconds)
(to / "index.m3u8").write_text(playlist)
