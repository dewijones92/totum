"""Two recognisers listen to a clip: one ranks our own words against each other, one writes down what it heard."""

import re
import unicodedata

import numpy as np

import sound

RATE = 16_000


def padded(path):
    quiet = np.zeros(RATE * 2 // 5, dtype=np.float32)
    return np.concatenate([quiet, sound.read(path, RATE), quiet])


class Ranker:
    def __init__(self, folder, texts):
        import json

        import torch
        from transformers import Wav2Vec2ForCTC

        self.torch = torch
        self.model = Wav2Vec2ForCTC.from_pretrained(folder).eval()
        self.ids = json.loads((folder / "vocab.json").read_text(encoding="utf-8"))
        self.letters = {number: letter for letter, number in self.ids.items()}
        self.blank = self.model.config.pad_token_id
        self.spelt = {text: self.spellings(text) for text in texts}

    def spellings(self, text):
        found = []
        for form in {text, text.replace("-", ""), text.replace("-", " ")}:
            for cased in {form.lower(), form.upper()}:
                numbers = [self.number(letter) for letter in cased]
                if all(number is not None for number in numbers):
                    found.append(numbers)
        return found

    def number(self, letter):
        if letter == " ":
            return self.ids.get("|")
        if letter in self.ids:
            return self.ids[letter]
        plain = unicodedata.normalize("NFD", letter)[0]
        return self.ids.get(plain)

    def listen(self, path):
        torch = self.torch
        samples = padded(path)
        samples = (samples - samples.mean()) / np.sqrt(samples.var() + 1e-7)
        with torch.no_grad():
            chances = self.model(torch.from_numpy(samples)[None]).logits.log_softmax(-1)[0]
        best = [number for number in torch.unique_consecutive(chances.argmax(-1)).tolist() if number != self.blank]
        heard = "".join(self.letters.get(number, "?") for number in best).replace("|", " ").strip().lower()
        scores = {
            text: max(self.score(chances, spelling) for spelling in spellings)
            for text, spellings in self.spelt.items()
            if spellings
        }
        return heard, scores

    def score(self, chances, numbers):
        torch = self.torch
        return -torch.nn.functional.ctc_loss(
            chances[:, None],
            torch.tensor([numbers]),
            torch.tensor([len(chances)]),
            torch.tensor([len(numbers)]),
            blank=self.blank,
            reduction="sum",
        ).item()


def placed(scores, text):
    if text not in scores:
        return None, None, None
    others = {other: score for other, score in scores.items() if other != text}
    rival = max(others, key=others.get)
    return 1 + sum(score > scores[text] for score in others.values()), round(scores[text] - others[rival], 1), rival


class Writer:
    def __init__(self, folder, language):
        from faster_whisper import WhisperModel

        self.model = WhisperModel(str(folder), device="cpu", compute_type="int8", cpu_threads=4)
        self.language = language

    def listen(self, path):
        segments, _ = self.model.transcribe(
            padded(path), language=self.language, beam_size=5, temperature=0.0, without_timestamps=True,
            condition_on_previous_text=False,
        )
        return re.sub(r"[\s.。,，!！?？]+", " ", " ".join(segment.text for segment in segments)).strip().lower()


def written(folder, language, short, clips):
    writer, same = Writer(folder, short), sounds_like(language)
    for word, path in clips:
        text = writer.listen(path)
        yield text, same(text) == same(word)


def letters_off(heard, word):
    """How many letters have to change to make one into the other."""
    row = list(range(len(word) + 1))
    for number, letter in enumerate(heard, 1):
        before, row[0] = row[0], number
        for at, wanted in enumerate(word, 1):
            before, row[at] = row[at], min(row[at] + 1, row[at - 1] + 1, before + (letter != wanted))
    return row[-1]


def sounds_like(language):
    if language == "mandarin":
        from pypinyin import Style, lazy_pinyin

        return lambda text: " ".join(lazy_pinyin(text, style=Style.TONE3, neutral_tone_with_five=True))
    if language == "english":
        import speakers

        sounds = speakers.british()
        digits = dict(zip("1 2 3 4 5 6 7 8 9 10".split(), "one two three four five six seven eight nine ten".split()))
        return lambda text: re.sub(r"[ˈˌ]", "", "".join(sounds(digits.get(word, word)) for word in text.split()))
    from piper.phonemize_espeak import EspeakPhonemizer

    speaker = EspeakPhonemizer()
    return lambda text: re.sub(
        r"[ˈˌ. ]", "", "".join("".join(part) for part in speaker.phonemize("cy", text.replace("-", " ")))
    )
