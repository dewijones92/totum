#!/usr/bin/env python3
"""Plays a made-up film on the REAL bundled screen.html, in a headless Chromium, over links that are slow, that stop for
a while and that fail (ADR 314). The same film over the same link also plays the way it did before, with the page's
buffer settings taken out and one picture in the manifest, so a green run shows that it froze then and does not now.

  slow-link-check.py <screen.html> <shots dir>

The film is a test picture made here by ffmpeg in three heights, each one file with its index in front, offered by a
manifest of the shape DashManifest writes. Every page has a stand-in phone of its own whose /c/ replies share one link
of a set speed. Freezes are counted by looking at the picture's own clock ten times a second, not from what the page
says about itself, which is checked apart.
Needs ffmpeg and python3 with playwright and its Chromium. Nothing here touches a phone, the Pi or Dewi's browser.
"""
import json
import re
import struct
import subprocess
import sys
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

from playwright.sync_api import sync_playwright

page_path, shots = Path(sys.argv[1]), Path(sys.argv[2])
FILM_S = 150
PIECE_S = 5
RUNGS = [(360, 640, 1500), (240, 426, 900), (144, 256, 80)]
SETTINGS = "    player.configure(settings());\n"
WATCH = """() => {
  const video = document.getElementById('video');
  const seen = window.seen = { freezes: [], started: 0, since: 0, at: 0, readyWhileFrozen: 0 };
  setInterval(() => {
    const now = performance.now(), at = video.currentTime;
    if (Math.abs(at - seen.at) > 0.01) {
      if (seen.started && now - seen.since > 700) seen.freezes.push([Math.round(seen.at * 10) / 10, Math.round(now - seen.since)]);
      seen.started = seen.started || now;
      seen.at = at; seen.since = now;
    } else if (seen.started && now - seen.since > 700 && video.readyState >= 3 && !video.paused) seen.readyWhileFrozen++;
  }, 100);
}"""
failures, made = [], []
started = time.time()


def say(text):
    print(f"{time.time() - started:6.1f}s {text}", flush=True)


def check(name, ok, detail=""):
    made.append(name)
    say(("ok   " if ok else "FAIL ") + name + (f" ({detail})" if detail else ""))
    if not ok:
        failures.append(name)


def make_film(folder):
    def ffmpeg(*args):
        subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", *args], check=True)

    whole = ["-movflags", "+frag_keyframe+empty_moov+default_base_moof+dash+global_sidx", "-f", "mp4"]
    for at, (height, width, kbps) in enumerate(RUNGS):
        ffmpeg("-f", "lavfi", "-i", f"testsrc2=size={width}x{height}:rate=25:duration={FILM_S},noise=alls=12:allf=t",
               "-c:v", "libvpx-vp9", "-deadline", "realtime", "-cpu-used", "8", "-row-mt", "1", "-pix_fmt", "yuv420p",
               "-b:v", f"{kbps}k", "-minrate", f"{kbps}k", "-maxrate", f"{kbps}k", "-bufsize", f"{kbps}k",
               "-rc_init_occupancy", f"{kbps}k",
               "-g", str(25 * PIECE_S), "-keyint_min", str(25 * PIECE_S),
               *whole, str(folder / f"r{at}.mp4"))
    ffmpeg("-f", "lavfi", "-i", f"sine=frequency=330:duration={FILM_S}", "-c:a", "libopus", "-b:a", "64k", "-ac", "2",
           "-movflags", "+empty_moov+default_base_moof+dash+global_sidx", "-frag_duration", "4000000", "-f", "mp4",
           str(folder / "sound.mp4"))


def spans(data):
    at, found = 0, {}
    while at + 8 <= len(data) and "sidx" not in found:
        size, kind = struct.unpack(">I4s", data[at:at + 8])
        found[kind.decode()] = (at, at + size - 1)
        at += size
    return f"0-{found['moov'][1]}", "{}-{}".format(*found["sidx"])


def pieces(data):
    begin, last = map(int, spans(data)[1].split("-"))
    box = data[begin:last + 1]
    wide = box[8] == 1
    timescale = struct.unpack(">I", box[16:20])[0]
    at = 28 if not wide else 36
    first = last + 1 + (struct.unpack(">Q", box[28:36])[0] if wide else struct.unpack(">I", box[24:28])[0])
    count = struct.unpack(">H", box[at + 2:at + 4])[0]
    found, ticks = [], 0
    for number in range(count):
        size, length = struct.unpack(">II", box[at + 4 + number * 12:at + 12 + number * 12])
        found.append((first, size & 0x7FFFFFFF, ticks / timescale))
        first, ticks = first + (size & 0x7FFFFFFF), ticks + length
    return found


