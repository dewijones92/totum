#!/usr/bin/env python3
"""Gets CI's emulator ready for the instrumented tests, and stops the job when the emulator itself is broken.

On 24 Dec 2026 one emulator started with no internet and another with an Android Settings window holding the focus. The
tests that needed those things failed one by one, half an hour later, as if the change under test were at fault. So this
looks once, before any test: internet over Wi-Fi, mobile data that reaches the internet behind it, and the home screen in
front. Mobile data in place of Wi-Fi is not enough: it hid broken Wi-Fi on three more emulators that day, where a test of
leaving Wi-Fi failed, or passed for nothing. What is missing is repaired once: Wi-Fi is joined anew when it does not work,
the emulator is started again when it has no network at all, airplane mode is switched on and off when mobile data is
missing (as soon as Android's log shows that it will not come, or after a minute), and Home is pressed, after stopping an
app of the emulator's own that does not respond. If that does not help, the job stops here and says why.

It checks the emulator and never a test: nothing here runs a test again. When Android's answer cannot be read, that is a
warning, not a broken emulator, and the tests run.

    emulator-ready.py        CI only, first line of android-emulator-runner's `script:`

EMULATOR_OPTIONS holds the options the emulator was started with, for starting it again. Every repair is a warning on the
run and a line in the job summary, so they can be counted. One line says how long each part took. The log of the
start is kept in build/ci-logs/, and with a repair or a stop also what Android says of its networks and windows. Anyone
can read those: they are of an emulator that was made for this job and has none of our apps, accounts or secrets on it
yet.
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
UNHEARD_S = 10
HOME_S = 20
GONE_S = 60
BOOT_S = 300
ADB_S = 30
REPAIRED = "Emulator repaired"
AT_FAULT = "The emulator is at fault, not this change"
NOT_ITS_OWN = "An app that is not the emulator's own does not respond"
UNREAD = "Emulator not checked"

# The name android-emulator-runner gives the emulator it makes. The signed-in one on the laptop has another, and its
# saved networks are never touched.
CI_AVD = "test"
WIFI = "AndroidWifi"
# The emulator image's own DHCP client for Wi-Fi, which runs beside Android's.
SECOND_DHCP = "dhcpclient_wifi"
SHELL_USER = "2000"
ROOT_USER = "0"
SIM_AWAY = "NOT_READY"
# The part of Android that announces a SIM's settings, and the one that chooses the SIM for mobile data when it hears that.
SIM_LOG = "logcat -d -s CarrierConfigLoader:D MultiSimSettingController:D"
LOG_TIME = r"^\d\d-\d\d (\d\d):(\d\d):(\d\d\.\d+) .*"

# What is kept with a repair or a stop: the file, and the command that fills it.
STATE = {
    "dumpsys-connectivity": "dumpsys connectivity",
    "dumpsys-wifi": "dumpsys wifi",
    "dumpsys-input": "dumpsys input",
    "dumpsys-telephony": "dumpsys telephony.registry",
    "dumpsys-subscriptions": "dumpsys isub",
    "radio-log": "logcat -d -b radio",
    "ip-addresses": "ip address",
    "ip-routes": "ip route show table all",
}

# The loop test needs audio focus, which the platform refuses to a background app or a locked screen, and a suppressed
# player never ends, so the test would measure nothing while appearing to run. `stayon` matters as much as the unlock:
# the build takes minutes, and a screen that slept meanwhile is locked again. Animations are off so Compose's idling
# resource does not wait for them. Android explains a full screen the first time there is one, in a window that takes the
# focus from the app; here that counts as read, so that no test meets it by its place in the order.
SETUP = (
    "input keyevent 82",
    "svc power stayon true",
    "settings put global window_animation_scale 0",
    "settings put global transition_animation_scale 0",
    "settings put global animator_duration_scale 0",
    "settings put global heads_up_notifications_enabled 0",
    "settings put secure immersive_mode_confirmations confirmed",
)


class Machine:
    """The emulator and the computer it runs on. The tests of this script use a stand-in."""

    def adb(self, *arguments: str, seconds: float = ADB_S) -> str:
        """What adb printed, or nothing when it failed or hung: either way there is no answer to go on."""
        try:
            done = subprocess.run(
                ["adb", "-s", SERIAL, *arguments], capture_output=True, text=True, errors="replace", timeout=seconds,
            )
        except subprocess.TimeoutExpired:
            print(f"dewidebug emulator-ready: adb {' '.join(arguments[:3])} gave no answer in {seconds:.0f} s")
            return ""
        if done.returncode != 0:
            # In a file, because asking until something is there fails many times while the emulator starts.
            OUT.mkdir(parents=True, exist_ok=True)
            with (OUT / "adb-errors.txt").open("a", encoding="utf-8") as errors:
                at = time.strftime("%H:%M:%S", time.gmtime())
                errors.write(f"{at} adb {' '.join(arguments[:3])}: {done.returncode} {done.stderr.strip()[-200:]}\n")
            return ""
        return done.stdout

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
    here: that says nothing about the emulator, so it is a warning and the tests run. `no_network` when Android
    is on no network of any kind."""

    what: str
    unread: bool = False
    no_network: bool = False


