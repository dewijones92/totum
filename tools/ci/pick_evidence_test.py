#!/usr/bin/env python3
"""pick-evidence.py: past the limit it removes only pictures the description does not name, however it writes them."""
import contextlib
import importlib.util
import io
import pathlib
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).resolve().parent / "pick-evidence.py"
spec = importlib.util.spec_from_file_location("pick_evidence", SCRIPT)
pick_evidence = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pick_evidence)


class PickEvidenceTest(unittest.TestCase):

    def pick(self, names, description, most):
        with tempfile.TemporaryDirectory() as tmp:
            folder = pathlib.Path(tmp) / "evidence"
            folder.mkdir()
            for name in names:
                (folder / f"{name}.png").write_bytes(b"a picture")
            body = pathlib.Path(tmp) / "description.md"
            body.write_text(description, encoding="utf-8")
            said = io.StringIO()
            with contextlib.redirect_stdout(said):
                code = pick_evidence.main(
                    ["--folder", str(folder), "--most", str(most), "--description", str(body)],
                )
            self.assertEqual(0, code)
            return sorted(path.stem for path in folder.iterdir()), said.getvalue()

    def test_every_way_of_writing_a_claim_keeps_its_picture(self):
        for line in (
            "- zz-badge (screenshot): the badge is shown",
            "* zz-badge (screenshot): the badge is shown",
            "+ zz-badge (screenshot): the badge is shown",
            "1. zz-badge (screenshot): the badge is shown",
            "zz-badge (screenshot): the badge is shown",
            "- `zz-badge` (screenshot): the badge is shown",
            "- **zz-badge** (screenshot): the badge is shown",
            "- **`zz-badge`** (Screenshot): the badge is shown",
            "-  zz-badge(screenshot): the badge is shown",
            "- zz-badge.png (screenshot): the badge is shown",
            "The badge itself is in zz-badge.",
        ):
            with self.subTest(line=line):
                kept, _ = self.pick(["aa", "bb", "zz-badge"], f"## 📸 Evidence\r\n{line}\r\n", most=1)
                self.assertEqual(["zz-badge"], kept)

    def test_a_longer_name_does_not_claim_the_shorter_one(self):
        kept, _ = self.pick(["badge", "lock-badge", "lock-badge-dark"], "- lock-badge-dark (screenshot): dark", most=1)
        self.assertEqual(["lock-badge-dark"], kept)

    def test_within_the_limit_nothing_is_removed(self):
        kept, said = self.pick(["aa", "bb"], "", most=2)
        self.assertEqual(["aa", "bb"], kept)
        self.assertNotIn("left out", said)

    def test_past_the_limit_only_as_many_as_needed_are_removed_and_each_is_said(self):
        kept, said = self.pick(["aa", "bb", "cc", "dd"], "- dd (screenshot): the last one", most=3)
        self.assertEqual(["aa", "bb", "dd"], kept)
        self.assertEqual(1, said.count("left out"))
        self.assertIn("left out cc", said)

    def test_a_claimed_picture_is_never_removed_even_past_the_limit(self):
        kept, said = self.pick(["aa", "bb"], "- aa (screenshot): one\n- bb (screenshot): two", most=1)
        self.assertEqual(["aa", "bb"], kept)
        self.assertIn("::warning::", said)

    def test_the_log_says_which_claimed_pictures_are_here_and_which_are_not(self):
        _, said = self.pick(["aa"], "- `aa` (screenshot): one\n- **in-the-other-shard** (screenshot): two", most=50)
        self.assertIn("claimed picture kept: aa", said)
        self.assertIn("claimed picture not here: in-the-other-shard", said)

    def test_a_test_or_log_claim_is_not_taken_for_a_picture(self):
        _, said = self.pick(["aa"], '- plays (test "it plays"): it does\n- run-log (log): it ran', most=50)
        self.assertNotIn("claimed picture", said)

    def test_a_measurement_counts_towards_the_limit_and_is_never_removed(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = pathlib.Path(tmp) / "evidence"
            folder.mkdir()
            for name in ("aa.png", "bb.png", "zz-memory.txt"):
                (folder / name).write_bytes(b"something")
            body = pathlib.Path(tmp) / "description.md"
            body.write_text("", encoding="utf-8")
            with contextlib.redirect_stdout(io.StringIO()):
                pick_evidence.main(["--folder", str(folder), "--most", "2", "--description", str(body)])
            self.assertEqual(["aa.png", "zz-memory.txt"], sorted(path.name for path in folder.iterdir()))

    def test_no_pictures_at_all_is_fine(self):
        kept, said = self.pick([], "", most=50)
        self.assertEqual([], kept)
        self.assertIn("0 screenshot(s): none", said)


if __name__ == "__main__":
    unittest.main()
