"""Makes, checks and lists the clips of one language.

build.py <welsh|mandarin|english> <work folder> <out folder> [<ids of words> [usual]]

The words that are named count as stubborn and get many more takes; the English ones in another British voice, cori, which says
other words well. With "usual" they get the usual takes in the usual voice, as new words do.
"""

import csv
import json
import sys
from pathlib import Path

import listen
import sound
import sources
import speakers

WRITTEN_OF_MANY = 6
WRITTEN_OF_FEW = 3
SHORT = {"welsh": "cy", "mandarin": "zh", "english": "en"}


def recordings(language, work):
    if language == "english":
        return {}
    people = {}
    if language == "mandarin":
        folder = sources.audio_cmn(work)
        for word in sources.words(language):
            path = folder / f"cmn-{word['mandarin']}.mp3"
            if path.exists() and not word["mandarin_tones"]:
                people[word["id"]] = ("Yue Tan", path)
    for path in sorted(sources.fetch(f"human-{SHORT[language]}", work).iterdir()):
        people[path.stem] = ("Wikimedia Commons", path)
    return people


def machine(language, work, stubborn):
    if language == "welsh":
        return speakers.Piper(sources.fetch("bangor", work) / "cy_GB-bu_tts.onnx", speakers.WELSH_SPEAKER)
    if language == "english" and stubborn:
        return speakers.Piper(sources.fetch("cori", work) / "en_GB-cori-high.onnx")
    if language == "english":
        return speakers.BritishKokoro(sources.fetch("kokoro-en", work))
    tones = {word["mandarin"]: word["mandarin_tones"] for word in sources.words(language) if word["mandarin_tones"]}
    return speakers.Kokoro(sources.fetch("kokoro", work), tones)


def main(language, work, out, only=(), usual=False):
    short = SHORT[language]
    rows, made = [], []
    stubborn = () if usual else only
    words = sources.words(language)
    spoken = {word["id"]: word[language] for word in words}
    people = recordings(language, work)
    maker = machine(language, work, stubborn)
    takes = "cori" if language == "english" and stubborn else "tries"
    ranker = listen.Ranker(sources.fetch(f"ctc-{short}", work), sorted(set(spoken.values())))

    def judge(word_id, by, way, path):
        text = spoken[word_id]
        heard, scores = ranker.listen(path)
        rank, margin, rival = listen.placed(scores, text)
        return {"language": language, "id": word_id, "word": text, "by": by, "way": way, "rank": rank,
                "margin": margin, "rival": rival, "letters_heard": heard, "path": str(path), **sound.facts(path)}

    for word_id, (who, path) in people.items():
        if only and word_id not in only:
            continue
        done = sound.finish(sound.read(path), out / "people" / f"{word_id}.ogg")
        rows.append(judge(word_id, who, "recording", done))
    for word_id, text in spoken.items():
        if only and word_id not in only:
            continue
        if language == "mandarin" and word_id in people:
            continue
        tries = []
        for number, (way, samples, rate) in enumerate(maker.more_ways(text) if stubborn else maker.ways(text)):
            path = sound.finish(sound.resampled(samples, rate), out / takes / word_id / f"{number}.ogg")
            tries.append(judge(word_id, "made", way, path) | {"said_as": maker.sounds(text)})
        made += tries
        if stubborn:
            rows += sorted(tries, key=least_added)[:WRITTEN_OF_MANY]
            print(word_id, text, len(tries), "takes", [row["margin"] for row in rows[-WRITTEN_OF_MANY:]], flush=True)
            continue
        rows += sorted(tries, key=least_added)[: WRITTEN_OF_FEW if language == "english" else 1]
        print(word_id, text, [(row["rank"], row["margin"]) for row in tries], flush=True)

    if language == "mandarin":
        import tones

        folder = work / "audio-cmn/96k/hsk"
        for syllables in (2, 3):
            chosen = [row for row in rows + made if len(row["word"]) == syllables]
            wanted = {row["word"]: maker.tones.get(row["word"]) or tones.pattern(row["word"]) for row in chosen}
            group = tones.People(folder, syllables, {row["word"] for row in chosen})
            for name in sorted({wanted[row["word"]] for row in chosen if row["by"] == "made"}):
                if name in group.groups:
                    print("people", name, json.dumps(group.report(name)), flush=True)
            for row in chosen:
                name, shape = wanted[row["word"]], tones.melody(row["path"], syllables)
                row["tones"] = name
                if name in group.groups and shape is not None:
                    row["tone_rank"], row["tone_distance"], nearest = group.rank(shape, name)
                    row["tone_nearest"] = " ".join(nearest)

    save(out, short, rows, made)
    unread = [row for row in rows + (made if language == "mandarin" else []) if "written" not in row]
    unread = list({id(row): row for row in unread}.values())
    folder = sources.fetch("whisper-cy" if language == "welsh" else "whisper", work)
    clips = [(row["word"], row["path"]) for row in unread]
    for row, (written, same) in zip(unread, listen.written(folder, language, short, clips)):
        row["written"], row["same_sound"] = written, same
        print(row["by"], row["word"], "->", written, same, flush=True)
    save(out, short, rows, made)


def least_added(row):
    return listen.letters_off(row["letters_heard"], row["word"]), -(row["margin"] or 0)


def save(out, short, rows, made):
    for name, table in (("clips", rows), ("tries", made)):
        columns = list(dict.fromkeys(key for row in table for key in row))
        with (out / f"{name}-{short}.tsv").open("w", encoding="utf-8", newline="") as file:
            sheet = csv.DictWriter(file, columns, delimiter="\t", lineterminator="\n")
            sheet.writeheader()
            sheet.writerows(table)


if __name__ == "__main__":
    named = sys.argv[4].split(",") if len(sys.argv) > 4 else ()
    main(sys.argv[1], Path(sys.argv[2]), Path(sys.argv[3]), named, usual=sys.argv[5:] == ["usual"])
