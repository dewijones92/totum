#!/usr/bin/env python3
"""Tests for promote-release.py: when a canary release becomes the stable Latest (ADR 202).

Run: python3 tools/ci/promote_release_test.py
"""
import importlib.util
import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest import mock

_spec = importlib.util.spec_from_file_location("promote_release", Path(__file__).with_name("promote-release.py"))
promote = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(promote)

GREEN = {
    "verify-sponsorblock": "success",
    "verify-mock-youtube": "success",
    "instrumented": "success",
    "build": "success",
    "signed": "success",
}


def green_but(**overrides):
    return {**GREEN, **{job.replace("_", "-"): result for job, result in overrides.items()}}


class WhenEverythingPassedTest(unittest.TestCase):

    def test_a_green_run_is_promoted_over_an_older_latest(self):
        decision = promote.decide(GREEN, 120, 118)
        self.assertTrue(decision.promote)
        self.assertIn("promoting v0.1.120 to Latest", decision.reason)
        self.assertIn("newer stable is v0.1.118? no", decision.reason)

    def test_a_green_run_is_promoted_when_there_is_no_latest_yet(self):
        decision = promote.decide(GREEN, 120, None)
        self.assertTrue(decision.promote)
        self.assertIn("no current Latest", decision.reason)

    def test_the_reason_names_every_job_result(self):
        reason = promote.decide(GREEN, 120, 118).reason
        for job in GREEN:
            self.assertIn(f"{job}=success", reason)


class WhenAJobDidNotPassTest(unittest.TestCase):

    def test_a_failed_instrumented_job_means_no_promotion(self):
        decision = promote.decide(green_but(instrumented="failure"), 120, 118)
        self.assertFalse(decision.promote)
        self.assertIn("instrumented=failure", decision.reason)
        self.assertIn("stays a prerelease", decision.reason)

    def test_a_cancelled_instrumented_job_means_no_promotion(self):
        decision = promote.decide(green_but(instrumented="cancelled"), 120, 118)
        self.assertFalse(decision.promote)
        self.assertIn("instrumented=cancelled", decision.reason)

    def test_a_skipped_job_is_not_a_pass(self):
        decision = promote.decide(green_but(instrumented="skipped"), 120, 118)
        self.assertFalse(decision.promote)

    def test_a_failed_job_other_than_instrumented_also_blocks(self):
        for job in ("verify-sponsorblock", "verify-mock-youtube", "build", "signed"):
            with self.subTest(job=job):
                decision = promote.decide({**GREEN, job: "failure"}, 120, 118)
                self.assertFalse(decision.promote)
                self.assertIn(f"{job}=failure", decision.reason)

    def test_a_failure_blocks_even_when_there_is_no_latest(self):
        self.assertFalse(promote.decide(green_but(instrumented="failure"), 120, None).promote)

    def test_a_missing_instrumented_result_is_not_a_pass(self):
        results = {job: result for job, result in GREEN.items() if job != "instrumented"}
        decision = promote.decide(results, 120, 118)
        self.assertFalse(decision.promote)
        self.assertIn("no result for instrumented", decision.reason)

    def test_a_signed_release_that_is_missing_skipped_cancelled_or_red_is_not_a_pass(self):
        without = {job: result for job, result in GREEN.items() if job != "signed"}
        self.assertIn("no result for signed", promote.decide(without, 120, 118).reason)
        self.assertFalse(promote.decide(without, 120, 118).promote)
        for result in ("skipped", "cancelled", "failure"):
            with self.subTest(result=result):
                decision = promote.decide(green_but(signed=result), 120, 118)
                self.assertFalse(decision.promote)
                self.assertIn(f"signed={result}", decision.reason)

    def test_no_results_at_all_is_not_a_pass(self):
        decision = promote.decide({}, 120, None)
        self.assertFalse(decision.promote)
        self.assertIn("no result for build, signed, instrumented", decision.reason)


