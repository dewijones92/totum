#!/usr/bin/env python3
"""Plays from the installed Totum to a real receiver app on the same emulator, and judges by what the receiver does.

    driver.py <folder for what was seen> <media folder> [rounds] [castbay|kodi-android]

Nothing here asks our own log whether it plays. The receiver's screen says whether the film is there and how far it is
(media.sh draws the second into it), and Android says which app's sound is running. Only the address that the receiver was
given, and that it came to it, is read in Totum's log. Nothing sleeps for a fixed time: each step waits for a fact and says
in one sentence what was missing.
"""
import json
import os
import pathlib
import re
import socket
import statistics
import struct
import subprocess
import sys
import time
import urllib.request

TOTUM = "com.dewijones92.totum"
PORT = 8971
LOOK_S = 0.2
GONE = "Song that is gone was passed over: its file is no longer on this phone"
CELLS = 9
HEADER_PX = 380
SWIPE_AGAIN_S = 2.0
FILM_S = 120
HANDED_OVER = "Back to phone$"
LOOKS_BACK = 20
CLEARLY_LOUDER_DB = 8
# A receiver has two pieces of four seconds ahead, so what it gets without being sent the film again is heard later.
HEARD_WITHIN_S = 8
# Whether a film gets the screen can be a matter of milliseconds, so one new choice shows little.
CHOICES_IN_A_ROW = ("⚪ Off", "🔊 Auto") * 3


class Covered(Exception):
    """Something lies over the phone's page, so no journey can say anything."""


class Red(Exception):
    """What was missing, in one plain sentence."""


def adb(*what, binary=False, limit=60):
    done = subprocess.run(["adb", *what], capture_output=True, timeout=limit)
    return done.stdout if binary else done.stdout.decode(errors="replace").strip()


def shell(command, limit=60):
    return adb("shell", command, limit=limit)


def wait_for(missing, fact, limit=20.0):
    """The first true answer of fact(). `missing` is the sentence for the report; a function is asked when it is too late."""
    until = time.monotonic() + limit
    while True:
        answer = fact()
        if answer:
            return answer
        if time.monotonic() > until:
            raise Red(f"{missing() if callable(missing) else missing} (waited {limit:.0f} s)")
        time.sleep(LOOK_S)


REFUSALS = {
    "absent": "was not on the screen",
    "mute": "is on the screen, but Android is told of nothing to press there",
    "refused": "is on the screen, but did not take the press",
}


