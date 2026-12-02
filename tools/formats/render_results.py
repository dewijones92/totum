#!/usr/bin/env python3
"""Turns the result files of a format run into the tables docs/features/format-support.md carries.

Usage: render_results.py CORPUS_DIR PHONE_MATRIX.json BRAIN.json ROUTE_MATRIX.json ROUTE_REPORT_DIR DOC.md

It rewrites every block of DOC.md between `<!-- BEGIN name -->` and `<!-- END name -->` (names: device, phone-matrix,
brain, route-media, route-photos) and leaves the rest alone, so the prose is written by hand and the numbers never are.
"""
import json
import re
import sys
from pathlib import Path

import phone_route_report

SHORT = {"LG OLED65C24LA (Chromecast, DASH)": "LG", "Chromecast Ultra (DASH)": "Ultra", "generic Chromecast (DASH)": "generic",
         "Kodi on the Fire Stick (HLS)": "Kodi", "PC screen in a browser that reports all four (DASH)": "PC",
         "LG OLED65C24LA over AirPlay or DLNA (HLS)": "LG/HLS", "AirPlay or DLNA TV that names no model (HLS)": "TV/HLS"}
COLUMNS = list(SHORT.values())
NUMBER_WORDS = {5: "five", 6: "six", 7: "seven"}
WHY_LIMIT = 150


def load(path):
    return json.loads(Path(path).read_text())


def summary(entry):
    expect = entry["expect"]
    video = expect.get("video")
    parts = []
    if video:
        parts.append("%s %s %dx%d" % (video["codec"], video.get("profile", ""), video["width"], video["height"]))
    parts += ["%s %dch" % (a["codec"], a["channels"]) for a in expect["audio"]]
    parts += [s["kind"] for s in expect["subtitles"]]
    return " + ".join(p.strip() for p in parts)


def cell(text):
    return text.replace("|", "/").replace("\n", " ")


def device_block(matrix):
    device = matrix["device"]
    profiles = device.get("profileSupport", {})
    lines = ["Device: `%s`, Android %s (API %s), %s, Media3 %s, **%d decoders**%s." % (
        device["model"], device["release"], device["sdk"], device["hardware"], device["media3"], device["decoderCount"],
        " (an emulator)" if device.get("isEmulator") else ""), ""]
    if profiles:
        lines += ["| Profile | Decoders whose `MediaCodecInfo` lists it |", "|---|---|"]
        lines += ["| %s | %s |" % (label, ", ".join(names) or "**none**") for label, names in profiles.items()]
        lines.append("")
        lines.append("HEVC decoders that take 3840x2160: %s." % (", ".join(device.get("hevc4kDecoders", [])) or "none"))
        lines.append("")
    types = sorted({t for d in device["decoders"] for t in d["types"] if t.startswith("audio/")})
    lines.append("Audio decoders present: %s." % ", ".join("`%s`" % t for t in types))
    return lines


def phone_block(corpus, matrix):
    by_id = {r["id"]: r for r in matrix["results"]}
    lines = ["| File | What it is | Result | Why |", "|---|---|---|---|"]
    for entry in corpus["files"]:
        result = by_id.get(entry["id"])
        if result is None:
            lines.append("| `%s` | %s | not measured | |" % (entry["id"], summary(entry)))
            continue
        why = result["cause"] or ("; ".join(result["errors"][:1]) if result["errors"] else "")
        lines.append("| `%s` | %s | %s | %s |" % (entry["id"], cell(summary(entry)), result["verdict"], cell(why[:WHY_LIMIT])))
    counts = {}
    for result in matrix["results"]:
        counts[result["verdict"]] = counts.get(result["verdict"], 0) + 1
    lines += ["", "Totals: " + ", ".join("%s %d" % (k, v) for k, v in sorted(counts.items(), key=lambda kv: -kv[1]))]
    return lines


def brain_cell(row):
    outcome, detail = row["outcome"], row["detail"]
    if outcome == "picture":
        return "✅"
    if outcome.startswith("sound only (refused)"):
        return "🔈 " + detail
    if outcome.startswith("sound only"):
        return "🔈 no picture found"
    return "❌ %s %s" % (outcome, detail)


def brain_block(corpus, rows):
    names = {e["id"]: summary(e) for e in corpus["files"]}
    with_picture = {e["id"] for e in corpus["files"] if e["expect"].get("video")}
    present = {SHORT[row["screen"]] for row in rows}
    columns = [c for c in COLUMNS if c in present]
    lines = []
    for route in ("download on this machine", "at an address"):
        grouped = {}
        for row in rows:
            if row["route"] == route and row["id"] in with_picture:
                grouped.setdefault(row["id"], {})[SHORT[row["screen"]]] = row
        flat = [(i, g) for i, g in grouped.items() if any(brain_cell(g[s]) != "✅" for s in columns if s in g)]
        lines += ["**%s**: %d of the %d files with a picture get it on every screen; the other %d:" % (
            route, len(grouped) - len(flat), len(grouped), len(flat)), "",
            "| File | What it is | %s |" % " | ".join(columns), "|---|---|%s" % ("---|" * len(columns))]
        for file_id, group in sorted(flat):
            cells = [cell(brain_cell(group[s])) for s in columns]
            if len(set(cells)) == 1:
                lines.append("| `%s` | %s | all %s: %s |%s" % (
                    file_id, cell(names.get(file_id, "")), NUMBER_WORDS[len(columns)], cells[0], " |" * (len(columns) - 1)))
            else:
                lines.append("| `%s` | %s | %s |" % (file_id, cell(names.get(file_id, "")), " | ".join(cells)))
        lines.append("")
    lines.append("The ten audio-only files get sound on every screen by design and are left out.")
    return lines


def replace_block(text, name, lines):
    pattern = re.compile(r"(<!-- BEGIN %s -->\n).*?(<!-- END %s -->)" % (name, name), re.S)
    if not pattern.search(text):
        raise SystemExit("no <!-- BEGIN %s --> block in the document" % name)
    return pattern.sub(lambda m: m.group(1) + "\n".join(lines) + "\n" + m.group(2), text)


def main(argv):
    if len(argv) != 7:
        print(__doc__)
        return 2
    corpus = load(Path(argv[1]) / "manifest.json")
    matrix, brain, route = load(argv[2]), load(argv[3]), load(argv[4]) if Path(argv[4]).exists() else None
    document = Path(argv[6])
    text = document.read_text()
    text = replace_block(text, "device", device_block(matrix))
    text = replace_block(text, "phone-matrix", phone_block(corpus, matrix))
    text = replace_block(text, "brain", brain_block(corpus, brain))
    if route:
        text = replace_block(text, "route-media", phone_route_report.media_table(corpus, matrix, route))
        text = replace_block(text, "route-photos", phone_route_report.photo_table(corpus, route))
    document.write_text(text)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
