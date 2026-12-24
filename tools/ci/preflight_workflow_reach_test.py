#!/usr/bin/env python3
"""What a workflow may use and write: actions named by commit, writing and the way home only where they are used."""
import importlib.util
import pathlib
import unittest

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

COMMIT = "e8fca55a592a1b6a1217db26eec54c8faaf5aceb"
ON_MAIN = "${{ !cancelled() && github.event_name == 'push' && github.ref == 'refs/heads/main' }}"
BY_HAND = "${{ (github.event_name == 'schedule' || github.event_name == 'workflow_dispatch') && secrets.WG_CI_CONF || '' }}"


def reach(**job):
    return preflight.workflow_reach_problems({"permissions": {"contents": "read"}, "jobs": {"job": job}})


class PinnedActionsTest(unittest.TestCase):

    def test_a_commit_with_its_version_beside_it_is_right(self):
        self.assertEqual([], preflight.unpinned_actions(f"      - uses: some/action/part@{COMMIT} # v6.5.0\n"))

    def test_a_tag_a_branch_and_a_short_commit_are_caught(self):
        for ref in ("v6", "main", COMMIT[:12]):
            found = preflight.unpinned_actions(f"steps:\n  - uses: some/action@{ref} # v6.5.0\n")
            self.assertEqual(1, len(found), ref)
            self.assertIn("line 2", found[0])

    def test_a_commit_without_a_whole_version_is_caught(self):
        for comment in ("", " # v6", " # latest"):
            self.assertEqual(1, len(preflight.unpinned_actions(f"  uses: some/action@{COMMIT}{comment}\n")), comment)

    def test_githubs_own_and_ours_may_use_a_tag_or_a_branch(self):
        text = "- uses: actions/checkout@v7\n- uses: dewijones92/rules/evidence@main\n- uses: ./.github/actions/x\n"
        self.assertEqual([], preflight.unpinned_actions(text))

    def test_every_real_workflow_is_pinned(self):
        for path in sorted((ROOT / ".github/workflows").glob("*.yml")):
            self.assertEqual([], preflight.unpinned_actions(path.read_text()), path.name)


class WorkflowReachTest(unittest.TestCase):

    def test_the_real_workflow_has_no_problems(self):
        workflow = yaml.safe_load((ROOT / ".github/workflows/ci.yml").read_text())
        self.assertEqual([], preflight.workflow_reach_problems(workflow))

    def test_the_real_workflow_still_gives_the_live_phase_its_way_home(self):
        text = (ROOT / ".github/workflows/ci.yml").read_text()
        self.assertIn(f"WG_CI_CONF: {BY_HAND}", text)

    def test_a_job_that_may_write_is_limited_to_a_push_to_main(self):
        self.assertEqual([], reach(permissions={"contents": "write"}, **{"if": ON_MAIN}))
        self.assertEqual(1, len(reach(permissions={"contents": "write"})))
        self.assertEqual(1, len(reach(permissions="write-all", **{"if": "${{ !cancelled() }}"})))

    def test_a_job_that_only_reads_may_run_on_anything(self):
        self.assertEqual([], reach(permissions={"contents": "read", "pull-requests": "read"}))
        self.assertEqual([], reach())

    def test_a_workflow_that_leaves_its_permissions_to_the_setting_is_caught(self):
        self.assertEqual(1, len(preflight.workflow_reach_problems({"jobs": {}})))

    def test_the_way_home_on_every_event_is_caught_wherever_it_is_put(self):
        given = {"WG": "${{ secrets.WG_CI_CONF }}"}
        self.assertEqual(1, len(reach(env=given)))
        self.assertEqual(1, len(reach(steps=[{"env": given}])))
        self.assertEqual(1, len(reach(steps=[{"with": given}])))
        self.assertEqual(1, len(reach(steps=[{"run": "echo ${{ secrets.WG_CI_CONF }}"}])))
        self.assertEqual([], reach(steps=[{"env": {"WG": BY_HAND}}]))


if __name__ == "__main__":
    unittest.main()
