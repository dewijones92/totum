#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

SEAM = "tell/Teller.kt"
A_TOAST = 'Toast.makeText(context, "a", Toast.LENGTH_LONG).show()\n'


class ToastsAreMadeInOnePlaceTest(unittest.TestCase):

    def test_a_toast_somewhere_else_is_caught_with_its_line(self):
        found = preflight.toast_problems({SEAM: A_TOAST, "ui/Page.kt": "val a = 1\n" + A_TOAST}, {SEAM: "the seam"})
        self.assertEqual(1, len(found))
        self.assertIn("ui/Page.kt:2", found[0])

    def test_an_import_alone_is_caught_so_an_alias_is_no_way_round_it(self):
        source = "import android.widget.Toast as Bread\nBread.makeText(c, w, 1).show()\n"
        self.assertEqual(1, len(preflight.toast_problems({SEAM: A_TOAST, "ui/Page.kt": source}, {SEAM: "the seam"})))

    def test_a_listed_file_that_makes_none_any_more_is_caught(self):
        found = preflight.toast_problems({SEAM: A_TOAST, "Lock.kt": "val a = 1\n"}, {SEAM: "the seam", "Lock.kt": "why"})
        self.assertEqual(1, len(found))
        self.assertIn("Lock.kt", found[0])

    def test_a_listed_file_that_is_gone_is_caught(self):
        self.assertEqual(1, len(preflight.toast_problems({SEAM: A_TOAST}, {SEAM: "the seam", "Gone.kt": "why"})))

    def test_a_mention_in_a_comment_or_a_text_is_not_a_toast(self):
        source = '// was Toast.makeText before\nval words = "Toast.makeText"\n'
        self.assertEqual([], preflight.toast_problems({SEAM: A_TOAST, "ui/Page.kt": source}, {SEAM: "the seam"}))

    def test_the_real_app_has_none_outside_the_list(self):
        self.assertEqual([], preflight.toast_problems(preflight.app_sources(), preflight.MAKES_A_TOAST))


if __name__ == "__main__":
    unittest.main()
