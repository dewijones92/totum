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


class TheListOfWhatIsNewTest(unittest.TestCase):

    def problems(self, change=lambda jobs: None):
        jobs = {
            "whats-new": {
                "permissions": {"contents": "read"},
                "steps": [
                    {"name": "Make", "continue-on-error": True, "timeout-minutes": 5, "run": f"python3 {preflight.NEWS_SCRIPT}"},
                ],
            },
            "publish": {"needs": ["build", "whats-new"], "if": "${{ needs.build.result == 'success' }}", "steps": []},
        }
        change(jobs)
        return " ".join(preflight.news_job_problems({"jobs": jobs}))

    def test_a_list_that_may_fail_is_fine(self):
        self.assertEqual(self.problems(), "")
        self.assertEqual(preflight.news_job_problems(GOOD), [])

    def test_a_step_that_could_make_the_job_red_is_caught(self):
        for part in ("continue-on-error", "timeout-minutes"):
            with self.subTest(part):
                self.assertIn(f"needs {part}", self.problems(lambda jobs: jobs["whats-new"]["steps"][0].pop(part)))

    def test_a_token_that_may_write_is_caught(self):
        for rights in (None, "write-all", {"contents": "write"}):
            with self.subTest(rights):
                self.assertIn("may only be read", self.problems(lambda jobs: jobs["whats-new"].update(permissions=rights)))

    def test_a_release_that_asks_how_the_list_ended_is_caught(self):
        asks = {"if": "${{ needs.whats-new.result == 'success' }}"}
        self.assertIn("publish must not ask", self.problems(lambda jobs: jobs["publish"].update(asks)))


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


def a_kick_job(needs="promote", parts=None):
    return {
        "needs": needs,
        "if": kick_pi_if(KICK_PI_PARTS if parts is None else parts),
        "continue-on-error": True,
        "environment": "totum-pi",
        "permissions": {},
        "steps": [
            {"env": {"SSH_KEY": "${{ secrets.TOTUM_PI_KICK_SSH_KEY }}"}, "run": 'ssh pi "kick ${VERSION}"'},
        ],
    }


def with_kick_pi(change, name="kick-pi"):
    def both(jobs):
        jobs[name] = a_kick_job()
        change(jobs[name])
    return mutated(both)


