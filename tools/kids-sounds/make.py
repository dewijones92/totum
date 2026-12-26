"""Fetches the animals' own voices, and cuts and levels each one.

Usage: make.py <folder for the finished sounds>. Run from the top of the repository.
calls.tsv, which the app reads too, says where each comes from, its hash, and which piece of it is used.
"""

import csv
import hashlib
import sys
import tempfile
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent / "kids-voices"))

import sound  # noqa: E402

TABLE = Path("lib/kids/src/main/resources/kids/calls.tsv")
QUIETER_THAN_THE_WORDS = 6.0


def fetched(row, folder):
    path = Path(folder) / f"{row['id']}{Path(row['source']).suffix}"
    asked = urllib.request.Request(row["source"], headers={"User-Agent": "kids-sounds/1.0"})
    with urllib.request.urlopen(asked, timeout=60) as answer:
        path.write_bytes(answer.read())
    if hashlib.sha1(path.read_bytes()).hexdigest() != row["sha1"]:
        sys.exit(f"{row['source']} is not the recording it was")
    return path


def piece(samples, row):
    first = int(row["start_ms"]) * sound.RATE // 1000
    return samples[first : first + int(row["ms"]) * sound.RATE // 1000]


def main(out):
    with TABLE.open(encoding="utf-8", newline="") as file:
        rows = list(csv.DictReader(file, delimiter="\t"))
    with tempfile.TemporaryDirectory() as folder:
        for row in rows:
            made = Path(out) / f"{row['id']}.ogg"
            sound.finish(piece(sound.read(fetched(row, folder)), row), made, sound.LOUDNESS - QUIETER_THAN_THE_WORDS)
            print(row["id"], sound.facts(made))


if __name__ == "__main__":
    main(*sys.argv[1:])
