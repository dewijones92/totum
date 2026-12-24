#!/usr/bin/env python3
"""emulator-ready.py against a stand-in emulator: a broken one is repaired once, or stops the job."""
import contextlib
import importlib.util
import io
import os
import pathlib
import re
import tempfile
import unittest
from unittest import mock

HERE = pathlib.Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("emulator_ready", HERE / "emulator-ready.py")
emulator_ready = importlib.util.module_from_spec(spec)
spec.loader.exec_module(emulator_ready)

HOME = "com.google.android.apps.nexuslauncher"
LAUNCHER = f"5a7b3a9 {HOME}/{HOME}.NexusLauncherActivity"
SETTINGS = "1c0ffee com.android.settings/com.android.settings.FallbackHome"

SCORE = "Score(Policies : TRANSPORT_PRIMARY&EVER_VALIDATED&IS_VALIDATED)"


def connectivity(validated: bool, default="100", score=SCORE, metered=False) -> str:
    capabilities = "&".join(
        ["INTERNET", "NOT_RESTRICTED", "TRUSTED"] + ["NOT_METERED"] * (not metered) + ["VALIDATED"] * validated + ["NOT_ROAMING"],
    )
    return (
        f"Active default network: {default}\n\nCurrent Networks:\n"
        f"  NetworkAgentInfo{{network{{100}}  handle{{432902426637}}  ni{{WIFI CONNECTED extra: }} {score} "
        f"lp{{{{InterfaceName: wlan0 LinkAddresses: [ 10.0.2.16/24 ]}}}}  nc{{[ Transports: WIFI Capabilities: {capabilities}]}}}}\n"
    )


def input_state(window: str | None) -> str:
    focused = f"FocusedWindows:\n    displayId=0, name='{window}'" if window else "FocusedWindows: <none>"
    return f"Input Dispatcher State:\n  {focused}\n  FocusRequests:\n    displayId=0, name='{SETTINGS}' result='OK'\n"


