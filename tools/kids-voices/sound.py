"""Trims and levels a clip, and writes it as Ogg Opus."""

import subprocess
import tempfile
from pathlib import Path

import numpy as np
import pyloudnorm
import soundfile
from faster_whisper.audio import decode_audio

RATE = 48_000
LOUDNESS = -20.0
PEAK = -1.0
FRAME = RATE // 100
KEEP_BEFORE = 6
KEEP_AFTER = 14
QUIET_BELOW_PEAK = 42.0


def read(path, rate=RATE):
    return decode_audio(str(path), sampling_rate=rate)


def resampled(samples, rate):
    with tempfile.NamedTemporaryFile(suffix=".wav") as file:
        soundfile.write(file.name, samples, rate, subtype="FLOAT")
        return read(file.name)


def apart(samples, rate, gap=0.12):
    """The stretches of sound with at least that many seconds of quiet between them."""
    size = rate // 100
    frames = samples[: len(samples) // size * size].reshape(-1, size)
    level = 20 * np.log10(np.sqrt((frames**2).mean(axis=1)) + 1e-9)
    loud = np.flatnonzero(level > level.max() - 35)
    breaks = np.flatnonzero(np.diff(loud) > gap * 100)
    starts = [loud[0], *loud[breaks + 1]]
    ends = [*loud[breaks], loud[-1]]
    room = int(gap * 100 / 2)
    return [samples[max(start - room, 0) * size : (end + 1 + room) * size] for start, end in zip(starts, ends)]


def trimmed(samples):
    frames = samples[: len(samples) // FRAME * FRAME].reshape(-1, FRAME)
    level = 20 * np.log10(np.sqrt((frames**2).mean(axis=1)) + 1e-9)
    noise = np.percentile(level, 5)
    threshold = max(level.max() - QUIET_BELOW_PEAK, min(noise + 8, level.max() - 25))
    loud = np.flatnonzero(level > threshold)
    first = max(loud[0] - KEEP_BEFORE, 0) * FRAME
    last = min(loud[-1] + 1 + KEEP_AFTER, len(frames)) * FRAME
    cut = samples[first:last].copy()
    into, out = RATE // 200, RATE // 25
    cut[:into] *= np.linspace(0, 1, into)
    cut[-out:] *= np.linspace(1, 0, out)
    return cut


def loudness(samples):
    return pyloudnorm.Meter(RATE, block_size=0.1).integrated_loudness(samples.astype(np.float64))


def levelled(samples, loud=LOUDNESS):
    wanted = 10 ** ((loud - loudness(samples)) / 20)
    most = 10 ** (PEAK / 20) / np.abs(samples).max()
    return samples * min(wanted, most)


def finish(samples, path, loud=LOUDNESS):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    done = levelled(trimmed(samples), loud).astype(np.float32)
    with tempfile.NamedTemporaryFile(suffix=".wav") as file:
        soundfile.write(file.name, done, RATE, subtype="PCM_16")
        subprocess.run(
            ["ffmpeg", "-loglevel", "error", "-y", "-i", file.name, "-map_metadata", "-1", "-fflags", "+bitexact",
             "-c:a", "libopus", "-b:a", "48k", "-ac", "1", path],
            check=True,
        )
    return path


def longest_quiet(samples):
    """The longest pause between two sounds of a clip, in milliseconds."""
    frames = samples[: len(samples) // FRAME * FRAME].reshape(-1, FRAME)
    level = 20 * np.log10(np.sqrt((frames**2).mean(axis=1)) + 1e-9)
    loud = np.flatnonzero(level > level.max() - 35)
    return int(max(np.diff(loud), default=1) - 1) * 10


def facts(path):
    samples = read(path)
    return {
        "ms": round(len(samples) / RATE * 1000),
        "quiet_ms": longest_quiet(samples),
        "lufs": round(float(loudness(samples)), 1),
        "peak_db": round(float(20 * np.log10(np.abs(samples).max())), 1),
        "bytes": Path(path).stat().st_size,
    }
