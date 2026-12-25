"""Checks the melody of a made Mandarin word against people saying other words with the same tones."""

import re
from collections import defaultdict

import numpy as np
import parselmouth

import sound

POINTS = 8
PEOPLE_PER_PATTERN = 25
FEWEST = 5


def pattern(text):
    from pypinyin import Style, lazy_pinyin

    return "".join(part[-1] for part in lazy_pinyin(text, style=Style.TONE3, neutral_tone_with_five=True))


def melody(path, syllables):
    samples = sound.read(path)
    pitch = parselmouth.Sound(samples.astype(np.float64), sound.RATE).to_pitch(0.005, 90, 500)
    hertz = pitch.selected_array["frequency"]
    voiced = np.flatnonzero(hertz > 0)
    if len(voiced) < 10:
        return None
    first, last = voiced[0], voiced[-1]
    semitones = 12 * np.log2(np.interp(np.arange(first, last + 1), voiced, hertz[voiced]))
    points = np.interp(np.linspace(0, len(semitones) - 1, POINTS * syllables), np.arange(len(semitones)), semitones)
    return points - points.mean()


class People:
    def __init__(self, folder, syllables, leave_out):
        groups = defaultdict(list)
        for path in sorted(folder.glob("cmn-*.mp3")):
            text = path.stem[4:]
            if text in leave_out or not re.fullmatch(r"[\u4e00-\u9fff]{%d}" % syllables, text):
                continue
            tones = pattern(text)
            if len(groups[tones]) < PEOPLE_PER_PATTERN:
                shape = melody(path, syllables)
                if shape is not None:
                    groups[tones].append(shape)
        self.groups = {tones: np.array(shapes) for tones, shapes in groups.items() if len(shapes) >= FEWEST}
        self.syllables = syllables

    def rank(self, shape, tones, skip=None):
        def distance(name):
            shapes = self.groups[name]
            if skip is not None and name == tones:
                shapes = np.delete(shapes, skip, axis=0)
            return float(np.sqrt(((shapes.mean(axis=0) - shape) ** 2).mean()))

        order = sorted(self.groups, key=distance)
        return order.index(tones) + 1, round(distance(tones), 2), order[:3]

    def report(self, tones):
        ranks = [self.rank(shape, tones, skip)[0] for skip, shape in enumerate(self.groups[tones])]
        distances = [self.rank(shape, tones, skip)[1] for skip, shape in enumerate(self.groups[tones])]
        return {
            "patterns": len(self.groups),
            "people": len(ranks),
            "ranked_first": sum(rank == 1 for rank in ranks),
            "ranked_top3": sum(rank <= 3 for rank in ranks),
            "worst_distance": max(distances),
        }
