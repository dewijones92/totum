#!/usr/bin/env python3
"""Plays every file of the format corpus on each chosen Pi target and records what each target does with it.

Run it ON THE PI (it talks to the Pi's loopback API, 127.0.0.1:8772, the one Home Assistant uses). Plain Python 3,
standard library only. It serves the corpus itself, on the Pi's LAN address, with byte ranges, so each target
fetches the file the way it fetches anything else.

    python3 pi-cast-matrix.py --corpus ~/format-corpus \\
        --targets lg-tv=192.168.0.219,living-room=192.168.0.13,kodi=192.168.0.211,54158976cda4 \\
        --volume-cmd 'lg-tv,living-room=docker exec totum-fetch /opt/venv/bin/python3 /tmp/cast-volume.py {host} 0.02' \\
        --volume-cmd 'kodi,54158976cda4=<your command for those two>'

Each target is `id` or `id=host`. `--volume-cmd` is `[id,id=]TEMPLATE` and may be repeated; `{id}` and `{host}` in the
template are replaced. A template with no `id=` prefix is the default for any target no other one names. The command
is run without a shell and its exit code is the check: 0 means the volume reads back low.

THE VOLUME GATE. The harness refuses to start unless every target has a volume command, and runs each of them once
before anything plays; if any exits non-zero nothing plays at all. It runs the command again before every single play
and skips (never plays) a file whose command fails. The harness never sets a volume itself.

For each file and target it queues the file on that target (POST /targets/queue), waits until the target says it is
playing, watches the position for --hold seconds, records the target's `problem`, `trouble`, `durationMs` and
`captions`, then sends STOP. It writes pi-cast-matrix.json and pi-cast-matrix.md into --out: one row per file and one
column per target.
"""
import argparse
import http.server
import json
import mimetypes
import os
import re
import shlex
import socket
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request

API = "http://127.0.0.1:8772"
REQUESTER = {"id": "claude-e2e", "label": "\U0001F9EA Claude e2e"}
HOST_OK = re.compile(r"^[0-9A-Za-z.:_-]+$")
ID_OK = re.compile(r"^[0-9A-Za-z._-]+$")
EXIT_USAGE = 2
EXIT_VOLUME = 3
EXIT_TARGETS = 4

PLAYS = "✅"
SOUND_ONLY = "\U0001F508"
NOTE = "⚠️"
FAILS = "❌"
STUCK = "⏳"
SKIPPED = "⚪"
LEGEND = [
    (PLAYS, "plays: the position advanced and the target said nothing was wrong"),
    (SOUND_ONLY, "sound only: the position advanced and the target said it plays the sound without the picture"),
    (NOTE, "plays with a note: the position advanced and the target gave a notice"),
    (FAILS, "fails: the target gave a problem or never started"),
    (STUCK, "stuck: the target said playing but the position did not advance"),
    (SKIPPED, "skipped: not played (the volume check failed, or the target is not listed)"),
]

mimetypes.add_type("video/x-matroska", ".mkv")
mimetypes.add_type("audio/x-matroska", ".mka")
mimetypes.add_type("audio/ac3", ".ac3")
mimetypes.add_type("audio/eac3", ".eac3")
mimetypes.add_type("video/mp2t", ".ts")
mimetypes.add_type("video/mp2t", ".m2ts")


def log(message):
    sys.stdout.write("%s %s\n" % (time.strftime("%H:%M:%S"), message))
    sys.stdout.flush()


def parse_targets(text):
    """`lg-tv=192.168.0.219,kodi` -> [("lg-tv", "192.168.0.219"), ("kodi", None)]"""
    targets = []
    for part in [p.strip() for p in text.split(",") if p.strip()]:
        target, _, host = part.partition("=")
        if not ID_OK.match(target):
            raise ValueError("target id %r has a character a target id never has" % target)
        if host and not HOST_OK.match(host):
            raise ValueError("host %r for %s is not an address" % (host, target))
        targets.append((target, host or None))
    if not targets:
        raise ValueError("no targets given")
    if len({t for t, _ in targets}) != len(targets):
        raise ValueError("a target is listed twice")
    return targets


