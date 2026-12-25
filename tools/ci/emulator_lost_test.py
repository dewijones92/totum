#!/usr/bin/env python3
"""emulator-lost.py against a stand-in emulator: a lost one is named, an ordinary failure is left as it is."""
import contextlib
import importlib.util
import io
import os
import pathlib
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

HERE = pathlib.Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("emulator_lost", HERE / "emulator-lost.py")
emulator_lost = importlib.util.module_from_spec(spec)
spec.loader.exec_module(emulator_lost)

BOOT = "11111111-aaaa-4bbb-8ccc-222222222222"
OTHER_BOOT = "33333333-dddd-4eee-8fff-444444444444"
RESULT = "app/build/outputs/androidTest-results/connected/debug/TEST-test(AVD) - 15.xml"

PASSED = '<testcase name="fine" classname="com.dewijones92.totum.SomeTest" time="0.5"/>'
ORDINARY = (
    '<testcase name="broken" classname="com.dewijones92.totum.SomeTest" time="0.5">'
    "<failure>java.lang.AssertionError: expected 1 but was 2</failure></testcase>"
)
# As Gradle wrote them in run 51732581484.
RUNNING = (
    '<testcase name="aLogcatTail" classname="com.dewijones92.totum.diagnostics.DiagnosticsContentTest" time="0.141">'
    "<failure>Test failed with status -1</failure></testcase>"
)
STOPPED = (
    '<testcase name="testRunFailed" classname="android-test" time="0.000">'
    "<failure>Test run failed to complete. Expected 440 tests, received 21</failure></testcase>"
)
CRASHED = (
    '<testcase name="testRunFailed" classname="android-test" time="0.000">'
    "<failure>Test run failed to complete. Instrumentation run failed due to Process crashed.</failure></testcase>"
)


class FakeMachine:
    """An emulator adb reaches from `back_at` seconds on, or never when None. With `hangs`, adb gives no answer at all and
    takes as long over it as it is let."""

    def __init__(self, back_at=0.0, boot=BOOT, system="551", service="345", hangs=False):
        self.back_at, self.boot, self.system, self.service, self.hangs = back_at, boot, system, service, hangs
        self.time = 0.0
        self.asked = []

    def adb(self, *arguments, seconds):
        self.asked.append(" ".join(arguments))
        self.time += seconds if self.hangs else 0.1
        if self.hangs or self.back_at is None or self.time < self.back_at:
            return ""
        return {
            "get-state": "device\n",
            "shell cat /proc/sys/kernel/random/boot_id": f"{self.boot}\n",
            "shell pidof system_server": f"{self.system}\n",
            "shell pidof adbd": f"{self.service}\n",
            "logcat -b all -t 60000": "the device log\n",
        }.get(" ".join(arguments), "something\n")

    def save(self, path, *arguments, seconds):
        path.write_text(self.adb(*arguments, seconds=seconds), encoding="utf-8")

    def host(self, *command, seconds):
        self.time += seconds if self.hangs else 0
        return f"answer of {command[0]}\n"

    def adb_log(self):
        return "transport is offline\n"

    def now(self):
        return self.time

    def sleep(self, seconds):
        self.time += seconds


