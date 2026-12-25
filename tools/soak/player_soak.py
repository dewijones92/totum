#!/usr/bin/env python3
"""Plays our own files through two builds of the app, turn about, and says whether the second is worse.

docs/how-to/soak.md ("On GitHub") says what it proves and what it cannot.

  player_soak.py run --before A.apk --after B.apk --media FOLDER --out FOLDER [--passes 4]
  player_soak.py long --apk A.apk --label before --media FOLDER --out FOLDER [--minutes 60]
  player_soak.py compare FOLDER
"""
import argparse
import json
import os
import re
import shlex
import statistics
import subprocess
import sys
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.join(HERE, "..", "emulator")]
import media  # noqa: E402
import soak  # noqa: E402

PACKAGE = soak.PACKAGE
ADB = os.environ.get("ADB", "adb")
PLAYING = re.compile(r"playing at (\d+)ms")
UNDERRUN = re.compile(r"audio underrun #(\d+)")
FRAMES = re.compile(r"video frames in the last \d+s: rendered=(\d+) droppedLate=(\d+) droppedToKeyframe=(\d+)")
STATE = re.compile(r"mark=(\S+) item=(\S+) at=(\d+) of=(\S+) playing=(\w+) buffering=(\w+) ended=(\w+)")
SEEK_STALL_MS = 1500


def say(text):
    print(f"{time.strftime('%T')} {text}", flush=True)


def adb(*args, timeout=90, check=False):
    done = subprocess.run([ADB, *args], capture_output=True, text=True, timeout=timeout)
    if check and done.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {done.stdout.strip()} {done.stderr.strip()}")
    return done.stdout


def shell(*args, **kwargs):
    return adb("shell", " ".join(shlex.quote(str(a)) for a in args), **kwargs)


def java_hash(text):
    value = 0
    for unit in text:
        value = (value * 31 + ord(unit)) & 0xFFFFFFFF
    return value - (1 << 32) if value >= 1 << 31 else value


def queued_id(index, url):
    """The id QueueDebugReceiver gives the item at `index`."""
    return f"debug:url:{index}:{java_hash(url)}"


class Trail:
    """The app's own log lines, followed as they are written: (stamp, tag, message)."""

    def __init__(self, path):
        self.events, self.path = [], path
        self._raw = open(path, "w")
        self._follow = subprocess.Popen(
            [ADB, "logcat", "-v", "threadtime", "-T", "1", "dewidebug:*", "AndroidRuntime:E", "*:S"],
            stdout=subprocess.PIPE, text=True, errors="replace")
        threading.Thread(target=self._read, daemon=True).start()

    def _read(self):
        for line in self._follow.stdout:
            self._raw.write(line)
            found = soak.LINE.search(line)
            if found:
                self.events.append((line[:18], found.group(1), found.group(2)))

    def close(self):
        self._follow.terminate()
        self._raw.close()

    def here(self):
        return len(self.events)

    def since(self, start):
        return self.events[start:]

    def wait(self, start, matches, timeout_s):
        """The first event since `start` that `matches`, or None."""
        until = time.monotonic() + timeout_s
        at = start
        while True:
            while at < len(self.events):
                if matches(self.events[at]):
                    return self.events[at]
                at += 1
            if time.monotonic() > until:
                return None
            time.sleep(0.05)


def is_playing(event):
    return event[1] == "playback" and event[2].startswith("playing at")


def ms_between(first, second):
    return soak.ms_between(first[0], second[0])