class FakeMachine:
    """`internet_from` and `home_from` are the seconds after a start at which each is fine, or None for never.

    One entry for each start of the emulator. `home_after_key` is whether pressing Home brings the home screen back.
    """

    def __init__(
        self, internet_from=(5,), home_from=(3,), home_after_key=False, boots=True, stops=True, answers=None,
        mobile_data=False,
    ):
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

    def up(self, times) -> bool:
        ready = times[min(len(self.starts), len(times) - 1)]
        return ready is not None and self.clock - self.started_at >= ready

    def adb(self, *arguments: str) -> str:
        command = " ".join(arguments)
        self.commands.append(command)
        if command in self.answers:
            return self.answers[command]
        if command == "emu avd name":
            return "test\nOK\n"
        if command == "emu kill":
            self.running = not self.stops
        elif command == "shell input keyevent 3":
            self.home_pressed = True
        elif command == "shell getprop sys.boot_completed":
            return "1\n" if self.boots and self.clock - self.started_at >= 35 else "\n"
        elif command == "shell dumpsys connectivity":
            wifi = self.up(self.internet_from)
            return connectivity(wifi or self.mobile_data, metered=self.mobile_data and not wifi)
        elif command == "shell cmd role get-role-holders android.app.role.HOME":
            return f"{HOME}\n"
        elif command == "shell dumpsys input":
            home = self.up(self.home_from) or (self.home_pressed and self.home_after_key)
            return input_state(LAUNCHER if home else SETTINGS)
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
            "ready after 8.0 s (setting up 0.0 s, internet over Wi-Fi 5.0 s, home screen 3.0 s, keeping the log 0.0 s), "
            "0 repair(s)", out,
        )
        _, out, _ = self.run_on(FakeMachine(internet_from=(None, 40)))
        self.assertIn("internet over Wi-Fi 60.0 s, starting again 35.0 s, internet after that 5.0 s, home screen 0.0 s", out)
        _, out, _ = self.run_on(FakeMachine(home_from=(None,)))
        self.assertIn("not ready after 45.0 s", out)
        self.assertIn("home screen 20.0 s, home screen after Home 20.0 s", out)

    def test_the_emulator_is_set_up_and_the_log_of_its_start_is_kept_before_it_is_cleared(self):
        machine = FakeMachine()
        self.run_on(machine)
        self.assertEqual([f"shell {command}" for command in emulator_ready.SETUP], machine.commands[:len(emulator_ready.SETUP)])
        self.assertEqual(["logcat -d", "logcat -c"], machine.commands[-2:])
        self.assertEqual("what the emulator logged\n", (self.logs / "logcat-start.txt").read_text())

    def test_no_internet_starts_the_emulator_again_once_and_that_is_counted(self):
        machine = FakeMachine(internet_from=(None, 5))
        code, out, summary = self.run_on(machine)
        self.assertEqual(0, code)
        self.assertEqual(["test"], machine.starts)
        self.assertIn("::warning title=Emulator repaired::no working internet: Android's own check", out)
        self.assertIn("so it was started again", summary)
        self.assertTrue((self.logs / "logcat-start-before-repair.txt").exists())
        setups = machine.commands.count("shell svc power stayon true")
        self.assertEqual(2, setups, "a newly started emulator needs setting up too")

    def test_mobile_data_standing_in_for_broken_wifi_is_repaired_too_and_stops_the_job_when_it_stays(self):
        machine = FakeMachine(internet_from=(None, 5), mobile_data=True)
        code, out, _ = self.run_on(machine)
        self.assertEqual((0, ["test"]), (code, machine.starts))
        self.assertIn("::warning title=Emulator repaired::no working Wi-Fi", out)
        machine = FakeMachine(internet_from=(None,), mobile_data=True)
        code, out, _ = self.run_on(machine)
        self.assertEqual((1, ["test"]), (code, machine.starts))
        self.assertIn("::error title=The emulator is at fault, not this change::no working Wi-Fi", out)

    def test_internet_that_stays_away_stops_the_job_and_says_the_change_is_not_at_fault(self):
        machine = FakeMachine(internet_from=(None, None))
        code, out, summary = self.run_on(machine)
        self.assertEqual(1, code)
        self.assertEqual(["test"], machine.starts, "it is repaired once, not until it works")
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
            (FakeMachine(internet_from=(None,), stops=False), "had not stopped"),
            (FakeMachine(internet_from=(None,), boots=False), "had not finished starting"),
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
        for home, answer in (("", input_state(LAUNCHER)), (HOME, ""), (HOME, "FocusedWindow: launcher")):
            self.assertTrue(emulator_ready.check_focus(home, answer).unread, answer)

    def test_when_android_s_answers_cannot_be_read_the_tests_run_with_a_warning_and_no_repair(self):
        machine = FakeMachine(answers={"shell dumpsys connectivity": "in another form", "shell dumpsys input": "also"})
        code, out, summary = self.run_on(machine)
        self.assertEqual(0, code)
        self.assertEqual([], machine.starts)
        self.assertFalse(machine.home_pressed)
        self.assertEqual(2, out.count("::warning title=Emulator not checked::could not read"))
        self.assertNotIn("::error", out)
        self.assertIn("Emulator not checked", summary)
        self.assertEqual("in another form", (self.logs / "dumpsys-connectivity.txt").read_text())

    def test_the_workflows_start_the_emulator_with_the_options_it_is_started_again_with(self):
        for name in ("ci.yml", "exsurge.yml"):
            with self.subTest(name):
                workflow = (HERE.parents[1] / ".github/workflows" / name).read_text(encoding="utf-8")
                self.assertEqual(1, len(re.findall(r"^      EMULATOR_OPTIONS: -", workflow, re.MULTILINE)))
                self.assertIn("emulator-options: ${{ env.EMULATOR_OPTIONS }}", workflow)
                self.assertIn("            tools/ci/emulator-ready.py\n", workflow)


if __name__ == "__main__":
    unittest.main()
