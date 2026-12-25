#!/usr/bin/env python3
"""emulator-ready.py against a stand-in emulator: a broken one is repaired once, or stops the job."""
import contextlib
import importlib.util
import io
import os
import pathlib
import re
import shutil
import tempfile
import unittest
from unittest import mock

HERE = pathlib.Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("emulator_ready", HERE / "emulator-ready.py")
emulator_ready = importlib.util.module_from_spec(spec)
spec.loader.exec_module(emulator_ready)

HOME = "com.google.android.apps.nexuslauncher"
LAUNCHER = f"5a7b3a9 {HOME}/{HOME}.NexusLauncherActivity"
STUCK = "981f656 Application Not Responding: com.google.android.googlesdksetup"
SETTINGS = "1c0ffee com.android.settings/com.android.settings.FallbackHome"

# In the form of Android 15's `cmd wifi list-networks`, where a network with two kinds of security has two lines.
SAVED_NETWORKS = (
    "Network Id      SSID                         Security type\n"
    "0            AndroidWifi                      open^\n"
    "0            AndroidWifi                      owe^\n"
    "3            AndroidWifi2                     open\n"
)
FORGET = "shell cmd wifi forget-network"

SCORE = "Score(Policies : TRANSPORT_PRIMARY&EVER_VALIDATED&IS_VALIDATED)"


def mobile_network(validated: bool) -> str:
    capabilities = "&".join(["SUPL", "INTERNET", "NOT_RESTRICTED"] + ["VALIDATED"] * validated + ["NOT_ROAMING"])
    return (
        f"  NetworkAgentInfo{{network{{101}}  handle{{437197393933}}  ni{{MOBILE[HSPA] CONNECTED extra: }} {SCORE} "
        f"lp{{{{InterfaceName: eth0 LinkAddresses: [ 10.0.2.15/24 ]}}}}  nc{{[ Transports: CELLULAR Capabilities: {capabilities}]}}}}\n"
    )


# Android lists what apps ask for in nearly the same words, and that is there with no mobile data at all.
MOBILE_REQUEST = "  NetworkRequest [ BACKGROUND_REQUEST id=2, [ Transports: CELLULAR Capabilities: INTERNET&VALIDATED ] ]\n"


def connectivity(validated: bool, default="100", score=SCORE, metered=False, behind="") -> str:
    capabilities = "&".join(
        ["INTERNET", "NOT_RESTRICTED", "TRUSTED"] + ["NOT_METERED"] * (not metered) + ["VALIDATED"] * validated + ["NOT_ROAMING"],
    )
    return (
        f"Active default network: {default}\n\nCurrent Networks:\n"
        f"  NetworkAgentInfo{{network{{100}}  handle{{432902426637}}  ni{{WIFI CONNECTED extra: }} {score} "
        f"lp{{{{InterfaceName: wlan0 LinkAddresses: [ 10.0.2.16/24 ]}}}}  nc{{[ Transports: WIFI Capabilities: {capabilities}]}}}}\n"
        f"{behind}{MOBILE_REQUEST}"
    )


def input_state(window: str | None) -> str:
    focused = f"FocusedWindows:\n    displayId=0, name='{window}'" if window else "FocusedWindows: <none>"
    return f"Input Dispatcher State:\n  {focused}\n  FocusRequests:\n    displayId=0, name='{SETTINGS}' result='OK'\n"


def sim_line(clock: float, line: str) -> str:
    return f"12-25 12:{48 + int(clock // 60)}:{clock % 60:06.3f}  1088  1088 D {line}\n"


def announced(clock: float, sim: str = ", subId=1") -> str:
    return sim_line(clock, f"CarrierConfigLoader: Broadcast CARRIER_CONFIG_CHANGED for phone 0{sim}")


def heard(clock: float, sim: str = "1") -> str:
    return sim_line(clock, f"MultiSimSettingController: onCarrierConfigChanged phoneId 0 subId {sim}")


# Every start logs this while there is no SIM yet, with the settings for none.
BEFORE_THE_SIM = announced(1, sim="") + heard(2, sim="-1")