def parse_volume_commands(entries):
    """[`a,b=template`, `template`] -> ({"a": t, "b": t}, default or None)"""
    named, default = {}, None
    for entry in entries:
        head, equals, rest = entry.partition("=")
        if equals and re.match(r"^[0-9A-Za-z._,-]+$", head):
            for target in head.split(","):
                named[target] = rest
        else:
            default = entry
    return named, default


def volume_command_for(target, host, named, default):
    template = named.get(target, default)
    if template is None:
        return None
    if "{host}" in template and not host:
        raise ValueError("the volume command for %s needs {host} and the target has none (write %s=ADDRESS)" % (target, target))
    return shlex.split(template.replace("{id}", target).replace("{host}", host or ""))


def check_volume(command):
    """True when the command exits 0, which is how a volume that reads back low is reported."""
    try:
        result = subprocess.run(command, capture_output=True, text=True, timeout=60)
    except (OSError, subprocess.TimeoutExpired) as error:
        return False, "could not run: %s" % error
    detail = (result.stdout + result.stderr).strip().splitlines()
    return result.returncode == 0, "exit %d%s" % (result.returncode, (": " + detail[-1]) if detail else "")


class ServeStats:
    def __init__(self):
        self.lock = threading.Lock()
        self.requests = {}
        self.bytes = {}

    def add(self, name, sent):
        with self.lock:
            self.requests[name] = self.requests.get(name, 0) + 1
            self.bytes[name] = self.bytes.get(name, 0) + sent

    def mark(self, name):
        with self.lock:
            return self.requests.get(name, 0), self.bytes.get(name, 0)


def parse_range(header, size):
    """(first, last) for a `bytes=` header, None for no range, False when it cannot be satisfied."""
    if not header:
        return None
    match = re.match(r"^bytes=(\d*)-(\d*)$", header.strip())
    if not match or match.group(1) == match.group(2) == "":
        return None
    first, last = match.groups()
    if first == "":
        wanted = int(last)
        if wanted == 0:
            return False
        return max(0, size - wanted), size - 1
    start = int(first)
    if start >= size:
        return False
    return start, min(int(last), size - 1) if last else size - 1


def make_handler(root, stats):
    class Handler(http.server.BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, fmt, *args):
            pass

        def do_HEAD(self):
            self.serve(send_body=False)

        def do_GET(self):
            self.serve(send_body=True)

        def serve(self, send_body):
            name = os.path.basename(self.path.split("?")[0])
            path = os.path.join(root, name)
            if not name or not os.path.isfile(path):
                self.send_response(404)
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            size = os.path.getsize(path)
            wanted = parse_range(self.headers.get("Range"), size)
            if wanted is False:
                self.send_response(416)
                self.send_header("Content-Range", "bytes */%d" % size)
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            first, last = wanted if wanted else (0, size - 1)
            self.send_response(206 if wanted else 200)
            self.send_header("Content-Type", mimetypes.guess_type(name)[0] or "application/octet-stream")
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Content-Length", str(last - first + 1))
            if wanted:
                self.send_header("Content-Range", "bytes %d-%d/%d" % (first, last, size))
            self.end_headers()
            sent = 0
            if send_body:
                try:
                    with open(path, "rb") as handle:
                        handle.seek(first)
                        left = last - first + 1
                        while left > 0:
                            chunk = handle.read(min(65536, left))
                            if not chunk:
                                break
                            self.wfile.write(chunk)
                            sent += len(chunk)
                            left -= len(chunk)
                except (BrokenPipeError, ConnectionResetError):
                    pass
            stats.add(name, sent)

    return Handler


def start_server(root, host, port, stats):
    server = http.server.ThreadingHTTPServer((host, port), make_handler(root, stats))
    server.daemon_threads = True
    threading.Thread(target=server.serve_forever, name="corpus-server", daemon=True).start()
    return server


def lan_address():
    probe = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        probe.connect(("192.168.0.1", 9))
        return probe.getsockname()[0]
    finally:
        probe.close()


def call(base, path, body=None, timeout=60):
    request = urllib.request.Request(
        base + path,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Content-Type": "application/json"},
        method="POST" if body is not None else "GET",
    )
    with urllib.request.urlopen(request, timeout=timeout) as reply:
        return json.loads(reply.read() or b"{}")


