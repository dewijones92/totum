"""The voices that say the words nobody recorded under a free licence."""

import importlib.resources
import itertools
import json
import re

import sound

WELSH_SPEAKER = "benyw-deheuol-pro"
PIPER_WAYS = [(0.667, 0.3, 1.1), (0.4, 0.3, 1.1), (0.4, 0.3, 1.25), (0.2, 0.1, 1.15), (0.0, 0.0, 1.15)]
BRITISH_SPEEDS = (0.85, 1.0)
BRITISH_LINES = ("{}. {}. {}.", "lˈʊk! {}!", "ænd nˈW, {}.")
SAMPLES_A_STEP = 600
ROOM = 1_800
STUBBORN_WAYS = list(itertools.product((0.667, 0.9), (0.3, 0.6), (1.1, 1.3, 1.5)))
STUBBORN_FRAMES = ("{}.", "{}!", "{}, {}, {}.", "{}. {}. {}.")
PAUSE_IN_A_PHRASE = 0.3
SAID_WITHOUT_HYPHEN = str.maketrans("", "", "-")
WRITTEN_OUT = {
    "tri": ("trrˈiː", "trrrˈiː", "tərˈiː"),
    "trên": ("trrˈeːn", "trrrˈeːn", "tərˈeːn", "tərrˈeːn", "tərˈeːnn"),
    "arth": ("ˈarrθθ", "ˈaːrθθ", "ˈarəθ"),
    "draig": ("drrˈaɪɡ", "dərˈaɪɡ", "drrˈaɪɡɡ"),
    "roced": ("rrˈɔkɛd", "rrˈɔkkɛd", "rrrˈɔkkɛdd"),
    "broga": ("brrˈoːɡa", "bərˈoːɡa", "brrˈoːɡɡa"),
    "cacen": ("kkˈakɛn", "kkˈakkɛn", "kkˈakkɛnn"),
    "ceg": ("kkˈeːɡ", "kkˈeːɡɡ", "kˈeːɡɡ"),
    "ear": ("ˈɪə", "ˈiːə", "ˈɪːə"),
    "Mango": ("mˈaŋɡɔ", "mˈaŋɡɡɔ", "mˈaŋɡoː"),
    "mefusen": ("mɛvˈiːsɛn", "mɛvvˈiːsɛn", "mɛˈviːssɛn", "mɛvˈɪːsɛnn"),
    "triongl": ("trrɪˈɔŋl", "trriˈɔŋɡl", "tərɪˈɔŋl"),
    "pont": ("ppˈɔntt", "pˈɔnntt", "ppˈɔnt"),
    "deilen": ("ddˈeɪlɛn", "dˈeɪllɛn", "ddˈeɪllɛnn"),
    "baner": ("bbˈanɛr", "bˈannɛr", "bbˈannɛrr"),
    "gitâr": ("ɡɪtˈaːr", "ɡitˈaːrr", "ɡɡɪttˈaːr"),
    "porffor": ("ppˈɔrfɔr", "ppˈɔrrfɔr", "ppˈɔrffɔrr"),
    "llusern": ("ɬɬˈiːsɛrn", "ɬˈiːssɛrn", "ɬɬˈɪsɛrrn"),
    "llwglyd": ("ɬɬˈʊɡlɪd", "ɬˈuːɡlɪd", "ɬɬˈuːɡlɪd"),
    "cragen": ("krrˈaːɡɛn", "kərˈaːɡɛn", "krrˈaːɡɡɛn"),
}
WRITTEN_OUT_WAYS = list(itertools.product((0.4, 0.667), (0.3, 0.6), (1.1, 1.3)))
KOKORO_VOICES = ("zf_001", "zf_002", "zf_003", "zf_017")
KOKORO_WAYS = list(itertools.product(KOKORO_VOICES, (0.8, 0.95)))
KOKORO_MORE_WAYS = list(itertools.product(KOKORO_VOICES, (0.7, 0.75, 0.8, 0.85, 0.9, 0.95, 1.0)))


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
        said = text.translate(SAID_WITHOUT_HYPHEN)
        for way in STUBBORN_WAYS:
            for frame in STUBBORN_FRAMES:
                samples, rate = self.said(frame.replace("{}", said), way)
                parts = sound.apart(samples, rate, *([PAUSE_IN_A_PHRASE] if " " in said else []))
                if len(parts) == frame.count("{}"):
                    for nth, part in enumerate(parts):
                        yield f"noise={way[0]} width={way[1]} length={way[2]} {nth + 1} of '{frame}'", part, rate


class Kokoro:
    """`tones` holds the words to say with other tones than the voice's own dictionary has, such as "31"."""

    def __init__(self, folder, tones):
        from kokoro import KModel, KPipeline

        repo = "hexgrad/Kokoro-82M-v1.1-zh"
        model = KModel(repo_id=repo, config=str(folder / "config.json"), model=str(folder / "kokoro-v1_1-zh.pth"))
        self.folder = folder
        self.tones = tones
        self.pipeline = KPipeline(lang_code="z", repo_id=repo, model=model.eval())

    def sounds(self, text):
        own = self.pipeline.g2p(text + "。")[0]
        if text not in self.tones:
            return own
        said = iter(self.tones[text].replace("33", "23"))
        if len(re.findall("[1-5]", own)) != len(self.tones[text]):
            raise SystemExit(f"{text}: {own} does not have {len(self.tones[text])} tones")
        return re.sub("[1-5]", lambda _: next(said), own)

    def ways(self, text, ways=KOKORO_WAYS):
        sounds = self.sounds(text)
        for voice, speed in ways:
            path = str(self.folder / f"{voice}.pt")
            results = list(self.pipeline.generate_from_tokens(sounds, voice=path, speed=speed))
            yield f"{voice} speed={speed}", results[0].audio.numpy(), 24_000

    def more_ways(self, text):
        yield from self.ways(text, KOKORO_MORE_WAYS)
        one = self.sounds(text).rstrip(".")
        for voice, speed in KOKORO_MORE_WAYS:
            path = str(self.folder / f"{voice}.pt")
            results = list(self.pipeline.generate_from_tokens(f"{one}, {one}, {one}.", voice=path, speed=speed))
            parts = sound.apart(results[0].audio.numpy(), 24_000)
            if len(parts) == 3:
                for nth, part in enumerate(parts):
                    yield f"{voice} speed={speed} {nth + 1} of three", part, 24_000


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

    def sounds(text):
        return " ".join(map(sound_of, text.split()))

    def sound_of(word):
        forms = (word, word.lower(), word.capitalize(), word.upper())
        found = next((table[form] for form in forms if form in table), word)
        return found["DEFAULT"] if isinstance(found, dict) else found

    return sounds
