#!/usr/bin/env python3
"""Stands in for the phone's PC-screen page server (ScreenLink) so the REAL bundled screen.html can be driven by a
browser against the REAL home-server gate, with no phone. ADR 182 (amended): a PC screen takes the public cast link.

  phone-screen-standin.py <screen.html> <port> <stream-url> [direct|phone|queue] [<16 hex relay session>]

With a relay session it serves only under /c/<session>, as the phone's ScreenLink does behind the home server's relay
(ADR 221); without one, at the bare /screen paths.
It serves the page at /screen, answers hello/poll/state the way ScreenLink does, and, once the page has said hello,
sends ONE load command for <stream-url>. "direct" marks the command as the phone now does for a public link ("direct":
true); "phone" sends it the old way, which the page rewrites onto its own origin (a 404 here: that is the red case).
"queue" sends no load: it plays the phone's side of ADR 254 instead, a queue of 6,869 rows (Dewi's size) paged by
/screen/queue in ScreenLink's JSON shape, play controls and row taps through /screen/do that move its cursor and bump
the queue's version, and a phone position in every state reply. Row #4006's item has "left the queue", so a tap on
it is refused with 404 as the phone refuses one.
Test hooks, outside any relay prefix, let the check script change the phone's side: /standin/idle (the phone has
nothing loaded, so ▶️ must start the queue's current item, which then takes 2.5 s to load as a YouTube item takes
to resolve, ignoring a second ▶️ meanwhile as the phone does), /standin/bump (the queue changed somewhere else),
/standin/drop (the first item left the queue, so every row moved up by one), /standin/empty (the next ▶️ with nothing
loaded is refused as an empty queue is), /standin/blip (the next poll fails as after a network blip, so the page says
hello again), /standin/play-here and /standin/stop-here (the phone sends the page a video, which never arrives, and
stops it) and /standin/starts (how many starts it was asked for and how many repeats it ignored).
/standin/visits is each hello and goodbye, with its time in ms.
/standin/thumb/<n>.svg is the made-up picture of item n; item 4002's title is shielded and its picture marked blurred.
SCREEN_DEVICE=tablet makes it a tablet, as ScreenLink says in the page it serves (ADR 292).
Everything the page asks for is printed, with keys and links shortened.
"""
import json
import os
import re
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

page_path, port, stream_url = sys.argv[1], int(sys.argv[2]), sys.argv[3]
mode = sys.argv[4] if len(sys.argv) > 4 else "direct"
session = sys.argv[5] if len(sys.argv) > 5 else None
prefix = f"/c/{session}" if session else ""
device = os.environ.get("SCREEN_DEVICE", "phone")
page = open(page_path, "rb").read()
page = page.replace(b'data-device="phone"', f'data-device="{device}"'.encode())
lock = threading.Lock()
commands = []
state = {"hello": False, "reports": []}
visits = []
seen = set()
QUEUE_SIZE = 6869
GONE = 4005
SHIELDED = 4002
queue = {"version": 1, "current": 4000, "pos": 61000, "playing": True, "at": time.time(), "idle": False,
         "blip": False, "starting_until": 0.0, "starts": 0, "repeats_ignored": 0, "dropped": 0, "refuse_start": False}
START_TAKES_S = 2.5


def queue_row(at):
    item = at + queue["dropped"]
    shielded = item == SHIELDED
    title = "🛡️ Result hidden" if shielded else f"Row {item + 1}: a title long enough to wrap onto a second line here"
    return {"key": f"item{item}", "pos": at, "title": title,
            "facts": [f"📺 Channel {item % 7}", "👁️ 12K views · 📅 3 days ago"],
            "length": None if shielded else "12:34",
            "thumb": f"http://127.0.0.1:{port}/standin/thumb/{item}.svg", "blur": shielded,
            "played": "played" if at < queue["current"] else "unplayed", "current": at == queue["current"]}


def picture(item):
    hue = item * 47 % 360
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="320" height="180"><rect width="320" height="180" '
            f'fill="hsl({hue},55%,40%)"/><circle cx="250" cy="60" r="38" fill="hsl({(hue + 60) % 360},75%,65%)"/>'
            f'<text x="24" y="130" font-family="sans-serif" font-size="56" fill="#fff">{item + 1}</text></svg>').encode()


