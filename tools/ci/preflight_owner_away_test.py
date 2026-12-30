#!/usr/bin/env python3
"""The guard against telling the public when the owner is not at home, in preflight.py.

The sentences are built from pieces here, because one written out would fail the very guard under test.
"""
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

WHO = "Dewi"


class OwnerAwayTest(unittest.TestCase):

    def found(self, text: str) -> list:
        return preflight.says_the_owner_is_away(text)

    def test_each_way_of_saying_it_is_found(self):
        for text in [
            f"The choices are Claude's while {WHO} is away.",
            f"working for {WHO}, who is away until some day",
            f"{WHO} was away, so somebody else chose",
            f"To do, when {WHO} is home:",
            f"It waits until {WHO} comes back.",
            f"{WHO} will be on holiday",
        ]:
            self.assertEqual([1], self.found(text), text)

    def test_it_is_found_over_a_line_break_and_told_with_its_line(self):
        self.assertEqual([3], self.found(f"# Title\n\nThe choices are Claude's while {WHO} is\n  away.\n"))

    def test_what_says_nothing_about_the_owners_whereabouts_stays(self):
        for text in [
            f"The choices are Claude's, not {WHO}'s.",
            f"How {WHO} tests a TV away from home",
            f"{WHO} asked for it. The Pi is away for a few seconds.",
            f"{WHO}'s home server",
            f"{WHO} is asked before the way back is closed.",
        ]:
            self.assertEqual([], self.found(text), text)

    def test_the_repo_is_clean_today(self):
        for path, text in preflight.texts_that_name_the_owner().items():
            self.assertEqual([], self.found(text), path)


if __name__ == "__main__":
    unittest.main()