def check_internet(connectivity: str) -> Wrong | None:
    """What `dumpsys connectivity` says: no default network, one Android could not reach the internet by, or a metered
    one, which on this emulator is the mobile data that stands in when Wi-Fi does not work."""
    default = re.search(r"^\s*Active default network: (none|\d+)\s*$", connectivity, re.MULTILINE)
    if default is None:
        return Wrong("which network Android uses", unread=True)
    if default.group(1) == "none":
        return Wrong("no working internet: it has no network at all", no_network=True)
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


def check_mobile_data(connectivity: str) -> Wrong | None:
    """What `dumpsys connectivity` says of mobile data, which waits behind Wi-Fi: not there, or without internet."""
    networks = re.findall(
        r"^\s*NetworkAgentInfo\{.* nc\{\[ Transports: (\S+) Capabilities: ([A-Z0-9_&]+)", connectivity, re.MULTILINE,
    )
    if not networks:
        return Wrong("whether there is mobile data", unread=True)
    mobile = [capabilities.split("&") for transports, capabilities in networks if transports == "CELLULAR"]
    if not mobile:
        return Wrong("no mobile data: Android never connected it")
    if not any("VALIDATED" in words for words in mobile):
        return Wrong("no working mobile data: Android's own check could not reach the internet over it")
    return None


class Announcement(NamedTuple):
    """What Android's log says of the SIM's settings: whether they were announced, and how many seconds later the part
    that chooses the SIM for mobile data heard it. None is not at all, or not yet."""

    made: bool
    heard_after: float | None = None

    def __str__(self) -> str:
        if not self.made:
            return "no announcement of its settings in the log"
        if self.heard_after is None:
            return "its settings were announced and not heard"
        return f"its settings were announced and heard after {self.heard_after:.1f} s"


def read_announcement(log: str) -> Announcement:
    """The first announcement for a SIM and the first time it was heard, from `SIM_LOG`. Without a SIM both are logged too,
    with -1 or no number. Later announcements are left out: a repeat is often not passed on, and need not be."""

    def first(what: str) -> float | None:
        found = re.search(LOG_TIME + what, log, re.MULTILINE)
        return int(found[1]) * 3600 + int(found[2]) * 60 + float(found[3]) if found else None

    announced = first(r"Broadcast CARRIER_CONFIG_CHANGED for phone \d+, subId=\d+")
    heard = first(r"onCarrierConfigChanged phoneId \d+ subId \d+")
    if announced is None:
        return Announcement(made=False)
    if heard is None:
        return Announcement(made=True)
    # The log has the time of day, which starts again at midnight. Below 0 when the log no longer has the announcement.
    return Announcement(True, (heard - announced + 43200) % 86400 - 43200)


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


