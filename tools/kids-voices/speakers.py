"""The voices that say the words nobody recorded under a free licence."""

import importlib.resources
import itertools
import json

import sound

WELSH_SPEAKER = "benyw-deheuol-pro"
PIPER_WAYS = [(0.667, 0.3, 1.1), (0.4, 0.3, 1.1), (0.4, 0.3, 1.25), (0.2, 0.1, 1.15), (0.0, 0.0, 1.15)]
BRITISH_SPEEDS = (0.85, 1.0)
BRITISH_LINES = ("{}. {}. {}.", "lˈʊk! {}!", "ænd nˈW, {}.")
SAMPLES_A_STEP = 600
ROOM = 1_800
STUBBORN_WAYS = list(itertools.product((0.667, 0.9), (0.3, 0.6), (1.1, 1.3, 1.5)))
STUBBORN_FRAMES = ("{}.", "{}!", "{}, {}, {}.", "{}. {}. {}.")
WRITTEN_OUT = {
    "tri": ("trrˈiː", "trrrˈiː", "tərˈiː"),
    "trên": ("trrˈeːn", "trrrˈeːn", "tərˈeːn", "tərrˈeːn", "tərˈeːnn"),
    "arth": ("ˈarrθθ", "ˈaːrθθ", "ˈarəθ"),
    "draig": ("drrˈaɪɡ", "dərˈaɪɡ", "drrˈaɪɡɡ"),
    "roced": ("rrˈɔkɛd", "rrˈɔkkɛd", "rrrˈɔkkɛdd"),
    "broga": ("brrˈoːɡa", "bərˈoːɡa", "brrˈoːɡɡa"),
    "cacen": ("kkˈakɛn", "kkˈakkɛn", "kkˈakkɛnn"),
    "ceg": ("kkˈeːɡ", "kkˈeːɡɡ", "kˈeːɡɡ"),
}
WRITTEN_OUT_WAYS = list(itertools.product((0.4, 0.667), (0.3, 0.6), (1.1, 1.3)))
KOKORO_WAYS = list(itertools.product(("zf_001", "zf_002", "zf_003", "zf_017"), (0.8, 0.95)))


class Piper:
    def __init__(self, model, speaker=None):
        from piper import PiperVoice

        self.voice = PiperVoice.load(model)
        self.speaker = self.voice.config.speaker_id_map[speaker] if speaker else None
        print("speaker", speaker, self.speaker, self.voice.config.speaker_id_map, flush=True)

    def sounds(self, text):
        return " ".join("".join(sentence) for sentence in self.voice.phonemize(text))

    def said(self, text, way):
        import numpy as np
        from piper import SynthesisConfig

        noise, width, length = way
        chunks = list(self.voice.synthesize(text, SynthesisConfig(self.speaker, length, noise, width)))
        return np.concatenate([chunk.audio_float_array for chunk in chunks]), chunks[0].sample_rate

    def ways(self, text):
        """On its own, and as one of three in a row: a very short word on its own comes out with sounds added."""
        for way in PIPER_WAYS:
            name = "noise={} width={} length={}".format(*way)
            samples, rate = self.said(text + ".", way)
            yield name, samples, rate
            samples, rate = self.said(f"{text}, {text}, {text}.", way)
            parts = sound.apart(samples, rate)
            if len(parts) == 3:
                yield f"{name} second of three", parts[1], rate
                yield f"{name} last of three", parts[2], rate

    def written_out(self, text):
        """The sounds themselves, for a word this voice swallows a sound of."""
        import numpy as np
        from piper import SynthesisConfig

        for sounds, way in itertools.product(WRITTEN_OUT[text], WRITTEN_OUT_WAYS):
            noise, width, length = way
            for frame in STUBBORN_FRAMES[:3]:
                ids = self.voice.phonemes_to_ids(list(frame.replace("{}", sounds)))
                samples = self.voice.phoneme_ids_to_audio(ids, SynthesisConfig(self.speaker, length, noise, width))
                samples = samples / max(np.max(np.abs(samples)), 1e-8)
                parts = sound.apart(samples, self.voice.config.sample_rate)
                if len(parts) == frame.count("{}"):
                    for nth, part in enumerate(parts):
                        name = f"sounds={sounds} noise={noise} width={width} length={length} {nth + 1} of '{frame}'"
                        yield name, part, self.voice.config.sample_rate

    def more_ways(self, text):
        """For a word that did not come across: many more takes, as each one with noise comes out different."""
        if text in WRITTEN_OUT:
            yield from self.written_out(text)
            return
        for way in STUBBORN_WAYS:
            for frame in STUBBORN_FRAMES:
                samples, rate = self.said(frame.replace("{}", text), way)
                parts = sound.apart(samples, rate)
                if len(parts) == frame.count("{}"):
                    for nth, part in enumerate(parts):
                        yield f"noise={way[0]} width={way[1]} length={way[2]} {nth + 1} of '{frame}'", part, rate


class Kokoro:
    def __init__(self, folder):
        from kokoro import KModel, KPipeline

        repo = "hexgrad/Kokoro-82M-v1.1-zh"
        model = KModel(repo_id=repo, config=str(folder / "config.json"), model=str(folder / "kokoro-v1_1-zh.pth"))
        self.folder = folder
        self.pipeline = KPipeline(lang_code="z", repo_id=repo, model=model.eval())

    def sounds(self, text):
        return self.pipeline.g2p(text)[0]

    def ways(self, text):
        for voice, speed in KOKORO_WAYS:
            results = list(self.pipeline(text + "。", voice=str(self.folder / f"{voice}.pt"), speed=speed))
            yield f"{voice} speed={speed}", results[0].audio.numpy(), 24_000


class BritishKokoro:
    """The sounds come from the voice's own British dictionary, and the word is cut out of a longer line by the
    voice's own timing: a very short word on its own comes out with sounds added."""

    def __init__(self, folder):
        import torch
        from kokoro import KModel

        self.model = KModel(
            repo_id="hexgrad/Kokoro-82M", config=str(folder / "config.json"), model=str(folder / "kokoro-v1_0.pth")
        ).eval()
        self.voice = torch.load(folder / "bf_emma.pt", weights_only=True)
        self.sound_of = british()

    def sounds(self, text):
        return self.sound_of(text)

    def ways(self, text):
        one = self.sounds(text)
        for speed, line in itertools.product(BRITISH_SPEEDS, BRITISH_LINES):
            whole = line.replace("{}", one)
            spoken = self.model(whole, self.voice[len(whole) - 1], speed, return_output=True)
            ends = (spoken.pred_dur.cumsum(0) * SAMPLES_A_STEP).tolist()
            samples = spoken.audio.numpy()
            at = whole.index(one)
            while at >= 0:
                stop = at + len(one)
                quiet = (ends[stop] + ends[stop + 1]) // 2 if stop + 1 < len(whole) else len(samples)
                yield f"speed={speed} at {at} of '{line}'", samples[max(ends[at] - ROOM, 0) : quiet], 24_000
                at = whole.find(one, stop)


def british():
    table = {}
    for name in ("gb_silver.json", "gb_gold.json"):
        table |= json.loads(importlib.resources.files("misaki").joinpath("data", name).read_text(encoding="utf-8"))

    def sounds(word):
        found = next((table[form] for form in (word, word.capitalize(), word.upper()) if form in table), word)
        return found["DEFAULT"] if isinstance(found, dict) else found

    return sounds
