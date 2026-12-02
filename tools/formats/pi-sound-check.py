#!/usr/bin/env python3
"""What the Pi's two sound paths do with each corpus file, run with the same ffmpeg and mpv the Pi uses.

The Pi has two ways to play sound and they pick the audio track by different rules:
  * `ffmpeg -nostdin -i FILE -vn -ac 2 -ar 48000 -f s16le -`  (ProcessedSound.decodeCommand: every cast to a TV, the
    browser page, and the soundbar when skip silence or boost is on) takes the stream with the most channels;
  * `mpv --no-video -- FILE` (MpvPlayer, the soundbar with nothing switched on) takes the track flagged default, else the first.
This runs both on every file, records which track each took, whether ffmpeg decoded the whole of it to non-silent PCM, and
what mpv said. It plays nothing aloud (mpv writes to a null output). Run it on the laptop for the same ffmpeg family as the
Pi's image, or on the Pi itself.

Usage: pi-sound-check.py CORPUS_DIR [OUT_DIR]
"""
import array
import json
import re
import subprocess
import sys
from pathlib import Path

STREAM = re.compile(r"Stream #0:(\d+)(?:\((\w+)\))?[^:]*: (Audio|Video|Subtitle)")
MAPPING = re.compile(r"Stream mapping:\s+Stream #0:(\d+)")
MPV_AUDIO = re.compile(r"^\s*\(\+\) Audio --aid=(\d+)(?: --alang=(\w+))?")
RATE, CHANNELS = 48_000, 2


def ffmpeg_decode(path: Path) -> dict:
    command = ["ffmpeg", "-hide_banner", "-nostdin", "-i", str(path), "-vn", "-ac", str(CHANNELS), "-ar", str(RATE), "-f", "s16le", "-"]
    done = subprocess.run(command, capture_output=True, timeout=300)
    text = done.stderr.decode("utf-8", "replace")
    inputs = text.split("Output #0")[0]
    audio = [m for m in STREAM.finditer(inputs) if m.group(3) == "Audio"]
    mapped = MAPPING.search(text)
    ordinal = None
    language = None
    if mapped:
        for number, found in enumerate(audio):
            if found.group(1) == mapped.group(1):
                ordinal, language = number, found.group(2)
    samples = array.array("h")
    samples.frombytes(done.stdout[: len(done.stdout) // 2 * 2])
    return {
        "exit": done.returncode,
        "pcmSeconds": round(len(samples) / CHANNELS / RATE, 2),
        "peak": max((abs(s) for s in samples), default=0),
        "pickedAudioOrdinal": ordinal,
        "pickedLanguage": language,
        "errors": [l for l in text.splitlines() if l.strip() and "Stream" not in l and "Metadata" not in l][-3:] if done.returncode else [],
    }


def mpv_pick(path: Path) -> dict:
    command = ["mpv", "--no-config", "--no-video", "--ao=null", "--end=1", "--msg-level=all=info", "--", str(path)]
    done = subprocess.run(command, capture_output=True, timeout=120)
    text = done.stdout.decode("utf-8", "replace") + done.stderr.decode("utf-8", "replace")
    ordinal = language = None
    for line in text.splitlines():
        found = MPV_AUDIO.match(line)
        if found:
            ordinal, language = int(found.group(1)) - 1, found.group(2)
    return {"exit": done.returncode, "pickedAudioOrdinal": ordinal, "pickedLanguage": language,
            "line": next((l.strip() for l in text.splitlines() if l.strip().startswith("(+) Audio")), None)}


def main(argv: list) -> int:
    if len(argv) not in (2, 3):
        print(__doc__)
        return 2
    corpus = Path(argv[1])
    out = Path(argv[2]) if len(argv) == 3 else corpus
    manifest = json.loads((corpus / "manifest.json").read_text())
    rows = []
    for entry in manifest["files"]:
        path = corpus / entry["file"]
        if not path.exists() or not entry["expect"]["audio"]:
            continue
        ff, mp = ffmpeg_decode(path), mpv_pick(path)
        audio = entry["expect"]["audio"]
        rows.append({"id": entry["id"], "audio": audio, "ffmpeg": ff, "mpv": mp})
        print("%-34s ffmpeg track %s (%s) %.1fs peak %d | mpv track %s" % (
            entry["id"], ff["pickedAudioOrdinal"], ff["pickedLanguage"], ff["pcmSeconds"], ff["peak"], mp["pickedAudioOrdinal"]), flush=True)
    (out / "pi-sound-check.json").write_text(json.dumps(rows, indent=1))
    lines = ["# Pi sound paths", "", "ffmpeg: `-vn -ac 2 -ar 48000` (casts, processed sound). mpv: `--no-video` (soundbar, nothing switched on).", "",
             "| File | Audio tracks | ffmpeg took | decoded | mpv took | same? |", "|---|---|---|---|---|---|"]
    for row in rows:
        tracks = ", ".join("%s %s %dch%s" % (a.get("language", "-"), a["codec"], a["channels"], " (default)" if a.get("default") else "")
                           for a in row["audio"])
        ff, mp = row["ffmpeg"], row["mpv"]
        decoded = ("%.1fs, peak %d" % (ff["pcmSeconds"], ff["peak"])) if ff["exit"] == 0 else "FAILED: " + "; ".join(ff["errors"])
        same = "yes" if ff["pickedAudioOrdinal"] == mp["pickedAudioOrdinal"] else "**NO**"
        lines.append("| `%s` | %s | #%s %s | %s | #%s %s | %s |" % (
            row["id"], tracks, ff["pickedAudioOrdinal"], ff["pickedLanguage"] or "", decoded, mp["pickedAudioOrdinal"],
            mp["pickedLanguage"] or "", same))
    (out / "pi-sound-check.md").write_text("\n".join(lines) + "\n")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
