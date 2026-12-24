#!/usr/bin/env python3
"""Gets CI's emulator ready for the instrumented tests, and stops the job when the emulator itself is broken.

On 24 Dec 2026 one emulator started with no internet and another with an Android Settings window holding the focus. The
tests that needed those things failed one by one, half an hour later, as if the change under test were at fault. So this
looks once, before any test: internet over Wi-Fi, and the home screen in front. Mobile data is not enough: it hid broken
Wi-Fi on three more emulators that day, where a test of leaving Wi-Fi failed, or passed for nothing. What is missing is
repaired once (the emulator is started again; Home is pressed). If that does not help, the job stops here and says why.

It checks the emulator and never a test: nothing here runs a test again. When Android's answer cannot be read, that is a
warning, not a broken emulator, and the tests run.

    emulator-ready.py        CI only, first line of android-emulator-runner's `script:`

EMULATOR_OPTIONS holds the options the emulator was started with, for starting it again. Every repair is a warning on the
run and a line in the job summary, so they can be counted. One line says how long each part took. The log of the
start is kept in build/ci-logs/.
"""
import os
import pathlib
import re
import subprocess
import sys
import time
from typing import NamedTuple

OUT = pathlib.Path("build/ci-logs")
SERIAL = "emulator-5554"
PORT = "5554"
POLL_S = 1
INTERNET_S = 60
HOME_S = 20
GONE_S = 60
BOOT_S = 300
ADB_S = 30
REPAIRED = "Emulator repaired"
AT_FAULT = "The emulator is at fault, not this change"
UNREAD = "Emulator not checked"

# The loop test needs audio focus, which the platform refuses to a background app or a locked screen, and a suppressed
# player never ends, so the test would measure nothing while appearing to run. `stayon` matters as much as the unlock:
# the build takes minutes, and a screen that slept meanwhile is locked again. Animations are off so Compose's idling
# resource does not wait for them.
SETUP = (
    "input keyevent 82",
    "svc power stayon true",
    "settings put global window_animation_scale 0",
    "settings put global transition_animation_scale 0",
    "settings put global animator_duration_scale 0",
    "settings put global heads_up_notifications_enabled 0",
)


class Machine:
    """The emulator and the computer it runs on. The tests of this script use a stand-in."""

    def adb(self, *arguments: str) -> str:
        """What adb printed, or nothing when it failed or hung: either way there is no answer to go on."""
        try:
            done = subprocess.run(
                ["adb", "-s", SERIAL, *arguments], capture_output=True, text=True, errors="replace", timeout=ADB_S,
            )
        except subprocess.TimeoutExpired:
            print(f"dewidebug emulator-ready: adb {' '.join(arguments[:3])} gave no answer in {ADB_S} s")
            return ""
        return done.stdout if done.returncode == 0 else ""

    def is_running(self) -> bool:
        # Only processes that still run: one that ended and was not cleared up yet keeps its name in the list.
        found = subprocess.run(["pgrep", "--runstates", "D,R,S", "qemu-system"], stdout=subprocess.DEVNULL, check=False)
        return found.returncode == 0

    def start(self, avd: str) -> None:
        emulator = pathlib.Path(os.environ["ANDROID_HOME"]) / "emulator/emulator"
        OUT.mkdir(parents=True, exist_ok=True)
        with (OUT / "emulator-started-again.txt").open("wb") as log:
            subprocess.Popen(
                [str(emulator), "-port", PORT, "-avd", avd, *os.environ["EMULATOR_OPTIONS"].split()],
                stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT, start_new_session=True,
            )

    def now(self) -> float:
        return time.monotonic()

    def sleep(self, seconds: float) -> None:
        time.sleep(seconds)


class Wrong(NamedTuple):
    """Something that keeps the emulator from being ready. `unread` when Android's answer was not in the form expected
    here: that says nothing about the emulator, so it is a warning and the tests run."""

    what: str
    unread: bool = False


def check_internet(connectivity: str) -> Wrong | None:
    """What `dumpsys connectivity` says: no default network, one Android could not reach the internet by, or a metered
    one, which on this emulator is the mobile data that stands in when Wi-Fi does not work."""
    default = re.search(r"^\s*Active default network: (none|\d+)\s*$", connectivity, re.MULTILINE)
    if default is None:
        return Wrong("which network Android uses", unread=True)
    if default.group(1) == "none":
        return Wrong("no working internet: it has no network at all")
    network = f"network{{{default.group(1)}}}"
    for line in connectivity.splitlines():
        if "NetworkAgentInfo{" in line and network in line:
            capabilities = re.search(r" nc\{.*?Capabilities: ([A-Z0-9_&]+)", line)
            if capabilities is None:
                break
            # Words of their own: the network's score has EVER_VALIDATED and IS_VALIDATED as well.
            words = capabilities.group(1).split("&")
            if "VALIDATED" not in words:
                return Wrong(f"no working internet: Android's own check could not reach it over network {default.group(1)}")
            if "NOT_METERED" not in words:
                return Wrong(f"no working Wi-Fi: Android uses network {default.group(1)}, which is metered, so mobile data")
            return None
    return Wrong(f"what network {default.group(1)} can do", unread=True)


def check_focus(home: str, input_state: str) -> Wrong | None:
    """Whether the home screen's app has the window that gets key presses, from `dumpsys input`."""
    focused = re.search(r"FocusedWindows:(?: (<none>)|\s*\n\s*displayId=0, name='([^']*)')", input_state)
    if focused is None:
        return Wrong("which window has the focus", unread=True)
    if not home:
        return Wrong("which app is the home screen", unread=True)
    window = focused.group(2) or "no window"
    if f" {home}/" in f" {window}":
        return None
    return Wrong(f"the home screen ({home}) is not in front: {window} has the focus")


