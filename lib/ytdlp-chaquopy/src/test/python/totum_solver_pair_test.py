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


PLAYER = ROOT / "lib/ytdlp/src/testFixtures/resources/player-1f293754.js.gz"
NODE_ANSWERS = {"JbsW7nF_4hNj0Z4ki": "SDp7o0PdGsEhWg", "npLyD0ayScMOcFPkr": "zbQJfjp7ursJig"}
DRIVER = """
const vm = require("vm");
let raw = "";
process.stdin.on("data", (chunk) => { raw += chunk; });
process.stdin.on("end", () => {
  const { library, player, requests } = JSON.parse(raw);
  const context = vm.createContext({ console });
  vm.runInContext(library + "\\n'loaded';", context);
  context.__player = player;
  const out = vm.runInContext(
    "JSON.stringify(jsc({type: 'player', player: __player, requests: " + JSON.stringify(requests) + ", output_preprocessed: true}))",
    context,
  );
  console.log(out);
});
"""


class V8LibraryTest(unittest.TestCase):
    def test_the_bundled_solver_loads_into_a_bare_javascript_engine_and_answers_like_node(self):
        import gzip
        import json
        import shutil
        import subprocess

        try:
            import yt_dlp_ejs.yt.solver as solver
        except ImportError:
            if os.environ.get("CI"):
                raise
            self.skipTest("yt-dlp-ejs is not installed for this python")
        node = shutil.which("node")
        if node is None:
            if os.environ.get("CI"):
                self.fail("node is needed to run the solver the way the phone's V8 does")
            self.skipTest("node is not installed")
        library = importlib.import_module("totum_ytdlp").v8_library_code(solver.lib(), solver.core())
        payload = {
            "library": library,
            "player": gzip.decompress(PLAYER.read_bytes()).decode(),
            "requests": [{"type": "n", "challenges": list(NODE_ANSWERS)}],
        }

        done = subprocess.run([node, "-e", DRIVER], input=json.dumps(payload), capture_output=True, text=True, timeout=120)

        self.assertEqual(0, done.returncode, "the solver library {} did not load or solve: {}".format(
            getattr(__import__("yt_dlp_ejs"), "version", "?"), done.stderr[-600:]))
        self.assertEqual(NODE_ANSWERS, json.loads(done.stdout)["responses"][0]["data"])


if __name__ == "__main__":
    unittest.main()