class FakeMachine:
    """`internet_from` and `home_from` are the seconds after a start at which each is fine, or None for never.

    One entry for each start of the emulator; joining Wi-Fi anew counts as a start for the internet. `home_after_key` is
    whether pressing Home brings the home screen back. While the internet is not there, Wi-Fi is joined and does not work,
    unless `no_network`.

    `sim_chosen_from` is the same for the mobile data behind Wi-Fi, where airplane mode on and off counts as a start.
    `sim_announced` and `sim_heard` are the seconds at which the log of the first start says so, or None for never.

    `wifi_cut_for` is for how many seconds Wi-Fi is gone right after the first look that finds it fine, on the first start.
    """

    def __init__(
        self, internet_from=(5,), home_from=(3,), home_after_key=False, boots=True, stops=True, answers=None,
        mobile_data=False, gives_root=True, gives_root_up=True, no_network=False,
        sim_chosen_from=(0,), sim_goes=True, wifi_after_airplane=True,
        in_front=SETTINGS, lost=(), sim_announced=None, sim_heard=None, wifi_cut_for=0,
    ):
        self.wifi_cut_for, self.first_seen_fine = wifi_cut_for, None
        self.sim_announced, self.sim_heard = sim_announced, sim_heard
        self.lost = list(lost)
        self.in_front, self.stopped = in_front, []
        self.sim_chosen_from, self.sim_goes = sim_chosen_from, sim_goes
        self.wifi_after_airplane = wifi_after_airplane
        self.airplane, self.flights = False, 0
        self.no_network = no_network
        self.gives_root, self.gives_root_up = gives_root, gives_root_up
        self.root = False
        self.joined_anew = 0
        self.mobile_data = mobile_data
        self.answers = answers or {}
        self.internet_from, self.home_from = internet_from, home_from
        self.home_after_key, self.boots, self.stops = home_after_key, boots, stops
        self.clock = 0.0
        self.started_at = 0.0
        self.running = True
        self.starts: list[str] = []
        self.commands: list[str] = []
        self.home_pressed = False

    def up(self, times, attempt: int) -> bool:
        ready = times[min(attempt, len(times) - 1)]
        return ready is not None and self.clock - self.started_at >= ready

    def cut(self, attempt: int) -> bool:
        if self.first_seen_fine is None:
            self.first_seen_fine = self.clock
            return False
        return attempt == 0 and self.clock - self.first_seen_fine < self.wifi_cut_for

    def adb(self, *arguments: str) -> str:
        command = " ".join(arguments)
        self.commands.append(command)
        if command in self.lost:
            self.lost.remove(command)
            return ""
        if command in self.answers:
            return self.answers[command]
        if command == "emu avd name":
            return "test\nOK\n"
        if command == "emu kill":
            self.running = not self.stops
        elif command == "root":
            self.root = self.gives_root
        elif command == "unroot":
            self.root = self.root and not self.gives_root_up
        elif command == "shell id -u":
            return "0\n" if self.root else "2000\n"
        elif command == "shell cmd wifi list-networks":
            return SAVED_NETWORKS
        elif command == "shell cmd wifi connect-network AndroidWifi open":
            self.joined_anew += 1
            self.started_at = self.clock
        elif command == "shell cmd connectivity airplane-mode enable":
            self.airplane = True
        elif command == "shell cmd connectivity airplane-mode disable":
            self.flights += self.airplane
            self.airplane = False
        elif command == "shell settings get global airplane_mode_on":
            return "1\n" if self.airplane else "0\n"
        elif command == "shell getprop gsm.sim.state":
            return "NOT_READY\n" if self.airplane and self.sim_goes else "LOADED\n"
        elif command == "shell input keyevent 3":
            self.home_pressed = True
        elif command == "shell getprop sys.boot_completed":
            return "1\n" if self.boots and self.clock - self.started_at >= 35 else "\n"
        elif command == "shell dumpsys connectivity":
            attempt = len(self.starts) + self.joined_anew
            wifi = self.up(self.internet_from, attempt) and not self.cut(attempt)
            wifi = wifi and (self.wifi_after_airplane or not self.flights)
            behind = mobile_network(True) if self.up(self.sim_chosen_from, len(self.starts) + self.flights) else ""
            if self.no_network and not wifi:
                return connectivity(False, default="none")
            return connectivity(wifi or self.mobile_data, metered=self.mobile_data and not wifi, behind=behind)
        elif command == "shell cmd role get-role-holders android.app.role.HOME":
            return f"{HOME}\n"
        elif command == "shell dumpsys input":
            home = self.up(self.home_from, len(self.starts)) or (self.home_pressed and self.home_after_key)
            return input_state(LAUNCHER if home else self.in_front)
        elif command.startswith("shell pm list packages"):
            of_the_image = f"package:{HOME}\npackage:com.google.android.googlesdksetup\n"
            ours = "package:com.dewijones92.totum\npackage:com.dewijones92.totum.test\n"
            return of_the_image + ours * (not command.endswith(" -s"))
        elif command.startswith("shell am force-stop "):
            self.stopped.append(command.split()[-1])
        elif command == f"shell {emulator_ready.SIM_LOG}":
            said = ((self.sim_announced, announced), (self.sim_heard, heard))
            return BEFORE_THE_SIM + "".join(line(at) for at, line in said if at is not None and at <= self.clock)
        elif command == "logcat -d":
            return "what the emulator logged\n"
        return ""

    def is_running(self) -> bool:
        return self.running

    def start(self, avd: str) -> None:
        self.starts.append(avd)
        self.running = True
        self.started_at = self.clock

    def now(self) -> float:
        return self.clock

    def sleep(self, seconds: float) -> None:
        self.clock += seconds