class Emulator:
    def __init__(self, machine: Machine):
        self.machine = machine
        self.repairs: list[str] = []
        self.unread: list[str] = []
        self.took: list[str] = []

    def timed(self, part: str, work):
        """What `work` returns. How long it took is kept for the line that says so."""
        began = self.machine.now()
        result = work()
        self.took.append(f"{part} {self.machine.now() - began:.1f} s")
        return result

    def shell(self, command: str) -> str:
        return self.machine.adb("shell", *command.split())

    def set_up(self) -> None:
        for command in SETUP:
            self.shell(command)

    def internet(self) -> Wrong | None:
        return check_internet(self.shell("dumpsys connectivity"))

    def focus(self) -> Wrong | None:
        home = self.shell("cmd role get-role-holders android.app.role.HOME").split()
        return check_focus(home[0] if home else "", self.shell("dumpsys input"))

    def wait_until(self, seconds: float, done) -> bool:
        """Whether `done` came true within `seconds`."""
        end = self.machine.now() + seconds
        while not done():
            if self.machine.now() >= end:
                return False
            self.machine.sleep(POLL_S)
        return True

    def broken(self, check, seconds: float) -> str | None:
        """What `check` finds wrong after `seconds`. An answer it cannot read is kept for a warning, and is not wrong."""
        self.wait_until(seconds, lambda: check() is None)
        wrong = check()
        if wrong is None:
            return None
        if wrong.unread:
            self.unread.append(wrong.what)
            return None
        return wrong.what

    def keep_log(self, name: str) -> None:
        OUT.mkdir(parents=True, exist_ok=True)
        (OUT / name).write_text(self.machine.adb("logcat", "-d"), encoding="utf-8")

    def keep_answers(self) -> None:
        for service in ("connectivity", "input"):
            (OUT / f"dumpsys-{service}.txt").write_text(self.shell(f"dumpsys {service}"), encoding="utf-8")

    def start_again(self) -> str | None:
        """Why the emulator could not be started again, or None when it is up."""
        self.keep_log("logcat-start-before-repair.txt")
        avd = (self.machine.adb("emu", "avd", "name").split() or [""])[0]
        if not avd:
            return "the emulator did not give its name, so it could not be started again"
        self.machine.adb("emu", "kill")
        if not self.wait_until(GONE_S, lambda: not self.machine.is_running()):
            return f"the emulator had not stopped {GONE_S} s after being told to"
        self.machine.start(avd)
        if not self.wait_until(BOOT_S, lambda: self.shell("getprop sys.boot_completed").strip() == "1"):
            return f"the emulator was started again and had not finished starting after {BOOT_S} s"
        self.set_up()
        return None

    def make_ready(self) -> list[str]:
        """What is still wrong with the emulator after one repair for each thing, or nothing."""
        self.timed("setting up", self.set_up)
        if problem := self.timed("internet over Wi-Fi", lambda: self.broken(self.internet, INTERNET_S)):
            print(f"dewidebug emulator-ready: after {INTERNET_S} s, {problem}; starting the emulator again")
            first = problem
            if failure := self.timed("starting again", self.start_again):
                return [problem, failure]
            if problem := self.timed("internet after that", lambda: self.broken(self.internet, INTERNET_S)):
                return [f"{problem}, also after starting the emulator again"]
            self.repairs.append(f"{first}, so it was started again")
        if problem := self.timed("home screen", lambda: self.broken(self.focus, HOME_S)):
            print(f"dewidebug emulator-ready: after {HOME_S} s, {problem}; pressing Home")
            self.shell("input keyevent 3")
            if self.timed("home screen after Home", lambda: self.broken(self.focus, HOME_S)):
                return [f"{problem}, also after pressing Home"]
            self.repairs.append(f"{problem}, so Home was pressed")
        return []


def summarise(text: str) -> None:
    if path := os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(path, "a", encoding="utf-8") as summary:
            summary.write(f"{text}\n")


def main(machine: Machine) -> int:
    started = machine.now()
    emulator = Emulator(machine)
    problems = emulator.make_ready()
    emulator.timed("keeping the log", lambda: emulator.keep_log("logcat-start.txt"))
    print(f"dewidebug emulator-ready: {'not ready' if problems else 'ready'} after {machine.now() - started:.1f} s "
          f"({', '.join(emulator.took)}), {len(emulator.repairs)} repair(s), {len(emulator.unread)} check(s) not read")
    for repair in emulator.repairs:
        print(f"::warning title={REPAIRED}::{repair}")
        summarise(f"🔧 **{REPAIRED}** before the tests: {repair}.")
    for unread in emulator.unread:
        said = f"could not read {unread} from what Android printed, so the tests run without that check"
        print(f"::warning title={UNREAD}::{said}")
        summarise(f"❔ **{UNREAD}** before the tests: {said}.")
    if emulator.unread:
        emulator.keep_answers()
    if problems:
        why = "; ".join(problems)
        advice = "No test has run. Nothing in the change caused this: run this job again."
        print(f"::error title={AT_FAULT}::{why}. {advice}")
        summarise(f"🛑 **{AT_FAULT}.** {why}. {advice}")
        return 1
    # So the log Gradle and the live phase keep holds the tests, and not the start, which has its own file now.
    machine.adb("logcat", "-c")
    return 0


if __name__ == "__main__":
    if os.environ.get("GITHUB_ACTIONS") != "true":
        print("emulator-ready.py runs on GitHub Actions only: it may stop the emulator", file=sys.stderr)
        sys.exit(2)
    sys.exit(main(Machine()))