def queue_page(query):
    count = max(1, min(100, int(query.get("count", "40"))))
    start = int(query["from"]) if "from" in query else max(0, queue["current"] - 5)
    total = QUEUE_SIZE - queue["dropped"]
    start = min(start, total)
    rows = [queue_row(at) for at in range(start, min(total, start + count))]
    return {"version": queue["version"], "total": total, "current": queue["current"], "from": start, "rows": rows}


def now_playing():
    if queue["idle"] or time.time() < queue["starting_until"]:
        return None
    moved = (time.time() - queue["at"]) * 1000 if queue["playing"] else 0
    return {"title": f"Row {queue['current'] + queue['dropped'] + 1}", "by": "Channel",
            "playing": queue["playing"], "here": False, "pos": int(queue["pos"] + moved), "dur": 754000}


def queue_command(query):
    action = query.get("action")
    with lock:
        if action == "row":
            item = int(query.get("item", "item-1").removeprefix("item"))
            at = item - queue["dropped"]
            if item == GONE or not 0 <= at < QUEUE_SIZE - queue["dropped"]:
                return 404, {"error": "⚠️ that item is no longer in the queue"}
            queue.update(current=at, pos=0, at=time.time(), version=queue["version"] + 1)
        elif action in ("next", "previous"):
            queue.update(current=queue["current"] + (1 if action == "next" else -1), pos=0, at=time.time(),
                         version=queue["version"] + 1)
        elif action == "playpause" and time.time() < queue["starting_until"]:
            queue.update(repeats_ignored=queue["repeats_ignored"] + 1)
            say("▶️ again while the current item is still starting: ignored, as the phone ignores it")
        elif action == "playpause" and queue["idle"] and queue["refuse_start"]:
            queue.update(refuse_start=False)
            return 400, {"error": f"⚠️ the queue on the {device} is empty"}
        elif action == "playpause" and queue["idle"]:
            started = time.time() + START_TAKES_S
            queue.update(idle=False, pos=0, playing=True, at=started, starting_until=started,
                         starts=queue["starts"] + 1, version=queue["version"] + 1)
        elif action == "playpause":
            queue.update(pos=now_playing()["pos"], playing=not queue["playing"], at=time.time())
        elif action == "seek":
            queue.update(pos=int(query.get("pos", "0")), at=time.time())
        elif action not in ("back", "forward"):
            return 400, {"error": f"⚠️ no such action: {action}"}
    return 200, {"asked": True}


def send_to_page(command):
    commands.append({"n": len(commands) + 1, "command": command})


def standin_hook(path):
    with lock:
        if path == "/standin/idle":
            queue.update(idle=True)
        elif path == "/standin/bump":
            queue.update(version=queue["version"] + 1)
        elif path == "/standin/drop":
            queue.update(dropped=queue["dropped"] + 1, current=queue["current"] - 1, version=queue["version"] + 1)
        elif path == "/standin/empty":
            queue.update(refuse_start=True)
        elif path == "/standin/blip":
            queue.update(blip=True)
        elif path == "/standin/play-here":
            send_to_page({"do": "load", "load": 1, "url": "http://127.0.0.1:18787/never-loaded", "direct": True, "pos": 0,
                          "play": True, "rate": 1.0, "title": "A home film", "subs": None})
        elif path == "/standin/stop-here":
            send_to_page({"do": "stop"})
        elif path == "/standin/press-play":
            send_to_page({"do": "play"})
        elif path == "/standin/errors":
            return 200, [report["error"] for report in state["reports"] if report["error"]]
        elif path == "/standin/visits":
            return 200, visits
        elif path != "/standin/starts":
            return 404, {"error": "no such hook"}
    say(f"test hook {path}: version={queue['version']} idle={queue['idle']} blip={queue['blip']} "
        f"starts={queue['starts']} repeats_ignored={queue['repeats_ignored']}")
    return 200, {"done": True, "starts": queue["starts"], "repeats_ignored": queue["repeats_ignored"]}


