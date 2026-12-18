import os
import re
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("update-to-latest.sh")
UNITS = Path(__file__).resolve().parents[2] / "server" / "systemd"
HELD = 75


def health(version):
    return '{"ok":true,"version":"%s","youTubeBackOffs":[]}' % version


def latest(tag):
    return '{"tag_name":"%s","prerelease":false,"name":"%s"}' % (tag, tag)


class UpdateToLatestTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp(prefix="update-latest-"))
        self.calls = self.dir / "calls.txt"
        self.lock = self.dir / "update.lock"
        self.fake("curl", self.curl_body())
        self.fake("deploy", f'echo "deploy $@" >> "{self.calls}"\nexit ${{FAKE_DEPLOY_EXIT:-0}}\n')
        self.fake("flock", f'echo "flock $@" >> "{self.calls}"\nexit ${{FAKE_FLOCK_EXIT:-0}}\n')

    def fake(self, name, body):
        path = self.dir / name
        path.write_text("#!/bin/sh\n" + body)
        path.chmod(path.stat().st_mode | stat.S_IEXEC)

    def curl_body(self):
        return (
            f'echo "curl $@" >> "{self.calls}"\n'
            'case "$*" in\n'
            '  *8772/health*) kind=health ;;\n'
            '  *releases/latest*) kind=latest ;;\n'
            '  *) echo "unexpected url: $*" >&2; exit 9 ;;\n'
            "esac\n"
            f'f="{self.dir}/$kind.answer"\n'
            'if [ ! -f "$f" ]; then echo "curl: (7) Failed to connect" >&2; exit 7; fi\n'
            'cat "$f"\n'
            "exit 0\n"
        )

    def answer(self, kind, text):
        (self.dir / f"{kind}.answer").write_text(text)

    def run_script(self, **extra):
        env = {
            **os.environ,
            "TOTUM_CURL": str(self.dir / "curl"),
            "TOTUM_DEPLOY": str(self.dir / "deploy"),
            "TOTUM_FLOCK": str(self.dir / "flock"),
            "TOTUM_UPDATE_LOCK": str(self.lock),
            **extra,
        }
        done = subprocess.run(["sh", str(SCRIPT)], env=env, capture_output=True, text=True)
        calls = self.calls.read_text().splitlines() if self.calls.exists() else []
        return done, calls

    def deploys(self, calls):
        return [c for c in calls if c.startswith("deploy ")]

    def test_a_newer_latest_is_handed_to_deploy_when_idle(self):
        self.answer("health", health("0.1.1076"))
        self.answer("latest", latest("v0.1.1130"))

        done, calls = self.run_script()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["deploy 0.1.1130"], self.deploys(calls))
        self.assertIn("the Pi runs '0.1.1076'; GitHub's Latest is 'v0.1.1130'", done.stdout)
        self.assertIn("Latest 0.1.1130 is newer than the Pi's 0.1.1076", done.stdout)
        self.assertIn("done: deploy-when-idle deployed 0.1.1130", done.stdout)

    def test_the_same_release_deploys_nothing_and_says_up_to_date(self):
        self.answer("health", health("0.1.1130"))
        self.answer("latest", latest("v0.1.1130"))

        done, calls = self.run_script()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertIn("up to date: the Pi already runs Latest 0.1.1130", done.stdout)

    def test_a_pi_ahead_of_latest_deploys_nothing(self):
        self.answer("health", health("0.1.1131"))
        self.answer("latest", latest("v0.1.1130"))

        done, calls = self.run_script()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertIn("the Pi is ahead: it runs 0.1.1131, newer than Latest 0.1.1130", done.stdout)

    def test_releases_are_compared_as_numbers_not_as_text(self):
        self.answer("health", health("0.1.999"))
        self.answer("latest", latest("v0.1.1130"))

        done, calls = self.run_script()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["deploy 0.1.1130"], self.deploys(calls))

        self.calls.unlink()
        self.answer("health", health("0.1.1130"))
        self.answer("latest", latest("v0.1.999"))

        done, calls = self.run_script()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertIn("the Pi is ahead", done.stdout)

    def test_a_newer_minor_wins_over_a_bigger_last_number(self):
        self.answer("health", health("0.1.1130"))
        self.answer("latest", latest("v0.2.1"))

        done, calls = self.run_script()

        self.assertEqual(["deploy 0.2.1"], self.deploys(calls))

    def test_github_down_deploys_nothing_and_says_why(self):
        self.answer("health", health("0.1.1076"))

        done, calls = self.run_script()

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertIn("cannot read GitHub's Latest release", done.stdout)
        self.assertIn("Failed to connect", done.stdout)

    def test_garbage_from_github_deploys_nothing_and_says_why(self):
        self.answer("health", health("0.1.1076"))
        self.answer("latest", "<html>rate limited</html>")

        done, calls = self.run_script()

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertIn("GitHub's answer from", done.stdout)
        self.assertIn("was not readable JSON (<html>rate limited</html>)", done.stdout)

    def test_a_latest_tag_that_is_not_a_release_deploys_nothing(self):
        self.answer("health", health("0.1.1076"))
        self.answer("latest", '{"message":"Not Found"}')

        done, calls = self.run_script()

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertIn("GitHub's Latest tag '' is not v and three numbers", done.stdout)

    def test_health_down_deploys_nothing_and_says_why(self):
        self.answer("latest", latest("v0.1.1130"))

        done, calls = self.run_script()

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertIn("cannot read http://127.0.0.1:8772/health", done.stdout)
        self.assertIn("the Pi's release is not known", done.stdout)
        self.assertFalse(any("releases/latest" in c for c in calls))

    def test_a_debug_or_versionless_pi_deploys_nothing_and_says_why(self):
        self.answer("latest", latest("v0.1.1130"))
        for answer, shown in ((health("0.1.0-dev"), "'0.1.0-dev'"), ('{"ok":true}', "''")):
            with self.subTest(answer=answer):
                self.answer("health", answer)

                done, calls = self.run_script()

                self.assertEqual(4, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.deploys(calls))
                self.assertIn(f"the Pi's release {shown} is not three numbers", done.stdout)

    def test_a_held_lock_exits_quietly_without_checking_or_deploying(self):
        self.answer("health", health("0.1.1076"))
        self.answer("latest", latest("v0.1.1130"))

        done, calls = self.run_script(FAKE_FLOCK_EXIT=str(HELD))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertFalse(any(c.startswith("curl ") for c in calls))
        self.assertIn("another update is already running", done.stdout)
        self.assertIn(f"flock -n -E {HELD} 9", calls)
        self.assertTrue(self.lock.exists())

    def test_a_broken_flock_is_not_mistaken_for_a_held_lock(self):
        done, calls = self.run_script(FAKE_FLOCK_EXIT="127")

        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertIn("exited 127, so it is not known whether another update is running", done.stdout)

    def test_a_deploy_that_gave_up_because_the_pi_stayed_busy_is_not_a_failure(self):
        self.answer("health", health("0.1.1076"))
        self.answer("latest", latest("v0.1.1130"))

        done, calls = self.run_script(FAKE_DEPLOY_EXIT="3")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("gave up because the Pi stayed busy", done.stdout)

    def test_a_failed_deploy_passes_its_exit_code_on(self):
        self.answer("health", health("0.1.1076"))
        self.answer("latest", latest("v0.1.1130"))

        done, calls = self.run_script(FAKE_DEPLOY_EXIT="5")

        self.assertEqual(5, done.returncode, done.stdout + done.stderr)
        self.assertIn("deploy-when-idle exited 5", done.stdout)

    def test_github_is_asked_for_latest_only_with_no_credentials(self):
        self.answer("health", health("0.1.1130"))
        self.answer("latest", latest("v0.1.1130"))

        done, calls = self.run_script()

        asked = [c for c in calls if "api.github.com" in c]
        self.assertEqual(1, len(asked), calls)
        self.assertIn("https://api.github.com/repos/dewijones92/totum/releases/latest", asked[0])
        self.assertIn("-A totum-pi-updater", asked[0])
        self.assertNotIn("Authorization", asked[0])
        self.assertNotIn("token", asked[0].lower())


