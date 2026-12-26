import importlib.util
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).parent
spec = importlib.util.spec_from_file_location("against_main", HERE / "receivers-against-main.py")
against_main = importlib.util.module_from_spec(spec)
spec.loader.exec_module(against_main)

HEAD = "| Kodi | start | seek | one end |\n|---|---|---|---|\n"


def said(now, main, only_on_main=None):
    with tempfile.TemporaryDirectory() as folder:
        for name, receiver, table in (("now", "kodi", now), ("main", "kodi", main), ("main", only_on_main, main)):
            if table is not None and receiver is not None:
                (Path(folder) / name / receiver).mkdir(parents=True)
                (Path(folder) / name / receiver / "table.md").write_text(HEAD + table, encoding="utf-8")
        return against_main.report(against_main.tables(Path(folder) / "now"), against_main.tables(Path(folder) / "main"))


class AgainstMain(unittest.TestCase):
    def test_a_row_is_the_same_better_or_worse(self):
        text = said(
            "| a song | ✅ | ✅ | ✅ |\n| a film | ✅ | ❌ | ✅ |\n| a talk | ✅ | ✅ | 🟡 |\n\n- 🟡 a reason\n",
            "| a song | ✅ | ✅ | ✅ |\n| a film | ✅ | ✅ | ✅ |\n| a talk | 🟡 | 🟡 | 🟡 |\n",
        )
        self.assertIn("| kodi | a song | same as main |", text)
        self.assertIn("| kodi | a film | ❌ worse: seek |", text)
        self.assertIn("| kodi | a talk | 🎉 better: start, seek |", text)

    def test_a_fault_that_was_written_down_as_a_known_gap_still_shows_as_worse(self):
        self.assertIn("❌ worse: seek", said("| a song | ✅ | 🟡 | ✅ |\n", "| a song | ✅ | ✅ | ✅ |\n"))

    def test_a_step_that_is_not_tried_is_neither(self):
        self.assertIn("a live stream | same as main", said("| a live stream | ✅ | ➖ | ✅ |\n", "| a live stream | ✅ | ➖ | ✅ |\n"))

    def test_a_step_that_worked_on_main_and_is_no_longer_tried_is_said(self):
        self.assertIn("a song | ⚠️ no longer tried: seek", said("| a song | ✅ | ➖ | ✅ |\n", "| a song | ✅ | ✅ | ✅ |\n"))

    def test_a_receiver_that_did_not_start_is_said(self):
        song = "| a song | ✅ | ✅ | ✅ |\n"
        text = said(song, song, only_on_main="castbay")
        self.assertIn("| castbay | everything | ❌ did not start |", text)
        self.assertIn("| kodi | a song | same as main |", text)

    def test_a_new_row_a_row_that_is_gone_and_no_run_on_main_are_said(self):
        text = said("| a photo | ✅ | ✅ | ✅ |\n", "| a song | ✅ | ✅ | ✅ |\n")
        self.assertIn("a photo | 🆕 main has no such row", text)
        self.assertIn("a song | ❌ this row is gone", text)
        self.assertIn("main has no run", said("| a photo | ✅ | ✅ | ✅ |\n", None))


if __name__ == "__main__":
    unittest.main()
