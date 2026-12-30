#!/usr/bin/env python3
import datetime
import importlib.util
import os
import pathlib
import subprocess
import tempfile
import unittest
from unittest import mock

HERE = pathlib.Path(__file__).resolve()
spec = importlib.util.spec_from_file_location("docs_index", HERE.with_name("index.py"))
index = importlib.util.module_from_spec(spec)
spec.loader.exec_module(index)

BEFORE, FROM = index.NO_NEW_ROWS_FROM - datetime.timedelta(days=1), index.NO_NEW_ROWS_FROM
DECISIONS = "# Decisions\n\n| Decision | Choice | Why |\n|---|---|---|\n| Brand | Dynamic colour OFF by default | It hides the brand |\n"
TODOS = "| Item | Area | Priority | Status |\n|---|---|---|---|\n| [A lamp](a-lamp.md) | kit | low | open |\n"


def page(body: str = "", **facts) -> str:
    return "---\n" + "".join(f"{key}: {value}\n" for key, value in facts.items()) + f"---\n\n{body}\n"


def adr(title: str, body: str = "", **more) -> str:
    return page(body, title=title, kind="adr", status="accepted", updated="2027-01-01", **more)


class DocsTest(unittest.TestCase):

    def setUp(self):
        no_event = mock.patch.dict(os.environ)
        no_event.start()
        self.addCleanup(no_event.stop)
        os.environ.pop("GITHUB_EVENT_NAME", None)
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = pathlib.Path(folder.name)
        self.write("docs/decisions.md", DECISIONS)
        self.write("docs/todos/_index.md", TODOS)
        self.write("docs/todos/a-lamp.md", page(title="A lamp", kind="todo", status="shipped", updated="2027-01-01"))
        self.write("docs/adr/_index.md", "| # | Decision | Status |\n|---|---|---|\n| 1 | [Old](0001-old.md) | Accepted |\n")
        self.write("docs/adr/0001-old.md", adr("Old"))

    def write(self, name: str, text: str):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)

    def found(self, question: str) -> list:
        return [entry.where for entry in index.ranked(index.entries(self.root), question.split())]

    def problems(self, today=BEFORE, was=None) -> tuple:
        return index.problems_here(self.root, today, was or (lambda name: (self.root / name).read_text() if (self.root / name).is_file() else ""))


class FindTest(DocsTest):

    def test_an_old_row_answers_a_question_in_american_spelling_too(self):
        self.assertEqual("docs/decisions.md:5", self.found("why is dynamic color off?")[0])

    def test_the_line_that_says_which_question_a_file_answers_comes_before_a_file_that_only_has_the_words(self):
        self.write("docs/adr/0002-play-on.md", adr("Play on", in_short="What decides which device plays"))
        self.write("docs/adr/0003-other.md", adr("Other", "It plays. A device."))

        self.assertEqual(["docs/adr/0002-play-on.md", "docs/adr/0003-other.md"], self.found("what decides which device plays?")[:2])

    def test_a_question_about_a_test_gets_the_line_about_the_test_first(self):
        self.write("docs/features/tail.md", page(title="The silent tail", status="shipped"))
        self.write("docs/tests/tail.md", page("| What | Kind | Where |\n|---|---|---|\n| A silent tail ends it | JVM | `TailTest` |", title="Tail"))

        self.assertEqual("docs/tests/tail.md:7", self.found("which test covers a silent tail?")[0])

    def test_another_form_of_the_word_is_found(self):
        self.write("docs/adr/0002-a-lock.md", adr("What stops a delete"))

        self.assertIn("docs/adr/0002-a-lock.md", self.found("deleted"))

    def test_the_rules_every_session_reads_are_searched_as_well(self):
        self.write("CLAUDE.md", "- **The player**: `SeekSteps` on every\n  player.\n- **Other**: no\n")

        self.assertEqual(["CLAUDE.md"], self.found("seeksteps"))


class TableTest(DocsTest):

    def test_a_todo_has_the_status_of_its_file_and_the_area_of_its_old_row(self):
        self.assertEqual(["kit · low · shipped"], [entry.note for entry in index.table(self.root, "todos")])

    def test_a_decision_is_an_old_row_an_adr_with_its_line_or_a_file_of_its_own(self):
        self.write("docs/adr/0002-new.md", adr("New", in_short="Why it is new"))
        self.write("docs/decisions/small.md", page(title="Small", kind="decision", updated="2027-01-01", in_short="Why it is small"))

        self.assertEqual(["Brand", "Small", "ADR 2: New"], [entry.title for entry in index.table(self.root, "decisions")])

    def test_an_adr_with_an_old_row_is_one_decision_and_not_two(self):
        self.write("docs/decisions.md", DECISIONS + "| Old | [ADR 1](adr/0001-old.md) | why |\n")
        self.write("docs/adr/0001-old.md", adr("Old", in_short="Why it is old"))

        self.assertEqual(["Brand", "Old"], [entry.title for entry in index.table(self.root, "decisions")])


