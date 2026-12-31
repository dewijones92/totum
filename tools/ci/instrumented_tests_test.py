#!/usr/bin/env python3
"""The instrumented tests' shards: what each one is told to run, and the count that no test dropped out."""
import contextlib
import importlib.util
import io
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import unittest

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[1]
spec = importlib.util.spec_from_file_location("instrumented_tests", HERE / "instrumented-tests.py")
instrumented_tests = importlib.util.module_from_spec(spec)
spec.loader.exec_module(instrumented_tests)

RUNNERS = {
    "com.dewijones92.totum.test/com.dewijones92.totum.TotumTestRunner": ["a.One#x", "a.One#a name with spaces"],
    "com.dewijones92.totum.small.test/androidx.test.runner.AndroidJUnitRunner": ["b.Two#z"],
}


def listing(tests, said=None):
    """What `am instrument -w -r -e log true` prints: each test once as it starts and once as it ends."""
    lines = []
    for number, test in enumerate(tests, start=1):
        name, method = test.split("#")
        for code in (1, 0):
            lines += [
                f"INSTRUMENTATION_STATUS: class={name}",
                f"INSTRUMENTATION_STATUS: current={number}",
                "INSTRUMENTATION_STATUS: id=AndroidJUnitRunner",
                f"INSTRUMENTATION_STATUS: numtests={len(tests) if said is None else said}",
                "INSTRUMENTATION_STATUS: stream=",
                f"{name}:",
                f"INSTRUMENTATION_STATUS: test={method}",
                f"INSTRUMENTATION_STATUS_CODE: {code}",
            ]
    return "\n".join([*lines, "INSTRUMENTATION_RESULT: stream=", f"OK ({len(tests)} tests)", "INSTRUMENTATION_CODE: -1", ""])


def results(tests):
    cases = "".join(
        f'<testcase name="{method}" classname="{name}" time="0.1"/>' for name, method in (test.split("#") for test in tests)
    )
    return f'<?xml version="1.0"?><testsuites><testsuite name="all" tests="{len(tests)}">{cases}</testsuite></testsuites>'


