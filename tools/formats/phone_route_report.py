#!/usr/bin/env python3
"""Joins what the corpus manifest, the phone matrix and the On-this-phone lookup each know into one table per kind.

Usage: phone_route_report.py CORPUS_DIR PHONE_MATRIX.json [PHONE_ROUTE_MATRIX.json] > route-report.md

A file the app's own player plays but MediaStore never lists is invisible to "On this phone"; a file MediaStore calls
audio is played as sound, whatever is inside it. Those two joins are the point.
"""
import json
import sys
from pathlib import Path

INVISIBLE = "❌ not listed: On this phone cannot reach it"
AUDIO_ROUTE = "AudioFile"


def load(path):
    return json.loads(Path(path).read_text()) if path and Path(path).exists() else None


def route_verdict(media, route):
    if route is None:
        return INVISIBLE
    direct = media["verdict"] if media else "not measured"
    tab, found = route["tab"], route["route"] if "route" in route else ""
    if tab == "audio" and media and media["expected"].get("video"):
        return "🔈 listed as audio, so played as sound only (direct player: %s)" % direct
    if tab == "video" and media and not media["expected"].get("video"):
        return "⚠️ listed as a video though it has no picture (direct player: %s)" % direct
    return "%s%s" % (direct, "" if not found else " via %s" % found)


def short_thumbnail(text):
    if text.startswith("none"):
        return "none"
    return text.split(" ")[0]


def media_table(corpus, matrix, route):
    by_matrix = {r["file"]: r for r in matrix["results"]} if matrix else {}
    by_route = {r["file"]: r for r in route["entries"] if r["tab"] != "photo"} if route else {}
    lines = ["| File | MediaStore lists it under | MediaStore says | Readable by path | Row thumbnail | Route | Direct player | On this phone |",
             "|---|---|---|---|---|---|---|---|"]
    for entry in corpus["files"]:
        name = entry["file"]
        media, found = by_matrix.get(name), by_route.get(name)
        if found is None:
            lines.append("| `%s` | nothing | - | - | - | - | %s | %s |" % (
                name, media["verdict"] if media else "not measured", route_verdict(media, None)))
            continue
        says = "%s, %s" % (found["mime"], "%.1f s" % (found["durationMs"] / 1000) if found["durationMs"] else "no duration")
        lines.append("| `%s` | %s | %s | %s | %s | %s %s | %s | %s |" % (
            name, found["tab"], says, found["readable"].split(" (")[0], short_thumbnail(found["thumbnail"]), found["handle"],
            found["route"],
            media["verdict"] if media else "not measured", route_verdict(media, found)))
    return lines


def aspect(text):
    parts = text.split(" ")[0].split("x")
    if len(parts) != 2 or not all(p.isdigit() for p in parts) or int(parts[1]) == 0:
        return None
    return int(parts[0]) / int(parts[1])


def photo_verdict(expect, found):
    if found is None:
        return INVISIBLE
    photo = found.get("photo", {})
    viewer = photo.get("viewer", "")
    wanted = expect["shown_width"] / expect["shown_height"]
    problems = []
    if viewer.startswith("NOTHING"):
        problems.append("viewer shows nothing")
    elif aspect(viewer) is None or abs(aspect(viewer) - wanted) > 0.02 * wanted:
        problems.append("viewer %s, expected the shape of %dx%d" % (viewer, expect["shown_width"], expect["shown_height"]))
    if photo.get("screen", "").startswith("NO"):
        problems.append("nothing for a screen")
    if expect["frames"] > 1:
        if "BitmapImage" in viewer:
            problems.append("one still frame only: Coil gave a BitmapImage, not an animation")
        else:
            problems.append("one still frame only, going by the build: no animated decoder")
        if "animated" not in photo.get("platform", ""):
            problems.append("the platform decodes it still too")
    if expect.get("motion_video"):
        problems.append("a still: the embedded video is not offered")
    return "✅ shown" if not problems else "⚠️ " + "; ".join(problems)


def photo_table(corpus, route):
    by_route = {r["file"]: r for r in route["entries"] if r["tab"] == "photo"} if route else {}
    lines = ["| File | Made as | Listed | Grid thumbnail | Viewer and slideshow | Platform decoder | Show on a screen | Verdict |",
             "|---|---|---|---|---|---|---|---|"]
    for entry in corpus.get("photos", []):
        expect, found = entry["expect"], by_route.get(entry["file"])
        made = "%s %dx%d%s%s" % (expect["format"], expect["width"], expect["height"],
                                 ", EXIF %d, shown %dx%d" % (expect["orientation"], expect["shown_width"], expect["shown_height"])
                                 if expect["orientation"] != 1 else "",
                                 ", %d frames" % expect["frames"] if expect["frames"] > 1 else "")
        if found is None:
            lines.append("| `%s` | %s | not listed | - | - | - | - | %s |" % (entry["file"], made, INVISIBLE))
            continue
        photo = found["photo"]
        lines.append("| `%s` | %s | %s | %s | %s | %s | %s | %s |" % (
            entry["file"], made, found["mime"], short_thumbnail(found["thumbnail"]), photo["viewer"], photo["platform"],
            photo["screen"], photo_verdict(expect, found)))
    return lines


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 2
    corpus = load(Path(argv[1]) / "manifest.json")
    matrix, route = load(argv[2]), load(argv[3] if len(argv) > 3 else None)
    out = ["# On this phone: what the route does with every corpus file", ""]
    if route:
        out.append("Device: %s, API %s. Folder `%s`." % (route["device"]["model"], route["device"]["sdk"], route["folder"]))
        out.append("")
    out += ["## Videos and audio", ""] + media_table(corpus, matrix, route) + ["", "## Photos", ""] + photo_table(corpus, route)
    print("\n".join(out))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
