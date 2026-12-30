#!/usr/bin/env python3
"""Makes the MP3 pieces of RealPiecesAreLaidSampleForSampleTest, with the encoder and settings of a karaoke page.

Three made-up parts of three seconds, each a tone that rises in its own way, in two pieces that overlap by half a
second. Needs ffmpeg with libmp3lame. Usage: made-up-parts.py <folder>
"""
import array
import math
import subprocess
import sys
from pathlib import Path

RATE = 44_100
PIECES = [(0, 77_175), (55_125, 77_175)]
PARTS = {"voice": ("96k", [(300, 700)]), "piano": ("160k", [(500, 500), (800, 300)]), "guide": ("80k", [(1_100, 200)])}


def sample(at, start, rise):
    t = at / RATE
    return 0.3 * math.sin(2 * math.pi * (start * t + rise * t * t))


def main(folder):
    folder.mkdir(parents=True, exist_ok=True)
    for part, (rate, tones) in PARTS.items():
        for index, (first, samples) in enumerate(PIECES):
            sound = array.array("f", (sample(at, *tone) for at in range(first, first + samples) for tone in tones))
            command = ["ffmpeg", "-loglevel", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", str(len(tones))]
            command += ["-i", "-", "-c:a", "libmp3lame", "-b:a", rate, str(folder / f"{part}.{index}.mp3")]
            subprocess.run(command, input=sound.tobytes(), check=True)


if __name__ == "__main__":
    main(Path(sys.argv[1]))