class ModulesTest(unittest.TestCase):

    def test_a_module_with_a_workflow_of_its_own_is_not_counted_here_and_every_other_one_is(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            for module in ("app", "tv", "browser", "brand-new", "core/browser", "core/playback"):
                folder = root / module / "src/androidTest/kotlin"
                folder.mkdir(parents=True)
                (folder / "ATest.kt").write_text("@Test\nfun works() = Unit\n", encoding="utf-8")
            found = [str(module.relative_to(root)) for module in instrumented_tests.modules_with_tests(root)]
        self.assertEqual(["app", "brand-new", "core/browser", "core/playback"], found)

    def test_the_workflow_named_for_each_module_left_out_runs_its_tests(self):
        for module, workflow in instrumented_tests.IN_THEIR_OWN_WORKFLOW.items():
            with self.subTest(module):
                lines = (ROOT / ".github/workflows" / workflow).read_text(encoding="utf-8").splitlines()
                task = re.compile(rf":{re.escape(module)}:connected\w*AndroidTest\b")
                runs = [line for line in lines if task.search(line) and not line.lstrip().startswith("#")]
                self.assertTrue(runs, f"{workflow} does not run the tests of {module}")


class CompareTest(unittest.TestCase):

    EVERY = ["a.One#x", "a.One#y", "b.Two#z"]

    def compare(self, shards, every=EVERY, before=None, attempts=(1, 1)):
        """`before` is what an earlier attempt of shard 1 left, and `attempts` the attempt each shard's reports are of."""
        with tempfile.TemporaryDirectory() as tmp:
            folder = pathlib.Path(tmp)
            logs = [folder / f"instrumented-reports-{number}-attempt-{attempt}/build/ci-logs"
                    for number, attempt in enumerate(attempts, start=1)]
            for log, tests in zip(logs, shards):
                instrumented_tests.write(log / "ran-tests.txt", tests)
            if before is not None:
                for name, tests in before.items():
                    instrumented_tests.write(folder / "instrumented-reports-1-attempt-1/build/ci-logs" / name, tests)
            if every is not None:
                instrumented_tests.write(logs[1] / "all-tests.txt", every)
            said = io.StringIO()
            with contextlib.redirect_stdout(said):
                return instrumented_tests.compare(folder), said.getvalue()

    def test_shards_that_add_up_pass(self):
        code, said = self.compare([["a.One#x", "b.Two#z"], ["a.One#y"]])
        self.assertEqual(0, code, said)
        self.assertIn("the runner lists 3 test(s); the 2 shard(s) ran 3", said)

    def test_a_test_in_no_shard_fails_and_is_named(self):
        code, said = self.compare([["a.One#x"], ["a.One#y"]])
        self.assertEqual(1, code)
        self.assertIn("1 test(s) ran in no shard: b.Two#z", said)

    def test_a_test_in_both_shards_fails_even_when_the_total_is_right(self):
        code, said = self.compare([["a.One#x", "a.One#y"], ["a.One#y"]])
        self.assertEqual(1, code)
        self.assertIn("1 test(s) ran in more than one shard: a.One#y", said)
        self.assertIn("1 test(s) ran in no shard: b.Two#z", said)

    def test_a_missing_shard_fails(self):
        code, said = self.compare([["a.One#x"]])
        self.assertEqual(1, code)
        self.assertIn("2 test(s) ran in no shard", said)

    def test_only_the_latest_attempt_of_a_shard_counts(self):
        good = [["a.One#x", "b.Two#z"], ["a.One#y"]]
        for before in ({"logcat-start.txt": []}, {"ran-tests.txt": ["a.One#x"], "all-tests.txt": self.EVERY}):
            for attempt in (2, 10):
                code, said = self.compare(good, before=before, attempts=(attempt, 1))
                self.assertEqual(0, code, said)
                self.assertIn("the 2 shard(s) ran 3", said)

    def test_a_latest_attempt_without_results_is_not_made_up_for_by_an_earlier_one(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = pathlib.Path(tmp)
            instrumented_tests.write(folder / "instrumented-reports-1-attempt-1/ran-tests.txt", ["a.One#x", "b.Two#z"])
            instrumented_tests.write(folder / "instrumented-reports-1-attempt-2/logcat-start.txt", [])
            instrumented_tests.write(folder / "instrumented-reports-2-attempt-1/ran-tests.txt", ["a.One#y"])
            instrumented_tests.write(folder / "instrumented-reports-2-attempt-1/all-tests.txt", self.EVERY)
            said = io.StringIO()
            with contextlib.redirect_stdout(said):
                self.assertEqual(1, instrumented_tests.compare(folder))
            self.assertIn("2 test(s) ran in no shard: a.One#x, b.Two#z", said.getvalue())

    def test_the_workflow_names_the_reports_the_way_the_count_reads_them(self):
        workflow = (HERE.parents[1] / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        named = "name: instrumented-reports-${{ matrix.shard }}-attempt-${{ github.run_attempt }}\n"
        self.assertIn(named, workflow)
        self.assertIsNotNone(instrumented_tests.REPORTS.fullmatch("instrumented-reports-2-attempt-11"))

    def test_a_test_the_runner_did_not_list_fails(self):
        code, said = self.compare([["a.One#x", "b.Two#z"], ["a.One#y", "c.Three#new"]])
        self.assertEqual(1, code)
        self.assertIn("ran but the runner did not list them: c.Three#new", said)

    def test_no_full_list_or_an_empty_one_fails(self):
        self.assertEqual(1, self.compare([self.EVERY], every=None)[0])
        self.assertEqual(1, self.compare([[]], every=[])[0])


class ListedTest(unittest.TestCase):

    def test_each_test_is_found_once_whatever_its_name(self):
        tests, said = instrumented_tests.tests_listed(listing(["a.One#x", "a.One#a name with spaces"]))
        self.assertEqual(["a.One#a name with spaces", "a.One#x"], tests)
        self.assertEqual(2, said)


FAKE_GRADLE = """#!/bin/sh
echo "$@" >> gradle-calls.txt
echo "gradle" >> order.txt
exit "${FAKE_GRADLE_EXIT:-0}"
"""
FAKE_ADB = """#!/bin/sh
for last in "$@"; do :; done
case "$*" in
    "shell pm list instrumentation") cat runners.txt ;;
    *"-e log true"*) echo "$@" >> adb-calls.txt; cat "listing-${last%%/*}.txt" ;;
    *) exit 9 ;;
esac
"""
# In place of the script that looks whether the emulator is still there, which has tests of its own.
FAKE_LOOK = """import sys
open("order.txt", "a").write(sys.argv[1] + chr(10))
sys.exit(3)
"""


class ShardTest(unittest.TestCase):
    """instrumented-shard.sh from start to end, with a stand-in for Gradle and for the device."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = pathlib.Path(folder.name)
        (self.root / "tools/ci").mkdir(parents=True)
        for name in ("instrumented-shard.sh", "instrumented-tests.py"):
            shutil.copy(HERE / name, self.root / "tools/ci" / name)
        (self.root / "tools/ci/live-instrumented-tests.txt").write_text("# the live ones\n\nlive.First\nmanual:live.Second\n")
        self.program("gradlew", FAKE_GRADLE)
        self.program("bin/adb", FAKE_ADB)
        self.program("tools/ci/emulator-lost.py", FAKE_LOOK)
        for module, tests in (("app", ["a.One#x"]), ("lib/small", ["b.Two#z"])):
            source = self.root / module / "src/androidTest/Some.kt"
            source.parent.mkdir(parents=True)
            source.write_text("@Test fun x() = Unit\n")
            result = self.root / module / "build/outputs/androidTest-results/connected/debug/TEST-device.xml"
            result.parent.mkdir(parents=True)
            result.write_text(results(tests))
        self.device(RUNNERS)

    def program(self, name, source):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)
        path.chmod(0o755)

    def device(self, runners, said=None):
        lines = [f"instrumentation:{runner} (target=com.dewijones92.totum)" for runner in runners]
        lines.append("instrumentation:com.android.other.test/androidx.test.runner.AndroidJUnitRunner (target=com.android.other)")
        (self.root / "runners.txt").write_text("\n".join(lines) + "\n")
        for runner, tests in runners.items():
            (self.root / f"listing-{runner.split('/')[0]}.txt").write_text(listing(tests, said))

    def shard(self, *arguments, **environment):
        path = f"{self.root / 'bin'}{os.pathsep}{os.environ['PATH']}"
        return subprocess.run(
            ["sh", "tools/ci/instrumented-shard.sh", *arguments], cwd=self.root, capture_output=True, text=True, timeout=60,
            env={**os.environ, "GITHUB_ACTIONS": "true", "PATH": path, **environment},
        )

    def lines(self, name):
        path = self.root / name
        return path.read_text().splitlines() if path.exists() else []

    def test_the_first_shard_runs_its_part_of_every_module_but_the_small_one(self):
        done = self.shard("0", "2")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(
            [
                "--no-daemon connectedDebugAndroidTest -x :lib:ytdlp-chaquopy:connectedDebugAndroidTest "
                "-x :tv:connectedDebugAndroidTest "
                "-Pandroid.testInstrumentationRunnerArguments.numShards=2 "
                "-Pandroid.testInstrumentationRunnerArguments.shardIndex=0 "
                "-Pandroid.testInstrumentationRunnerArguments.notClass=live.First,live.Second "
                "-Pandroid.testInstrumentationRunnerArguments.shots=no-heads-ups",
            ],
            self.lines("gradle-calls.txt"),
        )
        self.assertEqual(["a.One#x", "b.Two#z"], self.lines("build/ci-logs/ran-tests.txt"))
        self.assertEqual([], self.lines("build/ci-logs/all-tests.txt"))

    def test_the_last_shard_also_runs_the_small_module_whole_and_lists_every_test(self):
        done = self.shard("1", "2")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        part, whole, install = self.lines("gradle-calls.txt")
        self.assertIn("shardIndex=1", part)
        self.assertTrue(whole.startswith("--no-daemon :lib:ytdlp-chaquopy:connectedDebugAndroidTest "), whole)
        self.assertNotIn("numShards", whole)
        self.assertNotIn("shardIndex", whole)
        self.assertIn("notClass=live.First,live.Second", whole)
        self.assertEqual(
            "--no-daemon installDebug installDebugAndroidTest -x :tv:installDebug -x :tv:installDebugAndroidTest", install
        )
        self.assertEqual(["a.One#a name with spaces", "a.One#x", "b.Two#z"], self.lines("build/ci-logs/all-tests.txt"))
        for call in self.lines("adb-calls.txt"):
            self.assertIn("-e notClass live.First,live.Second -e notPackage com.dewijones92.totum.exsurge", call)

    def test_a_failure_is_passed_on_and_the_small_module_still_runs(self):
        done = self.shard("1", "2", FAKE_GRADLE_EXIT="7")
        self.assertEqual(7, done.returncode)
        self.assertEqual(2, len(self.lines("gradle-calls.txt")))
        self.assertEqual([], self.lines("build/ci-logs/all-tests.txt"))

    def test_the_emulator_is_looked_at_once_right_after_the_first_failure_and_changes_no_result(self):
        done = self.shard("1", "2", FAKE_GRADLE_EXIT="7")
        self.assertEqual(7, done.returncode)
        self.assertEqual(["before", "gradle", "after", "gradle"], self.lines("order.txt"))

    def test_after_a_pass_the_emulator_is_not_looked_at_and_a_look_that_fails_fails_nothing(self):
        self.assertEqual(0, self.shard("0", "2").returncode)
        self.assertEqual(["before", "gradle"], self.lines("order.txt"))

    def test_an_empty_live_list_runs_nothing(self):
        (self.root / "tools/ci/live-instrumented-tests.txt").write_text("# nothing\n")
        done = self.shard("0", "2")
        self.assertEqual(1, done.returncode)
        self.assertEqual([], self.lines("gradle-calls.txt"))

    def test_off_ci_it_runs_nothing(self):
        done = self.shard("0", "2", GITHUB_ACTIONS="")
        self.assertEqual(2, done.returncode)
        self.assertEqual([], self.lines("gradle-calls.txt"))

    def test_a_module_whose_test_app_is_not_on_the_device_fails(self):
        self.device(dict(list(RUNNERS.items())[:1]))
        done = self.shard("1", "2")
        self.assertEqual(1, done.returncode)
        self.assertIn("2 modules have instrumented tests", done.stdout)

    def test_a_listing_shorter_than_the_runner_said_fails(self):
        self.device(RUNNERS, said=5)
        done = self.shard("1", "2")
        self.assertEqual(1, done.returncode)
        self.assertIn("so the list cannot be trusted", done.stdout)


if __name__ == "__main__":
    unittest.main()
