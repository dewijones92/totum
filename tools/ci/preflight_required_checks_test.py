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

RULESET = {
    "rules": [
        {"type": "deletion"},
        {
            "type": "required_status_checks",
            "parameters": {"required_status_checks": [{"context": "Quality gates + build"}, {"context": "pr-quality"}]},
        },
    ],
}

WORKFLOWS = {
    "ci.yml": {
        True: {"push": {"branches": ["main"], "paths-ignore": ["aerarium/**"]}, "pull_request": None},
        "jobs": {"changes": {"name": "What changed (Totum)"}, "build": {"name": "Quality gates + build"}},
    },
    "pr-quality.yml": {
        True: {"pull_request": {"types": ["opened", "edited", "synchronize", "reopened"]}},
        "jobs": {"pr-quality": {"name": "pr-quality"}},
    },
}


STATUS_RULESET = {
    "rules": [
        {
            "type": "required_status_checks",
            "parameters": {"required_status_checks": [{"context": "pr-quality"}, {"context": "AI review"}]},
        },
    ],
}


def with_status_poster():
    workflows = copy.deepcopy(WORKFLOWS)
    workflows["ai-review.yml"] = {
        True: {
            "pull_request": {"types": ["opened", "synchronize", "reopened", "ready_for_review"]},
            "check_run": {"types": ["created", "completed"]},
        },
        "permissions": {"contents": "read", "statuses": "write"},
        "env": {"COMMIT_STATUS_CONTEXT": "AI review"},
        "jobs": {
            "gate": {
                "name": "Set the AI review status",
                "if": "github.event_name != 'check_run' || github.event.check_run.app.slug == 'coderabbitai'",
            }
        },
    }
    return workflows


def poster_problems(change):
    workflows = with_status_poster()
    change(workflows["ai-review.yml"])
    return preflight.required_check_problems(STATUS_RULESET, workflows)


def problems_after(change):
    workflows = copy.deepcopy(WORKFLOWS)
    change(workflows)
    return preflight.required_check_problems(RULESET, workflows)


