#!/usr/bin/env python3
"""Opens the kids' corner in the real app, films it, and counts frames and processor time."""
import pathlib
import re
import subprocess
import sys
import time

APP = "com.dewijones92.totum"
OUT = pathlib.Path("build/film")
OUT.mkdir(parents=True, exist_ok=True)


def adb(*words, raw=False, wait=60):
    try:
        done = subprocess.run(["adb", *words], capture_output=True, timeout=wait)
    except subprocess.TimeoutExpired:
        print("adb took too long:", words, flush=True)
        return b"" if raw else ""
    return done.stdout if raw else done.stdout.decode(errors="replace")


def shell(line):
    return adb("shell", line)


def nodes():
    shell("rm -f /sdcard/w.xml; uiautomator dump /sdcard/w.xml")
    found = []
    for node in re.findall(r"<node [^>]*>", shell("cat /sdcard/w.xml")):
        words = re.search(r' text="([^"]*)"', node)[1] or re.search(r'content-desc="([^"]*)"', node)[1]
        box = [int(n) for n in re.findall(r"\d+", re.search(r'bounds="([^"]*)"', node)[1])]
        if words:
            found.append((words, (box[0] + box[2]) // 2, (box[1] + box[3]) // 2))
    return found


def shot(name):
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", raw=True))


def tap(part, tries=6, scroll=False, otherwise=None, needed=True):
    for _ in range(tries):
        seen = nodes()
        for words, x, y in seen:
            if part in words:
                shell(f"input tap {x} {y}")
                print("tapped", words, x, y, flush=True)
                time.sleep(2)
                return True
        if scroll:
            shell("input swipe 540 1700 540 900 300")
        time.sleep(1)
    print("NOT FOUND", part, "among", [words for words, _, _ in seen][:30], flush=True)
    shot(f"no-{re.sub(r'[^a-z]', '', part.lower())}")
    if otherwise:
        print("tapping where it should be", otherwise, flush=True)
        shell("input tap {} {}".format(*otherwise))
        time.sleep(2)
    elif needed:
        sys.exit(f"never came to {part}: nothing after this would mean anything")
    return False


def ticks():
    pid = shell(f"pidof {APP}").strip()
    return sum(int(n) for n in shell(f"cat /proc/{pid}/stat").rsplit(")", 1)[1].split()[11:13])


def ui_thread(text):
    rows, head = [], None
    for line in text.splitlines():
        cells = line.strip().rstrip(",").split(",")
        if cells[0] == "Flags":
            head = {name: at for at, name in enumerate(cells)}
        elif head and len(cells) == len(head) and cells[0] == "0":
            at = {name: int(cells[place]) for name, place in head.items()}
            rows.append(((at["SyncQueued"] - at["HandleInputStart"]) / 1e6, (at["FrameCompleted"] - at["SyncStart"]) / 1e6))
    if not rows:
        return "no frames listed"
    work, paint = (sorted(column) for column in zip(*rows))
    middle, most = len(rows) // 2, len(rows) * 9 // 10
    print("SLOWEST", [round(n) for n in work[-8:]], "of", len(rows), "FIRST", [round(row[0]) for row in rows[:12]], flush=True)
    return (f"{len(rows)} frames listed: the app's own thread {work[middle]:.1f} ms (90%: {work[most]:.1f}), "
            f"painting without a graphics chip {paint[middle]:.0f} ms")


def measure(what, seconds=10):
    shell(f"dumpsys gfxinfo {APP} reset")
    before = ticks()
    time.sleep(seconds)
    used = (ticks() - before) * 10
    text = shell(f"dumpsys gfxinfo {APP}")
    wanted = ("Total frames", "Janky frames:", "50th percentile:", "90th percentile:", "99th percentile:", "Number Slow UI")
    lines = [line.strip() for line in text.splitlines() if line.strip().startswith(wanted)]
    print("FRAMES", what, ui_thread(shell(f"dumpsys gfxinfo {APP} framestats")), sep=" | ", flush=True)
    print("MEASURED", what, f"cpu={used / seconds:.0f} ms per second", *lines[:7], sep=" | ", flush=True)


for name in ("animator_duration_scale", "window_animation_scale", "transition_animation_scale"):
    shell(f"settings put global {name} 1")
shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
shell("settings put secure immersive_mode_confirmations confirmed")
shell(f"am force-stop {APP}")
shell(f"pm grant {APP} android.permission.POST_NOTIFICATIONS")
pathlib.Path("driver.json").write_text('{"name":"Pippin","face":"PHOTO"}')
adb("push", "driver.json", "/data/local/tmp/driver.json")
adb("push", "face.png", "/data/local/tmp/face.webp")
shell("chmod 644 /data/local/tmp/driver.json /data/local/tmp/face.webp")
shell(f"run-as {APP} mkdir -p no_backup/kids-driver")
for kept in ("driver.json", "face.webp"):
    shell(f"run-as {APP} cp /data/local/tmp/{kept} no_backup/kids-driver/{kept}")
print("DRIVER", shell(f"run-as {APP} ls -l no_backup/kids-driver"), flush=True)
shell(f"am start -n {APP}/.MainActivity")
time.sleep(12)
tap("Not now", needed=False)
tap("Library")
tap("corner", scroll=True)
time.sleep(2)
shot("grown-up")
measure("the grown-up's page, its banner moving")


def visit(weather):
    shell(f"settings put global kids_weather {weather}")
    tap("Start and lock", otherwise=(540, 1180))
    time.sleep(4)
    shell("input tap 858 2308")
    time.sleep(4)
    print("VISIT", weather, re.findall(r"mLockTaskModeState=\w+", shell("dumpsys activity activities")), flush=True)


def leave():
    shell("am task lock stop")
    time.sleep(3)


def touch(x, y, pause):
    shell(f"input tap {int(x * wide)} {int(y * tall)}")
    time.sleep(pause)


def fill(pause):
    touch(0.26, 0.33, 3)
    for x, y in ((0.26, 0.3), (0.74, 0.3), (0.26, 0.51), (0.74, 0.51), (0.26, 0.72), (0.74, 0.72)):
        touch(x, y, pause)


size = [int(n) for n in re.findall(r"\d+", shell("wm size"))[-2:]]
print("screen", size, flush=True)
wide, tall = size
shell("settings put global kids_falls 1")
for weather in ("SUN", "RAIN", "SNOW", "EVENING"):
    visit(weather)
    name = weather.lower()
    film = subprocess.Popen(["adb", "shell", "screenrecord", "--time-limit", "32", "--size", "540x1200",
                             "--bit-rate", "3000000", f"/sdcard/{name}.mp4"])
    time.sleep(3)
    fill(1.2)
    time.sleep(9)
    touch(0.3, 0.75, 1.5)
    touch(0.5, 0.75, 1.5)
    film.wait()
    adb("pull", f"/sdcard/{name}.mp4", str(OUT / f"{name}.mp4"), wait=120)
    shot(f"after-{name}")
    leave()
print("LOG", shell("logcat -d | grep -E 'it stops falling|kids.*stalled|main thread stalled'")[-3000:], flush=True)
shell("settings put global kids_falls 0")
for weather in ("SUN", "RAIN", "RAIN", "SNOW"):
    visit(weather)
    measure(f"{weather}: the four games, nobody touching")
    fill(0.6)
    time.sleep(1.6)
    measure(f"{weather}: the journey", seconds=6)
    time.sleep(2)
    measure(f"{weather}: the meadow with its friends")
    leave()
print("LOG", shell("logcat -d | grep -E 'it stops falling|main thread stalled'")[-3000:], flush=True)
