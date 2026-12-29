#!/usr/bin/env python3
"""One job of each workflow that publishes an app has the signing key, and nothing goes out unless that job passed (ADR 202)."""
import copy
import importlib.util
import pathlib
import unittest

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

ON_MAIN = "!cancelled() && github.event_name == 'push' && github.ref == 'refs/heads/main'"
KEY = {"KEY": "${{ secrets.SIGNING_KEY_PASSWORD }}"}
GOOD = {
    "ci.yml": {
        "jobs": {
            "build": {"steps": [{"run": "./gradlew test"}]},
            "signed": {
                "if": "${{ " + ON_MAIN + " }}",
                "steps": [
                    {"env": KEY, "run": "./gradlew assembleRelease"},
                    {"if": "always()", "run": 'rm -f "${RUNNER_TEMP}/totum-release.jks"'},
                    {"run": "python3 tools/ci/release-signature.py totum.apk"},
                    {"uses": "actions/upload-artifact@v7"},
                ],
            },
            "publish": {
                "needs": ["build", "signed"],
                "if": "${{ " + ON_MAIN + " && needs.build.result == 'success' && needs.signed.result == 'success' }}",
                "steps": [{"run": "gh release create v1 totum.apk --prerelease --latest=false"}],
            },
        },
    },
    "other.yml": {"jobs": {"look": {"steps": [{"run": "echo hi"}]}}},
}


class SigningKeyTest(unittest.TestCase):

    def assert_caught(self, words, change):
        workflows = copy.deepcopy(GOOD)
        change(workflows, workflows["ci.yml"]["jobs"])
        problems = preflight.signing_key_problems(workflows)
        self.assertTrue(any(words in problem for problem in problems), problems)

    def test_the_intended_workflow_has_no_problems(self):
        self.assertEqual([], preflight.signing_key_problems(GOOD))

    def test_the_real_workflows_have_no_problems(self):
        real = {path.name: yaml.safe_load(path.read_text()) for path in (ROOT / ".github/workflows").glob("*.yml")}
        self.assertEqual([], preflight.signing_key_problems(real))

    def test_the_key_in_a_second_job_is_caught_in_any_workflow(self):
        self.assert_caught("ci.yml: build, ci.yml: signed", lambda _, jobs: jobs["build"]["steps"][0].update(env=KEY))
        self.assert_caught(
            "other.yml: look", lambda workflows, _: workflows["other.yml"]["jobs"]["look"]["steps"][0].update(env=KEY),
        )

    def test_the_browser_has_its_own_job_under_the_same_rules(self):
        both = {**copy.deepcopy(GOOD), "browser.yml": copy.deepcopy(GOOD["ci.yml"])}
        publish = both["browser.yml"]["jobs"]["publish"]
        publish["steps"][0]["run"] = "gh release upload browser totum-browser-arm64.apk --clobber"
        self.assertEqual([], preflight.signing_key_problems(both))
        publish["needs"].remove("signed")
        self.assertTrue(any("must need signed" in problem for problem in preflight.signing_key_problems(both)))
        del both["browser.yml"]["jobs"]["signed"]
        self.assertTrue(any("signed of browser.yml" in problem for problem in preflight.signing_key_problems(both)))

    def test_the_key_given_to_a_whole_workflow_is_caught(self):
        self.assert_caught("outside its jobs", lambda workflows, _: workflows["other.yml"].update(env=KEY))

    def test_a_key_that_no_job_has_is_caught(self):
        self.assert_caught("these do: none", lambda _, jobs: jobs["signed"]["steps"].pop(0))

    def test_the_key_on_another_event_than_a_push_to_main_is_caught(self):
        for condition in ("${{ !cancelled() }}", "${{ " + ON_MAIN + " || github.event_name == 'pull_request' }}"):
            self.assert_caught("signed", lambda _, jobs: jobs["signed"].update({"if": condition}))

    def test_a_key_that_stays_behind_after_a_failure_is_caught(self):
        self.assert_caught("must remove totum-release.jks", lambda _, jobs: jobs["signed"]["steps"].pop(1))
        self.assert_caught("must remove totum-release.jks", lambda _, jobs: jobs["signed"]["steps"][1].pop("if"))

    def test_an_apk_that_nobody_asked_who_signed_it_is_caught(self):
        self.assert_caught("before it hands anything on", lambda _, jobs: jobs["signed"]["steps"].pop(2))
        self.assert_caught("before it hands anything on", lambda _, jobs: jobs["signed"]["steps"].reverse())

    def test_a_signature_check_that_does_not_count_is_caught(self):
        for soft in ({"continue-on-error": True}, {"if": "success()"}):
            self.assert_caught("must always count", lambda _, jobs: jobs["signed"]["steps"][2].update(soft))
        self.assert_caught(
            "must not have continue-on-error", lambda _, jobs: jobs["signed"].update({"continue-on-error": True}),
        )

    def test_a_release_that_waits_for_only_one_of_the_two_is_caught(self):
        for job in ("build", "signed"):
            self.assert_caught(f"must need {job}", lambda _, jobs: jobs["publish"]["needs"].remove(job))

    def test_a_release_that_waits_but_does_not_ask_how_it_ended_is_caught(self):
        self.assert_caught(
            "needs.signed.result == 'success'", lambda _, jobs: jobs["publish"].update({"if": "${{ " + ON_MAIN + " }}"}),
        )


if __name__ == "__main__":
    unittest.main()