class CheckTest(DocsTest):

    def test_files_with_an_old_row_need_nothing_new(self):
        self.assertEqual(([], []), self.problems(FROM))

    def test_a_new_file_says_its_whole_row(self):
        self.write("docs/adr/0002-new.md", adr("New"))
        self.write("docs/todos/new.md", page(title="New", kind="todo", status="open", updated="2027-01-01", in_short="x"))

        wrong, _ = self.problems()

        self.assertEqual(2, len(wrong))
        self.assertIn("docs/adr/0002-new.md: its front matter has no in_short.", wrong[0])
        self.assertIn("docs/todos/new.md: its front matter has no area, priority.", wrong[1])

    def test_a_line_that_is_a_story_is_too_long(self):
        self.write("docs/adr/0002-new.md", adr("New", in_short="x" * (index.LONGEST_IN_SHORT + 1)))

        self.assertIn("in_short is longer", self.problems()[0][0])

    def test_a_file_about_tests_names_a_test(self):
        self.write("docs/tests/new.md", page("Many tests.", title="New", kind="tests", updated="2027-01-01"))

        self.assertIn("no line with a test", self.problems()[0][0])

    def test_one_number_for_two_adrs_is_wrong_and_the_other_app_has_numbers_of_its_own(self):
        self.write("aerarium/docs/adr/0001-its-own.md", adr("Its own", in_short="x"))
        self.assertEqual([], self.problems()[0])

        self.write("docs/adr/0001-twin.md", adr("Twin", in_short="x"))
        self.assertIn("docs/adr/0001: two ADRs with one number: 0001-old.md (here), 0001-twin.md (here)", self.problems()[0][0])

    def test_two_open_pull_requests_with_one_number_are_named_and_a_stack_with_one_file_is_not(self):
        both = {"main": set(), "#7": {"docs/adr/0009-a.md"}, "#8": {"docs/adr/0009-b.md"}}
        self.assertIn("0009-a.md (#7), 0009-b.md (#8)", index.same_number(both)[0])
        self.assertEqual([], index.same_number({"#7": {"docs/adr/0009-a.md"}, "#8": {"docs/adr/0009-a.md"}}))

    def test_a_new_row_in_an_old_table_is_a_warning_and_then_wrong(self):
        old = self.root.joinpath("docs/decisions.md").read_text()
        was = lambda name: old if name == "docs/decisions.md" else (self.root / name).read_text() if (self.root / name).is_file() else ""
        self.write("docs/decisions.md", old + "| New | x | y |\n")

        self.assertEqual((0, 1), tuple(map(len, self.problems(BEFORE, was))))
        self.assertEqual((1, 0), tuple(map(len, self.problems(FROM, was))))

    def test_an_old_row_may_still_be_corrected_and_words_may_be_added_above_it(self):
        old = self.root.joinpath("docs/decisions.md").read_text()
        was = lambda name: old if name == "docs/decisions.md" else (self.root / name).read_text() if (self.root / name).is_file() else ""
        self.write("docs/decisions.md", old.replace("OFF", "off").replace("# Decisions\n", "# Decisions\n\n> No new rows.\n"))

        self.assertEqual(([], []), self.problems(FROM, was))


class GitTest(DocsTest):

    def git(self, *arguments: str):
        who = ["-c", "user.name=a", "-c", "user.email=a@example.org", "-c", "commit.gpgsign=false"]
        subprocess.run(["git", "-C", str(self.root), *who, *arguments], check=True, capture_output=True)

    def commit(self):
        self.git("add", ".")
        self.git("commit", "-qm", "x")

    def test_a_run_compares_with_the_commit_before_and_says_so_when_it_has_none(self):
        self.git("init", "-q")
        self.commit()
        with mock.patch.dict(os.environ, {"GITHUB_ACTIONS": "true", "GITHUB_EVENT_NAME": "pull_request"}):
            self.assertIn("fetch-depth", index.problems_here(self.root, FROM)[0][0])

            self.write("docs/todos/_index.md", TODOS + "| [More](https://example.org) | kit | low | open |\n")
            self.commit()

            self.assertIn("docs/todos/_index.md: 1 new row(s)", index.problems_here(self.root, FROM)[0][0])

        with mock.patch.dict(os.environ, {"GITHUB_ACTIONS": "true", "GITHUB_EVENT_NAME": "push"}):
            wrong, late = index.problems_here(self.root, FROM)
            self.assertEqual((0, 1), (len(wrong), len(late)), "a merge that was green before the date turns main red")

    def test_the_next_number_is_free_on_every_pushed_branch(self):
        self.git("init", "-q")
        self.commit()
        self.assertEqual(2, index.next_number(self.root, "docs"))

        self.git("checkout", "-qb", "other")
        self.write("docs/adr/0007-elsewhere.md", adr("Elsewhere", in_short="x"))
        self.commit()
        self.git("update-ref", "refs/remotes/origin/other", "HEAD")
        self.git("checkout", "-q", "-")

        self.assertFalse((self.root / "docs/adr/0007-elsewhere.md").exists())
        self.assertEqual(8, index.next_number(self.root, "docs"))


class ThisRepositoryTest(unittest.TestCase):

    def test_three_questions_that_were_asked_before_the_tables_went(self):
        found = index.entries(index.ROOT)
        for question, answer in {
            "why is dynamic colour off?": "docs/decisions.md",
            "what decides which device plays?": "docs/adr/0169-",
            "when does the screen stay on?": "docs/adr/0161-",
        }.items():
            self.assertTrue(any(answer in entry.where for entry in index.ranked(found, question.split())[:8]), question)
        self.assertTrue(any("SilentTailTest" in path for path in index.named_tests(index.ROOT, "which test covers a silent tail?".split())))


if __name__ == "__main__":
    unittest.main()
