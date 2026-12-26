"""Puts the chosen takes into the app and writes who made each.

Usage: collect.py <results>. Run from the top of the repository.
results/<zh|cy|en>/<round>/ holds what one run of build.py wrote; for a word made again, the round whose name sorts last counts.
A word that no round has keeps the clip it has.
choices.tsv overrules the best-placed take; a take of "-" leaves the word out, one of "=" keeps the clip the app has.
"""

import csv
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).parent
ASSETS = Path("app/src/main/assets/kids/voices")
TABLES = Path("lib/kids/src/main/resources/kids")
CUT = "trimmed, made equally loud, saved as Ogg Opus"
CREDITS = {
    "yue-tan": (
        "Yue Tan",
        "audio-cmn, recordings of the HSK word list",
        "https://github.com/hugolpz/audio-cmn",
        "CC BY-SA 4.0 (first published as CC BY-SA 3.0 US)",
        "https://creativecommons.org/licenses/by-sa/4.0/",
        CUT,
    ),
    "canonni": (
        "CanonNi",
        "Lingua Libre recording of 大象",
        "https://commons.wikimedia.org/wiki/File:LL-Q9192_(cmn)-CanonNi-%E5%A4%A7%E8%B1%A1.wav",
        "CC0 1.0",
        "https://creativecommons.org/publicdomain/zero/1.0/",
        CUT,
    ),
    "kokoro": (
        "A computer, with Kokoro by hexgrad",
        "Kokoro-82M-v1.1-zh, a speech model",
        "https://huggingface.co/hexgrad/Kokoro-82M-v1.1-zh",
        "Apache-2.0",
        "https://www.apache.org/licenses/LICENSE-2.0",
        "spoken by the model, " + CUT,
    ),
    "bangor": (
        "A computer, with a voice by Bangor University’s Language Technologies Unit",
        "cy_GB-bu_tts, a Welsh speech model; the southern voice",
        "https://huggingface.co/techiaith/cy_GB-bu_tts",
        "CC0 1.0",
        "https://creativecommons.org/publicdomain/zero/1.0/",
        "spoken by the model, " + CUT,
    ),
    "kokoro-british": (
        "A computer, with Kokoro by hexgrad",
        "Kokoro-82M, a speech model; the British voice Emma",
        "https://huggingface.co/hexgrad/Kokoro-82M",
        "Apache-2.0",
        "https://www.apache.org/licenses/LICENSE-2.0",
        "spoken by the model, " + CUT,
    ),
    "cori": (
        "A computer, with a voice Bryce Beattie made from LibriVox readings",
        "Piper’s en_GB cori, a speech model",
        "https://huggingface.co/rhasspy/piper-voices",
        "Public domain",
        "https://librivox.org/pages/public-domain/",
        "spoken by the model, " + CUT,
    ),
}
MADE_BY = {"zh": "kokoro", "cy": "bangor", "en": "kokoro-british"}
PEOPLE = {"Yue Tan": "yue-tan", "Wikimedia Commons": "canonni"}


def rows(path):
    with path.open(encoding="utf-8") as file:
        return list(csv.DictReader(file, delimiter="\t"))


def write(name, columns, lines):
    with (TABLES / name).open("w", encoding="utf-8", newline="") as file:
        sheet = csv.writer(file, delimiter="\t", lineterminator="\n")
        sheet.writerows([columns, *lines])


def newest_takes(folder, language):
    """For each word the takes of the last round that has it, as (path under the language's folder, row)."""
    newest = {}
    for table in sorted(folder.glob(f"*/clips-{language}.tsv")):
        found = {}
        for row in rows(table):
            if language != "cy" or row["by"] == "made":
                path = f"{table.parent.name}/{row['path'].removeprefix('out/')}"
                found.setdefault(row["id"], []).append((path, row))
        newest |= found
    return newest


def main(results):
    words = [row["id"] for row in rows(TABLES / "words.tsv")]
    instead = rows(TABLES / "words-instead.tsv")
    chosen = {(row["language"], row["id"]): row["take"] for row in rows(HERE / "choices.tsv")}
    present = {(row["language"], row["id"]): row["credit"] for row in rows(TABLES / "clips.tsv")}
    clips = []
    for language, maker in MADE_BY.items():
        newest = newest_takes(results / language, language)
        (ASSETS / language).mkdir(parents=True, exist_ok=True)
        for word in words + [row["id"] for row in instead if row["language"] == language]:
            if word not in newest or chosen.get((language, word)) == "=":
                if (language, word) in present:
                    clips.append((language, word, present[language, word]))
                continue
            heard_right = [take for take in newest[word] if take[1]["same_sound"] == "True"]
            best, row = (heard_right or newest[word])[0]
            take = chosen.get((language, word), best)
            if take == "-":
                (ASSETS / language / f"{word}.ogg").unlink(missing_ok=True)
                continue
            shutil.copyfile(results / language / take, ASSETS / language / f"{word}.ogg")
            kind = take.split("/")[1]
            credit = {"tries": maker, "cori": "cori"}.get(kind) or PEOPLE[row["by"]]
            clips.append((language, word, credit))
    write("clips.tsv", ("language", "id", "credit"), clips)
    used = {credit for _, _, credit in clips}
    columns = ("key", "author", "work", "link", "licence", "licence_link", "changes")
    write("credits.tsv", columns, [(key, *credit) for key, credit in CREDITS.items() if key in used])
    print(len(clips), "clips", sorted(used))


if __name__ == "__main__":
    main(Path(sys.argv[1]))