AFTER_KICK_PARTS = [p for p in KICK_PI_PARTS if not p.startswith("needs.promote.")]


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

    def test_the_kick_rules_follow_the_role_not_the_name_kick_pi(self):
        self.assertEqual([], with_kick_pi(lambda kick: None, name="poke-the-pi"))
        for broken, said in (
            ("enable", "poke-the-pi's if: must and in \"vars.TOTUM_PI_KICK_ENABLED == 'true'\""),
            ("permissions", "poke-the-pi must set permissions: {}"),
            ("environment", "poke-the-pi must run in environment: totum-pi"),
        ):
            with self.subTest(broken=broken):
                def change(kick):
                    if broken == "enable":
                        kick["if"] = kick_pi_if([p for p in KICK_PI_PARTS if not p.startswith("vars.")])
                    elif broken == "permissions":
                        kick["permissions"] = {"contents": "read"}
                    else:
                        kick["environment"] = "production"
                problems = with_kick_pi(change, name="poke-the-pi")
                self.assertEqual(1, len(problems), problems)
                self.assertIn(said, problems[0])

    def test_a_job_after_promote_is_held_to_the_kick_rules_by_its_environment_or_by_the_kick_key(self):
        for role in ("environment", "secret"):
            with self.subTest(role=role):
                def change(jobs):
                    job = {"needs": "promote", "if": KICK_IF, "steps": [{"run": "echo hello"}]}
                    if role == "environment":
                        job["environment"] = "totum-pi"
                    else:
                        job["steps"][0]["env"] = {"K": "${{ secrets.TOTUM_PI_KICK_SSH_KEY }}"}
                    jobs["notify"] = job
                problems = mutated(change)
                self.assertTrue(any("notify's if: must and in" in p and "TOTUM_PI_KICK_ENABLED" in p for p in problems))
                self.assertTrue(any("notify must set permissions: {}" in p for p in problems), problems)
                if role == "secret":
                    self.assertTrue(any("notify must run in environment: totum-pi" in p for p in problems), problems)

    def test_a_second_job_reaching_the_pi_after_the_kick_is_held_to_the_rules_too(self):
        def change(jobs):
            jobs["kick-pi"] = a_kick_job()
            second = a_kick_job(needs="kick-pi", parts=AFTER_KICK_PARTS)
            del second["permissions"]
            jobs["kick-again"] = second
        problems = mutated(change)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("kick-again must set permissions: {}", problems[0])

    def test_a_job_two_steps_after_promote_is_not_one_promote_must_wait_for(self):
        def change(jobs):
            jobs["kick-pi"] = a_kick_job()
            jobs["kick-again"] = a_kick_job(needs="kick-pi", parts=AFTER_KICK_PARTS)
        self.assertEqual([], mutated(change))

    def test_a_job_two_steps_after_promote_must_still_be_limited_to_a_push_to_main(self):
        def change(jobs):
            jobs["kick-pi"] = a_kick_job()
            jobs["kick-again"] = a_kick_job(needs="kick-pi", parts=["!cancelled()", KICK_PI_PARTS[-1]])
        problems = mutated(change)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("kick-again runs after promote and must be limited to a push to main", problems[0])

    def test_a_job_not_after_promote_that_can_reach_the_pi_is_caught(self):
        key_step = {"run": "echo hi", "env": {"K": "${{ secrets.TOTUM_PI_KICK_SSH_KEY }}"}}
        for probe, job, said in (
            (
                "A: names the environment, no if",
                {"runs-on": "ubuntu-24.04", "environment": "totum-pi", "steps": [key_step]},
                "it names environment: totum-pi",
            ),
            ("B: the key only", {"runs-on": "ubuntu-24.04", "steps": [key_step]}, "it mentions TOTUM_PI_KICK_SSH_KEY"),
            (
                "the environment in the long form and another case",
                {"environment": {"name": "Totum-Pi"}, "steps": [{"run": "echo"}]},
                "it names environment: totum-pi",
            ),
            (
                "secrets: inherit",
                {"uses": "./.github/workflows/x.yml", "secrets": "inherit"},
                "it passes secrets: inherit",
            ),
            (
                "toJSON(secrets)",
                {"steps": [{"run": "echo", "env": {"K": "${{ toJSON(secrets) }}"}}]},
                "it uses toJSON(secrets)",
            ),
        ):
            with self.subTest(probe=probe):
                def change(jobs):
                    jobs["grab"] = job
                    jobs["promote"]["needs"] = list(jobs["promote"]["needs"]) + ["grab"]
                problems = mutated(change)
                self.assertTrue(
                    any(f"grab can reach the Pi's kick key ({said}" in p and "does not run after the promote job" in p
                        for p in problems),
                    problems,
                )
                self.assertTrue(any("grab must set permissions: {}" in p for p in problems), problems)

    def test_a_job_preflight_cannot_follow_counts_as_reaching_the_kick_key(self):
        base = {"runs-on": "ubuntu-24.04", "steps": [{"run": "echo hi"}]}
        expression = "its environment is an expression, which preflight does not evaluate"
        for probe, job, said in (
            ("expr-env", {**base, "environment": "${{ 'totum-pi' }}"}, expression),
            ("expr-env-format", {**base, "environment": "${{ format('totum-{0}', 'pi') }}"}, expression),
            (
                "matrix-env",
                {**base, "environment": "${{ matrix.t }}", "strategy": {"matrix": {"t": ["totum-pi"]}}},
                expression,
            ),
            ("vars-env", {**base, "environment": "${{ vars.E }}"}, expression),
            ("vars-env, long form", {**base, "environment": {"name": "${{ vars.E }}"}}, expression),
            ("reusable", {"uses": "./.github/workflows/x.yml"}, "it calls a workflow (uses:)"),
            ("secrets-bare", {**base, "env": {"k": "${{ secrets }}"}}, "it uses ${{ secrets }}"),
            ("secrets-bare, tight and upper case", {**base, "env": {"k": "${{SECRETS}}"}}, "it uses ${{ secrets }}"),
            ("totum-pi in a step", {"steps": [{"run": "echo deploy through TOTUM-PI"}]}, "it mentions totum-pi"),
            ("totum-pi-kick in a step", {"steps": [{"run": "echo totum-pi-kick"}]}, "it mentions totum-pi"),
            ("plain-env", {**base, "environment": "totum-pi"}, "it names environment: totum-pi"),
        ):
            with self.subTest(probe=probe):
                def change(jobs):
                    jobs["grab"] = job
                    jobs["promote"]["needs"] = list(jobs["promote"]["needs"]) + ["grab"]
                problems = mutated(change)
                self.assertTrue(
                    any(f"grab can reach the Pi's kick key ({said}" in p and "does not run after the promote job" in p
                        for p in problems),
                    problems,
                )

    def test_a_longer_word_that_contains_totum_pi_is_not_a_mention(self):
        for word in ("totum-pixel", "TOTUM-PIP", "totum-pi2", "totum-pi_x", "xtotum-pi", "_totum-pi", "Xtotum-pi_"):
            with self.subTest(word=word):
                def change(jobs):
                    jobs["grab"] = {"runs-on": "ubuntu-24.04", "steps": [{"run": f"echo {word}"}]}
                    jobs["promote"]["needs"] = list(jobs["promote"]["needs"]) + ["grab"]
                problems = mutated(change)
                self.assertFalse(any("grab can reach the Pi's kick key" in p for p in problems), problems)

    def test_a_job_after_promote_that_preflight_cannot_follow_is_held_to_the_kick_rules(self):
        for probe, job in (
            ("reusable", {"uses": "./.github/workflows/x.yml"}),
            ("secrets-bare", {"steps": [{"run": "echo", "env": {"K": "${{ secrets }}"}}]}),
            ("totum-pi in a step", {"steps": [{"run": "echo deploy through totum-pi"}]}),
        ):
            with self.subTest(probe=probe):
                def change(jobs):
                    jobs["grab"] = {"needs": "promote", "if": KICK_IF, **job}
                problems = mutated(change)
                self.assertTrue(any("grab must set permissions: {}" in p for p in problems), problems)
                self.assertTrue(any("grab must run in environment: totum-pi" in p for p in problems), problems)
                self.assertFalse(any("does not run after the promote job" in p for p in problems), problems)

    def test_a_job_after_promote_with_some_other_environment_is_held_to_the_kick_rules(self):
        def change(jobs):
            jobs["stage"] = {"needs": "promote", "if": KICK_IF, "environment": "staging", "steps": [{"run": "echo"}]}
        problems = mutated(change)
        self.assertTrue(any("stage's if: must and in" in p and "TOTUM_PI_KICK_ENABLED" in p for p in problems))
        self.assertTrue(any("stage must set permissions: {}" in p for p in problems), problems)
        self.assertTrue(any("stage must run in environment: totum-pi" in p for p in problems), problems)

    def test_a_job_after_promote_that_can_reach_every_secret_is_held_to_the_kick_rules(self):
        push_to_main = "${{ !cancelled() && github.event_name == 'push' && github.ref == 'refs/heads/main' }}"
        for probe, job in (
            (
                "C: the key in lower case",
                {"steps": [{"run": "echo", "env": {"K": "${{ secrets.totum_pi_kick_ssh_key }}"}}]},
            ),
            ("D: secrets: inherit", {"uses": "./.github/workflows/x.yml", "secrets": "inherit"}),
            ("E: toJSON(secrets)", {"steps": [{"run": "echo", "env": {"K": "${{ toJSON(secrets) }}"}}]}),
        ):
            with self.subTest(probe=probe):
                def change(jobs):
                    jobs["grab"] = {"needs": "promote", "if": push_to_main, **job}
                problems = mutated(change)
                self.assertTrue(any("grab's if: must and in" in p and "TOTUM_PI_KICK_ENABLED" in p for p in problems))
                self.assertTrue(any("grab must set permissions: {}" in p for p in problems), problems)
                self.assertTrue(any("grab must run in environment: totum-pi" in p for p in problems), problems)
                self.assertFalse(any("does not run after the promote job" in p for p in problems), problems)

    def test_the_promote_job_itself_may_not_reach_the_pi(self):
        def change(jobs):
            jobs["promote"]["environment"] = "totum-pi"
        problems = mutated(change)
        self.assertTrue(any("promote can reach the Pi's kick key" in p for p in problems), problems)

    def test_a_job_that_cannot_reach_the_pi_is_left_alone_wherever_it_runs(self):
        def change(jobs):
            jobs["lint"] = {"steps": [{"run": "echo secrets.OTHER_KEY"}], "environment": "docs"}
            jobs["promote"]["needs"] = list(jobs["promote"]["needs"]) + ["lint"]
        self.assertEqual([], mutated(change))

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
