#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

MB = 1024 * 1024
FFMPEG = "app/src/main/jniLibs/arm64-v8a/libffmpeg.so"


class UnpushableFilesTest(unittest.TestCase):

    def problems(self, *paths):
        return preflight.files_that_must_not_be_pushed(dict.fromkeys(paths, 1), {})

    def test_secret_sign_in_and_local_settings_names_are_caught_anywhere(self):
        for path in (
            "local.properties",
            "keystore.properties",
            "app/google-services.json",
            "app/release.jks",
            "app/Release.KEYSTORE",
            "keys/server.pem",
            "keys/server.key",
            "keys/a.p12",
            "keys/a.pfx",
            "aerarium/.env",
            "aerarium/.env.production",
            "tools/emulator/youtube_account.xml",
        ):
            with self.subTest(path=path):
                self.assertEqual(1, len(self.problems(path)))

    def test_ordinary_files_and_the_env_example_pass(self):
        self.assertEqual(
            [], self.problems("aerarium/.env.example", "cli/src/main/kotlin/FileTokenStore.kt", "gradle.properties")
        )

    def test_a_file_over_5_mb_is_caught_and_exactly_5_mb_passes(self):
        problems = preflight.files_that_must_not_be_pushed({"at.bin": 5 * MB, "over.bin": 5 * MB + 1}, {})
        self.assertEqual(1, len(problems))
        self.assertTrue(problems[0].startswith("over.bin is 5.00 MB, over its 5 MB limit"))

    def test_a_file_that_is_big_on_purpose_has_its_own_ceiling(self):
        ceiling = {FFMPEG: 10}
        self.assertEqual([], preflight.files_that_must_not_be_pushed({FFMPEG: 10 * MB}, ceiling))
        self.assertIn("over its 10 MB limit", preflight.files_that_must_not_be_pushed({FFMPEG: 11 * MB}, ceiling)[0])


if __name__ == "__main__":
    unittest.main()
