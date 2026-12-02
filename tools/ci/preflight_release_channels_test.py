#!/usr/bin/env python3
import copy
import importlib.util
import pathlib
import unittest

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

GOOD = {
    "jobs": {
        "instrumented": {"steps": [{"run": "echo emulator"}]},
        "build": {
            "steps": [
                {"name": "Publish", "run": "gh release create v1 totum.apk --prerelease --latest=false"},
            ],
        },
        "promote": {
            "needs": ["instrumented", "build"],
            "if": "${{ !cancelled() && github.event_name == 'push' && github.ref == 'refs/heads/main' }}",
            "steps": [
                {"id": "decide", "run": "python3 tools/ci/promote-release.py --needs n.json"},
                {
                    "name": "Promote",
                    "if": "${{ steps.decide.outputs.promote == 'true' }}",
                    "run": "gh api --method PATCH repos/x/releases/1 -F prerelease=false -f make_latest=true",
                },
            ],
        },
    },
}


def mutated(change):
    workflow = copy.deepcopy(GOOD)
    change(workflow["jobs"])
    return preflight.release_channel_problems(workflow)


class ReleaseChannelsTest(unittest.TestCase):

    def test_the_intended_workflow_has_no_problems(self):
        self.assertEqual([], preflight.release_channel_problems(GOOD))

    def test_the_real_workflow_has_no_problems(self):
        workflow = yaml.safe_load((ROOT / ".github/workflows/ci.yml").read_text())
        self.assertEqual([], preflight.release_channel_problems(workflow))

    def test_a_release_created_without_prerelease_is_caught(self):
        def change(jobs):
            jobs["build"]["steps"][0]["run"] = "gh release create v1 totum.apk --latest=false"
        self.assertTrue(any("without --prerelease" in p for p in mutated(change)))

    def test_prerelease_false_does_not_count_as_a_prerelease(self):
        def change(jobs):
            jobs["build"]["steps"][0]["run"] = "gh release create v1 totum.apk --prerelease=false --latest=false"
        self.assertTrue(any("without --prerelease" in p for p in mutated(change)))

    def test_a_release_created_without_latest_false_is_caught(self):
        def change(jobs):
            jobs["build"]["steps"][0]["run"] = "gh release create v1 totum.apk --prerelease"
        self.assertTrue(any("without --latest=false" in p for p in mutated(change)))

    def test_an_edit_that_leaves_make_latest_to_the_default_is_caught(self):
        def change(jobs):
            jobs["promote"]["steps"][1]["run"] = "gh release edit v1 --prerelease=false"
        self.assertTrue(any("make_latest explicitly" in p for p in mutated(change)))

    def test_an_edit_that_leaves_prerelease_unset_is_caught(self):
        def change(jobs):
            jobs["promote"]["steps"][1]["run"] = "gh release edit v1 --latest"
        self.assertTrue(any("prerelease explicitly" in p for p in mutated(change)))

    def test_changing_latest_without_the_decision_is_caught(self):
        def change(jobs):
            del jobs["promote"]["steps"][1]["if"]
        self.assertTrue(any("outputs.promote" in p for p in mutated(change)))

    def test_a_promote_job_that_forgets_a_job_is_caught(self):
        def change(jobs):
            jobs["promote"]["needs"] = ["build"]
        self.assertTrue(any("missing ['instrumented']" in p for p in mutated(change)))

    def test_a_promote_job_using_always_is_caught(self):
        def change(jobs):
            jobs["promote"]["if"] = "${{ always() && github.event_name == 'push' && github.ref == 'refs/heads/main' }}"
        problems = mutated(change)
        self.assertTrue(any("always()" in p for p in problems))
        self.assertTrue(any("!cancelled()" in p for p in problems))

    def test_a_promote_job_that_runs_on_other_events_is_caught(self):
        def change(jobs):
            jobs["promote"]["if"] = "${{ !cancelled() }}"
        self.assertTrue(any("push to main" in p for p in mutated(change)))


if __name__ == "__main__":
    unittest.main()