class Hands:
    """The small app that reads and presses every screen (hands/Hands.java)."""

    def __init__(self):
        self.run = subprocess.Popen(
            ["adb", "shell", "am", "instrument", "-w", "com.dewijones92.totum.hands/.Hands"],
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        adb("forward", f"tcp:{PORT}", "localabstract:totum-hands")
        wait_for("the test's own hands did not start", lambda: self.look() is not None, 30)

    @staticmethod
    def ask(line):
        try:
            with socket.create_connection(("127.0.0.1", PORT), timeout=15) as line_out:
                line_out.sendall((line + "\n").encode())
                parts = []
                while part := line_out.recv(1 << 16):
                    parts.append(part)
        except OSError:
            return ""
        return b"".join(parts).decode(errors="replace")

    def look(self):
        try:
            return json.loads(self.ask("look"))
        except json.JSONDecodeError:
            return None

    def windows(self, app):
        return [window for window in self.look() or [] if window["app"] == app]

    def texts(self, app):
        return [node["text"] for window in self.windows(app) for node in window["nodes"] if node.get("text")]

    def says(self, app, pattern):
        return next((text for text in self.texts(app) if re.search(pattern, text)), None)

    def try_press(self, app, pattern):
        self.answered = self.ask(f"press\t{app}\t{pattern}")
        return self.answered == "pressed"

    def press_further_down(self, app, pattern, what, just_before, limit=20.0):
        """For a button that may lie below the edge of a small screen: scrolls on until it can be pressed.
        Gives what just_before() said right before the press that was taken."""
        seen = None

        def pressed():
            nonlocal seen
            seen = just_before()
            return self.try_press(app, pattern) or (self.ask(f"further\t{app}") and False)
        wait_for(lambda: f"{what} {REFUSALS.get(self.answered, 'did not answer')}; it said {self.texts(app)[:40]}",
                 pressed, limit)
        return seen

    def press(self, app, pattern, what, limit=20.0):
        wait_for(lambda: f"{what} {REFUSALS.get(self.answered, 'did not answer')}; it said {self.texts(app)[:40]}",
                 lambda: self.try_press(app, pattern), limit)


def screen():
    raw = adb("exec-out", "screencap", binary=True)
    if len(raw) < 16:
        return 0, 0, b""
    width, height = struct.unpack_from("<II", raw)
    return width, height, raw[len(raw) - width * height * 4:]


def second_on(picture, wide=0.25):
    """The second written in the film in this picture of the screen, or None when no film is there."""
    width, height, dots = picture

    def dot(x, y):
        at = (y * width + x) * 4
        return dots[at], dots[at + 1], dots[at + 2]

    best = None
    for y in range(0, height, 8):
        row = dots[y * width * 4:(y + 1) * width * 4]
        marks = [x for x in range(0, width, 4)
                 if row[x * 4] > 180 and row[x * 4 + 1] < 90 and row[x * 4 + 2] > 180]
        if marks and marks[-1] - marks[0] > width * wide and (best is None or marks[-1] - marks[0] > best[2] - best[1]):
            best = (y, marks[0], marks[-1])
    if best is None:
        return None
    y, first, last = best
    y = min(y + 16, height - 1)
    cell = (last - first + 4) / CELLS
    second = 0
    for bit in range(CELLS - 2):
        red, green, blue = dot(int(first + (bit + 1.5) * cell), y)
        if red > 130 and green > 130 and blue < 110:
            second |= 1 << bit
        elif not (blue > 110 and red < 110 and green < 110):
            return None
    return second


def loudness_in(said):
    """How loud what Android plays is, in dB under the loudest there is, by its own notes (`dumpsys media.audio_flinger`):
    the middle one of the last ones it wrote down, about a second of them. The click of a tap is louder than a quiet film,
    but it is over in a few of them. None when it wrote nothing down."""
    newest = None
    for part in said.split("Signal power history")[1:]:
        lines = []
        for line in part.splitlines()[1:]:
            if not re.fullmatch(r"[\s\d:.\-\[\]a-z()]*", line) or not re.search(r"-?\d+\.\d", line):
                break
            lines.append(line)
        when = re.findall(r"\d\d-\d\d \d\d:\d\d:\d\d\.\d+", " ".join(lines))
        clean = re.sub(r"\d\d-\d\d \d\d:\d\d:\d\d\.\d+|sum\([^)]*\)", " ", " ".join(lines))
        powers = [float(power) for power in re.findall(r"-?\d+\.\d+", clean)]
        if when and powers and (newest is None or when[-1] > newest[0]):
            newest = when[-1], statistics.median(powers[-LOOKS_BACK:])
    return newest and newest[1]


def uid_of(app):
    found = re.search(rf"package:{re.escape(app)} uid:(\d+)", shell(f"pm list packages -U {app}"))
    return int(found.group(1)) if found else None


def sounding(uid):
    """Whether Android says that this app has a sound running."""
    return any(int(found.group(1)) == uid and found.group(2) == "started"
               for found in re.finditer(r"u/pid:(\d+)/\d+ .*?state:(\w+)", shell("dumpsys audio")))


def asked_for_at(log):
    """The address in what Totum gave a receiver last, once the receiver has asked for it, or None. Totum closes each
    connection after one answer, so a short song leaves nothing to see in the list of connections. Its log keeps it."""
    given = address = reached = None
    for line in log.splitlines():
        gave = re.search(r"\[cast\] (?:dewidebug )?(\S+) -> http://([\d.]+):\d+/", line)
        asked = re.search(r"\[cast\] (?:dewidebug )?(\S+): (?:the TV \(\S+\) is fetching|\S+ (?:GET|HEAD) #\d+ of the original)",
                          line)
        if gave:
            (given, address), reached = gave.groups(), None
        elif asked and asked.group(1) == given:
            reached = address
    return reached


def times_sent_again(log):
    """How often Totum sent what plays there once more because of a new choice, by its own log."""
    return len(re.findall(r"\[cast\] dewidebug \S+: sent again, because ", log))


def times_given(log):
    """How often Totum gave a receiver something new over DLNA, by its own log."""
    return len(re.findall(r"\[cast-target\] .*: DLNA load sent as ", log))


def crash_in(log, mark):
    """What a red journey's sentence must add of the emulator's own video decoder, which crashes now and then. While the
    journey's mark is still in Android's log, no line after it can have been lost."""
    since = log.rpartition(mark)
    if not since[1]:
        return "; whether the emulator's video decoder crashed is unknown, because its log no longer reaches back that far"
    if re.search(r'Codec2 component "c2\.goldfish\.\S+" died', since[2]):
        return "; the emulator's own video decoder crashed during this journey"
    return ""


class CastBay:
    """Android tells no reader what is on the second screen, so CastBay's own log says which page it shows, and of what."""
    name = "CastBay"
    app = "com.weenas.castbay"
    counts_what_it_is_given = True
    gaps = {}

    def start(self, on):
        shell(f"am start -W --display {on} -n {self.app}/.MainActivity")

    def given(self):
        """Each ("video" or "music", the title) that it was given since it was started."""
        return re.findall(r"DLNA (video|music): ⟦(.*?)⟧ · ",
                          shell(f"logcat -d -s AirPlayManager:I --pid=$(pidof {self.app})"))

    def shows(self):
        return next(reversed(self.given()), None)


class Kodi:
    """Says over its own JSON-RPC what it shows (tools/ci/receivers/kodi-settings.sh switches that on)."""
    name = "Living room Kodi"
    app = "org.xbmc.kodi"
    counts_what_it_is_given = False
    gaps = {}

    def start(self, on):
        shell(f"am start -W --display {on} -n {self.app}/.Splash")
        wait_for("Kodi did not come up", lambda: self.ask("JSONRPC.Ping") == "pong", 120)
        # Kodi keeps its sound output open for a minute after a stop, so a sound that runs would say nothing about a song.
        wait_for("Kodi does not let go of its sound output after a stop",
                 lambda: self.ask("Settings.SetSettingValue", setting="audiooutput.streamsilence", value=0))

    @staticmethod
    def ask(method, **what):
        call = {"jsonrpc": "2.0", "id": 1, "method": method, "params": what}
        request = urllib.request.Request(os.environ["TOTUM_KODI_RPC"], json.dumps(call).encode(),
                                         {"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(request, timeout=5) as answer:
                return json.load(answer).get("result")
        except (OSError, ValueError):
            return None

    def shows(self):
        """Kodi plays a stream of sound alone in its film player too, so its list of pictures says which of the two it is."""
        player = next(iter(self.ask("Player.GetActivePlayers") or []), None)
        if player is None:
            return None
        its = player["playerid"]
        item = (self.ask("Player.GetItem", playerid=its, properties=["title"]) or {}).get("item", {})
        pictures = (self.ask("Player.GetProperties", playerid=its, properties=["videostreams"]) or {}).get("videostreams")
        return "video" if pictures else "music", item.get("title") or item.get("label")


RECEIVERS = {"castbay": CastBay, "kodi-android": Kodi}


class Bench:
    def __init__(self, out, media, receiver):
        self.out, self.media = pathlib.Path(out), pathlib.Path(media)
        self.out.mkdir(parents=True, exist_ok=True)
        self.receiver = receiver
        self.hands = Hands()
        self.phone_uid, self.receiver_uid = uid_of(TOTUM), uid_of(self.receiver.app)
        self.last_was_red = False
        self.address = wait_for("the emulator has no Wi-Fi address",
                                lambda: re.search(r"inet ([\d.]+)", shell("ip -4 addr show wlan0")), 60).group(1)
        self.ids = {}
        self.display = 0
        self.shots = 0
        self.notes = []
        self.told_doors = False
        self.welcomed = False

    def note(self, text):
        line = f"dewidebug {time.strftime('%H:%M:%S')} {text}"
        self.notes.append(line)
        print(line, flush=True)

    def keep(self, name):
        self.shots += 1
        stem = f"{self.shots:03d}-{re.sub('[^a-z0-9]+', '-', name.lower())}"
        (self.out / f"{stem}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
        (self.out / f"{stem}.json").write_text(json.dumps(self.hands.look(), indent=1, ensure_ascii=False))

    # What is needed once.

    def prepare(self):
        self.no_way_out()
        self.bring_media()

    def bring_media(self):
        for file in sorted(self.media.glob("*.m*")):
            adb("push", str(file), f"/sdcard/{'Music' if file.suffix == '.m4a' else 'Movies'}/")
        shell("content call --uri content://media --method scan_volume --arg external_primary")
        for kind in ("video", "audio"):
            listed = shell(f"content query --uri content://media/external/{kind}/media --projection _id:_display_name")
            for row in re.finditer(r"_id=(\d+), _display_name=(.+)\.\w+", listed):
                self.ids[row.group(2)] = (kind, row.group(1))
        self.note(f"media ids {self.ids}, phone uid {self.phone_uid} at {self.address}, receiver uid {self.receiver_uid}")

    def no_way_out(self):
        """The apps may reach this machine and each other, and nothing else: no YouTube, no update check, nobody."""
        shell("settings put global captive_portal_mode 0")
        doors = {"iptables": ["10.0.2.0/24", "224.0.0.0/4", "255.255.255.255"], "ip6tables": ["fe80::/10", "ff00::/8"]}
        for tool, inside in doors.items():
            rules = [f"{tool} -N outside", f"{tool} -A outside -o lo -j RETURN"]
            if tool == "iptables":
                rules.append(f"{tool} -A outside -d 10.0.2.3 -j REJECT")
            rules += [f"{tool} -A outside -d {net} -j RETURN" for net in inside]
            rules += [f"{tool} -A outside -j REJECT", f"{tool} -I OUTPUT -j outside"]
            self.note(f"{tool}: {shell(' && '.join(rules) + ' && echo closed')}")
        reached = shell("nc -w 3 1.1.1.1 443 < /dev/null && echo reached; ping -c 1 -W 2 example.org 2>&1")
        self.note(f"outside: {reached}")
        if "reached" in reached.split("\n")[0] or re.search(r"\d+ bytes from", reached):
            raise Red("the emulator can still reach the outside, so nothing is played")

    def second_screen(self):
        shell("settings put global overlay_display_devices 1280x720/160")

        def there():
            listed = shell("cmd display get-displays")
            return re.search(r"Display id (\d+)[^\n]*Overlay", listed)
        try:
            self.display = int(wait_for("no second screen", there, 15).group(1))
        except Red as why:
            self.note(f"{why}: {shell('cmd display get-displays')[:600]}")
        self.note(f"the receiver goes on screen {self.display}")
        if self.display:
            self.out_of_the_header()

    def out_of_the_header(self):
        """The window of the second screen starts over the phone's list of devices, and takes every touch there.

        Just after it came it may take none yet. A swipe then goes through it and pulls down the phone's notifications,
        so it is swiped again, from where it lies by then, and the notifications are shut."""
        start = wait_for("the second screen has no window", self.second_window)
        swipes, again_at = 0, 0.0

        def moved():
            nonlocal swipes, again_at
            window = self.second_window()
            if not window or window[1] > HEADER_PX:
                return window
            if time.monotonic() >= again_at:
                left, top, right, bottom = window
                x, y = (left + right) // 2, (top + bottom) // 2
                shell(f"input -d 0 swipe {x} {y} {x + 200} {y + 700} 600")
                swipes += 1
                again_at = time.monotonic() + SWIPE_AGAIN_S
            return None
        end = wait_for(lambda: f"the second screen's window lies over the phone's header, at {self.second_window()}, "
                               f"after {swipes} swipes", moved)
        if swipes > 1:
            shell("cmd statusbar collapse")
        self.note(f"the second screen's window went from {start} to {end}; swipes: {swipes}")

    @staticmethod
    def second_window():
        found = re.search(r"Window\{\S+ u\d+ Overlay #1.*?\bframe=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]",
                          shell("dumpsys window windows"), re.S)
        return tuple(int(edge) for edge in found.groups()) if found else None

    # The two apps.

    def fresh(self):
        for app in (TOTUM, self.receiver.app):
            shell(f"am force-stop {app}")
        self.receiver.start(self.display)
        shell(f"am start -W --display 0 -n {TOTUM}/.MainActivity")
        wait_for("Totum did not come up", lambda: self.wait_for_android() or self.hands.texts(TOTUM), 60)
        self.keep("both apps started")
        try:
            if not self.welcomed:
                self.welcome()
            self.back_on_the_phone()
        except Red as why:
            raise Covered(str(why)) from why
        if not self.told_doors:
            self.told_doors = True
            self.note("who listens, and to which group:\n" + shell(
                "ss -ltnup | grep -E 'castbay|kodi|totum'; dumpsys window displays | grep -E 'mCurrentFocus|mDisplayId'; "
                "cat /proc/net/igmp; ps -A | grep -E 'castbay|kodi|totum'")[:3000])

    def wait_for_android(self):
        """A slow machine makes Android ask whether to close its own System UI. Its "Wait" is pressed, as a person would."""
        if self.hands.says("android", "isn't responding"):
            self.note(f"Android said {self.hands.texts('android')}")
            self.keep("Android asks")
            self.hands.press("android", "^Wait$", "the button to wait for Android")

    def new_phone(self):
        """A second round must not carry on where the first left the film. Only ever on a CI machine's own emulator."""
        if not os.environ.get("CI"):
            raise Red("this takes Totum's data away, so it runs on a CI machine only")
        adb("uninstall", TOTUM)
        adb("install", "-g", os.environ["TOTUM_APK"], limit=120)
        self.phone_uid = wait_for("Totum could not be installed again", lambda: uid_of(TOTUM))
        self.welcomed = False
        self.bring_media()

    def welcome(self):
        """A new phone is asked about a backup. It lies over everything, so it is answered as a person would."""
        self.hands.press(TOTUM, "^Don't ask again$", "the question about a backup", 30)
        wait_for("the question about a backup does not go away",
                 lambda: self.hands.texts(TOTUM) and not self.hands.says(TOTUM, "^Don't ask again$"))
        self.welcomed = True

    def back_on_the_phone(self):
        """Totum remembers the device of the journey before."""
        chip = wait_for(lambda: f"the phone does not say where it plays; it said {self.hands.texts(TOTUM)[:40]}",
                        lambda: self.hands.says(TOTUM, "▾$"))
        if "This phone" not in chip:
            self.hands.press(TOTUM, "▾$", "the list of devices to play on")
            self.hands.press(TOTUM, "This phone", "this phone in the list of devices")
            wait_for("the phone does not go back to playing here", lambda: self.hands.says(TOTUM, "This phone.*▾$"))

    def open_file(self, title, after=False):
        kind, number = self.ids[title]
        mime = "video/mp4" if kind == "video" else "audio/mp4"
        shell(f"am start --display 0 -a android.intent.action.VIEW -t {mime} "
              f"-d content://media/external/{kind}/media/{number} -n {TOTUM}/.MainActivity")
        self.hands.press(TOTUM, r"^\S+ Play$", "the Play button for an opened file", 30)
        if after:
            self.hands.press(TOTUM, r"^(Play after the current item|\S+ After this one)$", "the button for after this one")
            return
        until = time.monotonic() + 3
        while time.monotonic() < until and not self.hands.says(TOTUM, r"^Pause$"):
            if self.hands.try_press(TOTUM, r"^(Play now|\S+ Now)$"):
                break
            time.sleep(LOOK_S)
        wait_for(lambda: f"the phone does not show \"{title}\"; it said {self.hands.texts(TOTUM)[:40]}",
                 lambda: self.hands.says(TOTUM, re.escape(title)))

    def choose_receiver(self):
        self.hands.press(TOTUM, r"This phone.*▾$", "the list of devices to play on", 40)
        self.keep("the list of devices")
        self.hands.press(TOTUM, self.receiver.name, f"{self.receiver.name} in the list of devices", 30)
        self.over_dlna(lambda: self.hands.says(TOTUM, HANDED_OVER))
        wait_for(lambda: f"the phone does not say that it casts; it said {self.hands.texts(TOTUM)[:40]}",
                 lambda: self.hands.says(TOTUM, HANDED_OVER))

    def over_dlna(self, already=lambda: False):
        """Totum asks how to connect when it has found the receiver in more than one way."""
        until = time.monotonic() + 3
        while time.monotonic() < until and not already():
            if self.hands.try_press(TOTUM, "^DLNA$"):
                return
            time.sleep(LOOK_S)

    def film_second(self):
        return second_on(screen())

    def phone_share(self):
        """How far the phone's own bar is, from 0 to 1."""
        return next((node["at"] for window in self.hands.windows(TOTUM) for node in window["nodes"]
                     if "ProgressBar" in node["kind"] and node.get("of") == 1), None)

    def sound_runs(self, missing):
        wait_for(missing, lambda: sounding(self.receiver_uid))

    def totum_wrote(self):
        return shell(f"logcat -d -s dewidebug:I --pid=$(pidof {TOTUM})")

    def right_address(self):
        found = wait_for("Totum's log has no request from the receiver for what it was given last",
                         lambda: asked_for_at(self.totum_wrote()))
        self.note(f"the receiver reached the phone at {found}")
        if found != self.address:
            raise Red(f"the receiver was given {found}, but other devices reach this phone at {self.address}")

    def film_runs(self, at_least=0, at_most=FILM_S - 1):
        """A DLNA player starts a film at its beginning and jumps then, so its first picture says nothing of the place.
        A film that only ran on from there until it was far enough has not jumped."""
        seen = []

        def is_there():
            second = self.film_second()
            if second is None:
                return False
            seen.append((time.monotonic(), second))
            began, first = seen[0]
            ran_on = first < at_least and second - first <= time.monotonic() - began + 2
            return at_least <= second <= at_most and not ran_on
        wait_for(lambda: f"the film was not between second {at_least} and {at_most}; it was at "
                 f"{[second for _, second in seen][::10]}, and {self.receiver.name} shows {self.receiver.shows()}",
                 is_there, 25)
        first = seen[-1][1]
        clock = [time.strftime("%H:%M:%S", time.localtime(time.time() - time.monotonic() + at)) for at, _ in seen]
        wait_for(f"the film stands still at second {first}", lambda: (self.film_second() or 0) > first, 10)
        if seen[0][1] != first:
            self.note(f"the first picture was second {seen[0][1]} at {clock[0]}, and second {first} came at {clock[-1]}, "
                      f"{seen[-1][0] - seen[0][0]:.1f} s later")
        return first

    def loudness(self):
        return loudness_in(shell("dumpsys media.audio_flinger"))

    # The journeys.

    def a_song_plays(self):
        self.fresh()
        self.open_file("Song of one note")
        self.choose_receiver()
        self.sound_runs(f"{self.receiver.name} has no sound running")
        self.is_shown("music", "Song of one note")
        wait_for(lambda: f"the phone does not say that the sound plays; it said {self.hands.texts(TOTUM)[:40]}",
                 lambda: self.hands.says(TOTUM, f"The sound plays on {self.receiver.name}"))
        self.right_address()

    def a_film_plays_with_its_picture(self):
        self.fresh()
        self.open_file("Film with seconds")

        def far_enough():
            share = self.phone_share() or 0
            return share if share * FILM_S > 8 else None
        share = wait_for("the film does not play on the phone", far_enough, 30)
        self.choose_receiver()
        self.is_shown("video", "Film with seconds")
        first = self.film_runs(int(share * FILM_S) - 2, int(share * FILM_S) + 20)
        self.note(f"the phone was at {share * FILM_S:.1f} s, the receiver came up at {first}")
        self.sound_runs(f"the film has no sound running on {self.receiver.name}")
        self.right_address()

    def pause_jump_and_leave_the_app(self):
        self.hands.press(TOTUM, "^Pause$", "Pause")
        stood = wait_for("the film does not stand still after Pause", self.stands, 10)
        self.hands.press(TOTUM, "^Play$", "Play")
        self.film_runs(stood - 1, stood + 6)
        self.hands.press(TOTUM, "Film with seconds", "the bar at the bottom, to open the player")
        wait_for("the film is not on the receiver's screen", self.film_second)
        furthest = self.hands.press_further_down(
            TOTUM, "^Skip back 10 seconds$", "the button that jumps back", self.film_second) or 0

        def jumped():
            """The film runs on while the jump is on its way, and a film that stands still has not jumped."""
            nonlocal furthest
            second = self.film_second()
            furthest = max(furthest, second or 0)
            return second is not None and second <= furthest - 4
        wait_for(lambda: f"the film did not jump back from second {furthest}; it is at {self.film_second()}", jumped, 10)
        self.keep("after the jump")
        shell("input -d 0 keyevent KEYCODE_HOME")
        wait_for("Totum did not go to the background", lambda: not self.hands.windows(TOTUM), 10)
        left = self.film_runs()
        wait_for("the film stopped when the phone left Totum", lambda: (self.film_second() or 0) >= left + 5, 12)
        self.sound_runs("the sound stopped when the phone left Totum")

    def let_go_of_the_receiver(self):
        shell(f"am start -W --display 0 -n {TOTUM}/.MainActivity")
        wait_for("Totum did not come back", lambda: self.hands.texts(TOTUM))
        if not self.hands.says(TOTUM, "▾$"):
            shell("input -d 0 keyevent KEYCODE_BACK")
        before = wait_for("the film was not on the receiver any more", lambda: self.film_second() or 0)
        self.hands.press(TOTUM, HANDED_OVER, "the button that lets the receiver go")
        wait_for(lambda: f"the phone does not say that it plays here again; it said {self.hands.texts(TOTUM)[:40]}",
                 lambda: self.hands.says(TOTUM, "This phone.*▾$"))
        wait_for(f"{self.receiver.name} still has a sound running", lambda: not sounding(self.receiver_uid))
        now = (self.phone_share() or 0) * FILM_S
        self.note(f"the receiver was at {before}, the phone is at {now:.1f} s and says "
                  f"{self.hands.says(TOTUM, '^(Play|Pause)$')}")
        if not before - 3 <= now <= before + 12:
            raise Red(f"the receiver was at second {before} when it was let go, and the phone is at {now:.1f}")

    def a_boost_is_heard_in_the_same_film(self):
        """The boost that is pressed while the film plays there is heard at once, from the same place (ADR 351).

        What is measured is all the sound that Android puts out, while only the receiver plays: not a loudspeaker."""
        self.fresh()
        self.open_file("Film with a quiet sound")
        self.choose_receiver()
        self.is_shown("video", "Film with a quiet sound")
        self.film_runs()
        self.sound_runs(f"the film has no sound running on {self.receiver.name}")
        (self.out / "how-loud.txt").write_text(shell("dumpsys media.audio_flinger"))
        quiet = wait_for("Android does not say how loud the film is", self.loudness, 10)
        self.hands.press(TOTUM, "Film with a quiet sound", "the bar at the bottom, to open the player")
        self.hands.press_further_down(TOTUM, "^(Volume boost$|Boost · )", "the boost button", lambda: None)
        self.keep("the choices of the boost")
        sent_before = times_sent_again(self.totum_wrote())
        second, pressed = wait_for("the film shows no second", self.film_second), time.monotonic()
        self.hands.press(TOTUM, "^🔊 Auto$", "the choice Auto")
        loudest, said, heard_at = quiet, set(), None

        def is_louder():
            nonlocal loudest, heard_at
            loudest = max(loudest, self.loudness() or quiet)
            if loudest >= quiet + CLEARLY_LOUDER_DB:
                heard_at = self.film_second()
                return True
            said.update(text for text in self.hands.texts(TOTUM) if "Boost · " in text)
            return False
        try:
            wait_for(lambda: f"the film was at {quiet:.1f} dB before the boost and never louder than {loudest:.1f} dB "
                     f"after it; the button said {sorted(said)}", is_louder, 40)
        finally:
            (self.out / "how-loud-after.txt").write_text(shell("dumpsys media.audio_flinger"))
        took = time.monotonic() - pressed
        self.note(f"{quiet:.1f} dB before the boost, {loudest:.1f} dB {took:.1f} s after it was pressed at second {second}, "
                  f"and the film was at second {heard_at}; the button said {sorted(said)}")
        if heard_at is None or heard_at > second + HEARD_WITHIN_S:
            raise Red(f"the boost was pressed at second {second} of the film and only heard at second {heard_at}, "
                      f"after what {self.receiver.name} had fetched before")
        # A receiver with little in hand gets the new sound soon by itself, and that proves nothing. Android drops the
        # oldest lines of a full log, so fewer than before is no sign of a new one either.
        if times_sent_again(self.totum_wrote()) <= sent_before:
            raise Red(f"the film got louder at second {heard_at}, but Totum did not send it again")
        first = self.film_runs(max(second - 2, 0), int(second + took + 10))
        self.note(f"the film went on at second {first}, at {self.loudness() or quiet:.1f} dB")
        self.is_shown("video", "Film with a quiet sound")
        self.sound_runs("the sound is gone after the boost")
        wait_for(lambda: f"the button still says {self.hands.says(TOTUM, 'Boost · ')}",
                 lambda: self.hands.says(TOTUM, "^Boost · 🔊 Auto$"), 15)

    def every_new_choice_keeps_the_picture(self):
        """A receiver that is sent the film again can play its sound and leave the last picture of the old one standing.
        It says that it plays then, so only its screen shows it."""
        stood = []
        for number, choice in enumerate(CHOICES_IN_A_ROW, 1):
            given = times_given(self.totum_wrote())
            before = wait_for("the film shows no second", self.film_second)
            self.hands.press_further_down(TOTUM, "^Boost · ", "the boost button", lambda: None)
            self.hands.press(TOTUM, f"^{choice}$", f"the choice {choice}")
            wait_for(f"Totum did not send the film again for choice {number}, {choice}",
                     lambda: times_given(self.totum_wrote()) > given, 15)
            try:
                now = self.film_runs()
                self.note(f"new choice {number}, {choice}: pressed at second {before}, the picture moves on from {now}")
            except Red as why:
                stood.append(number)
                self.note(f"new choice {number}, {choice}: pressed at second {before}, and then {why}")
                self.keep(f"no picture after new choice {number}")
        if stood:
            raise Red(f"{len(stood)} of {len(CHOICES_IN_A_ROW)} new choices left the picture standing: {stood}")

    def a_queue_of_two_goes_on_by_itself(self):
        if self.last_was_red:
            self.fresh()
        self.open_file("First of two")
        self.choose_receiver()
        self.is_shown("music", "First of two")
        self.open_file("Second of two", after=True)
        self.is_shown("music", "Second of two", 45)
        self.sound_runs(f"the second song has no sound running on {self.receiver.name}")
        self.right_address()

    def an_item_that_is_gone_is_passed_over(self):
        self.fresh()
        self.open_file("First of two")
        self.choose_receiver()
        self.is_shown("music", "First of two")
        self.open_file("Song that is gone", after=True)
        self.open_file("Second of two", after=True)
        shell("rm '/sdcard/Music/Song that is gone.m4a'")
        told, raw = set(), set()
        first_was_there = time.monotonic()

        def says_so():
            texts = self.hands.texts(TOTUM)
            told.update(text for text in texts if "Song that is gone" in text or text.startswith("❌"))
            raw.update(text for text in texts if "/storage/" in text or "Exception" in text)
            return any(GONE in text for text in told)

        def went_on():
            nonlocal first_was_there
            says_so()
            shown = self.receiver.shows()
            if shown == ("music", "First of two"):
                first_was_there = time.monotonic()
            return shown == ("music", "Second of two")
        wait_for(lambda: f"{self.receiver.name} did not get past the song that is gone; it shows {self.receiver.shows()}, "
                 f"and the phone said {self.hands.texts(TOTUM)[:40]}", went_on, 60)
        after = time.monotonic() - first_was_there
        self.note(f"the song after the one that is gone was there {after:.1f} s after the first one; "
                  f"the phone said {sorted(told)}")
        # The next song can be there before the phone was looked at again.
        wait_for(lambda: f"the phone did not say \"{GONE}\"; it said {sorted(told)}", says_so, 5)
        if raw:
            raise Red(f"the phone showed what the system said, not words for a person: {sorted(raw)}")
        if after > 15:
            raise Red(f"the song after the one that is gone came only after {after:.1f} s")
        self.sound_runs(f"the song after it has no sound running on {self.receiver.name}")

    def a_slow_receiver_tapped_twice_gets_the_song_once(self):
        """The receiver is put to sleep, as a TV that takes its time, and woken after the second tap. Only for a receiver
        that says how often it was given something."""
        self.fresh()
        self.open_file("Song of one note")
        self.hands.press(TOTUM, r"This phone.*▾$", "the list of devices to play on", 40)
        wait_for(f"{self.receiver.name} is not in the list of devices",
                 lambda: self.hands.says(TOTUM, self.receiver.name), 30)
        shell(f"kill -STOP $(pidof {self.receiver.app})")
        try:
            self.hands.press(TOTUM, self.receiver.name, f"{self.receiver.name} in the list of devices")
            self.over_dlna()
            self.keep("after the first tap")
            self.hands.press(TOTUM, "▾$", "the list of devices, a second time")
            self.hands.press(TOTUM, self.receiver.name, f"{self.receiver.name} in the list, a second time")
            self.over_dlna()
            self.keep("after the second tap")
        finally:
            shell(f"kill -CONT $(pidof {self.receiver.app})")
        self.is_shown("music", "Song of one note", 40)
        self.sound_runs(f"{self.receiver.name} has no sound running")
        if len(self.receiver.given()) != 1:
            raise Red(f"{self.receiver.name} was given more than one song: {self.receiver.given()}")

    def after_the_last_item_nothing_starts_again(self):
        """The song that the journey before left running is the last of the queue. The phone stays with the receiver when
        it is over, and an item that finished there does not start on the phone when the receiver is let go (ADR 201)."""
        wait_for(lambda: f"the last song is over, and {self.receiver.name} still has a sound running",
                 lambda: not sounding(self.receiver_uid) and self.hands.says(TOTUM, "^Play$"), 45)
        self.stays_quiet("after the last song was over")
        self.hands.press(TOTUM, HANDED_OVER, "the button that lets the receiver go")
        wait_for(lambda: f"the phone does not say that it plays here again; it said {self.hands.texts(TOTUM)[:40]}",
                 lambda: self.hands.says(TOTUM, "This phone.*▾$"))
        self.stays_quiet("after the receiver was let go")

    def stays_quiet(self, when):
        """That nothing comes can only be seen by looking for a while."""
        until = time.monotonic() + 4
        while time.monotonic() < until:
            for uid, where in ((self.phone_uid, "the phone"), (self.receiver_uid, self.receiver.name)):
                if sounding(uid):
                    raise Red(f"the song that was over started again on {where}, {when}")
            time.sleep(LOOK_S)

    def is_shown(self, screen, title, limit=20.0):
        wait_for(lambda: f"{self.receiver.name} does not show \"{title}\"; it shows {self.receiver.shows()}",
                 lambda: self.receiver.shows() == (screen, title), limit)

    def stands(self):
        first = self.film_second()
        time.sleep(2.2)
        return first if first is not None and first == self.film_second() else None

    def run(self, rounds):
        only_where_counted = [self.a_slow_receiver_tapped_twice_gets_the_song_once]
        journeys = [self.a_song_plays, self.a_boost_is_heard_in_the_same_film,
                    self.every_new_choice_keeps_the_picture, self.a_film_plays_with_its_picture, self.pause_jump_and_leave_the_app,
                    self.let_go_of_the_receiver, self.a_queue_of_two_goes_on_by_itself,
                    *(only_where_counted if self.receiver.counts_what_it_is_given else []),
                    self.an_item_that_is_gone_is_passed_over, self.after_the_last_item_nothing_starts_again]
        goes_on_from = {self.every_new_choice_keeps_the_picture: self.a_boost_is_heard_in_the_same_film,
                        self.pause_jump_and_leave_the_app: self.a_film_plays_with_its_picture,
                        self.let_go_of_the_receiver: self.a_film_plays_with_its_picture,
                        self.after_the_last_item_nothing_starts_again: self.an_item_that_is_gone_is_passed_over}
        came_through = {}
        red = 0
        covered = None
        for number, journey in ((number, journey) for number in range(1, rounds + 1) for journey in journeys):
            name, began = journey.__name__.replace("_", " "), time.monotonic()
            before = goes_on_from.get(journey)
            if before and not came_through[before]:
                self.note(f"round {number}, {name}: ➖ not tried, because \"{before.__name__.replace('_', ' ')}\" was red")
                continue
            try:
                mark = f"round {number} of {name} begins"
                shell(f"log -t totum-bench '{mark}'")
                if journey == journeys[0] and number > 1:
                    self.new_phone()
                journey()
                self.keep(name)
                result = "✅"
            except Covered as why:
                covered = why
                red += 1
                self.keep("something lies over the page")
                result = f"❌ something lies over the phone's page, so nothing more is tried: {why}"
            except (Red, subprocess.SubprocessError, OSError, AttributeError, KeyError) as why:
                self.keep(f"red {name}")
                missing = f"on {self.receiver.name}: {why if isinstance(why, Red) else repr(why)}"
                missing += crash_in(shell("logcat -d -s totum-bench:I CCodec:E"), mark)
                gap = self.receiver.gaps.get(journey.__name__)
                red += not gap
                result = f"🟡 a known gap, {gap}; {missing}" if gap else f"❌ {missing}"
            else:
                if journey.__name__ in self.receiver.gaps:
                    red += 1
                    result = f"🎉 works now, so its gap can go: {self.receiver.gaps[journey.__name__]}"
            self.note(f"round {number}, {name}: {result} [{time.monotonic() - began:.1f} s]")
            came_through[journey] = result[0] in "✅🎉"
            self.last_was_red = not came_through[journey]
            if covered:
                break
        (self.out / "report.txt").write_text("\n".join(self.notes))
        summary = os.environ.get("GITHUB_STEP_SUMMARY")
        if summary:
            with open(summary, "a") as page:
                page.write("\n".join(f"- {line}" for line in self.notes if ", " in line and "round" in line) + "\n")
        return red


def main():
    try:
        receiver = RECEIVERS[sys.argv[4] if len(sys.argv) > 4 else "castbay"]()
        bench = Bench(sys.argv[1], sys.argv[2], receiver)
        bench.prepare()
        bench.second_screen()
    except Red as why:
        print(f"::error::Nothing was played: {why}", flush=True)
        sys.exit(1)
    sys.exit(1 if bench.run(int(sys.argv[3]) if len(sys.argv) > 3 else 1) else 0)


if __name__ == "__main__":
    main()