def health_of(events):
    """Stalls, underruns and dropped frames in a stretch of the trail that starts at a play.

    A stall is buffering after the first sound. One that follows a seek at once is the seek's own wait, which
    is measured apart. One that is still going at the end of the stretch counts up to there.
    """
    started = next((i for i, e in enumerate(events) if is_playing(e)), None)
    result = {"stalls": 0, "stallMs": 0, "underruns": 0, "droppedFrames": 0}
    if started is None:
        return result
    sought = stalled = None
    underruns = []
    for event in events[started:]:
        _, tag, message = event
        if tag != "playback":
            continue
        if re.match(r"seek \d+ms -> ", message):
            sought = event
        elif message.startswith("buffering at"):
            if sought is None or ms_between(sought, event) > SEEK_STALL_MS:
                result["stalls"] += 1
                stalled = stalled or event
        elif stalled and message.startswith("ready after"):
            result["stallMs"] += ms_between(stalled, event)
            stalled = None
        elif found := UNDERRUN.search(message):
            underruns.append(int(found.group(1)))
        elif found := FRAMES.search(message):
            result["droppedFrames"] += int(found.group(2)) + int(found.group(3))
    if stalled:
        result["stallMs"] += ms_between(stalled, events[-1])
    if underruns:
        result["underruns"] = max(underruns) - min(underruns) + 1
    return result


class Phone:
    def __init__(self, trail, server, tag):
        self.trail, self.server, self.tag = trail, server, tag
        self._marks = 0

    def broadcast(self, action, **extras):
        flags = {bool: "--ez", int: "--el", float: "--ef", str: "--es"}
        args = []
        for name, value in extras.items():
            args += [flags[type(value)], name, str(value).lower() if isinstance(value, bool) else str(value)]
        shell("am", "broadcast", "-a", f"{PACKAGE}.{action}", "-p", PACKAGE, *args)

    def set(self, **extras):
        """Changes something and answers the player's state once it has."""
        self._marks += 1
        mark, start = f"{self.tag}-{self._marks}", self.trail.here()
        self.broadcast("DEBUG_PLAYER", mark=mark, **extras)
        event = self.trail.wait(start, lambda e: e[1] == "soak" and e[2].startswith(f"mark={mark} "), 15)
        found = STATE.search(event[2]) if event else None
        if not found:
            return {"event": event, "item": None, "at": 0, "playing": False, "ended": False}
        return {"event": event, "item": found.group(2), "at": int(found.group(3)),
                "playing": found.group(5) == "true", "ended": found.group(7) == "true"}

    def stopped(self, patience_s=8):
        """1 when the item no longer moves on. A moment's buffering has `patience_s` to pass."""
        first, until = self.set(), time.monotonic() + patience_s
        while True:
            now = self.set()
            if now["playing"] and now["at"] > first["at"]:
                return 0
            if time.monotonic() >= until:
                return 1
            time.sleep(0.5)

    def health(self, start):
        """The health since `start`, up to this moment: the state asked for here is the last line of the stretch."""
        self.set()
        return health_of(self.trail.since(start))

    def quiet(self):
        self.server.link.restore()
        self.set(playing=False, clearQueue=True, speed=1.0, skipSilence=False, autoPlayNext=False, autoDownloadQueue=False)

    def play(self, name, picture, sound=None, video=False):
        item = f"{name}-{self.tag}"
        start = self.trail.here()
        extras = {"id": item, "url": self.server.url(picture, item), "video": video}
        if sound:
            extras["audioUrl"] = self.server.url(sound, item)
        self.broadcast("DEBUG_PLAY_STREAM", **extras)
        return item, start

    def started(self, start, timeout_s=30):
        """(the play event, the first sound after it), either None if it never came."""
        asked = self.trail.wait(start, lambda e: e[1] == "soak" and e[2].startswith("play "), 15)
        return asked, self.trail.wait(start, is_playing, timeout_s) if asked else None

    def open_player(self):
        shell("am", "start", "-n", f"{PACKAGE}/.MainActivity", "--ez", "totum.openPlayer", "true")


def start_of(phone, name, picture, sound=None, video=False, hold_s=12):
    item, start = phone.play(name, picture, sound, video)
    if video:
        phone.open_player()
    asked, playing = phone.started(start)
    if not playing:
        return {"failed": 1}, start
    time.sleep(hold_s)
    health = phone.health(start)
    events = phone.trail.since(start)
    result = {"failed": 0, "startMs": ms_between(asked, playing), **health, "stoppedPlaying": phone.stopped()}
    if video:
        shown = next((e for e in events if e[1] == "latency" and e[2].startswith(f"first picture for {item} ")), None)
        result["noPicture"] = int(shown is None)
        if shown:
            result["pictureMs"] = ms_between(asked, shown)
    return result, start


