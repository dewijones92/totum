#!/usr/bin/env python3
"""Makes a film DVD of a country with 60 Hz out of a small .mpg from ffmpeg, which cannot write one itself.

Such a disc holds 24 pictures a second and says 30: every other picture asks to be shown for three fields and not two.
So this turns the picture rate into 30000/1001, sets that wish on every other picture, and moves the few times that the
file has to where the pictures are then shown. The pictures themselves stay as they are.

    tools/ci/three-two.py odd-mpeg2.mpg odd-three-two.mpg
"""
import re
import sys

FIELD = 90_000 * 1001 / 60_000


def payload(data):
    """The film's own bytes, where each stands in the file, and the header of each packet with a time."""
    film, places, timed, at = bytearray(), [], [], 0
    while at < len(data) - 4:
        code = data[at + 3]
        if code == 0xBA:
            at += 14 + (data[at + 13] & 7)
            continue
        if code == 0xB9:
            break
        end = at + 6 + int.from_bytes(data[at + 4:at + 6], "big")
        if code == 0xE0:
            if data[at + 7] & 0x80:
                timed.append((len(film), at + 9, bool(data[at + 7] & 0x40)))
            first = at + 9 + data[at + 8]
            film += data[first:end]
            places += range(first, end)
        at = end
    return film, places, timed


def time_at(data, at):
    b = data[at:at + 5]
    return (b[0] >> 1 & 7) << 30 | b[1] << 22 | b[2] >> 1 << 15 | b[3] << 7 | b[4] >> 1


def write_time(data, at, time):
    data[at] = data[at] & 0xF1 | (time >> 30 & 7) << 1
    data[at + 1:at + 5] = bytes((time >> 22 & 0xFF, time >> 14 & 0xFE | 1, time >> 7 & 0xFF, time << 1 & 0xFE | 1))


def main(source, to):
    data = bytearray(open(source, "rb").read())
    film, places, timed = payload(data)

    def change(at, keep, put):
        data[places[at]] = film[at] & keep | put

    group, pictures = 0, []
    for found in re.finditer(rb"\x00\x00\x01([\x00\xb3\xb5\xb8])", film):
        at, code = found.start(), film[found.start() + 3]
        if code == 0xB3:
            change(at + 7, 0xF0, 4)
        elif code == 0xB8:
            group = len(pictures)
        elif code == 0x00:
            pictures.append((at, group + (film[at + 4] << 2 | film[at + 5] >> 6)))
        elif film[at + 4] >> 4 == 1:
            change(at + 5, 0xF7, 0)
        elif film[at + 4] >> 4 == 8:
            shown = pictures[-1][1] % 4
            change(at + 7, 0x7D, (0x80 if shown in (0, 3) else 0) | (0x02 if shown in (0, 2) else 0))

    begins = time_at(data, timed[0][1])
    for start, at, stored_too in timed:
        shown = next(index for begin, index in pictures if begin + 3 >= start)
        fields = shown * 2 + (shown + 1) // 2
        now = round(begins + fields * FIELD)
        if stored_too:
            write_time(data, at + 5, max(0, now - time_at(data, at) + time_at(data, at + 5)))
        write_time(data, at, now)
    open(to, "wb").write(data)


if __name__ == "__main__":
    main(*sys.argv[1:3])