class RequiredChecksTest(unittest.TestCase):

    def test_the_intended_setup_has_no_problems(self):
        self.assertEqual([], preflight.required_check_problems(RULESET, WORKFLOWS))

    def test_the_real_ruleset_and_workflows_have_no_problems(self):
        ruleset = json.loads((ROOT / ".github/rulesets/main.json").read_text())
        workflows = {p.name: yaml.safe_load(p.read_text()) or {} for p in (ROOT / ".github/workflows").glob("*.yml")}
        self.assertEqual(
            ["Quality gates + build", "pr-quality", "Gate (privacy, lint, types, unit, e2e)", "AI review"],
            preflight.required_contexts(ruleset),
        )
        self.assertEqual([], preflight.required_check_problems(ruleset, workflows))
        self.assertEqual(["ai-review.yml"], preflight.status_posters(workflows, "AI review"))

    def test_a_required_commit_status_posted_by_a_workflow_on_every_pr_is_understood(self):
        self.assertEqual([], preflight.required_check_problems(STATUS_RULESET, with_status_poster()))

    def test_a_required_commit_status_that_no_workflow_posts_is_caught(self):
        problems = preflight.required_check_problems(STATUS_RULESET, WORKFLOWS)
        self.assertEqual(1, len(problems))
        self.assertIn("is the name of no job", problems[0])
        self.assertIn("no workflow posts it as a commit status (env COMMIT_STATUS_CONTEXT)", problems[0])

    def test_a_required_commit_status_whose_workflow_misses_pr_events_is_caught(self):
        workflows = with_status_poster()
        workflows["ai-review.yml"][True]["pull_request"] = {"types": ["opened"], "paths": ["app/**"]}
        problems = preflight.required_check_problems(STATUS_RULESET, workflows)
        self.assertEqual(2, len(problems))
        self.assertIn("(a commit status posted by ai-review.yml) filters pull_request by paths", problems[0])
        self.assertIn("missing ['reopened', 'synchronize']", problems[1])

    def test_a_job_with_the_same_name_as_a_required_commit_status_is_caught(self):
        workflows = with_status_poster()
        workflows["ai-review.yml"]["jobs"]["gate"]["name"] = "AI review"
        problems = preflight.required_check_problems(STATUS_RULESET, workflows)
        self.assertEqual(1, len(problems))
        self.assertIn("is both a job's name (ai-review.yml, job gate) and a commit status", problems[0])
        self.assertIn("rename the job", problems[0])

    def test_a_status_poster_without_statuses_write_is_caught(self):
        for permissions in (None, {"contents": "read"}, {"statuses": "read"}, "read-all", {}):
            with self.subTest(permissions=permissions):
                def change(workflow, permissions=permissions):
                    if permissions is None:
                        del workflow["permissions"]
                    else:
                        workflow["permissions"] = permissions
                problems = poster_problems(change)
                self.assertEqual(1, len(problems), problems)
                self.assertIn("job gate is not granted `statuses: write`", problems[0])

    def test_statuses_write_granted_on_the_job_is_accepted(self):
        def change(workflow):
            del workflow["permissions"]
            workflow["jobs"]["gate"]["permissions"] = {"statuses": "write"}
        self.assertEqual([], poster_problems(change))

    def test_a_job_level_permissions_block_without_statuses_write_overrides_the_top_level_one(self):
        def change(workflow):
            workflow["jobs"]["gate"]["permissions"] = {"contents": "read"}
        problems = poster_problems(change)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("is not granted `statuses: write`", problems[0])

    def test_write_all_grants_statuses(self):
        def change(workflow):
            workflow["permissions"] = "write-all"
        self.assertEqual([], poster_problems(change))

    def test_a_status_poster_job_whose_if_could_skip_a_pull_request_is_caught(self):
        conditions = (
            "github.event_name == 'check_run'",
            "github.event_name != 'pull_request' || github.actor == 'x'",
            "github.event.pull_request.draft == false",
            "${{ github.event_name == 'workflow_dispatch' }}",
            False,
        )
        for condition in conditions:
            with self.subTest(condition=condition):
                def change(workflow, condition=condition):
                    workflow["jobs"]["gate"]["if"] = condition
                problems = poster_problems(change)
                self.assertEqual(1, len(problems), problems)
                self.assertIn("could skip a pull_request run and leave the status unposted", problems[0])

    def test_a_status_poster_job_with_no_if_or_one_that_only_narrows_other_events_is_accepted(self):
        conditions = (
            None,
            "${{ github.event_name != 'check_run' || github.event.check_run.app.slug == 'coderabbitai' }}",
            "github.event_name!='check_run'||false",
        )
        for condition in conditions:
            with self.subTest(condition=condition):
                def change(workflow, condition=condition):
                    if condition is None:
                        del workflow["jobs"]["gate"]["if"]
                    else:
                        workflow["jobs"]["gate"]["if"] = condition
                self.assertEqual([], poster_problems(change))

    def test_the_skipped_event_is_compared_without_regard_to_case_as_github_does(self):
        for condition in (
            "github.event_name != 'PULL_REQUEST' || github.actor == 'x'",
            "${{ github.event_name != 'Pull_Request' || false }}",
        ):
            with self.subTest(condition=condition):
                def change(workflow, condition=condition):
                    workflow["jobs"]["gate"]["if"] = condition
                problems = poster_problems(change)
                self.assertEqual(1, len(problems), problems)
                self.assertIn("could skip a pull_request run and leave the status unposted", problems[0])

        def real(workflow):
            workflow["jobs"]["gate"]["if"] = (
                "github.event_name != 'check_run' || github.event.check_run.app.slug == 'coderabbitai'"
            )
        self.assertEqual([], poster_problems(real))

    def test_every_job_of_a_status_poster_is_held_to_it(self):
        def change(workflow):
            workflow["jobs"]["second"] = {"if": "github.event_name == 'push'", "permissions": {}}
        problems = poster_problems(change)
        self.assertEqual(2, len(problems), problems)
        self.assertTrue(all("job second" in p for p in problems))

    def test_a_paths_ignore_on_pull_request_is_caught(self):
        def change(workflows):
            workflows["ci.yml"][True]["pull_request"] = {"paths-ignore": ["aerarium/**"]}
        problems = problems_after(change)
        self.assertEqual(1, len(problems))
        self.assertIn("filters pull_request by paths-ignore", problems[0])
        self.assertIn("waits forever", problems[0])

    def test_a_paths_filter_on_pull_request_is_caught(self):
        def change(workflows):
            workflows["pr-quality.yml"][True]["pull_request"]["paths"] = ["app/**"]
        self.assertIn("filters pull_request by paths", problems_after(change)[0])

    def test_a_renamed_job_is_caught(self):
        def change(workflows):
            workflows["ci.yml"]["jobs"]["build"]["name"] = "Quality gates and build"
        problems = problems_after(change)
        self.assertEqual(1, len(problems))
        self.assertIn("is the name of no job", problems[0])

    def test_a_job_without_a_name_is_known_by_its_id(self):
        def change(workflows):
            del workflows["pr-quality.yml"]["jobs"]["pr-quality"]["name"]
        self.assertEqual([], problems_after(change))

    def test_a_workflow_that_does_not_run_on_pull_requests_is_caught(self):
        def change(workflows):
            del workflows["pr-quality.yml"][True]["pull_request"]
            workflows["pr-quality.yml"][True]["push"] = None
        self.assertIn("does not run on pull_request", problems_after(change)[0])

    def test_event_types_that_leave_out_new_commits_are_caught(self):
        def change(workflows):
            workflows["pr-quality.yml"][True]["pull_request"]["types"] = ["opened", "edited"]
        problems = problems_after(change)
        self.assertEqual(1, len(problems))
        self.assertIn("missing ['reopened', 'synchronize']", problems[0])

    def test_the_short_forms_of_on_are_understood(self):
        self.assertEqual({}, preflight.pull_request_trigger({True: "pull_request"}))
        self.assertEqual({}, preflight.pull_request_trigger({"on": ["push", "pull_request"]}))
        self.assertIsNone(preflight.pull_request_trigger({True: ["push"]}))


if __name__ == "__main__":
    unittest.main()