class UpdateUnitsTest(unittest.TestCase):
    def unit(self, name):
        return (UNITS / name).read_text()

    def test_the_service_runs_the_script_as_pi_with_docker_through_sudo_keeping_the_release(self):
        text = self.unit("totum-update.service")

        self.assertIn("Type=oneshot", text)
        self.assertIn("User=pi", text)
        self.assertIn("ExecStart=/home/pi/code/totum/tools/pi/update-to-latest.sh", text)
        self.assertIn('Environment="TOTUM_DOCKER=sudo --preserve-env=TOTUM_VERSION docker"', text)
        self.assertNotIn("RemainAfterExit=yes", text)

    def test_the_service_outlives_the_longest_wait_for_quiet(self):
        text = self.unit("totum-update.service")
        deploy = (SCRIPT.parent / "deploy-when-idle.sh").read_text()
        wait = int(re.search(r"TOTUM_MAX_WAIT_MINUTES:-(\d+)", deploy).group(1))
        hours = int(re.search(r"^TimeoutStartSec=(\d+)h$", text, re.M).group(1))

        self.assertGreaterEqual(hours * 60, wait + 30)

    def test_the_timer_runs_every_15_minutes_spread_out_and_catches_up(self):
        text = self.unit("totum-update.timer")

        self.assertIn("OnCalendar=*:0/15", text)
        self.assertRegex(text, r"(?m)^RandomizedDelaySec=\d+min$")
        self.assertIn("Persistent=true", text)
        self.assertIn("Unit=totum-update.service", text)


if __name__ == "__main__":
    unittest.main()
