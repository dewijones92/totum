#!/usr/bin/env python3
"""apt-install.sh and install-chromium.sh against a stand-in apt-get and Playwright.

Only a download is tried again, from another mirror, and what cannot be installed stops the job."""
import os
import pathlib
import re
import subprocess
import tempfile
import unittest

HERE = pathlib.Path(__file__).resolve().parent

CLOUD = "http://azure.archive.ubuntu.com/ubuntu/\tpriority:1\n"
OTHERS = "https://archive.ubuntu.com/ubuntu/\tpriority:2\nhttps://security.ubuntu.com/ubuntu/\tpriority:3\n"

SUDO = """#!/bin/sh
exec "$@"
"""

# Notes the limit it was given, then runs the command as the real one would.
TIMEOUT = """#!/bin/sh
echo "$1 $2" >> "$FAKE/limits.txt"
shift 2
exec "$@"
"""

# Notes what was asked and of which mirror. A download fails while the first mirror is one of FAKE_BAD_MIRRORS.
APT_GET = """#!/bin/sh
mirror=$(head -1 "$APT_MIRRORS" | cut -f1)
case " $* " in
    *" update "*) what=update ;;
    *" --download-only "*) what=download ;;
    *" --no-download "*) what=install ;;
    *) what=unknown ;;
esac
echo "$what $mirror" >> "$FAKE/calls.txt"
echo "$*" >> "$FAKE/arguments.txt"
if [ "$what" = install ]; then exit "${FAKE_INSTALL_STATUS:-0}"; fi
case " $FAKE_BAD_MIRRORS " in *" $what:$mirror "*) exit 124 ;; esac
"""

# Says what FAKE_ANSWER holds, with exit code 1, as the real one does when something is missing.
PLAYWRIGHT = """#!/bin/sh
echo "$*" >> "$FAKE/playwright.txt"
if [ "$1" = install-deps ]; then printf '%s\\n' "$FAKE_ANSWER"; exit 1; fi
exit "${FAKE_BROWSER_STATUS:-0}"
"""

AZURE = "http://azure.archive.ubuntu.com/ubuntu/"
ARCHIVE = "https://archive.ubuntu.com/ubuntu/"


class Runner(unittest.TestCase):

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.fake = pathlib.Path(folder.name)
        self.mirrors = self.fake / "apt-mirrors.txt"
        self.mirrors.write_text(CLOUD + OTHERS)
        for name, text in (("sudo", SUDO), ("timeout", TIMEOUT), ("apt-get", APT_GET), ("playwright", PLAYWRIGHT)):
            tool = self.fake / "bin" / name
            tool.parent.mkdir(exist_ok=True)
            tool.write_text(text)
            tool.chmod(0o755)

    def run_script(self, script: str, *arguments: str, **settings: str):
        return subprocess.run(
            ["sh", str(HERE / script), *arguments],
            env={
                **os.environ, "PATH": f"{self.fake / 'bin'}:{os.environ['PATH']}", "FAKE": str(self.fake),
                "APT_MIRRORS": str(self.mirrors), "FAKE_BAD_MIRRORS": "", **settings,
            },
            capture_output=True, text=True, timeout=60, check=False,
        )

    def noted(self, name: str) -> list:
        file = self.fake / name
        return file.read_text().splitlines() if file.exists() else []