def manifest_of(files, seconds, rungs):
    def picture(at):
        height, width, _ = RUNGS[at]
        init, index = spans(files[f"video/r{at}.mp4"])
        kbps = len(files[f"video/r{at}.mp4"]) * 8 // seconds
        return (f'<Representation id="v{at}" codecs="vp09.00.30.08" bandwidth="{kbps}" width="{width}" height="{height}">'
                f'<BaseURL>video/r{at}.mp4</BaseURL><SegmentBase indexRange="{index}"><Initialization range="{init}"/>'
                f'</SegmentBase></Representation>')

    init, index = spans(files["audio/sound.mp4"])
    return (f'<?xml version="1.0" encoding="utf-8"?><MPD xmlns="urn:mpeg:dash:schema:mpd:2011" '
            f'profiles="urn:mpeg:dash:profile:isoff-on-demand:2011" type="static" '
            f'mediaPresentationDuration="PT{seconds}.000S" minBufferTime="PT2S"><Period id="0" start="PT0S">'
            f'<AdaptationSet id="1" contentType="video" mimeType="video/mp4" subsegmentAlignment="true" startWithSAP="1">'
            f'{"".join(picture(at) for at in range(rungs))}</AdaptationSet>'
            f'<AdaptationSet id="2" contentType="audio" mimeType="audio/mp4" subsegmentAlignment="true">'
            f'<Representation id="audio" codecs="opus" bandwidth="64000" audioSamplingRate="48000">'
            f'<BaseURL>audio/sound.mp4</BaseURL><SegmentBase indexRange="{index}"><Initialization range="{init}"/>'
            f'</SegmentBase></Representation></AdaptationSet></Period></MPD>').encode()


