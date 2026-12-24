#!/usr/bin/env python3
"""install-emulator-sdk.sh against a stand-in sdkmanager: it tries a failed download again, from nothing, three times."""
import os
import pathlib
import subprocess
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).resolve().parent / "install-emulator-sdk.sh"

# Fails its first FAKE_FAILURES installs, leaving a broken download behind each time.
SDKMANAGER = """#!/bin/sh
sdk=$(cd "$(dirname "$0")/../../.." && pwd)
if [ "$1" = --licenses ]; then exit 0; fi
ls "$sdk/.downloadIntermediates" >> "$sdk/found-before.txt" 2>/dev/null
echo "$@" >> "$sdk/calls.txt"
if [ "$(wc -l < "$sdk/calls.txt")" -le "${FAKE_FAILURES:-0}" ]; then
    mkdir -p "$sdk/.downloadIntermediates" "$sdk/.temp"
    touch "$sdk/.downloadIntermediates/broken.zip"
    echo "Error on ZipFile unknown archive" >&2
    exit 1
fi
"""


class InstallEmulatorSdkTest(unittest.TestCase):

    def install(self, failures: int, *arguments: str):
        with tempfile.TemporaryDirectory() as tmp:
            sdk = pathlib.Path(tmp)
            tool = sdk / "cmdline-tools/latest/bin/sdkmanager"
            tool.parent.mkdir(parents=True)
            tool.write_text(SDKMANAGER)
            tool.chmod(0o755)
            done = subprocess.run(
                ["sh", str(SCRIPT), *(arguments or ("35", "google_apis", "x86_64"))],
                env={**os.environ, "ANDROID_HOME": tmp, "FAKE_FAILURES": str(failures)},
                capture_output=True, text=True, timeout=60,
            )
            calls = sdk / "calls.txt"
            found = sdk / "found-before.txt"
            return (
                done,
                calls.read_text().splitlines() if calls.exists() else [],
                found.read_text() if found.exists() else "",
            )

    def test_a_good_download_is_asked_for_once_with_every_part(self):
        done, calls, _ = self.install(0)
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertEqual(
            ["--install build-tools;37.0.0 platform-tools platforms;android-35 emulator "
             "system-images;android-35;google_apis;x86_64"],
            calls,
        )

    def test_a_corrupt_download_is_thrown_away_and_tried_again(self):
        done, calls, found_before = self.install(2)
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertEqual(3, len(calls))
        self.assertEqual("", found_before, "the broken file was still there for the next attempt")
        self.assertIn("(attempt 3)", done.stdout)

    def test_after_three_failures_it_gives_up_with_an_annotation(self):
        done, calls, _ = self.install(9)
        self.assertEqual(1, done.returncode)
        self.assertEqual(3, len(calls))
        self.assertIn("::error::could not download the Android emulator", done.stdout)

    def test_a_missing_argument_is_refused_before_anything_is_downloaded(self):
        done, calls, _ = self.install(0, "35")
        self.assertEqual(2, done.returncode)
        self.assertEqual([], calls)


if __name__ == "__main__":
    unittest.main()
