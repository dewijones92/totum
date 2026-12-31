#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

BUILD_FILES = {
    ":browser": 'implementation(project(":core:browser"))\n implementation(project(":core:android"))',
    ":core:browser": 'api(project(":lib:common"))',
    ":core:android": 'api(project(":core:domain"))',
    ":core:domain": 'api(project(":lib:common"))',
    ":lib:common": "",
}


class BrowserPathsTest(unittest.TestCase):

    def test_a_module_behind_another_module_is_found(self):
        found = preflight.made_of(":browser", BUILD_FILES.__getitem__)
        self.assertEqual([":browser", ":core:android", ":core:browser", ":core:domain", ":lib:common"], found)

    def test_a_module_that_starts_nothing_is_caught(self):
        files = preflight.files_of(":core:domain")
        self.assertEqual([], preflight.uncovered_by(files, ["core/domain/**"]))
        self.assertEqual(files, preflight.uncovered_by(files, ["browser/**"]))

    def test_the_repo_as_it_is_passes(self):
        self.assertEqual(0, preflight.check_browser_paths())


if __name__ == "__main__":
    unittest.main()