def saved_wifi(networks: str) -> list[str]:
    """The numbers `cmd wifi list-networks` gives the emulator's own Wi-Fi. One network can be on several lines."""
    return sorted(set(re.findall(rf'^(\d+)\s+"?{WIFI}"?\s', networks, re.MULTILINE)))


class Emulator:
    def __init__(self, machine: Machine):
        self.machine = machine
        self.repairs: list[str] = []
        self.unread: list[str] = []
        self.took: list[str] = []
        self.waited = 0.0
        self.not_its_own = False

    def timed(self, part: str, work):
        """What `work` returns. How long it took is kept for the line that says so."""
        began = self.machine.now()
        result = work()
        self.waited = self.machine.now() - began
        self.took.append(f"{part} {self.waited:.1f} s")
        return result

    def shell(self, command: str) -> str:
        return self.machine.adb("shell", *command.split())

    def set_up(self) -> None:
        for command in SETUP:
            self.shell(command)

    def internet(self) -> Wrong | None:
        return check_internet(self.shell("dumpsys connectivity"))

    def mobile_data(self) -> Wrong | None:
        return check_mobile_data(self.shell("dumpsys connectivity"))

    def both_networks(self) -> Wrong | None:
        """Wi-Fi first: with no network at all there is no list to look for mobile data in."""
        return self.internet() or self.mobile_data()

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

    def broken(self, check, seconds: float) -> Wrong | None:
        """What `check` finds wrong after `seconds`. An answer it cannot read is kept for a warning, and is not wrong.

        Fine is two good looks in a row. A good one with a bad one after it is waited out like any other: Android itself
        cuts Wi-Fi for a moment when it learns the country late, and that is not worth a repair yet (ADR 273).
        """
        if self.wait_until(seconds, lambda: check() is None and check() is None):
            return None
        wrong = check()
        if wrong is None:
            return None
        if wrong.unread:
            self.unread.append(wrong.what)
            return None
        return wrong

    def announcement(self) -> Announcement:
        return read_announcement(self.shell(SIM_LOG))

    def missing_mobile_data(self) -> Wrong | None:
        """What is wrong with mobile data once it is there, will not come, or has had `INTERNET_S`.

        It will not come when the SIM's settings were announced and the part of Android that chooses the SIM did not hear
        it (ADR 273). A healthy start hears it within 4 s, so `UNHEARD_S` is long enough, however slow the start is
        before that. Without that sign the wait stays as long as it was: slow is not broken.
        """
        unheard_since: list[float] = []

        def settled() -> bool:
            if self.mobile_data() is None:
                return True
            announcement = self.announcement()
            if not announcement.made or announcement.heard_after is not None:
                return False
            unheard_since.append(self.machine.now())
            return self.machine.now() - unheard_since[0] >= UNHEARD_S

        self.wait_until(INTERNET_S, settled)
        unread = len(self.unread)
        wrong = self.broken(self.mobile_data, 0)
        found = "missing" if wrong else "there" if len(self.unread) == unread else "not read"
        # For every start, so that the starts to come show whether the sign and the margin are right.
        print(f"dewidebug emulator-ready: mobile data is {found}; the SIM: {self.announcement()}")
        return wrong

    def keep_log(self, name: str) -> None:
        OUT.mkdir(parents=True, exist_ok=True)
        (OUT / name).write_text(self.machine.adb("logcat", "-d"), encoding="utf-8")

    def keep_state(self, when: str = "") -> None:
        OUT.mkdir(parents=True, exist_ok=True)
        for name, command in STATE.items():
            (OUT / f"{name}{when}.txt").write_text(self.shell(command), encoding="utf-8")

    def avd(self) -> str:
        return (self.machine.adb("emu", "avd", "name").split() or [""])[0]

    def start_again(self) -> str | None:
        """Why the emulator could not be started again, or None when it is up."""
        avd = self.avd()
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

    def not_ours(self, kept: str) -> str | None:
        """Why this emulator's settings must be left alone, or None when the job made it."""
        avd = self.avd()
        return None if avd == CI_AVD else f"this emulator is '{avd}' and not CI's own, '{CI_AVD}', so {kept} left alone"

    def is_user(self, user: str) -> bool:
        return self.shell("id -u").strip() == user

    def join_wifi_anew(self) -> str | None:
        """Why Wi-Fi could not be joined anew, or None when Android has been told to. Whether it works is for the check.

        Forgetting comes first, because Android can remember of a saved network that it has no internet, and then never
        joins it by itself again: not after Wi-Fi is switched off and on, and not after a restart. The image's own DHCP
        client is stopped, because an address from it while Android sets the network up may cost Wi-Fi its default
        route (suspected, ADR 273).
        """
        if refusal := self.not_ours("its saved Wi-Fi was"):
            return refusal
        self.machine.adb("root")
        if self.wait_until(ADB_S, lambda: self.is_user(ROOT_USER)):
            self.shell(f"setprop ctl.stop {SECOND_DHCP}")
        else:
            print(f"dewidebug emulator-ready: adb did not get root, so {SECOND_DHCP} was not stopped")
        self.machine.adb("unroot")
        if not self.wait_until(ADB_S, lambda: self.is_user(SHELL_USER)):
            return f"adb still had root {ADB_S} s after giving it up, and the tests must not run with it"
        for network in saved_wifi(self.shell("cmd wifi list-networks")):
            self.shell(f"cmd wifi forget-network {network}")
        self.shell(f"cmd wifi connect-network {WIFI} open")
        return None

    def airplane_mode(self, on: bool) -> bool:
        """Whether Android says airplane mode is `on` now. A command is lost when adb is away for a moment, which was seen
        at this very step, so it is sent until Android says so."""
        command, setting = ("enable", "1") if on else ("disable", "0")

        def is_set() -> bool:
            self.shell(f"cmd connectivity airplane-mode {command}")
            return self.shell("settings get global airplane_mode_on").strip() == setting

        return self.wait_until(ADB_S, is_set)

    def load_sim_again(self) -> str | None:
        """Why airplane mode could not be switched on and off, or None when it was. Whether that helped is for the check.

        Android says once that a SIM's settings are loaded, and says nothing when it finishes starting while they load.
        Then no SIM is ever chosen for mobile data, and switching mobile data off and on does not change that (ADR
        273). Airplane mode takes the SIM away, so its settings are loaded, and that is said, once more.
        """
        if refusal := self.not_ours("its airplane mode was"):
            return refusal
        went = self.airplane_mode(True) and self.wait_until(
            ADB_S, lambda: self.shell("getprop gsm.sim.state").strip() == SIM_AWAY,
        )
        if not self.airplane_mode(False):
            return f"airplane mode could not be switched off again in {ADB_S} s"
        return None if went else f"the SIM was still there {ADB_S} s after airplane mode was asked for"

    def repair(self, wrong: Wrong, seconds: float, doing: str, how, then: str, check, kept: str) -> str | None:
        """What is still wrong after the one repair `how`, or None when `check` finds nothing any more."""
        print(f"dewidebug emulator-ready: after {self.waited:.0f} s, {wrong.what}; {doing}")
        self.keep_log(f"logcat-start-before-{kept}.txt")
        self.keep_state(f"-before-{kept}")
        if failure := self.timed(doing, how):
            return f"{wrong.what}; {failure}"
        if still := self.timed(then, lambda: self.broken(check, seconds)):
            return f"{still.what}, also after {doing}"
        self.repairs.append(f"{wrong.what}, cured by {doing}")
        return None

    def packages(self, which: str = "") -> list[str]:
        """What `pm list packages` says. Every image has apps, so nothing is an answer adb lost, and it is asked again."""
        answers = [""]

        def answered() -> bool:
            answers.append(self.shell(f"pm list packages {which}"))
            return bool(answers[-1].strip())

        self.wait_until(ADB_S, answered)
        return answers[-1].split()

    def to_the_home_screen(self, stop: str | None) -> None:
        if stop:
            self.shell(f"am force-stop {stop}")
        self.shell("input keyevent 3")

    def clear_the_front(self, wrong: Wrong) -> str | None:
        """What is still wrong after Home was pressed, once.

        Home can leave Android's "Not Responding" window, so an app of the emulator's own image is stopped first. Any
        other app there is a fault to be seen and is left alone. The window names a process, and some of the image's
        have a name that is no app's (`android.process.acore`): for those Home is all there is.
        """
        window = re.search(r"Application Not Responding: ([\w.]+)", wrong.what)
        app = window and window.group(1)
        stop = app if app and f"package:{app}" in self.packages("-s") else None
        if app and not stop and f"package:{app}" in self.packages():
            self.not_its_own = True
            return f"{wrong.what}; {app} is not one of the emulator's own apps, so its window was left alone"
        return self.repair(
            wrong, HOME_S, f"stopping {stop} and pressing Home" if stop else "pressing Home",
            lambda: self.to_the_home_screen(stop), "home screen after Home", self.focus, "home",
        )

    def make_ready(self) -> str | None:
        """What is still wrong with the emulator after one repair for each thing, or None."""
        self.timed("setting up", self.set_up)
        if wrong := self.timed("internet over Wi-Fi", lambda: self.broken(self.internet, INTERNET_S)):
            # A restart cannot help Wi-Fi that was joined and had no internet: Android still remembers that afterwards.
            how, doing = (
                (self.start_again, "starting the emulator again") if wrong.no_network
                else (self.join_wifi_anew, "joining Wi-Fi anew")
            )
            if still := self.repair(wrong, INTERNET_S, doing, how, "internet after that", self.internet, "repair"):
                return still
        if wrong := self.timed("mobile data", self.missing_mobile_data):
            doing = "switching airplane mode on and off"
            # Airplane mode takes Wi-Fi away as well, so both must be back.
            if still := self.repair(
                wrong, INTERNET_S, doing, self.load_sim_again, "both networks after that", self.both_networks, "airplane-mode",
            ):
                return still
        if wrong := self.timed("home screen", lambda: self.broken(self.focus, HOME_S)):
            return self.clear_the_front(wrong)
        return None