class EmulatorReadyTest(unittest.TestCase):

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = pathlib.Path(folder.name)
        self.logs = self.folder / "ci-logs"
        for patch in (
            mock.patch.object(emulator_ready, "OUT", self.logs),
            mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": str(self.folder / "summary.md")}),
        ):
            patch.start()
            self.addCleanup(patch.stop)

    def run_on(self, machine: FakeMachine) -> tuple[int, str, str]:
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = emulator_ready.main(machine)
        summary = self.folder / "summary.md"
        return code, out.getvalue(), summary.read_text(encoding="utf-8") if summary.exists() else ""

    def test_a_good_emulator_is_waited_for_no_longer_than_it_needs_and_nothing_is_reported(self):
        machine = FakeMachine(internet_from=(5,), home_from=(3,))
        code, out, summary = self.run_on(machine)
        self.assertEqual(0, code)
        self.assertEqual(5, machine.clock)
        self.assertEqual([], machine.starts)
        self.assertFalse(machine.home_pressed)
        self.assertNotIn("::warning", out)
        self.assertEqual("", summary)

    def test_one_line_says_how_long_each_part_took(self):
        _, out, _ = self.run_on(FakeMachine(internet_from=(5,), home_from=(8,)))
        self.assertIn(
            "ready after 8.0 s (setting up 0.0 s, internet over Wi-Fi 5.0 s, mobile data 0.0 s, home screen 3.0 s, "
            "keeping the log 0.0 s), "
            "0 repair(s)", out,
        )
        for no_network, repair in ((True, "starting the emulator again 35.0 s"), (False, "joining Wi-Fi anew 0.0 s")):
            _, out, _ = self.run_on(FakeMachine(internet_from=(None, 40), no_network=no_network))
            after = 5 if no_network else 40
            self.assertIn(f"internet over Wi-Fi 60.0 s, {repair}, internet after that {after}.0 s, mobile data 0.0 s", out)
        _, out, _ = self.run_on(FakeMachine(home_from=(None,)))
        self.assertIn("not ready after 45.0 s", out)
        self.assertIn("home screen 20.0 s, pressing Home 0.0 s, home screen after Home 20.0 s", out)

    def test_the_emulator_is_set_up_and_the_log_of_its_start_is_kept_before_it_is_cleared(self):
        machine = FakeMachine()
        self.run_on(machine)
        self.assertEqual([f"shell {command}" for command in emulator_ready.SETUP], machine.commands[:len(emulator_ready.SETUP)])
        self.assertEqual(["logcat -d", "logcat -c"], machine.commands[-2:])
        self.assertEqual("what the emulator logged\n", (self.logs / "logcat-start.txt").read_text())

    def test_no_network_at_all_starts_the_emulator_again_once_and_that_is_counted(self):
        machine = FakeMachine(internet_from=(None, 5), no_network=True)
        code, out, summary = self.run_on(machine)
        self.assertEqual(0, code)
        self.assertEqual(["test"], machine.starts)
        self.assertEqual(0, machine.joined_anew)
        self.assertIn("::warning title=Emulator repaired::no working internet: it has no network at all", out)
        self.assertIn("cured by starting the emulator again", summary)
        self.assertTrue((self.logs / "logcat-start-before-repair.txt").exists())
        setups = machine.commands.count("shell svc power stayon true")
        self.assertEqual(2, setups, "a newly started emulator needs setting up too")

    def test_wifi_that_is_gone_for_a_moment_right_after_it_worked_is_waited_for_and_not_repaired(self):
        for instead in ({"no_network": True}, {"mobile_data": True}):
            with self.subTest(instead):
                machine = FakeMachine(internet_from=(5,), wifi_cut_for=4, **instead)
                code, out, summary = self.run_on(machine)
                self.assertEqual((0, [], 0), (code, machine.starts, machine.joined_anew))
                self.assertIn("internet over Wi-Fi 9.0 s", out)
                self.assertNotIn("::warning", out)
                self.assertEqual("", summary)

    def test_wifi_that_worked_once_and_stays_gone_is_repaired_once_after_the_same_minute_or_stops_the_job(self):
        machine = FakeMachine(internet_from=(5, 5), wifi_cut_for=999, mobile_data=True)
        code, out, summary = self.run_on(machine)
        self.assertEqual((0, [], 1), (code, machine.starts, machine.joined_anew))
        self.assertIn("internet over Wi-Fi 60.0 s, joining Wi-Fi anew", out)
        self.assertIn("cured by joining Wi-Fi anew", summary)
        machine = FakeMachine(internet_from=(5, None), wifi_cut_for=999, no_network=True)
        code, out, _ = self.run_on(machine)
        self.assertEqual((1, ["test"]), (code, machine.starts))
        self.assertIn("internet over Wi-Fi 60.0 s, starting the emulator again", out)
        self.assertIn("no network at all, also after starting the emulator again", out)

    def test_joined_wifi_without_internet_is_joined_anew_too_when_there_is_no_mobile_data(self):
        machine = FakeMachine(internet_from=(None, 5))
        code, out, _ = self.run_on(machine)
        self.assertEqual((0, [], 1), (code, machine.starts, machine.joined_anew), "a restart would not make it forget")
        self.assertIn("::warning title=Emulator repaired::no working internet: Android's own check", out)

    def test_mobile_data_standing_in_for_broken_wifi_has_wifi_forgotten_and_joined_anew_once(self):
        machine = FakeMachine(internet_from=(None, 5), mobile_data=True)
        code, out, summary = self.run_on(machine)
        self.assertEqual((0, [], 1), (code, machine.starts, machine.joined_anew))
        self.assertIn("::warning title=Emulator repaired::no working Wi-Fi", out)
        self.assertIn("cured by joining Wi-Fi anew", summary)
        steps = ("root", "shell setprop ctl.stop dhcpclient_wifi", "unroot", f"{FORGET} 0",
                 "shell cmd wifi connect-network AndroidWifi open")
        self.assertEqual(list(steps), [command for command in machine.commands if command in steps])
        self.assertEqual(1, sum(command.startswith(FORGET) for command in machine.commands), "only the emulator's own")
        self.assertFalse(machine.root)

    def test_wifi_that_stays_broken_after_joining_anew_stops_the_job(self):
        machine = FakeMachine(internet_from=(None,), mobile_data=True)
        code, out, summary = self.run_on(machine)
        self.assertEqual((1, [], 1), (code, machine.starts, machine.joined_anew))
        self.assertIn("::error title=The emulator is at fault, not this change::no working Wi-Fi", out)
        self.assertIn("also after joining Wi-Fi anew", summary)

    def test_mobile_data_that_android_never_connected_is_cured_once_with_airplane_mode_and_that_is_counted(self):
        machine = FakeMachine(sim_chosen_from=(None, 5))
        code, out, summary = self.run_on(machine)
        self.assertEqual((0, 1, [], 0), (code, machine.flights, machine.starts, machine.joined_anew))
        self.assertIn("mobile data 60.0 s, switching airplane mode on and off 0.0 s", out)
        self.assertIn("::warning title=Emulator repaired::no mobile data: Android never connected it, cured by", out)
        self.assertIn("cured by switching airplane mode on and off", summary)
        self.assertFalse(machine.airplane)
        self.assertTrue((self.logs / "radio-log-before-airplane-mode.txt").exists(), "only this log says what went wrong")

    def test_mobile_data_that_comes_by_itself_is_only_waited_for(self):
        machine = FakeMachine(sim_chosen_from=(25,))
        code, out, _ = self.run_on(machine)
        self.assertEqual((0, 0, 25), (code, machine.flights, machine.clock))
        self.assertIn("internet over Wi-Fi 5.0 s, mobile data 20.0 s", out)
        self.assertNotIn("::warning", out)

    def test_mobile_data_that_the_log_says_will_not_come_is_not_waited_for_any_longer(self):
        machine = FakeMachine(sim_chosen_from=(None, 5), sim_announced=8)
        code, out, summary = self.run_on(machine)
        self.assertEqual((0, 1), (code, machine.flights))
        self.assertIn("internet over Wi-Fi 5.0 s, mobile data 13.0 s, switching airplane mode", out)
        self.assertIn("mobile data is missing; the SIM: its settings were announced and not heard", out)
        self.assertIn("after 13 s, no mobile data: Android never connected it; switching airplane mode", out)
        self.assertIn("cured by switching airplane mode on and off", summary)

    def test_a_slow_start_whose_sim_was_heard_or_not_announced_yet_is_given_the_whole_minute(self):
        for sim, said in (
            ({"sim_announced": 8, "sim_heard": 17}, "announced and heard after 9.0 s"),
            ({"sim_announced": 45, "sim_heard": 47}, "announced and heard after 2.0 s"),
            ({}, "no announcement of its settings in the log"),
        ):
            with self.subTest(said):
                machine = FakeMachine(sim_chosen_from=(60,), **sim)
                code, out, _ = self.run_on(machine)
                self.assertEqual((0, 0, 60), (code, machine.flights, machine.clock))
                self.assertIn("mobile data is there; the SIM: ", out)
                self.assertIn(said, out)
                self.assertNotIn("::warning", out)

    def test_the_log_of_the_sim_is_read_as_android_writes_it(self):
        read = emulator_ready.read_announcement
        self.assertEqual((False, None), read(BEFORE_THE_SIM), "settings for no SIM are not a SIM's")
        self.assertEqual((False, None), read(""), "an answer adb lost says nothing")
        self.assertEqual((True, None), read(BEFORE_THE_SIM + announced(20)))
        log = BEFORE_THE_SIM + announced(20) + heard(22.5) + announced(24) + announced(25)
        self.assertEqual((True, 2.5), read(log), "a repeat that is not passed on is no fault")
        midnight = announced(20).replace("12:48:20.000", "23:59:59.000") + heard(20).replace("12:48:20.000", "00:00:01.000")
        self.assertEqual((True, 2.0), read(midnight))

    def test_mobile_data_that_stays_away_stops_the_job_and_so_does_wifi_that_airplane_mode_cost(self):
        for machine, still in (
            (FakeMachine(sim_chosen_from=(None,)), "no mobile data: Android never connected it"),
            (FakeMachine(sim_chosen_from=(None, 5), wifi_after_airplane=False), "no working internet: "),
        ):
            with self.subTest(still):
                code, out, summary = self.run_on(machine)
                self.assertEqual((1, 1), (code, machine.flights), "it is repaired once, not until it works")
                self.assertIn(f"::error title=The emulator is at fault, not this change::{still}", out)
                self.assertIn("also after switching airplane mode on and off", summary)

    def test_an_airplane_mode_command_that_adb_lost_is_sent_again(self):
        lost = [f"shell cmd connectivity airplane-mode {command}" for command in ("enable", "disable")]
        machine = FakeMachine(sim_chosen_from=(None, 5), lost=lost)
        code, _, _ = self.run_on(machine)
        self.assertEqual((0, 1, False), (code, machine.flights, machine.airplane))

    def test_airplane_mode_is_never_left_on_and_never_touched_on_another_emulator_than_ci_s_own(self):
        machine = FakeMachine(sim_chosen_from=(None, 5), sim_goes=False)
        code, out, _ = self.run_on(machine)
        self.assertEqual((1, False), (code, machine.airplane))
        self.assertIn("the SIM was still there", out)
        machine = FakeMachine(sim_chosen_from=(None, 5), answers={"emu avd name": "totum-api35"})
        code, out, _ = self.run_on(machine)
        self.assertEqual(1, code)
        self.assertIn("its airplane mode was left alone", out)
        self.assertFalse([command for command in machine.commands if "airplane-mode" in command])

    def test_the_saved_wifi_of_any_emulator_but_ci_s_own_is_left_alone(self):
        for avd in ("totum-api35", ""):
            with self.subTest(avd):
                machine = FakeMachine(internet_from=(None,), mobile_data=True, answers={"emu avd name": avd})
                code, out, _ = self.run_on(machine)
                self.assertEqual(1, code)
                self.assertIn("its saved Wi-Fi was left alone", out)
                self.assertEqual(0, machine.joined_anew)
                self.assertFalse([c for c in machine.commands if c in ("root", "emu kill") or c.startswith(FORGET)])

    def test_the_tests_never_run_with_root_and_do_without_it_when_it_is_refused(self):
        machine = FakeMachine(internet_from=(None, 5), mobile_data=True, gives_root_up=False)
        code, out, _ = self.run_on(machine)
        self.assertEqual((1, 0), (code, machine.joined_anew))
        self.assertIn("adb still had root", out)
        machine = FakeMachine(internet_from=(None, 5), mobile_data=True, gives_root=False)
        code, out, _ = self.run_on(machine)
        self.assertEqual((0, 1), (code, machine.joined_anew))
        self.assertIn("dhcpclient_wifi was not stopped", out)

    def test_what_android_says_is_kept_before_and_after_a_repair_and_when_the_job_stops_and_not_otherwise(self):
        kept = {f"{name}.txt" for name in emulator_ready.STATE}
        before = {f"{name}-before-repair.txt" for name in emulator_ready.STATE}
        for machine, expected in (
            (FakeMachine(), set()),
            (FakeMachine(internet_from=(None, 5), mobile_data=True), kept | before),
            (FakeMachine(internet_from=(None,)), kept | before),
            (FakeMachine(sim_chosen_from=(None, 5)), kept | {n.replace("repair", "airplane-mode") for n in before}),
            (FakeMachine(home_from=(None,), home_after_key=True), kept | {n.replace("repair", "home") for n in before}),
        ):
            with self.subTest(expected):
                shutil.rmtree(self.logs, ignore_errors=True)
                self.run_on(machine)
                self.assertEqual(expected, {file.name for file in self.logs.iterdir() if "logcat" not in file.name})

    def test_internet_that_stays_away_stops_the_job_and_says_the_change_is_not_at_fault(self):
        machine = FakeMachine(internet_from=(None, None), no_network=True)
        code, out, _ = self.run_on(machine)
        self.assertEqual((1, ["test"]), (code, machine.starts), "it is repaired once, not until it works")
        self.assertIn("no network at all, also after starting the emulator again", out)
        machine = FakeMachine(internet_from=(None, None))
        code, out, summary = self.run_on(machine)
        self.assertEqual((1, [], 1), (code, machine.starts, machine.joined_anew))
        self.assertIn("::error title=The emulator is at fault, not this change::no working internet: Android's own check", out)
        self.assertIn("could not reach it over network 100", summary)
        self.assertIn("run this job again", summary)
        self.assertNotIn("Emulator repaired", summary)

    def test_a_window_in_front_of_the_home_screen_is_sent_away_with_home(self):
        machine = FakeMachine(home_from=(None,), home_after_key=True)
        code, out, summary = self.run_on(machine)
        self.assertEqual(0, code)
        self.assertEqual([], machine.starts)
        self.assertEqual(1, machine.commands.count("shell input keyevent 3"))
        self.assertIn("::warning title=Emulator repaired::", out)
        self.assertIn("com.android.settings.FallbackHome", summary)

    def test_an_app_of_the_emulator_s_own_that_does_not_respond_is_stopped_before_home_and_named(self):
        machine = FakeMachine(home_from=(None,), home_after_key=True, in_front=STUCK)
        code, out, summary = self.run_on(machine)
        self.assertEqual((0, ["com.google.android.googlesdksetup"]), (code, machine.stopped))
        steps = ("shell am force-stop com.google.android.googlesdksetup", "shell input keyevent 3")
        self.assertEqual(list(steps), [command for command in machine.commands if command in steps])
        self.assertIn("::warning title=Emulator repaired::", out)
        self.assertIn("cured by stopping com.google.android.googlesdksetup and pressing Home", summary)

    def test_a_lost_answer_does_not_make_the_emulator_s_own_app_a_foreign_one(self):
        lost = ["shell pm list packages -s"]
        machine = FakeMachine(home_from=(None,), home_after_key=True, in_front=STUCK, lost=lost)
        code, _, _ = self.run_on(machine)
        self.assertEqual((0, ["com.google.android.googlesdksetup"]), (code, machine.stopped))

    def test_a_process_of_the_image_with_a_name_that_is_no_app_s_only_has_home_pressed(self):
        window = "981f656 Application Not Responding: android.process.acore"
        for clears, expected in ((True, 0), (False, 1)):
            with self.subTest(clears):
                machine = FakeMachine(home_from=(None,), home_after_key=clears, in_front=window)
                code, out, _ = self.run_on(machine)
                self.assertEqual((expected, [], True), (code, machine.stopped, machine.home_pressed))
                self.assertNotIn("not the emulator's own", out)

    def test_our_own_app_not_responding_is_never_closed_and_stops_the_job_by_name(self):
        for package in ("com.dewijones92.totum", "com.dewijones92.totum.test"):
            with self.subTest(package):
                window = f"981f656 Application Not Responding: {package}"
                machine = FakeMachine(home_from=(None,), home_after_key=True, in_front=window)
                code, out, _ = self.run_on(machine)
                self.assertEqual((1, [], False), (code, machine.stopped, machine.home_pressed))
                self.assertIn("::error title=An app that is not the emulator's own does not respond::", out)
                self.assertIn(f"{package} is not one of the emulator's own apps", out)
                self.assertNotIn("Nothing in the change caused this", out)

    def test_a_window_that_stays_in_front_stops_the_job_and_is_named(self):
        machine = FakeMachine(home_from=(None,))
        code, out, summary = self.run_on(machine)
        self.assertEqual(1, code)
        self.assertEqual(1, machine.commands.count("shell input keyevent 3"))
        self.assertIn("com.android.settings.FallbackHome has the focus, also after pressing Home", out)
        self.assertIn("The emulator is at fault, not this change", summary)
        self.assertTrue((self.logs / "logcat-start.txt").exists())

    def test_an_emulator_that_does_not_stop_or_does_not_start_again_stops_the_job(self):
        for machine, reason in (
            (FakeMachine(internet_from=(None,), no_network=True, stops=False), "had not stopped"),
            (FakeMachine(internet_from=(None,), no_network=True, boots=False), "had not finished starting"),
        ):
            with self.subTest(reason):
                code, out, _ = self.run_on(machine)
                self.assertEqual(1, code)
                self.assertIn(reason, out)

    def test_only_a_network_android_reached_the_internet_over_counts(self):
        check = emulator_ready.check_internet
        self.assertIsNone(check(connectivity(True)))
        none = connectivity(True, default="none")
        mobile = connectivity(True, metered=True)
        for answer, what in ((connectivity(False), "could not reach"), (none, "no network"), (mobile, "mobile data")):
            self.assertIn(what, check(answer).what)
            self.assertFalse(check(answer).unread)

    def test_only_mobile_data_that_reached_the_internet_counts_and_not_an_app_asking_for_it(self):
        check = emulator_ready.check_mobile_data
        self.assertIsNone(check(connectivity(True, behind=mobile_network(True))))
        for behind, what in (("", "never connected"), (mobile_network(False), "could not reach the internet")):
            wrong = check(connectivity(True, behind=behind))
            self.assertIn(what, wrong.what)
            self.assertFalse(wrong.unread)

    def test_no_focused_window_is_a_problem_and_a_mere_request_for_focus_is_not_one(self):
        check = emulator_ready.check_focus
        self.assertIsNone(check(HOME, input_state(LAUNCHER)))
        for window, named in ((None, "no window has the focus"), (SETTINGS, "FallbackHome has the focus")):
            self.assertIn(named, check(HOME, input_state(window)).what)
            self.assertFalse(check(HOME, input_state(window)).unread)

    def test_an_answer_in_another_form_is_not_read_as_a_broken_emulator(self):
        other_name = connectivity(True).replace(" nc{", " caps{")
        for answer in ("", "Default network is 100", connectivity(True, default="101"), other_name):
            self.assertTrue(emulator_ready.check_internet(answer).unread, answer)
        for answer in ("", MOBILE_REQUEST, other_name):
            self.assertTrue(emulator_ready.check_mobile_data(answer).unread, answer)
        for home, answer in (("", input_state(LAUNCHER)), (HOME, ""), (HOME, "FocusedWindow: launcher")):
            self.assertTrue(emulator_ready.check_focus(home, answer).unread, answer)

    def test_when_android_s_answers_cannot_be_read_the_tests_run_with_a_warning_and_no_repair(self):
        machine = FakeMachine(answers={"shell dumpsys connectivity": "in another form", "shell dumpsys input": "also"})
        code, out, summary = self.run_on(machine)
        self.assertEqual(0, code)
        self.assertEqual([], machine.starts)
        self.assertFalse(machine.home_pressed)
        self.assertEqual(0, machine.flights)
        self.assertEqual(3, out.count("::warning title=Emulator not checked::could not read"))
        self.assertNotIn("::error", out)
        self.assertIn("Emulator not checked", summary)
        self.assertEqual("in another form", (self.logs / "dumpsys-connectivity.txt").read_text())

    def test_an_adb_command_that_failed_is_no_answer_and_its_reason_is_kept(self):
        adb = self.folder / "adb"
        adb.write_text("#!/bin/sh\necho half an answer\necho 'error: device offline' >&2\nexit 1\n", encoding="utf-8")
        adb.chmod(0o755)
        with mock.patch.dict(os.environ, {"PATH": f"{self.folder}:{os.environ['PATH']}"}):
            self.assertEqual("", emulator_ready.Machine().adb("shell", "dumpsys", "input"))
        self.assertIn("adb shell dumpsys input: 1 error: device offline", (self.logs / "adb-errors.txt").read_text())

    def test_the_workflows_start_the_emulator_with_the_options_it_is_started_again_with(self):
        for name in ("ci.yml", "exsurge.yml"):
            with self.subTest(name):
                workflow = (HERE.parents[1] / ".github/workflows" / name).read_text(encoding="utf-8")
                self.assertEqual(1, len(re.findall(r"^      EMULATOR_OPTIONS: -", workflow, re.MULTILINE)))
                self.assertIn("emulator-options: ${{ env.EMULATOR_OPTIONS }}", workflow)
                self.assertIn("            tools/ci/emulator-ready.py\n", workflow)


if __name__ == "__main__":
    unittest.main()
