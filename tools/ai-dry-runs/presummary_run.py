#!/usr/bin/env python3
"""Dry-run the overnight TL;DR pre-summaries end to end against a local `totum serve`.

    tools/ai-dry-runs/presummary_run.py --video ID [--video ID ...] [--minutes 30] [--port 8770]
    tools/ai-dry-runs/presummary_run.py --items items.json [--port 8770]

Start the server first (`./gradlew :cli:installDist`, then `cli/build/install/totum/bin/totum serve --port=8770` with
TOTUM_DATA and TOTUM_DOWNLOADS pointing at a scratch directory, and TOTUM_PRESUMMARY=off so the clock does not also
run the job). The script PUTs the candidates to /digest/candidates, runs one pass outside the night window with
POST /digest/now (which still obeys the three-a-night and six-looks limits), then reads /digest/ready and checks each
summary against the same rules the prompt asks for. A failed check is a line starting with PROBLEM.

The items come from the Pi fetching real captions through the Politeness gate, so run it from the Pi or a network
Dewi is happy to be seen from, and with a handful of videos, not a library. Every PUT replaces the candidate list.

Claude's call (ADR 235): the prompt is the existing transcript digest prompt (ADR 142) sent as the `presummary`
caller with no tools; this script is how the orchestrator checks that on a spread of real inputs, per CLAUDE.md
("Anything that asks an AI gets dry runs before it ships"). Record the runs in the ADR.
"""
import argparse
import json
import os
import re
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from run import call  # noqa: E402

MAX_WORDS = 25
BANNED_OPENERS = ("the video", "this video", "a viewer", "the viewer", "in this video", "the podcast", "this podcast")


def item(video_id, minutes, title):
    return {
        "itemId": video_id,
        "sourceId": "dry-run",
        "title": title or f"Dry run {video_id}",
        "contentKind": "STANDARD",
        "playbackType": "VIDEO",
        "handle": f"https://www.youtube.com/watch?v={video_id}",
        "durationMs": minutes * 60_000,
    }


def stamp(sec):
    h, m, s = sec // 3600, sec % 3600 // 60, sec % 60
    return f"{h}:{m:02d}:{s:02d}" if h else f"{m}:{s:02d}"


def problems(summary, duration_sec):
    found = []
    digest = summary["digest"]
    tldr = digest["tldr"]
    if not 1 <= len(tldr) <= 3:
        found.append(f"{len(tldr)} tldr lines, wanted 1 to 3")
    for line in tldr:
        if len(line.split()) > MAX_WORDS:
            found.append(f"tldr line over {MAX_WORDS} words: {line!r}")
        if line.lower().startswith(BANNED_OPENERS):
            found.append(f"tldr line describes the video instead of the content: {line!r}")
        if re.search(r"[*#`•]|\]\(", line):
            found.append(f"tldr line carries markdown or a bullet: {line!r}")
    chapters = digest["chapters"]
    if chapters and chapters[0]["startSec"] != 0:
        found.append(f"first chapter starts at {chapters[0]['startSec']}s, not 0")
    starts = [c["startSec"] for c in chapters]
    if starts != sorted(starts) or len(set(starts)) != len(starts):
        found.append("chapters are not strictly in order")
    if any(b - a < 60 for a, b in zip(starts, starts[1:])):
        found.append("two chapters are closer than a minute")
    if starts and duration_sec and starts[-1] >= duration_sec:
        found.append(f"a chapter starts at {starts[-1]}s, after the end ({duration_sec}s)")
    if len(chapters) > 12:
        found.append(f"{len(chapters)} chapters, wanted at most 12")
    return found


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--video", action="append", default=[])
    parser.add_argument("--minutes", type=int, default=30)
    parser.add_argument("--title")
    parser.add_argument("--items")
    parser.add_argument("--port", type=int, default=8770)
    args = parser.parse_args()
    base = f"http://127.0.0.1:{args.port}"
    print("server:", call(base, "GET", "/health"), file=sys.stderr)
    items = json.load(open(args.items)) if args.items else [item(v, args.minutes, args.title) for v in args.video]
    if not items:
        raise SystemExit("give --video ID or --items items.json")
    sent = call(base, "PUT", "/digest/candidates", {"items": items})
    print(f"candidates kept by the Pi: {sent['candidates']} of {len(items)} sent", file=sys.stderr)
    started = time.time()
    done = call(base, "POST", "/digest/now")
    print(f"one pass took {time.time() - started:.1f}s; the Pi holds {len(done['summaries'])} summary(ies)", file=sys.stderr)
    durations = {i["itemId"]: i["durationMs"] // 1000 for i in items}
    bad = 0
    for summary in done["summaries"]:
        print(f"\n== {summary['title']} ({summary['itemId']}, {summary['blocks']} blocks)")
        for line in summary["digest"]["tldr"]:
            print(f"  - {line}")
        for chapter in summary["digest"]["chapters"]:
            print(f"  {stamp(chapter['startSec'])}  {chapter['title']}")
        for problem in problems(summary, durations.get(summary["itemId"], 0)):
            bad += 1
            print(f"  PROBLEM: {problem}")
    missing = [i["itemId"] for i in items if i["itemId"] not in {s["itemId"] for s in done["summaries"]}]
    if missing:
        print(f"\nnot summarised (no captions, over the limit, or the model failed; see the server log): {missing}")
    print(f"\n{len(done['summaries'])} summarised, {bad} problem line(s)")
    raise SystemExit(1 if bad else 0)


if __name__ == "__main__":
    main()
