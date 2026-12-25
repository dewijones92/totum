#!/usr/bin/env python3
"""How preflight runs the Python suites: several at once, the timed ones never together, every failure counted."""
import contextlib
import importlib.util
import io
import pathlib
import tempfile
import threading
import time
import unittest
from unittest import mock

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

PASSES = "import sys\nsys.stderr.write('Ran 1 test in 0.000s\\n')\n"
FAILS = "import sys\nsys.exit('this one is broken')\n"
A_SERVICES_TESTS = """
import unittest
class ServiceTest(unittest.TestCase):
    def test_it_starts(self):
        print("[service] started")
    def test_it_stops(self):
        print("[service] stopped")
        self.assertEqual({expected}, 1)
unittest.main()
"""


class Recorder:
    """Stands in for running a suite, and remembers which ones were running beside each other."""

    def __init__(self):
        self.lock = threading.Lock()
        self.running = set()
        self.most = 0
        self.beside = {}

    def run(self, path):
        with self.lock:
            self.running.add(path)
            self.most = max(self.most, len(self.running))
            for one in self.running:
                self.beside.setdefault(one, set()).update(self.running - {one})
        time.sleep(0.02)
        with self.lock:
            self.running.remove(path)
        return f"ran {path}"


class RunPythonTestsTest(unittest.TestCase):

    def setUp(self):
        self.paths = [f"suite {n}" for n in range(12)]
        self.timed = {"suite 1", "suite 5", "suite 9"}
        self.recorder = Recorder()
        self.results = preflight.run_python_tests(self.paths, self.timed, run=self.recorder.run)

    def test_every_suite_runs_and_keeps_its_own_result(self):
        self.assertEqual({path: f"ran {path}" for path in self.paths}, self.results)

    def test_several_run_at_once_but_never_more_than_the_limit(self):
        self.assertGreater(self.recorder.most, 1)
        self.assertLessEqual(self.recorder.most, preflight.PYTHON_TESTS_AT_ONCE)

    def test_two_timed_suites_never_run_beside_each_other(self):
        for path in self.timed:
            self.assertEqual(set(), self.recorder.beside[path] & self.timed)


class CheckPythonTestsTest(unittest.TestCase):

    def check(self, suites, timed=(), named=(), evidence=None):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            for name, source in suites.items():
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source)
            said = io.StringIO()
            with mock.patch.object(preflight, "ROOT", root), \
                    mock.patch.object(preflight, "TIMED_PYTHON_TESTS", {name: "a reason" for name in timed}), \
                    mock.patch.object(preflight, "EVIDENCE_OF_PYTHON_TESTS", {name: "service.txt" for name in named}), \
                    contextlib.redirect_stdout(said):
                return preflight.check_python_tests(evidence), said.getvalue()

    def test_each_failure_is_counted_and_shown_with_what_it_said(self):
        problems, said = self.check(
            {"tools/ci/a_test.py": FAILS, "tools/ci/b_test.py": PASSES, "tools/ci/c_test.py": FAILS},
        )
        self.assertEqual(2, problems)
        self.assertEqual(2, said.count("this one is broken"))

    def test_a_timed_suite_that_fails_is_counted_too(self):
        problems, _ = self.check(
            {"tools/ci/a_test.py": FAILS, "tools/ci/b_test.py": PASSES}, timed=["tools/ci/a_test.py", "tools/ci/b_test.py"],
        )
        self.assertEqual(1, problems)

    def test_the_output_is_in_the_order_of_the_paths_whichever_ends_first(self):
        slow = "import time\ntime.sleep(0.5)\n" + PASSES
        problems, said = self.check(
            {"tools/ci/a_test.py": slow, "tools/ci/b_test.py": PASSES, "tools/ci/c_test.py": PASSES},
        )
        self.assertEqual(0, problems)
        places = [said.index(name) for name in ("a_test.py", "b_test.py", "c_test.py")]
        self.assertEqual(sorted(places), places)

    def test_a_timed_name_that_is_no_longer_a_suite_fails(self):
        problems, said = self.check({"tools/ci/a_test.py": PASSES}, timed=["tools/ci/renamed_test.py"])
        self.assertEqual(1, problems)
        self.assertIn("tools/ci/renamed_test.py", said)

    def named_as_evidence(self, expected):
        with tempfile.TemporaryDirectory() as folder:
            problems, _ = self.check(
                {"server/a/server_test.py": A_SERVICES_TESTS.format(expected=expected), "tools/ci/b_test.py": PASSES},
                named=["server/a/server_test.py"], evidence=pathlib.Path(folder),
            )
            self.assertEqual(["service.txt"], [file.name for file in pathlib.Path(folder).iterdir()])
            return problems, (pathlib.Path(folder) / "service.txt").read_text()

    def test_each_test_of_a_named_suite_is_one_line_of_its_evidence(self):
        problems, evidence = self.named_as_evidence(expected=1)

        self.assertEqual(0, problems)
        for name in ("test_it_starts", "test_it_stops"):
            self.assertRegex(evidence, rf"(?m)^{name} \(.*\) \.\.\. ok$")
        self.assertIn("\nRan 2 tests", evidence)
        self.assertIn("[service] stopped", evidence)

    def test_a_named_suite_that_is_red_stops_the_gate_and_its_evidence_says_which_test(self):
        problems, evidence = self.named_as_evidence(expected=2)

        self.assertEqual(1, problems)
        self.assertRegex(evidence, r"(?m)^test_it_stops \(.*\) \.\.\. FAIL$")
        self.assertRegex(evidence, r"(?m)^test_it_starts \(.*\) \.\.\. ok$")

    def test_a_named_suite_that_is_no_longer_there_fails(self):
        problems, said = self.check({"tools/ci/a_test.py": PASSES}, named=["server/renamed/server_test.py"])
        self.assertEqual(1, problems)
        self.assertIn("server/renamed/server_test.py", said)

    def test_no_suite_at_all_fails(self):
        problems, _ = self.check({})
        self.assertEqual(1, problems)


if __name__ == "__main__":
    unittest.main()