def listed(base):
    return {s["target"]["id"]: s for s in call(base, "/targets")["targets"]}


def backup_item(entry, url):
    return {
        "itemId": "format-corpus:" + entry["id"],
        "sourceId": "format-corpus",
        "title": entry["id"],
        "contentKind": "STANDARD",
        "playbackType": "PODCAST",
        "mediaUrl": url,
        "durationMs": int(entry["expect"]["duration_s"] * 1000),
    }


def queue_request(entry, url):
    return {"items": [backup_item(entry, url)], "mode": "PLAY", "from": REQUESTER, "understandsStarting": True}


def classify(started, samples, problem, trouble):
    """(mark, short text). `samples` is [(seconds since the first sample, positionMs)] taken while playing."""
    note = problem or (trouble or {}).get("reason")
    if not started:
        return FAILS, "never started" + ((": " + note) if note else "")
    moved = 0
    span = 0.0
    if len(samples) >= 2:
        moved = samples[-1][1] - samples[0][1]
        span = samples[-1][0] - samples[0][0]
    advancing = span > 0 and moved >= 0.5 * span * 1000
    if not advancing:
        return STUCK, "position moved %dms in %.0fs" % (moved, span) + ((": " + note) if note else "")
    lowered = (note or "").lower()
    if note and ("sound only" in lowered or "plays the sound" in lowered or "gets sound" in lowered):
        return SOUND_ONLY, note
    if note:
        return NOTE, note
    return PLAYS, ""


def play_one(base, target, entry, url, options, stats, clock=time):
    started_at = clock.time()
    seen = stats.mark(os.path.basename(url))
    result = {"file": entry["file"], "queued": None, "started": False, "startMs": None, "samples": [],
              "problem": None, "trouble": None, "durationMs": None, "captions": None, "live": None,
              "currentItem": None, "fetched": None}
    try:
        answer = call(base, "/targets/queue?id=" + target, queue_request(entry, url))
        result["queued"] = {"starting": answer.get("starting"), "problem": answer.get("problem")}
    except (urllib.error.URLError, OSError, ValueError) as error:
        result["problem"] = "the queue request failed: %s" % error
        return finish(result, entry, seen, stats, url)
    deadline = clock.time() + options["start_timeout"]
    first = None
    while clock.time() < deadline:
        state = listed(base).get(target)
        if state is None:
            result["problem"] = "the target is no longer listed"
            break
        result["problem"], result["trouble"] = state.get("problem"), state.get("trouble")
        current = (state.get("entries") or [{}])[state.get("at", -1)] if state.get("at", -1) >= 0 else {}
        result["currentItem"] = (current.get("item") or {}).get("itemId")
        if state.get("playing") and not state.get("starting"):
            result["started"] = True
            result["startMs"] = int((clock.time() - started_at) * 1000)
            first = (clock.time(), state)
            break
        if (state.get("problem") or state.get("trouble")) and not state.get("starting") and not state.get("playing"):
            break
        clock.sleep(options["poll"])
    if first is not None:
        t0 = first[0]
        result["samples"].append((0.0, first[1].get("positionMs", 0)))
        end = t0 + options["hold"]
        while clock.time() < end:
            clock.sleep(options["poll"])
            state = listed(base).get(target) or {}
            result["samples"].append((round(clock.time() - t0, 2), state.get("positionMs", 0)))
            result["problem"], result["trouble"] = state.get("problem"), state.get("trouble")
            result["durationMs"] = state.get("durationMs")
            result["captions"] = state.get("captions")
            result["live"] = state.get("live")
    try:
        call(base, "/targets/control?id=" + target, {"action": "STOP"})
        stop_by = clock.time() + 10
        while clock.time() < stop_by and (listed(base).get(target) or {}).get("playing"):
            clock.sleep(options["poll"])
    except (urllib.error.URLError, OSError, ValueError) as error:
        log("STOP failed on %s: %s" % (target, error))
    return finish(result, entry, seen, stats, url)


def finish(result, entry, seen, stats, url):
    requests, sent = stats.mark(os.path.basename(url))
    result["fetched"] = {"requests": requests - seen[0], "bytes": sent - seen[1]}
    mark, text = classify(result["started"], result["samples"], result["problem"], result["trouble"])
    result["mark"], result["text"] = mark, text
    return result


