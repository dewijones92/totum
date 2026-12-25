#!/usr/bin/env python3
"""Decide whether a canary release is promoted to the stable "Latest" release (ADR 202).

Every push to main publishes its signed APK as a prerelease. This is the one place that says whether
that release also becomes Latest, so the rule is testable and its reason is written into the run log.

Promote only when ALL of these hold:

* every job the run depended on finished `success` (a `failure`, `cancelled` or `skipped` is not a pass,
  and a missing `build`, `signed` or `instrumented` result is not a pass either);
* this release's number is HIGHER than the current Latest's, so Latest never moves backwards;
* there is no current Latest, or it is a `v0.1.<n>` tag this script can compare.

Usage:
    promote-release.py --needs needs.json --tag v0.1.123 --latest v0.1.120
`needs.json` is the workflow's `toJSON(needs)`. `--latest ""` (or `none`) means the repository has no
Latest release. Prints the decision and its reasons, and appends `promote=true|false` to $GITHUB_OUTPUT.
Exit code: 0 for promote or skip, 2 for input that cannot be judged (a bug in the workflow, not in a build).
"""
import argparse
import json
import os
import re
import sys
from dataclasses import dataclass

REQUIRED_JOBS = ("build", "signed", "instrumented")
TAG = re.compile(r"^v0\.1\.(\d+)$")


@dataclass(frozen=True)
class Decision:
    promote: bool
    reason: str


def release_number(tag: str) -> int | None:
    match = TAG.match(tag.strip())
    return int(match.group(1)) if match else None


def results_of(needs: dict) -> dict[str, str]:
    return {job: str((body or {}).get("result", "missing")) for job, body in needs.items()}


def describe(results: dict[str, str]) -> str:
    return ", ".join(f"{job}={result}" for job, result in sorted(results.items())) or "no job results"


def decide(results: dict[str, str], this_number: int, latest_number: int | None, latest_tag: str = "") -> Decision:
    seen = describe(results)
    missing = [job for job in REQUIRED_JOBS if job not in results]
    if missing:
        return Decision(False, f"not promoting v0.1.{this_number}: no result for {', '.join(missing)} ({seen})")
    not_passed = {job: result for job, result in results.items() if result != "success"}
    if not_passed:
        return Decision(False, f"not promoting v0.1.{this_number}: {describe(not_passed)}; stays a prerelease ({seen})")
    if latest_tag.strip() and latest_number is None:
        return Decision(
            False,
            f"not promoting v0.1.{this_number}: current Latest {latest_tag!r} is not a v0.1.<n> tag, "
            f"so it cannot be compared and Latest is left alone ({seen})",
        )
    if latest_number is None:
        return Decision(True, f"promoting v0.1.{this_number} to Latest: {seen}, no current Latest")
    if this_number < latest_number:
        return Decision(
            False,
            f"not promoting v0.1.{this_number}: newer stable is v0.1.{latest_number}, so Latest must not move "
            f"backwards ({seen})",
        )
    if this_number == latest_number:
        return Decision(False, f"not promoting v0.1.{this_number}: it is already Latest ({seen})")
    return Decision(True, f"promoting v0.1.{this_number} to Latest: {seen}, newer stable is v0.1.{latest_number}? no")


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--needs", required=True, help="file holding the workflow's toJSON(needs)")
    parser.add_argument("--tag", required=True, help="this run's release tag, v0.1.<run number>")
    parser.add_argument("--latest", default="", help="the current Latest release's tag; empty or 'none' for no Latest")
    args = parser.parse_args(argv)

    this_number = release_number(args.tag)
    if this_number is None:
        print(f"promote-release: --tag {args.tag!r} is not v0.1.<n>", file=sys.stderr)
        return 2
    try:
        with open(args.needs, encoding="utf-8") as handle:
            needs = json.load(handle)
    except (OSError, ValueError) as error:
        print(f"promote-release: cannot read the job results in {args.needs}: {error}", file=sys.stderr)
        return 2
    if not isinstance(needs, dict):
        print(f"promote-release: the job results in {args.needs} are not an object", file=sys.stderr)
        return 2

    latest_tag = "" if args.latest.strip().lower() == "none" else args.latest.strip()
    decision = decide(results_of(needs), this_number, release_number(latest_tag) if latest_tag else None, latest_tag)
    print(decision.reason)
    output = os.environ.get("GITHUB_OUTPUT")
    if output:
        with open(output, "a", encoding="utf-8") as handle:
            handle.write(f"promote={'true' if decision.promote else 'false'}\n")
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as handle:
            handle.write(f"### Release channel\n\n{decision.reason}\n")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
