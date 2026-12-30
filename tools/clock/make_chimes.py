#!/usr/bin/env python3
"""Makes the clock's two soft sounds from sine waves, so nobody else's recording is in the app.

Run from the repository's root: python3 tools/clock/make_chimes.py
"""

import array
import math
import pathlib
import wave

RATE = 22_050
RAW = pathlib.Path("app/src/main/res/raw")
C5, E5, G5, C6 = 523.25, 659.25, 783.99, 1046.50
PARTIALS = ((1.0, 1.0), (2.0, 0.28), (3.0, 0.08))
ATTACK_S = 0.02
PEAK = 0.55


def bell(pitch, at_s, decay_s):
    def loudness(second):
        since = second - at_s
        if since < 0:
            return 0.0
        rise = min(1.0, since / ATTACK_S)
        return sum(
            share * rise * math.exp(-since * times / decay_s) * math.sin(2 * math.pi * pitch * times * since)
            for times, share in PARTIALS
        )
    return loudness


def write(name, seconds, bells):
    samples = [sum(ring(i / RATE) for ring in bells) for i in range(int(seconds * RATE))]
    loudest = max(abs(sample) for sample in samples)
    fade = int(0.1 * RATE)
    last = len(samples)
    out = array.array("h", (
        int(sample / loudest * PEAK * 32_767 * min(1.0, (last - i) / fade)) for i, sample in enumerate(samples)
    ))
    with wave.open(str(RAW / name), "wb") as file:
        file.setnchannels(1)
        file.setsampwidth(2)
        file.setframerate(RATE)
        file.writeframes(out.tobytes())


write("clock_time_is_up.wav", 3.0, (bell(C5, 0.0, 0.7), bell(E5, 0.28, 0.7), bell(G5, 0.56, 0.8), bell(C6, 0.84, 0.9)))
write("clock_sign.wav", 1.6, (bell(G5, 0.0, 0.5), bell(E5, 0.3, 0.6)))
