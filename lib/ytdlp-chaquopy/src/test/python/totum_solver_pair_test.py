#!/usr/bin/env python3
import importlib
import importlib.util
import os
import pathlib
import re
import sys
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[5]
BUILD = ROOT / "lib/ytdlp-chaquopy/build.gradle.kts"
sys.path.insert(0, str(ROOT / "lib/ytdlp-chaquopy/src/main/python"))

spec = importlib.util.spec_from_file_location("ytdlp_pins", ROOT / "tools/ci/ytdlp_pins.py")
ytdlp_pins = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ytdlp_pins)
PINS = ytdlp_pins.pins()


def numbers(version):
    return tuple(int(part) for part in re.findall(r"\d+", version))


class BundledPairTest(unittest.TestCase):
    def test_the_build_installs_exactly_the_catalog_pins(self):
        build = BUILD.read_text()

        self.assertIn('install("yt-dlp==${libs.versions.ytdlp.get()}")', build)
        self.assertIn('install("yt-dlp-ejs==${libs.versions.ytdlpEjs.get()}")', build)
        self.assertEqual([], re.findall(r'install\("yt-dlp(?:-ejs)?"\)', build), "an unpinned install lets a build bundle a mismatched pair")

    def test_the_pins_are_exact_versions(self):
        for name, version in PINS.items():
            self.assertRegex(version, r"^\d+(\.\d+)+$", name)

    def test_the_pinned_pair_is_one_yt_dlp_accepts(self):
        try:
            import yt_dlp
            import yt_dlp_ejs
        except ImportError:
            if os.environ.get("CI"):
                raise
            self.skipTest("yt-dlp and yt-dlp-ejs are not installed for this python")
        if numbers(yt_dlp.version.__version__) != numbers(PINS["yt-dlp"]) or numbers(yt_dlp_ejs.version) != numbers(PINS["yt-dlp-ejs"]):
            message = "installed yt-dlp {} / yt-dlp-ejs {} are not the pins {} / {}".format(
                yt_dlp.version.__version__, yt_dlp_ejs.version, PINS["yt-dlp"], PINS["yt-dlp-ejs"])
            if os.environ.get("CI"):
                self.fail(message)
            self.skipTest(message)

        support = importlib.import_module("totum_ytdlp").solver_support(fresh=True)

        self.assertTrue(support["ok"], "the pinned yt-dlp {} does not accept the pinned yt-dlp-ejs {}: {}".format(
            PINS["yt-dlp"], PINS["yt-dlp-ejs"], support["detail"]))


if __name__ == "__main__":
    unittest.main()
