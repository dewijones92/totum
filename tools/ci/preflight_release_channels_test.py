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


KICK_IF = "${{ !cancelled() && github.event_name == 'push' && github.ref == 'refs/heads/main' }}"
KICK_PI_PARTS = [
    "!cancelled()",
    "github.event_name == 'push'",
    "github.ref == 'refs/heads/main'",
    "needs.promote.result == 'success'",
    "needs.promote.outputs.version != ''",
    "vars.TOTUM_PI_KICK_ENABLED == 'true'",
]


def kick_pi_if(parts):
    return "${{ " + " && ".join(parts) + " }}"


def mutated(change):
    workflow = copy.deepcopy(GOOD)
    change(workflow["jobs"])
    return preflight.release_channel_problems(workflow)


def with_kick_pi(change):
    def both(jobs):
        jobs["kick-pi"] = {
            "needs": "promote",
            "if": kick_pi_if(KICK_PI_PARTS),
            "continue-on-error": True,
            "environment": "totum-pi",
            "permissions": {},
            "steps": [{"run": 'ssh pi "kick ${VERSION}"'}],
        }
        change(jobs["kick-pi"])
    return mutated(both)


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

    def test_a_job_after_promote_is_not_one_promote_must_wait_for(self):
        def change(jobs):
            jobs["kick"] = {"needs": "promote", "if": KICK_IF, "steps": [{"run": "ssh pi kick 0.1.1"}]}
        self.assertEqual([], mutated(change))

    def test_a_job_after_promote_that_could_run_for_a_pull_request_is_caught(self):
        def change(jobs):
            jobs["kick"] = {"needs": ["promote"], "if": "${{ needs.promote.result == 'success' }}", "steps": []}
        problems = mutated(change)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("kick runs after promote and must be limited to a push to main", problems[0])

    def test_a_job_after_promote_using_always_is_caught(self):
        def change(jobs):
            jobs["kick"] = {"needs": "promote", "if": KICK_IF.replace("!cancelled()", "always()"), "steps": []}
        problems = mutated(change)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("kick runs after promote but uses always()", problems[0])

    def test_a_job_that_does_not_run_after_promote_must_still_gate_it(self):
        def change(jobs):
            jobs["kick"] = {"needs": "build", "if": KICK_IF, "steps": []}
        self.assertTrue(any("missing ['kick']" in p for p in mutated(change)))

    def test_the_real_workflow_kicks_the_pi_only_after_a_promotion_on_main(self):
        workflow = yaml.safe_load((ROOT / ".github/workflows/ci.yml").read_text())
        kick = workflow["jobs"]["kick-pi"]
        condition = kick["if"]

        self.assertEqual("promote", kick["needs"])
        self.assertIn("needs.promote.outputs.version != ''", condition)
        self.assertIn("vars.TOTUM_PI_KICK_ENABLED == 'true'", condition)
        self.assertEqual("totum-pi", kick["environment"])
        self.assertTrue(kick["continue-on-error"])
        self.assertEqual("${{ steps.promoted.outputs.version }}", workflow["jobs"]["promote"]["outputs"]["version"])
        body = kick["steps"][0]["run"]
        self.assertIn('"kick ${VERSION}"', body)
        self.assertIn("StrictHostKeyChecking=yes", body)
        self.assertIn("&& code=0 || code=$?", body)
        self.assertTrue(body.rstrip().endswith("exit 0"))

    def test_the_intended_kick_pi_job_has_no_problems(self):
        self.assertEqual([], with_kick_pi(lambda kick: None))

    def test_kick_pi_without_each_required_part_is_caught(self):
        for part in KICK_PI_PARTS[1:3] + KICK_PI_PARTS[4:]:
            with self.subTest(part=part):
                def change(kick):
                    kick["if"] = kick_pi_if([p for p in KICK_PI_PARTS if p != part])
                problems = with_kick_pi(change)
                self.assertEqual(1, len(problems), problems)
                self.assertTrue(
                    "kick-pi runs after promote and must be limited to a push to main" in problems[0]
                    or repr(part) in problems[0],
                    problems,
                )

    def test_kick_pi_with_a_part_that_only_contains_the_words_is_caught(self):
        for wider, part in (
            ("startsWith(github.ref, 'refs/heads/main')", "github.ref == 'refs/heads/main'"),
            ("github.event_name == 'push' || github.event_name == 'pull_request'", "github.event_name == 'push'"),
            ("vars.TOTUM_PI_KICK_ENABLED == 'true' != false", "vars.TOTUM_PI_KICK_ENABLED == 'true'"),
            ("needs.promote.outputs.version != '' || true", "needs.promote.outputs.version != ''"),
        ):
            with self.subTest(wider=wider):
                def change(kick):
                    kick["if"] = kick_pi_if([wider if p == part else p for p in KICK_PI_PARTS])
                self.assertNotEqual([], with_kick_pi(change))

    def test_kick_pi_with_any_or_is_caught_even_with_every_part_present(self):
        for condition in (
            kick_pi_if(KICK_PI_PARTS) + " || github.event_name == 'pull_request'",
            kick_pi_if(KICK_PI_PARTS + ["(github.actor == 'x' || github.actor == 'y')"]),
            "${{ " + " && ".join(KICK_PI_PARTS) + " || github.event_name == 'pull_request' }}",
            "${{ github.event_name == 'pull_request' || " + " && ".join(KICK_PI_PARTS) + " }}",
        ):
            with self.subTest(condition=condition):
                def change(kick):
                    kick["if"] = condition
                problems = with_kick_pi(change)
                self.assertEqual(1, len(problems), problems)
                self.assertIn("kick-pi's if: must be parts joined only by &&", problems[0])

    def test_kick_pi_with_a_part_negated_inside_a_group_is_caught(self):
        def change(kick):
            kick["if"] = kick_pi_if(["!cancelled()", "!(false"] + KICK_PI_PARTS[1:] + ["true)"])
        problems = with_kick_pi(change)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("nothing grouped across an &&", problems[0])

    def test_kick_pi_without_empty_permissions_is_caught(self):
        for permissions in (None, {"contents": "read"}, "read-all"):
            with self.subTest(permissions=permissions):
                def change(kick):
                    if permissions is None:
                        del kick["permissions"]
                    else:
                        kick["permissions"] = permissions
                problems = with_kick_pi(change)
                self.assertEqual(1, len(problems), problems)
                self.assertIn("kick-pi must set permissions: {}", problems[0])

    def test_kick_pi_outside_the_totum_pi_environment_is_caught(self):
        for environment in (None, "production", {"name": "production"}, "totum-pi-test"):
            with self.subTest(environment=environment):
                def change(kick):
                    if environment is None:
                        del kick["environment"]
                    else:
                        kick["environment"] = environment
                problems = with_kick_pi(change)
                self.assertEqual(1, len(problems), problems)
                self.assertIn("kick-pi must run in environment: totum-pi", problems[0])

    def test_kick_pi_may_name_its_environment_in_the_long_form(self):
        def change(kick):
            kick["environment"] = {"name": "totum-pi", "url": "https://example.invalid"}
        self.assertEqual([], with_kick_pi(change))

    def test_a_promote_job_with_an_or_is_caught(self):
        def change(jobs):
            jobs["promote"]["if"] = (
                "${{ !cancelled() && github.event_name == 'push' && github.ref == 'refs/heads/main' "
                "|| github.event_name == 'workflow_dispatch' }}"
            )
        problems = mutated(change)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("promote's if: must be parts joined only by &&", problems[0])

    def test_a_promote_job_that_runs_on_other_events_is_caught(self):
        def change(jobs):
            jobs["promote"]["if"] = "${{ !cancelled() }}"
        self.assertTrue(any("push to main" in p for p in mutated(change)))


if __name__ == "__main__":
    unittest.main()
