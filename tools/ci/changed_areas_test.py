#!/usr/bin/env python3
"""Tests for changed-areas.sh, the one place that says which app a change touches (ADR 248).

Every required check depends on it: its answer skips a workflow's jobs, and a skipped job counts as passing.

Run: python3 tools/ci/changed_areas_test.py
"""
import os
import pathlib
import stat
import subprocess
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).with_name("changed-areas.sh")


def run(args, stdin="", env=None):
    result = subprocess.run(
        ["sh", str(SCRIPT), *args],
        input=stdin,
        capture_output=True,
        text=True,
        env=env,
        check=False,
    )
    answer = dict(line.split("=", 1) for line in result.stdout.split())
    return answer, result


def areas_of(*lines):
    answer, _ = run(["--files"], "".join(line + "\n" for line in lines))
    return answer


class FilesTest(unittest.TestCase):

    def test_a_totum_file_needs_only_totum_s_checks(self):
        self.assertEqual({"totum": "true", "aerarium": "false"}, areas_of("app/src/main/AndroidManifest.xml"))

    def test_an_aerarium_file_and_its_workflow_need_only_aerarium_s_checks(self):
        self.assertEqual(
            {"totum": "false", "aerarium": "true"},
            areas_of("aerarium/src/server.ts", ".github/workflows/aerarium.yml"),
        )

    def test_a_change_to_both_needs_both(self):
        self.assertEqual({"totum": "true", "aerarium": "true"}, areas_of("docs/decisions.md", "aerarium/README.md"))

    def test_a_file_moved_out_of_aerarium_still_runs_aerarium_s_checks(self):
        self.assertEqual(
            {"totum": "true", "aerarium": "true"},
            areas_of("docs/finance.md\taerarium/docs/finance.md"),
        )

    def test_a_file_moved_into_aerarium_still_runs_totum_s_checks(self):
        self.assertEqual(
            {"totum": "true", "aerarium": "true"},
            areas_of("aerarium/tools/sync.sh\ttools/sync.sh"),
        )

    def test_a_move_within_one_app_stays_in_that_app(self):
        self.assertEqual(
            {"totum": "false", "aerarium": "true"},
            areas_of("aerarium/src/new.ts\taerarium/src/old.ts"),
        )

    def test_the_emulator_s_sign_in_under_aerarium_still_runs_preflight_the_only_check_that_knows_its_name(self):
        for path in ("aerarium/youtube_account.xml", "aerarium/tools/youtube_account.xml"):
            with self.subTest(path=path):
                self.assertEqual({"totum": "true", "aerarium": "true"}, areas_of(path))

    def test_the_scripts_both_apps_checks_install_with_run_both_apps_checks(self):
        for path in ("tools/ci/apt-install.sh", "tools/ci/install-chromium.sh"):
            with self.subTest(path=path):
                self.assertEqual({"totum": "true", "aerarium": "true"}, areas_of(path))

    def test_a_path_with_spaces_is_one_path(self):
        self.assertEqual({"totum": "false", "aerarium": "true"}, areas_of("aerarium/docs/a note.md"))

    def test_lines_that_name_no_file_run_everything_and_say_why(self):
        for lines in (["\taerarium/docs/old.md"], ["\tdocs/old.md", "\t\taerarium/old.ts"]):
            with self.subTest(lines=lines):
                answer, result = run(["--files"], "".join(line + "\n" for line in lines))

                self.assertEqual({"totum": "true", "aerarium": "true"}, answer)
                self.assertIn("the list looks malformed", result.stderr)

    def test_no_files_at_all_needs_no_area(self):
        self.assertEqual({"totum": "false", "aerarium": "false"}, areas_of())
        self.assertEqual({"totum": "false", "aerarium": "false"}, areas_of("", "  ", "\t"))


class FakeGh:
    """A `gh` on PATH that records its arguments and prints what it is given, or fails."""

    def __init__(self, test, prints=None, fails=False):
        self.dir = tempfile.mkdtemp()
        test.addCleanup(self.tidy)
        self.args = pathlib.Path(self.dir, "args")
        self.listing = pathlib.Path(self.dir, "listing")
        self.listing.write_text(prints or "")
        gh = pathlib.Path(self.dir, "gh")
        body = "exit 1" if fails else f'cat "{self.listing}"'
        gh.write_text(f'#!/bin/sh\nprintf "%s\\n" "$@" > "{self.args}"\n{body}\n')
        gh.chmod(gh.stat().st_mode | stat.S_IXUSR)
        self.env = dict(os.environ, PATH=f"{self.dir}{os.pathsep}{os.environ.get('PATH', '')}",
                        GITHUB_REPOSITORY="owner/repo")

    def tidy(self):
        for name in ("args", "listing", "gh"):
            pathlib.Path(self.dir, name).unlink(missing_ok=True)
        os.rmdir(self.dir)

    def recorded(self):
        return self.args.read_text().splitlines()


class PullRequestTest(unittest.TestCase):

    def test_the_pr_s_files_are_asked_for_with_their_old_names(self):
        gh = FakeGh(self, prints="docs/finance.md\taerarium/docs/finance.md\n")

        answer, _ = run(["--pr", "42"], env=gh.env)

        self.assertEqual({"totum": "true", "aerarium": "true"}, answer)
        args = gh.recorded()
        self.assertIn("repos/owner/repo/pulls/42/files", args)
        self.assertEqual('.[] | [.filename, (.previous_filename // "")] | @tsv', args[args.index("--jq") + 1])

    def test_an_unreadable_file_list_runs_everything(self):
        answer, result = run(["--pr", "42"], env=FakeGh(self, fails=True).env)

        self.assertEqual({"totum": "true", "aerarium": "true"}, answer)
        self.assertIn("could not be read", result.stderr)

    def test_an_empty_file_list_runs_everything(self):
        answer, result = run(["--pr", "42"], env=FakeGh(self, prints="").env)

        self.assertEqual({"totum": "true", "aerarium": "true"}, answer)
        self.assertIn("lists no files", result.stderr)

    def test_not_a_pull_request_runs_everything(self):
        answer, _ = run(["--pr", ""])

        self.assertEqual({"totum": "true", "aerarium": "true"}, answer)


if __name__ == "__main__":
    unittest.main()