class AptInstallTest(Runner):

    def test_a_good_mirror_is_asked_once_and_the_install_uses_only_what_it_sent(self):
        done = self.run_script("apt-install.sh", "ffmpeg", "jq")
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertEqual([f"update {AZURE}", f"download {AZURE}", f"install {AZURE}"], self.noted("calls.txt"))
        self.assertEqual(CLOUD + OTHERS, self.mirrors.read_text())
        for line in self.noted("arguments.txt")[1:]:
            self.assertTrue(line.endswith(" ffmpeg jq"), line)

    def test_the_download_is_limited_and_the_install_is_not(self):
        self.run_script("apt-install.sh", "ffmpeg")
        self.assertEqual(["--kill-after=10 120"], self.noted("limits.txt"))

    def test_only_ubuntu_s_own_lists_are_read(self):
        self.run_script("apt-install.sh", "ffmpeg")
        for line in self.noted("arguments.txt"):
            self.assertIn("Dir::Etc::sourcelist=/etc/apt/sources.list.d/ubuntu.sources", line)
            self.assertIn("Dir::Etc::sourceparts=-", line)

    def test_after_a_slow_mirror_the_next_one_is_asked(self):
        for step in ("update", "download"):
            with self.subTest(step=step):
                self.mirrors.write_text(CLOUD + OTHERS)
                (self.fake / "calls.txt").unlink(missing_ok=True)
                done = self.run_script("apt-install.sh", "ffmpeg", FAKE_BAD_MIRRORS=f"{step}:{AZURE}")
                self.assertEqual(0, done.returncode, done.stderr)
                self.assertEqual(
                    [f"update {ARCHIVE}", f"download {ARCHIVE}", f"install {ARCHIVE}"], self.noted("calls.txt")[-3:],
                )
                self.assertEqual(OTHERS, self.mirrors.read_text())
                self.assertIn(f"leaving out {AZURE}", done.stderr)

    def test_when_both_mirrors_fail_the_job_stops_and_says_so(self):
        done = self.run_script("apt-install.sh", "ffmpeg", FAKE_BAD_MIRRORS=f"update:{AZURE} update:{ARCHIVE}")
        self.assertEqual(1, done.returncode)
        self.assertEqual([f"update {AZURE}", f"update {ARCHIVE}"], self.noted("calls.txt"))
        self.assertIn("::error::apt could not download ffmpeg in two attempts", done.stdout)

    def test_the_only_mirror_there_is_stays_in_the_list(self):
        self.mirrors.write_text(CLOUD)
        done = self.run_script("apt-install.sh", "ffmpeg", FAKE_BAD_MIRRORS=f"update:{AZURE}")
        self.assertEqual(1, done.returncode)
        self.assertEqual(CLOUD, self.mirrors.read_text())
        self.assertIn("names no other mirror", done.stderr)

    def test_an_install_that_fails_is_not_tried_again(self):
        done = self.run_script("apt-install.sh", "ffmpeg", FAKE_INSTALL_STATUS="100")
        self.assertEqual(1, done.returncode)
        self.assertEqual(1, len([call for call in self.noted("calls.txt") if call.startswith("install")]))
        self.assertIn("::error::apt downloaded ffmpeg but could not install it", done.stdout)

    def test_no_package_is_refused_before_anything_is_asked(self):
        self.assertEqual(2, self.run_script("apt-install.sh").returncode)
        self.assertEqual([], self.noted("calls.txt"))


class InstallChromiumTest(Runner):

    def test_what_playwright_misses_is_installed_and_then_its_browser(self):
        done = self.run_script(
            "install-chromium.sh", "playwright",
            FAKE_ANSWER="Missing system dependencies (2):\n  fonts-unifont\n  libpango-1.0-0",
        )
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertTrue(self.noted("arguments.txt")[-1].endswith("--no-download fonts-unifont libpango-1.0-0"))
        self.assertEqual(["install-deps --dry-run chromium", "install chromium"], self.noted("playwright.txt"))

    def test_nothing_missing_asks_apt_for_nothing(self):
        done = self.run_script(
            "install-chromium.sh", "playwright", FAKE_ANSWER="All system dependencies are installed.",
        )
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertEqual([], self.noted("calls.txt"))

    def test_an_answer_it_cannot_read_stops_the_job(self):
        for answer in ("Error: 'apt-get install -s' exited with code 100", "Missing system dependencies (1):\n- odd"):
            with self.subTest(answer=answer):
                done = self.run_script("install-chromium.sh", "playwright", FAKE_ANSWER=answer)
                self.assertEqual(1, done.returncode)
                self.assertIn("::error::Playwright", done.stdout)
        self.assertNotIn("install chromium", self.noted("playwright.txt"))

    def test_packages_that_cannot_be_downloaded_stop_the_job_before_the_browser(self):
        done = self.run_script(
            "install-chromium.sh", "playwright",
            FAKE_ANSWER="Missing system dependencies (1):\n  fonts-unifont",
            FAKE_BAD_MIRRORS=f"update:{AZURE} update:{ARCHIVE}",
        )
        self.assertEqual(1, done.returncode)
        self.assertNotIn("install chromium", self.noted("playwright.txt"))

    def test_a_browser_that_cannot_be_downloaded_stops_the_job(self):
        done = self.run_script(
            "install-chromium.sh", "playwright", FAKE_ANSWER="All system dependencies are installed.",
            FAKE_BROWSER_STATUS="1",
        )
        self.assertEqual(1, done.returncode)


class EveryJobTest(unittest.TestCase):

    def test_no_job_installs_packages_past_these_scripts(self):
        root = HERE.parent.parent
        files = [*(root / ".github").glob("workflows/*.yml"), *(root / ".github").glob("actions/*/action.yml"), *HERE.glob("*.sh")]
        self.assertGreater(len(files), 10)
        past = [
            f"{file.relative_to(root)}: {line.strip()}"
            for file in files
            if file.name != "apt-install.sh"
            for line in file.read_text().splitlines()
            if not line.lstrip().startswith("#") and re.search(r"\bapt(-get)? .*\binstall\b|--with-deps", line)
        ]
        self.assertEqual([], past, "use tools/ci/apt-install.sh or tools/ci/install-chromium.sh")


if __name__ == "__main__":
    unittest.main()