def scenario_podcast(phone):
    return start_of(phone, "podcast", "podcast.mp3")[0]


def scenario_video(phone):
    return start_of(phone, "video", "muxed.mp4", video=True)[0]


def scenario_vp9(phone):
    return start_of(phone, "vp9", "picture.webm", "sound.webm", video=True)[0]


def seeks(phone, targets):
    waits = []
    for target in targets:
        start = phone.trail.here()
        asked = phone.set(seekTo=target)["event"]
        moved = phone.trail.wait(start, lambda e: e[1] == "playback" and e[2].startswith("seek "), 10)
        playing = phone.trail.wait(start, lambda e: is_playing(e) and moved and ms_between(moved, e) >= 0, 20)
        if asked and moved and playing:
            waits.append(ms_between(moved, playing))
        time.sleep(4)
    return {"seekMedianMs": int(statistics.median(waits)) if waits else None, "seekWorstMs": max(waits, default=None),
            "seeksLost": len(targets) - len(waits)}


def then_seeks(phone, result, targets):
    if result["failed"]:
        return result
    return {**result, **seeks(phone, targets), "stoppedPlaying": max(result["stoppedPlaying"], phone.stopped())}


def scenario_split(phone):
    result, _ = start_of(phone, "split", "picture.mp4", "sound.m4a", video=True)
    return then_seeks(phone, result, [200_000, 60_000, 250_000, 61_000, 140_000])


def scenario_film(phone):
    result, _ = start_of(phone, "film", "film.mkv", video=True)
    return then_seeks(phone, result, [120_000, 30_000])


def scenario_weak(phone):
    """A link a little faster than the video needs, then one that is too slow."""
    phone.server.link.rate(2300)
    result, start = start_of(phone, "weak", "muxed.mp4", video=True, hold_s=25)
    if result["failed"]:
        return result
    phone.server.link.rate(700)
    time.sleep(35)
    slow = phone.health(start)
    phone.server.link.restore()
    at = phone.trail.here()
    back = phone.set()
    if not back["playing"]:
        phone.trail.wait(at, is_playing, 20)
    time.sleep(3)
    result.update({"slowStalls": slow["stalls"], "slowStallMs": slow["stallMs"],
                   "neverCameBack": int(not phone.set()["playing"])})
    return result


def scenario_drop(phone):
    """The link goes for 12 seconds with little in hand, through the queue as a real podcast plays."""
    url = phone.server.url("podcast.mp3", f"drop-{phone.tag}")
    phone.server.link.rate(170)
    start = phone.trail.here()
    phone.broadcast("DEBUG_QUEUE_PLAY_ALL", urls=url)
    if not phone.trail.wait(start, is_playing, 30):
        return {"failed": 1}
    time.sleep(6)
    phone.server.link.up = False
    gone = phone.trail.here()
    time.sleep(12)
    ran_dry = any(e[1] == "playback" and e[2].startswith("buffering at") for e in phone.trail.since(gone))
    before = phone.set()
    back = phone.trail.here()
    phone.server.link.restore()
    began = time.monotonic()
    after = before
    while time.monotonic() - began < 60:
        after = phone.set()
        if after["playing"] and after["at"] > before["at"] + 500:
            break
        time.sleep(0.5)
    recovered = after["playing"] and after["at"] > before["at"] + 500
    playing = next((e for e in phone.trail.since(back) if is_playing(e)), None)
    return {"failed": int(not recovered), "neverRanDry": int(not ran_dry),
            "recoverMs": ms_between(before["event"], playing) if playing else (0 if recovered else None)}