def chosen_entries(manifest, options):
    entries = manifest["files"]
    if options["only"]:
        entries = [e for e in entries if any(token in e["id"] for token in options["only"])]
    elif not options["all"]:
        entries = [e for e in entries if options["tag"] in e.get("tags", [])]
    return entries


def run_matrix(manifest, targets, named, default, options, base=API, stats=None, url_base=None, clock=time):
    entries = chosen_entries(manifest, options)
    stats = stats or ServeStats()
    results = {}
    for target, host in targets:
        command = volume_command_for(target, host, named, default)
        ok, detail = check_volume(command)
        log("volume check before anything plays, %s: %s" % (target, detail))
        if not ok:
            raise VolumeRefused(target, detail)
    for number, entry in enumerate(entries, start=1):
        row = {}
        for target, host in targets:
            ok, detail = check_volume(volume_command_for(target, host, named, default))
            if not ok:
                log("[%d/%d] %s on %s SKIPPED, volume check failed: %s" % (number, len(entries), entry["id"], target, detail))
                row[target] = skipped(entry, "the volume check failed (%s)" % detail)
                continue
            url = "%s/%s" % (url_base, entry["file"])
            log("[%d/%d] %s on %s" % (number, len(entries), entry["id"], target))
            row[target] = play_one(base, target, entry, url, options, stats, clock)
            log("    %s %s" % (row[target]["mark"], row[target]["text"]))
            clock.sleep(options["settle"])
        results[entry["id"]] = row
    return entries, results


class VolumeRefused(Exception):
    def __init__(self, target, detail):
        super().__init__("the volume command for %s did not report a low volume (%s); nothing was played" % (target, detail))


def skipped(entry, why):
    return {"file": entry["file"], "started": False, "samples": [], "mark": SKIPPED, "text": why, "problem": None,
            "trouble": None, "fetched": {"requests": 0, "bytes": 0}}


def summary_of(entry):
    expect = entry["expect"]
    video = expect.get("video")
    parts = []
    if video:
        parts.append("%s %s %dx%d" % (video["codec"], video.get("profile", ""), video["width"], video["height"]))
    parts += ["%s %dch" % (a["codec"], a["channels"]) for a in expect["audio"]]
    parts += [s["kind"] for s in expect["subtitles"]]
    return " + ".join(p.strip() for p in parts)


def write_report(out_dir, entries, results, targets, states, started_at):
    os.makedirs(out_dir, exist_ok=True)
    labels = {t: (states.get(t, {}).get("target", {}).get("label") or t) for t, _ in targets}
    document = {
        "madeAt": time.strftime("%Y-%m-%dT%H:%M:%S%z", time.localtime(started_at)),
        "targets": [{"id": t, "host": h, "label": labels[t],
                     "kind": states.get(t, {}).get("target", {}).get("kind")} for t, h in targets],
        "files": [{"id": e["id"], "file": e["file"], "summary": summary_of(e), "results": results[e["id"]]} for e in entries],
    }
    with open(os.path.join(out_dir, "pi-cast-matrix.json"), "w") as handle:
        json.dump(document, handle, indent=1)
    lines = ["# Pi cast matrix", "", "Run %s, %d file(s), %d target(s)." % (document["madeAt"], len(entries), len(targets)), ""]
    lines += ["| %s | %s |" % (m, d) for m, d in LEGEND]
    lines += ["", "| File | What it is | " + " | ".join("%s (`%s`)" % (labels[t], t) for t, _ in targets) + " |",
              "|---|---|" + "---|" * len(targets)]
    notes = []
    for entry in entries:
        cells = []
        for target, _ in targets:
            result = results[entry["id"]][target]
            cell = result["mark"]
            if result["text"]:
                notes.append((entry["id"], target, result["mark"], result["text"]))
                cell += " (note %d)" % len(notes)
            cells.append(cell)
        lines.append("| `%s` | %s | %s |" % (entry["id"], summary_of(entry), " | ".join(cells)))
    lines += ["", "## Notes", ""]
    lines += ["%d. `%s` on `%s` %s %s" % (i, f, t, m, text) for i, (f, t, m, text) in enumerate(notes, start=1)]
    with open(os.path.join(out_dir, "pi-cast-matrix.md"), "w") as handle:
        handle.write("\n".join(lines) + "\n")


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--corpus", required=True, help="the folder holding manifest.json and the files")
    parser.add_argument("--targets", required=True, help="id or id=host, comma separated")
    parser.add_argument("--volume-cmd", action="append", default=[], help="[id,id=]TEMPLATE with {id} and {host}; repeatable")
    parser.add_argument("--only", action="append", default=[], help="only ids containing this text; repeatable")
    parser.add_argument("--tag", default="core", help="play the files with this tag (default core)")
    parser.add_argument("--all", action="store_true", help="play every file in the manifest")
    parser.add_argument("--hold", type=float, default=15.0, help="seconds to watch the position (default 15)")
    parser.add_argument("--start-timeout", type=float, default=90.0)
    parser.add_argument("--poll", type=float, default=1.0)
    parser.add_argument("--settle", type=float, default=2.0)
    parser.add_argument("--base", default=API)
    parser.add_argument("--serve-host", help="the address targets fetch from (default: this machine's LAN address)")
    parser.add_argument("--serve-port", type=int, default=8799)
    parser.add_argument("--out", default="format-matrix-out")
    parser.add_argument("--dry-run", action="store_true", help="print the plan and play nothing")
    return parser