class LostTest(unittest.TestCase):

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.addCleanup(os.chdir, os.getcwd())
        os.chdir(folder.name)
        self.summary = pathlib.Path("summary.md").resolve()

    def results(self, *cases):
        path = pathlib.Path(RESULT)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(f"<testsuites><testsuite name='all'>{''.join(cases)}</testsuite></testsuites>", encoding="utf-8")

    def run_it(self, machine, what="after"):
        said = io.StringIO()
        with mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": str(self.summary)}), contextlib.redirect_stdout(said):
            self.assertEqual(0, emulator_lost.main([what], machine))
        return said.getvalue()

    def before(self):
        self.run_it(FakeMachine(), "before")

    def summarised(self):
        return self.summary.read_text(encoding="utf-8") if self.summary.exists() else ""

    def kept(self, name):
        return (emulator_lost.OUT / name).read_text(encoding="utf-8")

    def errors(self, said):
        return [line for line in said.splitlines() if line.startswith("::")]

    def test_a_lost_emulator_is_named_with_the_test_that_was_running(self):
        self.before()
        self.results(PASSED, RUNNING, STOPPED)
        said = self.run_it(FakeMachine(back_at=3, service="9120"))
        self.assertEqual(
            ["::error title=adb lost the emulator::adb lost the emulator while DiagnosticsContentTest.aLogcatTail was running. "
             "21 of 440 tests had finished. It came back after 3 s. Restarted: adb's service. Not restarted: "
             "Android's kernel, system_server. This does not say whether the change or the machine did it: "
             "see build/ci-logs/emulator-lost in the reports."],
            self.errors(said),
        )
        self.assertIn("🔌 **adb lost the emulator** while DiagnosticsContentTest.aLogcatTail was running", self.summarised())
        self.assertEqual("the device log\n", self.kept("logcat.txt"))
        self.assertEqual("transport is offline\n", self.kept("adb-server.txt"))
        self.assertIn("== memory\nanswer of cat", self.kept("host.txt"))

    def test_when_the_running_test_is_not_known_it_says_so(self):
        self.before()
        for cases in ((PASSED, STOPPED), (PASSED,), ()):
            with self.subTest(cases=len(cases)):
                self.results(*cases)
                said, = self.errors(self.run_it(FakeMachine(back_at=None)))
                self.assertIn("::adb lost the emulator, and which test was running is not known.", said)
                self.assertIn("It did not come back in the time it was given.", said)
                self.assertIn("Not known: Android's kernel, system_server, adb's service.", said)

    def test_an_ordinary_failure_before_the_cut_does_not_get_the_blame(self):
        self.before()
        self.results(ORDINARY, RUNNING, STOPPED)
        self.assertIn("while DiagnosticsContentTest.aLogcatTail was", self.run_it(FakeMachine(back_at=2)))
        self.results(ORDINARY, STOPPED)
        self.assertIn("which test was running is not known", self.run_it(FakeMachine(back_at=2)))

    def test_an_ordinary_failure_gets_no_message_no_wait_and_no_files(self):
        self.before()
        for cases in ((PASSED, ORDINARY), (ORDINARY, CRASHED), ()):
            with self.subTest(cases=cases):
                self.results(*cases)
                machine = FakeMachine()
                said = self.run_it(machine)
                self.assertEqual([], self.errors(said))
                self.assertIn("this failure is not a lost one", said)
                self.assertEqual("", self.summarised())
                self.assertFalse(emulator_lost.OUT.exists())
                self.assertLess(machine.time, 1)

    def test_what_happened_is_read_from_the_emulator_and_not_guessed(self):
        self.before()
        self.results(RUNNING, STOPPED)
        for machine, expected in (
            (FakeMachine(boot=OTHER_BOOT, service="9120"), "It was back when Gradle had ended. Restarted: all of Android."),
            (FakeMachine(service="9120"), "It was back when Gradle had ended. Restarted: adb's service. Not restarted: A"),
            (FakeMachine(system="7001", service="9120"),
             "Restarted: system_server, adb's service. Not restarted: Android's kernel."),
            (FakeMachine(back_at=2), "Not restarted: Android's kernel, system_server, adb's service."),
        ):
            with self.subTest(expected=expected):
                self.assertIn(expected, self.errors(self.run_it(machine))[0])

    def test_a_run_cut_short_on_an_emulator_adb_never_let_go_of_keeps_the_logs_and_accuses_nobody(self):
        self.before()
        self.results(RUNNING, STOPPED)
        said = self.run_it(FakeMachine())
        self.assertEqual([], self.errors(said))
        self.assertIn("the run stopped after 21 of 440 tests, and adb has the emulator", said)
        self.assertEqual("the device log\n", self.kept("logcat.txt"))

    def test_an_android_that_restarted_all_but_its_kernel_is_not_said_to_have_stayed(self):
        self.before()
        self.results(RUNNING, STOPPED)
        said = self.run_it(FakeMachine(system="7001"))
        self.assertIn("Restarted: system_server. Not restarted: Android's kernel, adb's service.", said)

    def test_without_the_look_before_the_tests_only_what_is_seen_now_counts(self):
        self.results(RUNNING, STOPPED)
        self.assertEqual([], self.errors(self.run_it(FakeMachine(service="9120"))))
        said, = self.errors(self.run_it(FakeMachine(back_at=2)))
        self.assertIn("Not known: Android's kernel, system_server, adb's service.", said)

    def test_an_adb_that_hangs_is_left_within_the_limit_and_the_loss_is_still_said(self):
        self.before()
        self.results(RUNNING, STOPPED)
        machine = FakeMachine(hangs=True)
        said, = self.errors(self.run_it(machine))
        self.assertIn("while DiagnosticsContentTest.aLogcatTail was running", said)
        self.assertLessEqual(machine.time, 60)

    def test_of_a_very_long_log_the_end_is_kept(self):
        self.before()
        self.results(RUNNING, STOPPED)
        with mock.patch.object(emulator_lost, "LOG_BYTES", 4):
            self.run_it(FakeMachine(back_at=2))
        self.assertEqual("log\n", self.kept("logcat.txt"))

    def test_only_the_newest_lines_are_asked_for_because_a_whole_log_that_is_cut_off_loses_its_end(self):
        self.before()
        self.results(RUNNING, STOPPED)
        machine = FakeMachine(back_at=2)
        self.run_it(machine)
        self.assertEqual(["logcat -b all -t 60000"], [asked for asked in machine.asked if asked.startswith("logcat")])

    def test_a_log_that_is_cut_off_part_way_keeps_what_had_arrived(self):
        self.before()
        self.results(RUNNING, STOPPED)
        adb = pathlib.Path("bin/adb")
        adb.parent.mkdir()
        path = f"{adb.parent.resolve()}{os.pathsep}{os.environ['PATH']}"
        for ending in ("exec sleep 30", "exit 1"):
            with self.subTest(ending=ending):
                adb.write_text(f"#!/bin/sh\necho the first half\n{ending}\n", encoding="utf-8")
                adb.chmod(0o755)
                machine = FakeMachine(back_at=2)
                machine.save = lambda file, *arguments, seconds: emulator_lost.Machine().save(file, *arguments, seconds=1)
                with mock.patch.dict(os.environ, {"PATH": path}):
                    self.run_it(machine)
                self.assertEqual("the first half\n", self.kept("logcat.txt"))

    def test_whatever_goes_wrong_in_it_is_one_line_and_no_failure(self):
        machine = FakeMachine()
        machine.adb = mock.Mock(side_effect=RuntimeError("no adb here"))
        self.assertIn("could not look: RuntimeError: no adb here", self.run_it(machine))

    def test_a_wrong_word_or_a_computer_that_is_not_ci_does_nothing(self):
        with contextlib.redirect_stderr(io.StringIO()) as said:
            self.assertEqual(0, emulator_lost.main(["then"], FakeMachine()))
        self.assertIn("usage", said.getvalue())
        done = subprocess.run(
            [sys.executable, HERE / "emulator-lost.py", "after"], env={**os.environ, "GITHUB_ACTIONS": ""},
            capture_output=True, text=True, check=False,
        )
        self.assertEqual((0, ""), (done.returncode, done.stdout))
        self.assertIn("GitHub Actions only", done.stderr)


if __name__ == "__main__":
    unittest.main()
