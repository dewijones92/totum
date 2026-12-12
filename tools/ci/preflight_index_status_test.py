#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

TODOS = (
    "| Item | Area | Priority | Status |\n"
    "|---|---|---|---|\n"
    "| [Live starts soon](live-starts-soon.md) | playback | medium | built 2026-11-06 (tests owed) |\n"
)
FEATURES = (
    "| Feature | Area | Status | Detail |\n"
    "|---|---|---|---|\n"
    "| Live streams | playback | built (tests owed) | [live-streams.md](live-streams.md) |\n"
)


class TestsStateTest(unittest.TestCase):

    def test_the_three_states_and_none(self):
        self.assertEqual("owed", preflight.tests_state("built 2026-11-06 (tests owed)"))
        self.assertEqual("owed", preflight.tests_state("built; tests to follow"))
        self.assertEqual("owed", preflight.tests_state("built (tests pending)"))
        self.assertEqual("owed", preflight.tests_state("built; tests still to add"))
        self.assertEqual("written", preflight.tests_state("built; tests written"))
        self.assertEqual("written", preflight.tests_state("tests written 2026-11-14 (a device check still owed)"))
        self.assertEqual("written in part", preflight.tests_state("built; tests written in part"))
        self.assertIsNone(preflight.tests_state("built 2026-11-06, Batch A"))

    def test_in_part_wins_over_written_and_written_over_owed(self):
        self.assertEqual("written in part", preflight.tests_state("tests written in part, the rest tests owed"))
        self.assertEqual("written", preflight.tests_state("tests owed for X; tests written for Y"))


class FrontMatterStatusTest(unittest.TestCase):

    def test_reads_the_status_line_of_the_front_matter(self):
        self.assertEqual("built; tests written", preflight.front_matter_status("---\ntitle: t\nstatus: built; tests written\n---\nbody\n"))

    def test_a_status_line_in_the_body_is_not_the_status(self):
        self.assertIsNone(preflight.front_matter_status("---\ntitle: t\n---\nstatus: built\n"))

    def test_a_file_with_no_front_matter_has_none(self):
        self.assertIsNone(preflight.front_matter_status("# heading\nstatus: built\n"))


class IndexStatusDisagreementsTest(unittest.TestCase):

    def test_an_index_that_says_owed_over_a_file_that_says_written_is_caught(self):
        found = preflight.index_status_disagreements(TODOS, lambda target: "built; tests written")

        self.assertEqual([(3, "live-starts-soon.md", "owed", "written")], found)

    def test_a_row_that_says_written_over_a_file_that_says_owed_is_caught(self):
        index = TODOS.replace("tests owed", "tests written")

        found = preflight.index_status_disagreements(index, lambda target: "built; tests to follow")

        self.assertEqual([(3, "live-starts-soon.md", "written", "owed")], found)

    def test_in_part_against_written_is_a_disagreement(self):
        index = TODOS.replace("tests owed", "tests written in part")

        found = preflight.index_status_disagreements(index, lambda target: "built; tests written")

        self.assertEqual([(3, "live-starts-soon.md", "written in part", "written")], found)

    def test_agreement_and_silence_pass(self):
        self.assertEqual([], preflight.index_status_disagreements(TODOS, lambda target: "built; tests owed"))
        self.assertEqual([], preflight.index_status_disagreements(TODOS, lambda target: "built 2026-11-06"))
        self.assertEqual([], preflight.index_status_disagreements(TODOS, lambda target: None))

    def test_the_status_column_is_found_by_name_wherever_it_is(self):
        found = preflight.index_status_disagreements(FEATURES, lambda target: "built; tests written")

        self.assertEqual([(3, "live-streams.md", "owed", "written")], found)

    def test_words_in_other_columns_are_not_the_status(self):
        index = (
            "| Item | Area | Priority | Status |\n|---|---|---|---|\n"
            "| [Tests owed for the parser](a.md) | tests to follow | tests owed | built 2026-11-06 |\n"
        )

        self.assertEqual([], preflight.index_status_disagreements(index, lambda target: "built; tests written"))

    def test_a_row_linking_two_files_is_skipped_because_it_is_ambiguous(self):
        index = (
            "| Item | Area | Priority | Status |\n|---|---|---|---|\n"
            "| [A](a.md) and [B](b.md) | x | y | tests owed |\n"
        )

        self.assertEqual([], preflight.index_status_disagreements(index, lambda target: "tests written"))

    def test_a_link_to_a_file_with_no_status_does_not_count(self):
        index = (
            "| Item | Area | Priority | Status |\n|---|---|---|---|\n"
            "| [A](a.md) see [the ADR](../adr/0001-x.md) | x | y | tests owed |\n"
        )
        statuses = {"a.md": "built; tests written", "../adr/0001-x.md": None}

        found = preflight.index_status_disagreements(index, statuses.get)

        self.assertEqual([(3, "a.md", "owed", "written")], found)

    def test_a_link_with_an_anchor_still_finds_its_file(self):
        index = (
            "| Item | Area | Priority | Status |\n|---|---|---|---|\n"
            "| [A](a.md#section) | x | y | tests owed |\n"
        )

        found = preflight.index_status_disagreements(index, lambda target: "tests written")

        self.assertEqual([(3, "a.md", "owed", "written")], found)

    def test_the_real_indexes_agree_with_their_files(self):
        self.assertEqual(0, preflight.check_index_statuses_agree_with_their_files())


class ArchitectureModulesTest(unittest.TestCase):

    SETTINGS = 'include(":app")\ninclude(":lib:ytdlp")\ninclude(":lib:ytdlp-process")\n'

    def test_a_module_the_doc_never_names_is_caught(self):
        doc = "| `:app` | x |\n| `:lib:ytdlp` | y |\n"

        self.assertEqual([":lib:ytdlp-process"], preflight.modules_missing_from(self.SETTINGS, doc))

    def test_a_longer_name_does_not_cover_a_shorter_one(self):
        doc = "| `:app` | x |\n| `:lib:ytdlp-process` | y |\n"

        self.assertEqual([":lib:ytdlp"], preflight.modules_missing_from(self.SETTINGS, doc))

    def test_every_module_named_passes(self):
        doc = "`:app` `:lib:ytdlp` `:lib:ytdlp-process`"

        self.assertEqual([], preflight.modules_missing_from(self.SETTINGS, doc))

    def test_the_real_doc_names_every_real_module(self):
        self.assertEqual(
            [],
            preflight.modules_missing_from(preflight.SETTINGS_GRADLE.read_text(), preflight.ARCHITECTURE_DOC.read_text()),
        )


if __name__ == "__main__":
    unittest.main()