def shown(text):
    return re.sub(r"(cast-out/[0-9a-f]{6})[0-9a-f]{58}", r"\1...", text)


def say(text):
    print(time.strftime("%H:%M:%S"), shown(text), flush=True)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, status, body, kind="application/json"):
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        try:
            self.end_headers()
            self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError):
            say(f"the browser closed before it had the answer to {urlparse(self.path).path}")

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length") or 0))
        self.do_GET()

    def do_GET(self):
        url = urlparse(self.path)
        query = {k: v[0] for k, v in parse_qs(url.query).items()}
        path = url.path
        thumb = re.fullmatch(r"/standin/thumb/(\d+)\.svg", path)
        if thumb:
            return self.reply(200, picture(int(thumb.group(1))), "image/svg+xml")
        if path.startswith("/standin/"):
            return self.reply(*standin_hook(path))
        if prefix:
            if not path.startswith(prefix + "/"):
                say(f"404 {path} (not under this phone's relay session)")
                return self.reply(404, {"error": "not here"})
            path = path[len(prefix):]
            if path not in seen:
                seen.add(path)
                say(f"first {path} came through the relay session path, query keys {sorted(query)}")
        if path in ("/screen/hello", "/screen/bye"):
            visits.append({"call": path.rsplit("/", 1)[1], "at": int(time.time() * 1000), "tab": query.get("tab")})
        if path == "/screen/bye":
            say("goodbye: the page was closed or is being fetched again")
            return self.reply(200, {"bye": True})
        if path == "/screen":
            return self.reply(200, page, "text/html; charset=utf-8")
        if mode == "queue" and path == "/screen/hello":
            say(f"hello from {query.get('name')}; offering the queue and play controls")
            return self.reply(200, {"id": "pc-test", "after": 0, "host": "phone", "now": now_playing(),
                                    "can": {"queue": True, "control": True}})
        if mode == "queue" and path == "/screen/queue":
            rows = queue_page(query)
            say(f"queue rows asked from={query.get('from', 'around')} count={query.get('count')}: "
                f"sent #{rows['from']}..#{rows['from'] + len(rows['rows']) - 1} version={rows['version']}")
            return self.reply(200, rows)
        if mode == "queue" and path == "/screen/do":
            status, body = queue_command(query)
            say(f"do action={query.get('action')} row={query.get('row')} item={query.get('item')} "
                f"pos={query.get('pos')} here={query.get('here')} -> {status}")
            return self.reply(status, body)
        if mode == "queue" and path == "/screen/state":
            return self.reply(200, {"now": now_playing(), "queue": queue["version"]})
        if path == "/screen/hello":
            with lock:
                first = not state["hello"]
                state["hello"] = True
                if first:
                    command = {"do": "load", "load": 1, "url": stream_url, "pos": 0, "play": True, "rate": 1.0,
                               "title": "A home film", "subs": None}
                    if mode == "direct":
                        command["direct"] = True
                    commands.append({"n": 1, "command": command})
                    say(f"hello from {query.get('name')} codecs={query.get('codecs')}; queued a {mode} load of {stream_url}")
            return self.reply(200, {"id": "pc-test", "after": 0, "host": "phone", "now": None})
        if path == "/screen/poll":
            with lock:
                blip, queue["blip"] = queue["blip"], False
            if blip:
                say("poll answered 400 as after a blip, so the page says hello again")
                return self.reply(400, {"error": "say hello first"})
            after = int(query.get("after", "0"))
            for _ in range(20):
                with lock:
                    due = [c for c in commands if c["n"] > after]
                if due:
                    return self.reply(200, due)
                time.sleep(0.1)
            return self.reply(200, [])
        if path == "/screen/state":
            with lock:
                state["reports"].append({k: query.get(k) for k in ("pos", "playing", "buffering", "ended", "error")})
            if query.get("error"):
                say(f"page reports error: {query['error']}")
            return self.reply(200, {"now": None})
        say(f"404 {path} (a path the stand-in does not serve)")
        return self.reply(404, {"error": "not here"})


say(f"phone stand-in on :{port}, mode={mode}")
ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
