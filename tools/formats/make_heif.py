#!/usr/bin/env python3
"""Wraps one HEVC still in a HEIF file (`.heic`), because ffmpeg 6 has no HEIF muxer.

The still is encoded by ffmpeg's libx265 (the Annex B stream is read here), then written as the minimal HEIF an iPhone
photo reduces to: ftyp `heic`, a meta box (hdlr, pitm, iloc, iinf, iprp with ispe and hvcC) and an mdat holding the
length-prefixed slices. One image item, no tiles, no thumbnail, no Exif.

Usage: make_heif.py IN.png OUT.heic
"""
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

VPS, SPS, PPS = 32, 33, 34
PREFIX_SEI, SUFFIX_SEI = 39, 40
LENGTH_SIZE = 4


def box(kind: bytes, payload: bytes) -> bytes:
    return struct.pack(">I", 8 + len(payload)) + kind + payload


def full_box(kind: bytes, version: int, flags: int, payload: bytes) -> bytes:
    return box(kind, struct.pack(">I", (version << 24) | flags) + payload)


def split_annex_b(stream: bytes) -> list:
    starts = []
    index = 0
    while True:
        index = stream.find(b"\x00\x00\x01", index)
        if index < 0:
            break
        starts.append(index + 3)
        index += 3
    units = []
    for number, start in enumerate(starts):
        end = starts[number + 1] - 3 if number + 1 < len(starts) else len(stream)
        unit = stream[start:end]
        while unit.endswith(b"\x00"):
            unit = unit[:-1]
        units.append(unit)
    return units


def nal_type(unit: bytes) -> int:
    return (unit[0] >> 1) & 0x3F


def unescape(rbsp: bytes) -> bytes:
    out = bytearray()
    zeros = 0
    for value in rbsp:
        if zeros >= 2 and value == 3:
            zeros = 0
            continue
        out.append(value)
        zeros = zeros + 1 if value == 0 else 0
    return bytes(out)


def hvcc(vps: bytes, sps: bytes, pps: bytes) -> bytes:
    body = unescape(sps[2:])
    profile = body[1]
    compatibility = body[2:6]
    constraints = body[6:12]
    level = body[12]
    nested = body[0] & 1
    header = bytes([1, profile]) + compatibility + constraints + bytes([level])
    header += struct.pack(">H", 0xF000) + bytes([0xFC, 0xFC | 1, 0xF8 | 0, 0xF8 | 0]) + struct.pack(">H", 0)
    header += bytes([(1 << 3) | (nested << 2) | (LENGTH_SIZE - 1), 3])
    for kind, unit in ((VPS, vps), (SPS, sps), (PPS, pps)):
        header += bytes([0x80 | kind]) + struct.pack(">HH", 1, len(unit)) + unit
    return header


def encode(png: Path, work: Path) -> bytes:
    stream = work / "still.hevc"
    subprocess.run(
        ["ffmpeg", "-y", "-v", "error", "-i", str(png), "-frames:v", "1", "-c:v", "libx265", "-preset", "slow",
         "-crf", "24", "-pix_fmt", "yuv420p", "-x265-params", "log-level=error:repeat-headers=1:keyint=1:aud=0",
         "-f", "hevc", str(stream)],
        check=True,
    )
    return stream.read_bytes()


def heif(stream: bytes, width: int, height: int) -> bytes:
    units = split_annex_b(stream)
    by_type = {}
    slices = []
    for unit in units:
        kind = nal_type(unit)
        if kind in (VPS, SPS, PPS):
            by_type.setdefault(kind, unit)
        elif kind not in (PREFIX_SEI, SUFFIX_SEI) and kind < 32:
            slices.append(unit)
    if not slices or not all(kind in by_type for kind in (VPS, SPS, PPS)):
        raise ValueError("the HEVC stream has no parameter sets or no slices")
    payload = b"".join(struct.pack(">I", len(unit)) + unit for unit in slices)

    ftyp = box(b"ftyp", b"heic" + struct.pack(">I", 0) + b"mif1heic")

    def meta(offset: int) -> bytes:
        handler = full_box(b"hdlr", 0, 0, struct.pack(">I", 0) + b"pict" + bytes(12) + b"\x00")
        primary = full_box(b"pitm", 0, 0, struct.pack(">H", 1))
        location = full_box(
            b"iloc", 0, 0,
            bytes([0x44, 0x00]) + struct.pack(">H", 1) + struct.pack(">HHH", 1, 0, 1) + struct.pack(">II", offset, len(payload)),
        )
        entry = full_box(b"infe", 2, 0, struct.pack(">HH", 1, 0) + b"hvc1" + b"\x00")
        names = full_box(b"iinf", 0, 0, struct.pack(">H", 1) + entry)
        extent = full_box(b"ispe", 0, 0, struct.pack(">II", width, height))
        config = box(b"hvcC", hvcc(by_type[VPS], by_type[SPS], by_type[PPS]))
        properties = box(b"ipco", extent + config)
        association = full_box(b"ipma", 0, 0, struct.pack(">IHB", 1, 1, 2) + bytes([0x01, 0x82]))
        return full_box(b"meta", 0, 0, handler + primary + location + names + box(b"iprp", properties + association))

    size = len(ftyp) + len(meta(0)) + 8
    return ftyp + meta(size) + box(b"mdat", payload)


def main(argv: list) -> int:
    if len(argv) != 3:
        print(__doc__)
        return 2
    source, target = Path(argv[1]), Path(argv[2])
    width, height = (int(v) for v in subprocess.run(
        ["ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height", "-of", "csv=p=0:s=x",
         str(source)], capture_output=True, text=True, check=True).stdout.strip().split("x"))
    with tempfile.TemporaryDirectory() as folder:
        stream = encode(source, Path(folder))
    target.write_bytes(heif(stream, width, height))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