def scenario_pause(phone):
    result, _ = start_of(phone, "pause", "muxed.mp4", video=True, hold_s=6)
    if result["failed"]:
        return result
    held = phone.set(playing=False)
    time.sleep(75)
    start = phone.trail.here()
    before = phone.set()
    phone.set(playing=True)
    asked = phone.trail.wait(start, lambda e: e[1] == "playback" and e[2].startswith("play or pause asked"), 5)
    phone.trail.wait(start, is_playing, 30)
    time.sleep(8)
    playing = next((e for e in reversed(phone.trail.since(start)) if is_playing(e)), None)
    after = phone.set()
    return {"failed": int(not after["playing"]), "resumeMs": ms_between(asked, playing) if asked and playing else None,
            "movedWhilePaused": int(abs(before["at"] - held["at"]) > 1500), "stoppedPlaying": result["stoppedPlaying"],
            **health_of(phone.trail.since(start))}


def scenario_picture(phone):
    """Home, where the picture floats in a small window and never goes off, then a dark screen, where it does."""
    result, start = start_of(phone, "picture", "muxed.mp4", video=True, hold_s=6)
    if result["failed"]:
        return result
    lost, back = 0, {}
    for name, leave, come_back, shown in (
            ("window", "KEYCODE_HOME", None, r"picture surface for .* -> attached 320x180"),
            ("picture", "KEYCODE_SLEEP", "KEYCODE_WAKEUP", r"video track on: the first picture frame came")):
        at = phone.set()
        shell("input", "keyevent", leave)
        time.sleep(12)
        away = phone.set()
        lost += not (away["playing"] and away["at"] > at["at"] + 8000)
        if come_back:
            shell("input", "keyevent", come_back)
            shell("wm", "dismiss-keyguard")
        here = phone.trail.here()
        returned = phone.set()["event"]
        phone.open_player()
        frame = phone.trail.wait(here, lambda e: re.search(shown, e[2]), 20)
        back[name] = ms_between(returned, frame) if returned and frame else None
        time.sleep(6)
    return {"failed": 0, "soundLostWhileAway": lost, "pictureNeverBack": list(back.values()).count(None),
            "windowBackMs": back["window"], "pictureBackMs": back["picture"], **phone.health(start),
            "stoppedPlaying": max(result["stoppedPlaying"], phone.stopped())}


def queue(phone, gapless):
    urls = [phone.server.url(f"queue{n}.m4a", f"{'on' if gapless else 'off'}-{phone.tag}") for n in range(1, 5)]
    ids = [queued_id(i, url) for i, url in enumerate(urls)]
    phone.broadcast("DEBUG_SET_GAPLESS", on=gapless)
    phone.set(autoPlayNext=True)
    start = phone.trail.here()
    phone.broadcast("DEBUG_QUEUE_PLAY_ALL", urls=",".join(urls))
    if not phone.trail.wait(start, is_playing, 30):
        return {"failed": 1}
    rows = []
    for before, after in zip(ids, ids[1:]):
        time.sleep(6)
        phone.broadcast("DEBUG_SEEK_NEAR_END", beforeEndMs=9000)
        until = time.monotonic() + 40
        row = None
        while row is None and time.monotonic() < until:
            row = soak.handover(phone.trail.since(start), before, after)
            time.sleep(0.5)
        time.sleep(3)
        rows.append(soak.handover(phone.trail.since(start), before, after))
    seen = [r for r in rows if r]
    gaps = [r["gapMs"] for r in seen if r["gapMs"] is not None]
    result = {"failed": 0, "handoversLost": len(rows) - len(seen), "gapWorstMs": max(gaps, default=None),
              "gapMedianMs": int(statistics.median(gaps)) if gaps else None,
              "handoverStalls": sum(r["stallsIn10s"] for r in seen)}
    if gapless:
        result["notGapless"] = sum(1 for r in seen if not r["gapless"])
    return result


def scenario_queue_gapless_off(phone):
    return queue(phone, False)


def scenario_queue_gapless_on(phone):
    return queue(phone, True)


