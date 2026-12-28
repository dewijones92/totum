#!/usr/bin/env python3
"""The guard in preflight.py that an example written like a download has a made-up title.

The names it must refuse are put together from pieces here, because a line of this file that held one whole would fail
the very guard under test. They are made up as well.
"""
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

UNKNOWN = "Quince.Harbour"


def titles(text: str) -> list[int]:
    return [line for line, _ in preflight.unknown_download_titles(text)]


class ExampleTitlesTest(unittest.TestCase):

    def test_a_film_and_an_episode_with_an_unknown_title_are_found_with_their_line(self):
        for name in (
            UNKNOWN + ".2019" + ".1080p.WEBRip.x265-GRP",
            UNKNOWN + ".S02E03" + ".720p.WEB.h264-GRP.mkv",
            UNKNOWN + ".S02" + ".COMPLETE.720p.BluRay.x264-GRP",
            "Quince Harbour (2019)" + " (2160p BluRay x265 10bit)",
            "Quince Harbour 2019" + " REMASTERED 1080p BluRay",
            "Quince_Harbour_2019" + "_1080p_HEVC",
            "Quince Harbour 2019" + " HEVC 1080p",
            UNKNOWN + ".S01E0$n" + ".1080p.WEBRip.x265",
        ):
            with self.subTest(name):
                self.assertEqual([2], titles(f'val a = 1\nval name = "{name}"\n'))

    def test_the_title_is_found_after_a_folder_and_in_the_middle_of_a_sentence(self):
        name = UNKNOWN + ".2019" + ".1080p.WEBRip.x265"

        self.assertEqual([1], titles(f"movies/{name}/{name}.mp4")[:1])
        self.assertEqual([1], titles(f"The Pi filed `{name}` as a film."))
        self.assertEqual([1], titles(f"The Pi filed {name} as a film."))

    def test_a_title_on_the_list_passes_however_it_is_written(self):
        for text in (
            '"My.Lamp.Is.Mended.S01E01.720p.BluRay.x264.mkv"',
            '"movies/Tin Stork 5 (2026) (1080p WEBRip x265)"',
            '"Walter\'s Bone 2010 1080p BluRay x264"',
            '"Walters.Bone.2010.1080p.BluRay.x264"',
            '"Night Of The Living Dead 1968 720p BRRip x264-x0r.mkv"',
            "The Pi filed A.Made.Up.Film.2026.1080p.x265 as a film.",
        ):
            with self.subTest(text):
                self.assertEqual([], titles(text))

    def test_a_title_of_one_word_has_to_stand_alone(self):
        self.assertEqual([], titles('"Film 2020 1080p x265 10bit"'))
        self.assertEqual([1], titles('"Quince Film 2020' + ' 1080p x265 10bit"'))

    def test_a_name_that_only_begins_like_one_on_the_list_is_found(self):
        self.assertEqual([1], titles('"Tin Stork 5 And Quince 2026' + ' 1080p WEB x265"'))

    def test_what_is_not_written_like_a_download_is_left_alone(self):
        for text in (
            "Measured on 2026-11-28: a 1080p x264 film at 8 Mbps.",
            "In 2026 the LG played 1080p HEVC for the first time.",
            "Quince Harbour (2019)",
            "Quince Harbour 2019 1080p",
            "1080p · BluRay · HEVC",
            "ADR 68, 1080p x265",
        ):
            with self.subTest(text):
                self.assertEqual([], titles(text))

    def test_the_message_says_what_to_do(self):
        name = UNKNOWN + ".2019" + ".1080p.WEBRip.x265"

        problem, = preflight.example_title_problems({"a/Test.kt": f'"{name}"'}, {})

        self.assertIn("a/Test.kt:1", problem)
        self.assertIn(UNKNOWN, problem)
        self.assertIn("EXAMPLE_TITLES", problem)

    def test_a_listed_file_passes_until_it_names_none_or_is_gone(self):
        name = UNKNOWN + ".2019" + ".1080p.WEBRip.x265"
        allowed = {"cases.json": "a reason"}

        self.assertEqual([], preflight.example_title_problems({"cases.json": name}, allowed))
        self.assertIn("take it off", preflight.example_title_problems({"cases.json": "nothing"}, allowed)[0])
        self.assertIn("gone", preflight.example_title_problems({}, allowed)[0])

    def test_this_repo_names_none(self):
        texts = preflight.texts_that_name_a_quality()

        self.assertGreater(len(texts), 20)
        self.assertEqual([], preflight.example_title_problems(texts, preflight.NAMES_REAL_DOWNLOADS))


if __name__ == "__main__":
    unittest.main()
