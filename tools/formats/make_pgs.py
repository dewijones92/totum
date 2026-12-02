#!/usr/bin/env python3
"""Writes a small PGS (Blu-ray bitmap subtitle, `.sup`) stream, because ffmpeg has a PGS decoder and no encoder.

Each cue is one display set (presentation, window, palette, object, end) showing a striped box, then a second
display set that clears it. The picture is a placeholder; what matters is that a player finds a real
`S_HDMV/PGS` track with real cues on it. No text is rendered.

Usage: make_pgs.py OUT.sup [WIDTH HEIGHT]   (cues at 2 s, 8 s and 14 s, each shown for 4 s)
"""
import struct
import sys

PCS, WDS, PDS, ODS, END = 0x16, 0x17, 0x14, 0x15, 0x80
CLOCK = 90_000
CUES = ((2.0, 6.0), (8.0, 12.0), (14.0, 18.0))
BOX_W, BOX_H = 600, 100
STRIPE = 50


def segment(kind: int, pts: float, payload: bytes) -> bytes:
    ticks = int(round(pts * CLOCK))
    return b"PG" + struct.pack(">IIBH", ticks, 0, kind, len(payload)) + payload


def rle_line() -> bytes:
    line = b""
    for index in range(BOX_W // STRIPE):
        line += bytes([0x00, 0x80 | STRIPE, 1 + index % 2])
    return line + b"\x00\x00"


def display_set(pts: float, number: int, width: int, height: int, shown: bool) -> bytes:
    objects = 1 if shown else 0
    x, y = (width - BOX_W) // 2, height - BOX_H - 40
    pcs = struct.pack(">HHBHBBBB", width, height, 0x10, number, 0x80 if shown else 0x00, 0, 0, objects)
    if shown:
        pcs += struct.pack(">HBBHH", 0, 0, 0, x, y)
    out = segment(PCS, pts, pcs)
    out += segment(WDS, pts, struct.pack(">BBHHHH", 1, 0, x, y, BOX_W, BOX_H))
    if shown:
        palette = struct.pack(">BB", 0, 0) + bytes([1, 235, 128, 128, 255]) + bytes([2, 210, 146, 16, 255])
        out += segment(PDS, pts, palette)
        data = rle_line() * BOX_H
        header = struct.pack(">HBB", 0, 0, 0xC0) + (len(data) + 4).to_bytes(3, "big") + struct.pack(">HH", BOX_W, BOX_H)
        out += segment(ODS, pts, header + data)
    return out + segment(END, pts, b"")


def sup(width: int = 1280, height: int = 720) -> bytes:
    out = display_set(0.0, 0, width, height, False)
    number = 1
    for start, end in CUES:
        out += display_set(start, number, width, height, True)
        out += display_set(end, number + 1, width, height, False)
        number += 2
    return out


def main(argv: list) -> int:
    if len(argv) not in (2, 4):
        print(__doc__)
        return 2
    width, height = (int(argv[2]), int(argv[3])) if len(argv) == 4 else (1280, 720)
    with open(argv[1], "wb") as handle:
        handle.write(sup(width, height))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