def main(argv):
    arguments = build_parser().parse_args(argv)
    try:
        targets = parse_targets(arguments.targets)
        named, default = parse_volume_commands(arguments.volume_cmd)
        commands = {t: volume_command_for(t, h, named, default) for t, h in targets}
    except ValueError as error:
        print("refusing to start: %s" % error)
        return EXIT_USAGE
    missing = [t for t, command in commands.items() if command is None]
    if missing:
        print("refusing to start: no volume command for %s. Every target needs one that reads its volume back low "
              "(--volume-cmd), and this harness never sets a volume itself." % ", ".join(missing))
        return EXIT_USAGE
    try:
        with open(os.path.join(arguments.corpus, "manifest.json")) as handle:
            manifest = json.load(handle)
    except (OSError, ValueError) as error:
        print("refusing to start: no readable manifest.json in %s (%s)" % (arguments.corpus, error))
        return EXIT_USAGE
    options = {"only": arguments.only, "tag": arguments.tag, "all": arguments.all, "hold": arguments.hold,
               "start_timeout": arguments.start_timeout, "poll": arguments.poll, "settle": arguments.settle}
    entries = chosen_entries(manifest, options)
    if arguments.dry_run:
        for entry in entries:
            print("%s  %s" % (entry["id"], summary_of(entry)))
        print("%d file(s) x %d target(s); volume commands: %s" % (
            len(entries), len(targets), {t: " ".join(c) for t, c in commands.items()}))
        return 0
    try:
        states = listed(arguments.base)
    except (urllib.error.URLError, OSError, ValueError) as error:
        print("refusing to start: the Pi's API at %s did not answer (%s). Run this on the Pi." % (arguments.base, error))
        return EXIT_TARGETS
    absent = [t for t, _ in targets if t not in states]
    if absent:
        print("refusing to start: not listed by the Pi: %s (listed: %s)" % (", ".join(absent), ", ".join(sorted(states))))
        return EXIT_TARGETS
    stats = ServeStats()
    address = arguments.serve_host or lan_address()
    server = start_server(os.path.abspath(arguments.corpus), "0.0.0.0", arguments.serve_port, stats)
    url_base = "http://%s:%d" % (address, arguments.serve_port)
    log("serving %s at %s; %d file(s) x %d target(s)" % (arguments.corpus, url_base, len(entries), len(targets)))
    started_at = time.time()
    try:
        entries, results = run_matrix(manifest, targets, named, default, options, arguments.base, stats, url_base)
    except VolumeRefused as error:
        print("refusing to start: %s" % error)
        return EXIT_VOLUME
    finally:
        server.shutdown()
        server.server_close()
    write_report(arguments.out, entries, results, targets, listed(arguments.base), started_at)
    log("wrote %s/pi-cast-matrix.json and .md" % arguments.out)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
