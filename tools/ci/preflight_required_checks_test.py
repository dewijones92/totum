#!/usr/bin/env python3
import copy
import importlib.util
import json
import pathlib
import unittest

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

SHARED = "dewijones92/semel-scriptum-ubique-valet/.github/workflows"
RULESET = {
    "rules": [
        {"type": "deletion"},
        {
            "type": "required_status_checks",
            "parameters": {
                "required_status_checks": [
                    {"context": "Quality gates + build"},
                    {"context": "pr-quality / pr-quality", "integration_id": 15368},
                    {"context": "AI review", "integration_id": 15368},
                ]
            },
        },
    ],
}

WORKFLOWS = {
    "ci.yml": {
        True: {
            "push": {"branches": ["main"], "paths-ignore": ["aerarium/**", "tools/crashlog-server/**"]},
            "pull_request": None,
        },
        "jobs": {"changes": {"name": "What changed (Totum)"}, "build": {"name": "Quality gates + build"}},
    },
    "pr-quality.yml": {
        True: {"pull_request": {"types": ["opened", "edited", "synchronize", "reopened"]}},
        "jobs": {"pr-quality": {"uses": f"{SHARED}/pr-quality.yml@main"}},
    },
    "ai-review.yml": {
        True: {"pull_request": {"types": ["opened", "edited", "synchronize", "reopened"]}, "issue_comment": None},
        "permissions": {"contents": "read", "pull-requests": "read", "statuses": "write"},
        "jobs": {"gate": {"uses": f"{SHARED}/ai-review.yml@main"}},
    },
}


class RequiredChecksTest(unittest.TestCase):

    def problems_after(self, change):
        workflows = copy.deepcopy(WORKFLOWS)
        change(workflows)
        return preflight.required_check_problems(RULESET, workflows)

    def assert_one_problem(self, says, change):
        problems = self.problems_after(change)
        self.assertEqual(1, len(problems), problems)
        self.assertIn(says, problems[0])

    def test_the_intended_setup_has_no_problems(self):
        self.assertEqual([], preflight.required_check_problems(RULESET, WORKFLOWS))

    def test_the_real_ruleset_and_workflows_have_no_problems(self):
        ruleset = json.loads((ROOT / ".github/rulesets/main.json").read_text())
        workflows = {p.name: yaml.safe_load(p.read_text()) or {} for p in (ROOT / ".github/workflows").glob("*.yml")}
        self.assertEqual(
            ["Quality gates + build", "pr-quality / pr-quality", "Gate (privacy, lint, types, unit, e2e)", "AI review"],
            preflight.required_contexts(ruleset),
        )
        self.assertEqual([], preflight.required_check_problems(ruleset, workflows))

    def test_a_paths_ignore_on_pull_request_is_caught(self):
        def change(workflows):
            workflows["ci.yml"][True]["pull_request"] = {"paths-ignore": ["aerarium/**"]}
        self.assert_one_problem("filters pull_request by paths-ignore", change)

    def test_a_paths_filter_on_a_workflow_that_calls_a_shared_one_is_caught(self):
        for file in ("pr-quality.yml", "ai-review.yml"):
            with self.subTest(file=file):
                def change(workflows, file=file):
                    workflows[file][True]["pull_request"]["paths"] = ["app/**"]
                self.assert_one_problem("filters pull_request by paths", change)

    def test_a_renamed_job_is_caught(self):
        def change(workflows):
            workflows["ci.yml"]["jobs"]["build"]["name"] = "Quality gates and build"
        self.assert_one_problem("'Quality gates + build' comes from no job", change)

    def test_a_renamed_job_that_calls_a_shared_workflow_is_caught(self):
        def change(workflows):
            workflows["pr-quality.yml"]["jobs"]["pr-quality"]["name"] = "Quality"
        self.assert_one_problem("'pr-quality / pr-quality' comes from no job", change)

    def test_a_job_of_our_own_does_not_stand_in_for_a_called_one(self):
        def change(workflows):
            workflows["pr-quality.yml"]["jobs"]["pr-quality"] = {"runs-on": "ubuntu-24.04"}
        self.assert_one_problem("'pr-quality / pr-quality' comes from no job", change)

    def test_a_status_whose_shared_workflow_nobody_calls_is_caught(self):
        def change(workflows):
            workflows["ai-review.yml"]["jobs"]["gate"] = {"name": "AI review", "runs-on": "ubuntu-24.04"}
        self.assert_one_problem("'AI review' comes from no job", change)

    def test_a_shared_workflow_called_under_an_if_is_caught(self):
        for file, job in (("pr-quality.yml", "pr-quality"), ("ai-review.yml", "gate")):
            with self.subTest(file=file):
                def change(workflows, file=file, job=job):
                    workflows[file]["jobs"][job]["if"] = "github.actor != 'x'"
                self.assert_one_problem("under an `if:`", change)

    def test_an_if_on_a_job_of_our_own_is_fine_because_skipped_counts_as_passing(self):
        def change(workflows):
            workflows["ci.yml"]["jobs"]["build"]["if"] = "needs.changes.outputs.totum != 'false'"
        self.assertEqual([], self.problems_after(change))

    def test_a_status_needs_every_permission_its_shared_workflow_asks_for(self):
        for permissions, missing in (
            ({"contents": "read", "pull-requests": "read"}, "statuses: write"),
            ({"contents": "read", "pull-requests": "read", "statuses": "read"}, "statuses: write"),
            ({"contents": "read", "statuses": "write"}, "pull-requests: read"),
            (None, "contents: read, pull-requests: read, statuses: write"),
        ):
            with self.subTest(permissions=permissions):
                def change(workflows, permissions=permissions):
                    workflows["ai-review.yml"]["permissions"] = permissions
                self.assert_one_problem(f"does not grant {missing},", change)

    def test_a_job_s_own_permissions_replace_the_workflow_s(self):
        def change(workflows):
            workflows["ai-review.yml"]["jobs"]["gate"]["permissions"] = {"contents": "read", "pull-requests": "write"}
        self.assert_one_problem("does not grant statuses: write,", change)

    def test_a_workflow_that_does_not_run_on_pull_requests_is_caught(self):
        def change(workflows):
            workflows["pr-quality.yml"][True] = {"push": None}
        self.assert_one_problem("does not run on pull_request", change)

    def test_event_types_that_leave_out_new_commits_are_caught(self):
        def change(workflows):
            workflows["ai-review.yml"][True]["pull_request"]["types"] = ["opened", "edited"]
        self.assert_one_problem("missing ['reopened', 'synchronize']", change)

    def test_the_short_forms_of_on_are_understood(self):
        self.assertEqual({}, preflight.pull_request_trigger({True: "pull_request"}))
        self.assertEqual({}, preflight.pull_request_trigger({"on": ["push", "pull_request"]}))
        self.assertIsNone(preflight.pull_request_trigger({True: ["push"]}))


if __name__ == "__main__":
    unittest.main()