def summarise(text: str) -> None:
    if path := os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(path, "a", encoding="utf-8") as summary:
            summary.write(f"{text}\n")


def main(machine: Machine) -> int:
    started = machine.now()
    emulator = Emulator(machine)
    problem = emulator.make_ready()
    emulator.timed("keeping the log", lambda: emulator.keep_log("logcat-start.txt"))
    print(f"dewidebug emulator-ready: {'not ready' if problem else 'ready'} after {machine.now() - started:.1f} s "
          f"({', '.join(emulator.took)}), {len(emulator.repairs)} repair(s), {len(emulator.unread)} check(s) not read")
    for repair in emulator.repairs:
        print(f"::warning title={REPAIRED}::{repair}")
        summarise(f"🔧 **{REPAIRED}** before the tests: {repair}.")
    for unread in emulator.unread:
        said = f"could not read {unread} from what Android printed, so the tests run without that check"
        print(f"::warning title={UNREAD}::{said}")
        summarise(f"❔ **{UNREAD}** before the tests: {said}.")
    if emulator.unread or emulator.repairs or problem:
        emulator.keep_state()
    if problem:
        title, advice = AT_FAULT, "No test has run. Nothing in the change caused this: run this job again."
        if emulator.not_its_own:
            title, advice = NOT_ITS_OWN, "No test has run. Find out why before running this job again."
        print(f"::error title={title}::{problem}. {advice}")
        summarise(f"🛑 **{title}.** {problem}. {advice}")
        return 1
    # So the log Gradle and the live phase keep holds the tests, and not the start, which has its own file now.
    machine.adb("logcat", "-c")
    return 0


if __name__ == "__main__":
    if os.environ.get("GITHUB_ACTIONS") != "true":
        print("emulator-ready.py runs on GitHub Actions only: it may stop the emulator", file=sys.stderr)
        sys.exit(2)
    sys.exit(main(Machine()))