def silence(phone, name, file, video):
    phone.set(skipSilence=True)
    item, start = phone.play(name, file, video=video)
    if video:
        phone.open_player()
    playing = phone.trail.wait(start, is_playing, 30)
    if not playing:
        return {"failed": 1}
    ended = phone.trail.wait(start, lambda e: e[1] == "playback" and re.match(r"(ended|ENDED EARLY) at", e[2])
                             and item in e[2], 90)
    if not ended:
        return {"failed": 1}
    events = phone.trail.since(start)
    return {"failed": 0, "wallMs": ms_between(playing, ended), "endedEarly": int(ended[2].startswith("ENDED EARLY")),
            "underruns": health_of(events)["underruns"]}


def scenario_silence(phone):
    return silence(phone, "silence", "pauses.m4a", video=False)


def scenario_silence_video(phone):
    return silence(phone, "silence-video", "pauses.mp4", video=True)


def scenario_speed(phone):
    """Twice the speed for 15 seconds, then ordinary speed: how far each is from what it should cover."""
    result, start = start_of(phone, "speed", "podcast.mp3", hold_s=3)
    if result["failed"]:
        return result
    off = []
    for speed in (2.0, 1.0):
        phone.set(speed=speed)
        time.sleep(2)
        first = phone.set()
        time.sleep(15)
        second = phone.set()
        wall = ms_between(first["event"], second["event"])
        off.append(abs((second["at"] - first["at"]) / wall / speed - 1) * 100)
    return {"failed": 0, "offPercentAt2x": round(off[0], 1), "offPercentAt1x": round(off[1], 1),
            **health_of(phone.trail.since(start))}


SCENARIOS = {name[len("scenario_"):]: run for name, run in list(globals().items()) if name.startswith("scenario_")}


def on_wifi(connectivity):
    """Whether the network Android uses is its Wi-Fi, and not a metered one."""
    default = re.search(r"Active default network: (\d+)", connectivity)
    agent = default and re.search(rf"NetworkAgentInfo\{{\s*network\{{{default.group(1)}\}}.*", connectivity)
    return bool(agent and "Transports: WIFI" in agent.group(0) and re.search(r"\bNOT_METERED\b", agent.group(0)))


def has_no_address(ping):
    """Whether ping says the name has no address. An emulator may answer no ping even with the internet open."""
    return bool(re.search(r"unknown host|not known|no address associated|name resolution", ping, re.IGNORECASE))


def stop_if_metered(trail):
    """Numbers from mobile data cannot be compared with numbers from Wi-Fi, so none are taken."""
    seen = next((e for e in trail.since(0) if "metered=true" in e[2]), None)
    if seen or not on_wifi(shell("dumpsys", "connectivity")):
        sys.exit(f"the emulator left its Wi-Fi, so this soak proves nothing: {seen}")


def device_ready():
    """Aeroplane mode takes the mobile network away. A moment later it turns the Wi-Fi off too, so that is asked for until it holds."""
    adb("wait-for-device")
    for args in (["settings", "put", "global", "captive_portal_mode", "0"],
                 ["settings", "put", "global", "private_dns_mode", "off"],
                 ["settings", "put", "global", "window_animation_scale", "0"],
                 ["settings", "put", "global", "heads_up_notifications_enabled", "0"],
                 ["svc", "power", "stayon", "true"], ["locksettings", "set-disabled", "true"],
                 ["cmd", "connectivity", "airplane-mode", "enable"],
                 ["input", "keyevent", "82"]):
        shell(*args)
    adb("logcat", "-G", "16M")
    until, steady = time.monotonic() + 120, 0
    while steady < 8:
        steady = steady + 1 if on_wifi(shell("dumpsys", "connectivity")) else 0
        if not steady:
            shell("svc", "wifi", "enable")
            time.sleep(4)
            shell("cmd", "wifi", "connect-network", "AndroidWifi", "open")
            time.sleep(4)
        if time.monotonic() > until:
            sys.exit("this emulator never settled on its Wi-Fi; on mobile data the app plays by other rules")
        time.sleep(2)
    say("settled on Wi-Fi, in aeroplane mode")
    ping = shell("sh", "-c", "ping -c 1 -W 3 www.youtube.com 2>&1").strip()
    say(f"looking for YouTube: {ping}")
    if not has_no_address(ping):
        sys.exit("this emulator may reach YouTube; the soak must run without the internet (-dns-server)")


