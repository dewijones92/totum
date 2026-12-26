#!/usr/bin/env python3
"""One round of the gate shows everything that is red, a red gate builds no APK, and the early answer is the gate's own."""
import copy
import importlib.util
import pathlib
import unittest

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

GOES_ON = "${{ !cancelled() && steps.tools.outcome == 'success' }}"
UPLOAD = "actions/upload-artifact@v7"
GOOD = {
    "steps": [
        {"name": "tools", "id": "tools", "uses": preflight.TOOLS_ACTION},
        *(
            {"name": task, "if": GOES_ON, "run": f"./gradlew {task} --no-daemon --continue"}
            for task in preflight.GATE_TASKS
        ),
        {"name": "apk", "run": "./gradlew assembleDebug --no-daemon"},
        {"name": "keep the apk", "uses": UPLOAD, "with": {"path": "app/build/outputs/apk/debug/*.apk"}},
        {"name": "keep the reports", "if": "always()", "uses": UPLOAD, "with": {"path": "build/reports"}},
    ],
}
EARLY = {
    "steps": [
        {"name": "tools", "id": "tools", "uses": preflight.TOOLS_ACTION},
        {"name": "preflight", "run": "python3 tools/ci/preflight.py"},
        {"name": "detekt", "if": GOES_ON, "run": "./gradlew detekt --no-daemon --continue"},
    ],
}


class GateRoundTest(unittest.TestCase):

    def assert_caught(self, words, change):
        job = copy.deepcopy(GOOD)
        change(job, {step["name"]: step for step in job["steps"]})
        problems = preflight.gate_round_problems(job)
        self.assertTrue(any(words in problem for problem in problems), problems)

    def test_the_intended_job_has_no_problems(self):
        self.assertEqual([], preflight.gate_round_problems(GOOD))

    def test_the_real_job_has_no_problems(self):
        real = yaml.safe_load((ROOT / ".github/workflows/ci.yml").read_text())
        self.assertEqual([], preflight.gate_round_problems(real["jobs"]["build"]))

    def test_every_gate_that_a_red_step_would_skip_is_caught(self):
        for task in preflight.GATE_TASKS:
            with self.subTest(task):
                self.assert_caught(f"gate {task} must have", lambda _, steps, name=task: steps[name].pop("if"))
                self.assert_caught(
                    f"gate {task} must have",
                    lambda _, steps, name=task: steps[name].update({"if": "steps.tools.outcome == 'success'"}),
                )

    def test_a_gate_that_is_gone_is_caught(self):
        self.assert_caught("no longer runs the gate lint", lambda job, steps: job["steps"].remove(steps["lint"]))

    def test_a_red_gate_reported_as_a_success_is_caught(self):
        self.assert_caught("(lint)", lambda _, steps: steps["lint"].update({"continue-on-error": True}))
        self.assert_caught("(the job)", lambda job, _: job.update({"continue-on-error": True}))

    def test_an_apk_after_a_red_gate_is_caught(self):
        self.assert_caught("'apk' must have no if:", lambda _, steps: steps["apk"].update({"if": GOES_ON}))
        self.assert_caught(
            "'keep the apk' must have no if:", lambda _, steps: steps["keep the apk"].update({"if": GOES_ON}),
        )


class EarlyAnswerTest(unittest.TestCase):

    def assert_caught(self, words, change):
        early, gate = copy.deepcopy(EARLY), copy.deepcopy(GOOD)
        change({step["name"]: step for step in early["steps"]}, {step["name"]: step for step in gate["steps"]})
        problems = preflight.early_answer_problems(early, gate)
        self.assertTrue(any(words in problem for problem in problems), problems)

    def test_the_real_early_job_is_the_gates_own(self):
        self.assertEqual([], preflight.early_answer_problems(EARLY, GOOD))
        gate = yaml.safe_load((ROOT / ".github/workflows/ci.yml").read_text())["jobs"]["build"]
        early = yaml.safe_load(preflight.EARLY_WORKFLOW.read_text())["jobs"]["build"]
        self.assertEqual([], preflight.early_answer_problems(early, gate))

    def test_a_job_id_of_its_own_is_caught_because_the_cache_goes_by_it(self):
        self.assertEqual([], preflight.early_id_problems({"build": EARLY}))
        for jobs in ({"early": EARLY}, {"build": EARLY, "more": EARLY}, {}):
            self.assertEqual(1, len(preflight.early_id_problems(jobs)), jobs)

    def test_another_detekt_command_in_either_is_caught(self):
        other = {"run": "./gradlew detekt --no-daemon"}
        self.assert_caught("the gate's own detekt", lambda early, _: early["detekt"].update(other))
        self.assert_caught("the gate's own detekt", lambda _, gate: gate["detekt"].update(other))

    def test_tools_of_its_own_are_caught_in_either(self):
        own = {"uses": "actions/setup-java@v6"}
        self.assert_caught("the early answer must set up its tools", lambda early, _: early["tools"].update(own))
        self.assert_caught("build must set up its tools", lambda _, gate: gate["tools"].update(own))

    def test_no_preflight_and_a_hidden_red_are_caught(self):
        self.assert_caught("must run tools/ci/preflight.py", lambda early, _: early["preflight"].update(run="true"))
        self.assert_caught("continue-on-error", lambda early, _: early["detekt"].update({"continue-on-error": True}))


if __name__ == "__main__":
    unittest.main()
