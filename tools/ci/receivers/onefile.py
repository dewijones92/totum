"""Joins a picture and a sound in fMP4 pieces into one file with one index, without touching a sample: onefile.py picture sound out."""
import struct
import sys
from pathlib import Path


def boxes(data, at=0, end=None):
    end = len(data) if end is None else end
    while at + 8 <= end:
        size, kind = struct.unpack(">I4s", data[at:at + 8])
        head = 8
        if size == 1:
            size, head = struct.unpack(">Q", data[at + 8:at + 16])[0], 16
        yield kind.decode("latin1"), at, head, size or end - at
        at += size or end - at


def child(data, name, at=0, end=None):
    return [(a, h, s) for kind, a, h, s in boxes(data, at, end) if kind == name]


def inside(data, path, at=0, end=None):
    for name in path.split("/"):
        at, head, size = child(data, name, at, end)[0]
        at, end = at + head, at + size
    return at, end


def box(name, body):
    return struct.pack(">I", len(body) + 8) + name.encode() + body


class Half:
    def __init__(self, path):
        data = Path(path).read_bytes()
        self.data = data
        at, end = inside(data, "moov")
        self.moov = data[at:end]
        a, e = inside(self.moov, "trak/mdia/mdhd")
        self.scale = struct.unpack(">I", self.moov[a + (20 if self.moov[a] else 12):][:4])[0]
        self.pieces = []
        tops = list(boxes(data))
        for index, (kind, at, _, size) in enumerate(tops):
            if kind == "moof":
                t, _ = inside(data, "traf/tfdt", at + 8, at + size)
                start = struct.unpack(">Q" if data[t] else ">I", data[t + 4:t + (12 if data[t] else 8)])[0]
                assert tops[index + 1][0] == "mdat"
                self.pieces.append((start / self.scale, at, at + size + tops[index + 1][3]))

    def boxes_of(self, name, *path):
        at, end = inside(self.moov, path[0]) if path else (0, len(self.moov))
        return [bytearray(self.moov[a:a + s]) for a, _, s in child(self.moov, name, at, end)]


def as_track_two(piece):
    piece = bytearray(piece)
    at, head, size = child(piece, "moof")[0]
    traf, _ = inside(piece, "traf", at + head, at + size)
    struct.pack_into(">I", piece, traf + 12, 2)
    return piece


def main(picture, sound, out):
    video, audio = Half(picture), Half(sound)
    seconds = 600.0
    trak = audio.boxes_of("trak")[0]
    tkhd = child(trak, "tkhd", 8)[0][0]
    struct.pack_into(">I", trak, tkhd + (28 if trak[tkhd + 8] else 20), 2)
    trex = audio.boxes_of("trex", "mvex")[0]
    struct.pack_into(">I", trex, 12, 2)
    mvhd = video.boxes_of("mvhd")[0]
    movie_scale = struct.unpack(">I", mvhd[28 if mvhd[8] else 20:][:4])[0]
    mehd = box("mehd", struct.pack(">II", 0, int(seconds * movie_scale)))
    moov = box("moov", bytes(mvhd) + bytes(video.boxes_of("trak")[0]) + bytes(trak)
               + box("mvex", mehd + bytes(video.boxes_of("trex", "mvex")[0]) + bytes(trex)))
    groups, left = [], list(video.pieces)
    for n, (start, a, e) in enumerate(audio.pieces):
        until = audio.pieces[n + 1][0] if n + 1 < len(audio.pieces) else float("inf")
        mine = [p for p in left if p[0] < until]
        left = left[len(mine):]
        if not mine:
            groups[-1][1] += as_track_two(audio.data[a:e])
            continue
        groups.append([mine[0][0], b"".join([video.data[mine[0][1]:mine[0][2]], as_track_two(audio.data[a:e])]
                                            + [video.data[p[1]:p[2]] for p in mine[1:]])])
    starts = [g[0] for g in groups] + [seconds]
    refs = b"".join(struct.pack(">III", len(g[1]), int((starts[i + 1] - starts[i]) * video.scale), 0x90000000)
                    for i, g in enumerate(groups))
    sidx = box("sidx", struct.pack(">IIIIIHH", 0, 1, video.scale, 0, 0, 0, len(groups)) + refs)
    at, _, size = child(video.data, "ftyp")[0]
    with open(out, "wb") as file:
        file.write(video.data[at:at + size] + moov + sidx)
        for _, body in groups:
            file.write(body)
    print(f"{out}: {len(video.pieces)} pieces of picture, {len(audio.pieces)} of sound, {len(groups)} places to jump to")


main(*sys.argv[1:])
