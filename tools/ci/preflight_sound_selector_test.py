#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)


class ASoundNeverEndsInABestFilmTest(unittest.TestCase):

    def found(self, source):
        return [selector for _, selector in preflight.sound_selectors_that_take_a_film(source)]

    def test_the_selector_that_fetched_a_film_of_a_gigabyte_is_caught(self):
        self.assertEqual(["ba[language^=$language]/ba/b"], self.found('val s = "ba[language^=$language]/ba/b"'))
        self.assertEqual([(2, "ba/b")], preflight.sound_selectors_that_take_a_film('val a = 1\nval s = "ba/b"\n'))

    def test_every_spelling_of_a_best_film_is_caught(self):
        for step in ("b", "best", "b[height<=720]", "bv*+ba", "bestvideo+bestaudio", "b*"):
            self.assertEqual([f"bestaudio/{step}"], self.found(f'x("bestaudio/{step}")'), step)

    def test_a_sound_by_itself_or_the_worst_there_is_passes(self):
        for selector in ("ba", "ba[language^=en]/ba", "bestaudio/worst", "bestaudio"):
            self.assertEqual([], self.found(f'x("{selector}")'), selector)

    def test_a_film_that_was_asked_for_passes(self):
        self.assertEqual([], self.found('"bv*[height<=720]+ba/b[height<=720]/bv*+ba/b"'))

    def test_other_words_that_begin_alike_pass(self):
        self.assertEqual([], self.found('"bar/b" "bananas/best" "https://x.test/ba/b"'))


if __name__ == "__main__":
    unittest.main()