class Phone:
    """A stand-in for the phone: ScreenLink's calls, and a film over one link of `kbps` that all its requests share."""

    def __init__(self, name, page, files, manifest, kbps):
        self.name, self.page, self.files, self.manifest, self.kbps = name, page, files, manifest, kbps
        self.commands, self.reports, self.asked = [], [], []
        self.lock, self.free_at, self.open_again_at, self.broken_until = threading.Lock(), 0.0, 0.0, 0.0
        self.manifest_after = 0.0
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), self.handler())
        self.server.daemon_threads = True
        self.base = f"http://127.0.0.1:{self.server.server_port}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.send({"do": "play"})
        self.send({"do": "load", "load": 1, "url": self.base + "/c/film/manifest.mpd", "pos": 0, "play": True,
                   "rate": 1.0, "title": "A test picture", "subs": None})

    def send(self, command):
        self.commands.append({"n": len(self.commands) + 1, "command": command})

    def stops_for(self, seconds):
        self.open_again_at = time.time() + seconds

    def breaks_for(self, seconds):
        self.broken_until = time.time() + seconds

    def through_the_link(self, size):
        with self.lock:
            now = time.time()
            self.free_at = max(self.free_at, now, self.open_again_at) + size * 8 / (self.kbps * 1000)
            wait = self.free_at - now
        time.sleep(max(0, wait))

    def pictures_asked(self, since=0.0):
        return [name for at, name, _ in self.asked if at >= since and name.startswith("video/")]

    def opened(self):
        return len([name for _, name, _ in self.asked if name == "manifest.mpd"])

    def last(self):
        return self.reports[-1] if self.reports else {}

    def handler(self):
        phone = self

        class Handler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, *args):
                pass

            def reply(self, status, body, kind="application/json", more=()):
                self.send_response(status)
                for key, value in (("Content-Type", kind), ("Content-Length", str(len(body))),
                                   ("Cache-Control", "no-store"), *more):
                    self.send_header(key, value)
                self.end_headers()
                if not self.path.startswith("/c/"):
                    self.wfile.write(body)
                    return
                for at in range(0, len(body), 8192):
                    phone.through_the_link(len(body[at:at + 8192]))
                    self.wfile.write(body[at:at + 8192])

            def do_POST(self):
                self.reply(200, b"{}")

            def do_GET(self):
                try:
                    self.answer()
                except (BrokenPipeError, ConnectionResetError):
                    self.close_connection = True

            def answer(self):
                url = urlparse(self.path)
                query = {key: value[0] for key, value in parse_qs(url.query).items()}
                if url.path == "/screen":
                    return self.reply(200, phone.page, "text/html; charset=utf-8")
                if url.path.startswith("/c/film/"):
                    return self.film(url.path.removeprefix("/c/film/"))
                if url.path == "/screen/hello":
                    phone.hello = query
                    body = {"id": "pc-test", "after": 0, "host": "phone", "now": None}
                elif url.path == "/screen/poll":
                    body = phone.due(int(query.get("after", "0")))
                elif url.path == "/screen/state":
                    phone.reports.append(dict(query, heard=time.time()))
                    body = {"now": None}
                else:
                    return self.reply(404, b"{}")
                return self.reply(200, json.dumps(body).encode())

            def film(self, what):
                if time.time() < phone.broken_until:
                    return self.reply(503, b"broken on purpose", "text/plain")
                wanted = re.fullmatch(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
                phone.asked.append((time.time(), what, int(wanted[1]) if wanted else 0))
                if what == "manifest.mpd":
                    time.sleep(phone.manifest_after)
                    return self.reply(200, phone.manifest, "application/dash+xml")
                data = phone.files[what]
                kind = "video/mp4" if what.startswith("video/") else "audio/mp4"
                if not wanted:
                    return self.reply(200, data, kind)
                first, last = int(wanted[1]), min(int(wanted[2] or len(data) - 1), len(data) - 1)
                return self.reply(206, data[first:last + 1], kind,
                                  [("Content-Range", f"bytes {first}-{last}/{len(data)}"), ("Accept-Ranges", "bytes")])

        return Handler

    def due(self, after):
        for _ in range(20):
            found = [command for command in self.commands if command["n"] > after]
            if found:
                return found
            time.sleep(0.1)
        return []


def freezes(page):
    return page.evaluate("""() => {
      const now = performance.now(), going = window.seen.started && now - window.seen.since > 700;
      return window.seen.freezes.concat(going ? [[window.seen.at, Math.round(now - window.seen.since)]] : []);
    }""")


def frozen_ms(page):
    return sum(ms for _, ms in freezes(page))


def wait_until(page, wanted, seconds):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if wanted():
            return True
        page.wait_for_timeout(200)
    return bool(wanted())


def shown(page):
    return page.evaluate("""() => new Promise((done) => {
      const video = document.getElementById('video'), at = video.currentTime;
      setTimeout(() => done({ height: video.videoHeight, moved: Math.round((video.currentTime - at) * 1000),
        ready: video.readyState, words: document.getElementById('status').textContent }), 500);
    })""")


def takes(phone, height):
    kbps = dict(rung.split(":") for rung in phone.last().get("rungs", "").split(","))
    return int(kbps[str(height)]) * 4 / 3


def told_kbps(phone):
    return int(phone.last().get("kbps", 0))


def open_page(browser, phone):
    page = browser.new_page(viewport={"width": 960, "height": 540})
    page.on("pageerror", lambda e: check(f"{phone.name}: the page runs without a script error", False, str(e)))
    page.goto(phone.base + "/screen#key=standin")
    page.evaluate(WATCH)
    ok = wait_until(page, lambda: page.evaluate("window.seen.started > 0"), 40)
    say(f"{phone.name}: {'plays' if ok else 'did not start'}")
    return page


def a_link_that_stops(browser, phone_of):
    old, new = phone_of("before, a link that stops", 8000, old=True), phone_of("a link that stops", 8000)
    before, after = open_page(browser, old), open_page(browser, new)
    for phone in (old, new):
        say(f"{phone.name}: errors told: {sorted({r['error'] for r in phone.reports if r.get('error')})}")
    check("it starts without asking for a click", not any("needs a click" in r.get("error", "") for r in new.reports))
    after.wait_for_timeout(22_000)
    for phone in (old, new):
        phone.stops_for(16)
    after.wait_for_timeout(24_000)
    check("before: 16 s without the link froze the picture", frozen_ms(before) > 2000, str(freezes(before)))
    check("now: the same 16 s are not seen", not freezes(after), str(freezes(after)))
    ahead = max(int(r.get("ahead", 0)) for r in new.reports)
    check("the page holds close to a minute ahead", 45_000 <= ahead <= 80_000, f"{ahead} ms")
    say(f"before: the browser said it had data in {before.evaluate('window.seen.readyWhileFrozen')} looks at a frozen picture")
    return before, after


def a_film_that_takes_long_to_open(browser, phone_of):
    phone = phone_of("a film that takes long to open", 8000)
    phone.manifest_after = 4.0
    page = open_page(browser, phone)
    asked_at = next(at for at, name, _ in phone.asked if name == "manifest.mpd")
    opening = [r for r in phone.reports if r.get("load") == "1" and asked_at < r["heard"] < asked_at + 3.8]
    said = [(r["playing"], r["buffering"]) for r in opening]
    check("while a film still opens, every report says that it waits", len(said) >= 2 and set(said) == {("1", "1")},
          str(said))
    check("and once it plays the reports say that it does not",
          wait_until(page, lambda: (phone.last().get("playing"), phone.last().get("buffering")) == ("1", "0"), 10),
          str(phone.last()))
    page.close()


def a_link_that_fails(browser, phone_of):
    old, new = phone_of("before, a link that fails", 8000, old=True), phone_of("a link that fails", 8000)
    before, after = open_page(browser, old), open_page(browser, new)
    after.wait_for_timeout(8_000)
    for phone in (old, new):
        phone.breaks_for(15)
    after.wait_for_timeout(36_000)
    going = [freezes(page)[-1:] for page in (before, after)]
    check("before: after 15 s of failures the picture never came back", frozen_ms(before) > 8000, str(going[0]))
    check("now: it asks again until the link is back, and nothing is seen", not freezes(after), str(going[1]))
    before.close()
    after.close()


def a_fresh_sound(page, phone):
    at = page.evaluate("document.getElementById('video').currentTime")
    since, seen, before = time.time(), len(freezes(page)), {(name, first) for _, name, first in phone.asked}
    phone.send({"do": "sound"})
    page.wait_for_timeout(8_000)
    again = [(name, first) for when, name, first in phone.asked if when >= since and (name, first) in before]
    check("told that the sound is new, it fetches the sound again", any(name == "audio/sound.mp4" for name, _ in again))
    begins = {first: second for first, _, second in pieces(phone.files["video/r2.mp4"])}
    places = sorted(begins[first] for name, first in again if name == "video/r2.mp4" and first in begins)
    check("the picture comes again with it, but on a slow link the next 20 s stay",
          bool(places) and places[0] > at + 20 - PIECE_S, f"at {at:.1f} s, asked again from {places}")
    check("and nothing freezes for it", len(freezes(page)) == seen, str(freezes(page)))


def the_link_is_better(page, phone):
    needed, before = takes(phone, 240), told_kbps(phone)
    check("the link is too slow for the next picture up, and the page says so", 0 < before < needed,
          f"{before} kbit/s, and 240p takes {needed:.0f}")
    since = time.time()
    phone.kbps = 8000
    phone.send({"do": "seek", "pos": 5_000})
    rose = wait_until(page, lambda: told_kbps(phone) > needed, 15)
    small = set(phone.pictures_asked(since))
    check("with nothing but small pieces it finds out that the link is better", rose and small == {"video/r2.mp4"},
          f"{told_kbps(phone)} kbit/s after {time.time() - since:.1f} s, from {small}")
    check("and it plays on from there", wait_until(page, lambda: shown(page)["moved"] > 300, 10), str(shown(page)))


def a_link_too_slow(browser, phone_of):
    old, new = phone_of("before, a link too slow", 1100, old=True), phone_of("a link too slow", 1100)
    before, after = open_page(browser, old), open_page(browser, new)
    check("the page opens at the best picture", wait_until(after, lambda: new.last().get("height") == "360", 5),
          str(new.last()))
    told = wait_until(after, lambda: any(r.get("buffering") == "1" and r.get("height") == "360" and int(r["pos"]) > 0
                                         for r in new.reports), 60)
    check("a page that waits says so to the phone", told, str(new.last()))
    kbps = int(new.last().get("kbps", 0))
    check("and says how fast the link is", 500 <= kbps <= 1300, f"{kbps} kbit/s of 1100")
    offered = [rung.split(":")[0] for rung in new.last().get("rungs", "").split(",")]
    check("and which pictures it could show", offered == ["360", "240", "144"], new.last().get("rungs", ""))
    new.send({"do": "quality", "height": 144, "why": "slow"})
    check("told to go lower, it does", wait_until(after, lambda: new.last().get("height") == "144", 5), str(new.last()))
    said = wait_until(after, lambda: "The link is slow, so the picture is 144p" in after.text_content("#status"), 30)
    check("and says why in plain words", said, after.text_content("#status"))

    def plays_lower(now):
        return (now["height"] == 144 and now["moved"] > 300 and now["ready"] >= 3
                and "The link is slow, so the picture is 144p" in now["words"] and new.last().get("buffering") == "0")

    wait_until(after, lambda: plays_lower(shown(after)), 40)
    now = shown(after)
    check("the 144p picture is on the screen, it moves, and the page says why it is 144p", plays_lower(now), str(now))
    after.screenshot(path=str(shots / "slow-link.png"))
    after.wait_for_timeout(5_000)
    since, seen = time.time(), len(freezes(after))
    after.wait_for_timeout(30_000)
    check("before: it froze again and again", len(freezes(before)) >= 3, str(freezes(before)))
    check("now: with the lower picture it freezes no more", len(freezes(after)) == seen, str(freezes(after)))
    check("it did not start the film again to change the picture", new.opened() == 1)
    asked = set(new.pictures_asked(since))
    check("only the lower picture is fetched now", asked == {"video/r2.mp4"}, str(asked))
    a_fresh_sound(after, new)
    the_link_is_better(after, new)
    seen = len(freezes(after))
    new.send({"do": "quality", "height": 360, "why": "better"})
    check("told the link is better, it goes back up",
          wait_until(after, lambda: new.last().get("height") == "360", 5), str(new.last()))
    after.wait_for_timeout(8_000)
    check("without a freeze", len(freezes(after)) == seen, str(freezes(after)))
    before.close()
    return after, new


def a_page_that_stands_still(page, phone):
    at = page.evaluate("""() => {
      const video = document.getElementById('video'), at = video.currentTime;
      window.pauses = 0;
      video.addEventListener('pause', () => window.pauses++);
      const real = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'currentTime');
      Object.defineProperty(video, 'currentTime', { configurable: true, get: () => at, set: (to) => real.set.call(video, to) });
      video.addEventListener('emptied', () => { delete video.currentTime; }, { once: true });
      return at;
    }""")
    loads = phone.opened()
    told = wait_until(page, lambda: phone.last().get("stuck") == "1", 12)
    check("a page that stands still with media in hand says so, and not that the link is slow",
          told and phone.last().get("buffering") == "0", str(phone.last()))
    words = page.text_content("#status")
    check("and says it to the person", "stood still" in words, words)
    page.screenshot(path=str(shots / "stood-still.png"))
    check("it tries to go on by itself", wait_until(page, lambda: page.evaluate("window.pauses") > 0, 8))
    again = wait_until(page, lambda: phone.opened() > loads, 30)
    check("and when that does not help it opens the film again", again)
    since = len(phone.reports)
    moved = wait_until(page, lambda: page.evaluate("document.getElementById('video').currentTime") > at + 2, 20)
    now = page.evaluate("document.getElementById('video').currentTime")
    check("at the same place", moved and now < at + 30, f"{at:.1f} -> {now:.1f}")
    lost = [r["pos"] for r in phone.reports[since:] if int(r["pos"]) < (at - 1) * 1000]
    check("and never tells the phone another place meanwhile", not lost, str(lost))
    check("the picture stays the one it was", phone.last().get("height") == "360", str(phone.last()))


def main():
    shots.mkdir(parents=True, exist_ok=True)
    page_now = page_path.read_text(encoding="utf-8")
    assert page_now.count(SETTINGS) == 1, "the page no longer sets its buffer in the one line this check takes out"
    judged = int(re.search(r"judgedBytes: (\d+)", page_now)[1])
    pages = {False: page_now.encode(), True: page_now.replace(SETTINGS, "").encode()}
    with tempfile.TemporaryDirectory() as folder:
        make_film(Path(folder))
        files = {f"video/r{at}.mp4": (Path(folder) / f"r{at}.mp4").read_bytes() for at in range(len(RUNGS))}
        files["audio/sound.mp4"] = (Path(folder) / "sound.mp4").read_bytes()
    say("film made: " + ", ".join(f"{name} {len(data) * 8 // FILM_S // 1000}kbit/s" for name, data in files.items()))
    lowest = [size for _, size, _ in pieces(files["video/r2.mp4"])]
    check("every piece of the lowest picture is too small to be judged alone, as a real 144p one is",
          len(lowest) == FILM_S // PIECE_S and max(lowest) < judged,
          f"{len(lowest)} pieces of {min(lowest)} to {max(lowest)} bytes, {judged} are judged")

    def phone_of(name, kbps, old=False):
        return Phone(name, pages[old], files, manifest_of(files, FILM_S, 1 if old else len(RUNGS)), kbps)

    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True, args=["--autoplay-policy=no-user-gesture-required"])
        for page in a_link_that_stops(browser, phone_of):
            page.close()
        a_film_that_takes_long_to_open(browser, phone_of)
        a_link_that_fails(browser, phone_of)
        a_page_that_stands_still(*a_link_too_slow(browser, phone_of))
        browser.close()
    print(f"{len(made)} checks, {len(failures)} failed" + "".join(f"\n  FAIL {name}" for name in failures), flush=True)
    return 1 if failures else 0


sys.exit(main())