class WhenLatestMustNotMoveBackwardsTest(unittest.TestCase):

    def test_an_older_run_finishing_after_a_newer_one_is_not_promoted(self):
        decision = promote.decide(GREEN, 118, 120)
        self.assertFalse(decision.promote)
        self.assertIn("newer stable is v0.1.120", decision.reason)
        self.assertIn("must not move backwards", decision.reason)

    def test_the_comparison_is_numeric_not_textual(self):
        self.assertTrue(promote.decide(GREEN, 100, 99).promote)
        self.assertFalse(promote.decide(GREEN, 99, 100).promote)

    def test_a_release_that_is_already_latest_is_left_alone(self):
        decision = promote.decide(GREEN, 120, 120)
        self.assertFalse(decision.promote)
        self.assertIn("already Latest", decision.reason)

    def test_a_latest_tag_that_cannot_be_compared_is_left_alone(self):
        decision = promote.decide(GREEN, 120, None, latest_tag="latest")
        self.assertFalse(decision.promote)
        self.assertIn("cannot be compared", decision.reason)


class TagsTest(unittest.TestCase):

    def test_release_numbers(self):
        self.assertEqual(830, promote.release_number("v0.1.830"))
        self.assertEqual(7, promote.release_number("v0.1.7\n"))
        for tag in ("latest", "0.1.830", "v0.2.830", "v0.1.", "v0.1.8x", ""):
            with self.subTest(tag=tag):
                self.assertIsNone(promote.release_number(tag))


class CommandLineTest(unittest.TestCase):

    def run_cli(self, needs, tag="v0.1.120", latest="v0.1.118"):
        directory = tempfile.mkdtemp()
        needs_file = Path(directory) / "needs.json"
        needs_file.write_text(json.dumps(needs) if not isinstance(needs, str) else needs)
        output = Path(directory) / "github-output"
        env = {"GITHUB_OUTPUT": str(output), "GITHUB_STEP_SUMMARY": str(Path(directory) / "summary.md")}
        with mock.patch.dict(os.environ, env), mock.patch("builtins.print") as printed:
            code = promote.main(["--needs", str(needs_file), "--tag", tag, "--latest", latest])
        written = output.read_text() if output.exists() else ""
        return code, written, [call.args[0] for call in printed.call_args_list]

    @staticmethod
    def needs(**results):
        return {job.replace("_", "-"): {"result": result, "outputs": {}} for job, result in results.items()}

    def test_a_green_run_writes_promote_true_and_prints_the_reason(self):
        code, written, printed = self.run_cli(self.needs(**{k.replace("-", "_"): v for k, v in GREEN.items()}))
        self.assertEqual(0, code)
        self.assertEqual("promote=true\n", written)
        self.assertIn("promoting v0.1.120 to Latest", printed[0])

    def test_a_red_instrumented_job_writes_promote_false_and_still_exits_zero(self):
        results = {k.replace("-", "_"): v for k, v in green_but(instrumented="failure").items()}
        code, written, printed = self.run_cli(self.needs(**results))
        self.assertEqual(0, code)
        self.assertEqual("promote=false\n", written)
        self.assertIn("instrumented=failure", printed[0])

    def test_none_means_there_is_no_latest(self):
        results = {k.replace("-", "_"): v for k, v in GREEN.items()}
        code, written, printed = self.run_cli(self.needs(**results), latest="none")
        self.assertEqual("promote=true\n", written)
        self.assertIn("no current Latest", printed[0])

    def test_an_empty_latest_means_there_is_no_latest(self):
        results = {k.replace("-", "_"): v for k, v in GREEN.items()}
        _, written, printed = self.run_cli(self.needs(**results), latest="")
        self.assertEqual("promote=true\n", written)
        self.assertIn("no current Latest", printed[0])

    def test_an_older_run_writes_promote_false(self):
        results = {k.replace("-", "_"): v for k, v in GREEN.items()}
        _, written, printed = self.run_cli(self.needs(**results), tag="v0.1.118", latest="v0.1.120")
        self.assertEqual("promote=false\n", written)
        self.assertIn("must not move backwards", printed[0])

    def test_a_tag_that_is_not_a_release_is_refused_and_writes_nothing(self):
        code, written, _ = self.run_cli(self.needs(build="success"), tag="main")
        self.assertEqual(2, code)
        self.assertEqual("", written)

    def test_unreadable_job_results_are_refused_and_write_nothing(self):
        code, written, _ = self.run_cli("not json")
        self.assertEqual(2, code)
        self.assertEqual("", written)

    def test_job_results_that_are_not_an_object_are_refused(self):
        code, written, _ = self.run_cli(["build"])
        self.assertEqual(2, code)
        self.assertEqual("", written)


if __name__ == "__main__":
    unittest.main()