def install(apk):
    if "youtube_account.xml" in shell("run-as", PACKAGE, "ls", "shared_prefs/"):
        sys.exit("this device is signed in to YouTube; this soak is for a throwaway emulator")
    shell("am", "force-stop", PACKAGE)
    adb("install", "-r", "-g", apk, timeout=300, check=True)
    say(f"  compiled ahead of time: {shell('cmd', 'package', 'compile', '-m', 'speed', '-f', PACKAGE, timeout=600).strip()}")


def launch():
    shell("am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    time.sleep(12)


def deaths():
    """Crashes, ANRs and deaths of the app since the last look."""
    events = adb("logcat", "-d", "-b", "events", "-v", "brief")
    found = [line.strip() for line in events.splitlines()
             if re.match(r"./(am_crash|am_anr|am_proc_died)", line) and PACKAGE in line]
    adb("logcat", "-b", "events", "-c")
    return {"crashes": sum("am_crash" in f for f in found), "anrs": sum("am_anr" in f for f in found),
            "lines": found[:20]}


def one_pass(server, out, label, number, only):
    tag = f"{label}{number}"
    trail = Trail(os.path.join(out, f"{tag}.log"))
    deaths()
    launch()
    phone = Phone(trail, server, tag)
    results = {}
    for name, run in SCENARIOS.items():
        if only and name not in only:
            continue
        began = time.monotonic()
        try:
            phone.quiet()
            results[name] = run(phone)
        except Exception as error:
            results[name] = {"failed": 1, "error": f"{type(error).__name__}: {error}"}
        say(f"  {tag} {name} ({time.monotonic() - began:.0f}s): {results[name]}")
    phone.quiet()
    died = deaths()
    results["app"] = {"crashes": died["crashes"], "anrs": died["anrs"], "memoryMb": memory()["totalMb"]}
    if died["lines"]:
        say(f"  {tag} DIED: {died['lines']}")
    stop_if_metered(trail)
    trail.close()
    return {"label": label, "pass": number, "scenarios": results}


def memory():
    info = shell("dumpsys", "meminfo", PACKAGE)
    value = lambda pattern: (lambda m: int(m.group(1)) // 1024 if m else None)(re.search(pattern, info))
    pid = shell("pidof", PACKAGE).strip()
    threads = shell("run-as", PACKAGE, "sh", "-c", f"ls /proc/{pid}/task | wc -l; ls /proc/{pid}/fd | wc -l").split()
    return {"totalMb": value(r"TOTAL PSS:\s+(\d+)") or value(r"TOTAL\s+(\d+)"),
            "nativeMb": value(r"Native Heap:\s+(\d+)"), "javaMb": value(r"Java Heap:\s+(\d+)"),
            "threads": int(threads[0]) if threads and threads[0].isdigit() else None,
            "files": int(threads[1]) if len(threads) > 1 and threads[1].isdigit() else None, "pid": pid}


def run(args):
    os.makedirs(args.out, exist_ok=True)
    server = media.Server(args.media)
    device_ready()
    builds = {"before": args.before, "after": args.after}
    install(args.before)
    say("a warm-up pass, thrown away")
    one_pass(server, args.out, "warmup", 0, ["podcast", "video"])
    passes = []
    for number in range(1, args.passes + 1):
        for label, apk in list(builds.items())[::1 if number % 2 else -1]:
            say(f"pass {number} of {args.passes}, {label}: {os.path.basename(apk)}")
            install(apk)
            passes.append(one_pass(server, args.out, label, number, args.only))
            with open(os.path.join(args.out, "passes.json"), "w") as report:
                json.dump(passes, report, indent=1)
    return compare(args.out, args.title)


TOLERANCES = {"Ms": lambda usual: max(300, usual * 0.25), "Percent": lambda usual: 2,
              "memoryMb": lambda usual: max(30, usual * 0.15), "droppedFrames": lambda usual: max(15, usual * 0.5)}
MUST_NOT_GROW = ("failed", "crashes", "anrs", "neverCameBack", "noPicture", "handoversLost", "notGapless", "endedEarly",
                 "soundLostWhileAway", "pictureNeverBack", "movedWhilePaused", "seeksLost", "stoppedPlaying")
NOT_ONCE = ("crashes", "anrs")


ENOUGH_PASSES = 3


def tolerance(metric, usual):
    if metric in MUST_NOT_GROW:
        return 0
    return next((rule(usual) for mark, rule in TOLERANCES.items() if mark in metric), 1)


def judge(metric, before, after):
    """'worse' when every pass after is worse than every pass before by more than the metric's slack,
    'look' when only the middle ones are, or there are too few passes to tell, else ''. A number that is missing is a
    pass that never got there."""
    known_before = [v for v in before if v is not None]
    known_after = [v for v in after if v is not None]
    if not known_before or not known_after:
        return "worse" if known_before and not known_after else ""
    usual = statistics.median(known_before)
    if metric in MUST_NOT_GROW:
        grown = sum(known_after) / len(known_after) - sum(known_before) / len(known_before)
        return "worse" if grown > (0 if metric in NOT_ONCE else 0.5) else "look" if grown > 0 else ""
    if statistics.median(known_after) <= usual + tolerance(metric, usual):
        return ""
    enough = min(len(known_before), len(known_after)) >= ENOUGH_PASSES
    return "worse" if enough and min(known_after) > max(known_before) else "look"


def table(passes):
    rows = []
    names = [(s, m) for p in passes for s, r in p["scenarios"].items() for m in r if m != "error"]
    for scenario, metric in dict.fromkeys(names):
        values = {label: [p["scenarios"].get(scenario, {}).get(metric) for p in passes if p["label"] == label]
                  for label in ("before", "after")}
        rows.append((scenario, metric, values["before"], values["after"], judge(metric, values["before"], values["after"])))
    return rows


def shown(values):
    known = [v for v in values if v is not None]
    if not known:
        return "none"
    middle = statistics.median(known)
    text = f"{middle:g}" if min(known) == max(known) else f"{middle:g} ({min(known):g} to {max(known):g})"
    return text + (f", {len(values) - len(known)} missing" if len(known) < len(values) else "")


def compare(folder, title="before against after"):
    with open(os.path.join(folder, "passes.json")) as report:
        passes = json.load(report)
    rows = table(passes)
    worse = [r for r in rows if r[4] == "worse"]
    look = [r for r in rows if r[4] == "look"]
    lines = [f"## Player soak: {title}", "",
             f"{sum(p['label'] == 'before' for p in passes)} passes of each build, turn about, each going first in every other pass. The middle value, then the "
             "lowest and highest.", "", "| Scenario | What | Before | After | |", "|---|---|---|---|---|"]
    marks = {"worse": "❌ worse", "look": "👀 look", "": ""}
    lines += [f"| {s} | {m} | {shown(b)} | {a_} | {marks[v]} |" for s, m, b, a, v in rows for a_ in [shown(a)]]
    lines += ["", f"**{len(worse)} worse, {len(look)} to look at, of {len(rows)} numbers.**", ""]
    text = "\n".join(lines)
    with open(os.path.join(folder, "summary.md"), "w") as summary:
        summary.write(text)
    print(text)
    return 1 if worse else 0


def long(args):
    """An hour of ordinary use, watching for crashes and for memory, threads or files that only ever grow."""
    os.makedirs(args.out, exist_ok=True)
    server = media.Server(args.media)
    device_ready()
    install(args.apk)
    trail = Trail(os.path.join(args.out, f"long-{args.label}.log"))
    deaths()
    launch()
    first_pid = shell("pidof", PACKAGE).strip()
    until = time.monotonic() + args.minutes * 60
    cycles, samples, health, died = 0, [], {}, {"crashes": 0, "anrs": 0, "lines": []}
    parts = [("video", "muxed.mp4", None), ("split", "picture.mp4", "sound.m4a"), ("vp9", "picture.webm", "sound.webm"),
             ("film", "film.mkv", None), ("podcast", "podcast.mp3", None)]
    failures = stopped = lost = 0
    while time.monotonic() < until:
        cycles += 1
        phone = Phone(trail, server, f"{args.label}-long{cycles}")
        for name, picture, sound in parts:
            phone.quiet()
            result, start = start_of(phone, name, picture, sound, video=name != "podcast", hold_s=20)
            failures += result["failed"]
            if not result["failed"]:
                lost += seeks(phone, [40_000, 90_000])["seeksLost"]
                shell("input", "keyevent", "KEYCODE_HOME")
                phone.set(speed=1.5, skipSilence=True)
                time.sleep(12)
                phone.set(speed=1.0, skipSilence=False)
                phone.set(playing=False)
                time.sleep(4)
                phone.set(playing=True)
                phone.open_player()
                time.sleep(10)
                stopped += max(result["stoppedPlaying"], phone.stopped())
            for key, value in phone.health(start).items():
                health[key] = health.get(key, 0) + value
        phone.quiet()
        time.sleep(5)
        samples.append(memory())
        stop_if_metered(trail)
        new = deaths()
        died = {k: died[k] + new[k] for k in died}
        say(f"cycle {cycles}: {samples[-1]} failures={failures} stopped={stopped} seeksLost={lost} {health} deaths={new}")
    trail.close()
    report = {"label": args.label, "minutes": args.minutes, "cycles": cycles, "failedStarts": failures,
              "stoppedPlaying": stopped, "seeksLost": lost, **health,
              "crashes": died["crashes"], "anrs": died["anrs"], "deaths": died["lines"],
              "sameProcess": samples[-1]["pid"] == first_pid, "samples": samples}
    with open(os.path.join(args.out, f"long-{args.label}.json"), "w") as out:
        json.dump(report, out, indent=1)
    line = lambda key: " ".join(str(s[key]) for s in samples)
    text = "\n".join([
        f"## Unattended playing: {args.label}", "",
        f"{cycles} rounds in {args.minutes} minutes, {failures} failed starts, {stopped} stopped by themselves, "
        f"{lost} seeks lost, {died['crashes']} crashes, {died['anrs']} ANRs, "
        f"the same process throughout: {report['sameProcess']}. {health}", "",
        *[f"- {what} after each round: {line(key)}" for what, key in
          (("memory MB", "totalMb"), ("native MB", "nativeMb"), ("Java MB", "javaMb"), ("threads", "threads"), ("open files", "files"))],
        ""])
    with open(os.path.join(args.out, f"long-{args.label}.md"), "w") as summary:
        summary.write(text)
    print(text)
    bad = died["crashes"] or died["anrs"] or failures or stopped or lost or not report["sameProcess"]
    return 1 if bad else 0


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    both = commands.add_parser("run")
    both.add_argument("--before", required=True)
    both.add_argument("--after", required=True)
    both.add_argument("--media", required=True)
    both.add_argument("--out", required=True)
    both.add_argument("--passes", type=int, default=4)
    both.add_argument("--only", nargs="*", choices=list(SCENARIOS))
    both.add_argument("--title", default="before against after")
    alone = commands.add_parser("long")
    alone.add_argument("--apk", required=True)
    alone.add_argument("--label", required=True)
    alone.add_argument("--media", required=True)
    alone.add_argument("--out", required=True)
    alone.add_argument("--minutes", type=float, default=60)
    again = commands.add_parser("compare")
    again.add_argument("folder")
    args = parser.parse_args()
    if args.command == "run":
        return run(args)
    return long(args) if args.command == "long" else compare(args.folder)


if __name__ == "__main__":
    sys.exit(main())
