import os
import shutil
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("kick-update.sh")
REFUSED = 2
NOT_STARTED = 3


class Rig:
    def __init__(self, test, state="inactive", start_exit=0, start_says=""):
        self.dir = Path(tempfile.mkdtemp(prefix="kick-update-"))
        test.addCleanup(shutil.rmtree, self.dir, True)
        self.calls = self.dir / "calls.txt"
        self.journal = self.dir / "journal.txt"
        self.fake(
            "systemctl",
            f'echo "systemctl $*" >> "{self.calls}"\n'
            f'case "$1" in is-active) echo "{state}"; [ "{state}" = active ] && exit 0; exit 3 ;; esac\n'
            f'[ -n "{start_says}" ] && echo "{start_says}" >&2\n'
            f"exit {start_exit}\n",
        )
        self.fake("sudo", f'echo "sudo $*" >> "{self.calls}"\n[ "$1" = -n ] && shift\nexec "$@"\n')
        self.fake("logger", f'echo "logger $*" >> "{self.journal}"\nexit 0\n')

    def fake(self, name, body):
        path = self.dir / name
        path.write_text("#!/bin/sh\n" + body)
        path.chmod(path.stat().st_mode | stat.S_IEXEC)

    def run(self, request=None, **extra):
        env = {
            **{k: v for k, v in os.environ.items() if not k.startswith("TOTUM_") and k != "SSH_ORIGINAL_COMMAND"},
            "TOTUM_SUDO": f"{self.dir / 'sudo'} -n",
            "TOTUM_SYSTEMCTL": str(self.dir / "systemctl"),
            "TOTUM_LOGGER": str(self.dir / "logger"),
            **extra,
        }
        env = {k: v for k, v in env.items() if v is not None}
        if request is not None:
            env["SSH_ORIGINAL_COMMAND"] = request
        done = subprocess.run(["sh", str(SCRIPT)], env=env, capture_output=True, text=True)
        calls = self.calls.read_text().splitlines() if self.calls.exists() else []
        journal = self.journal.read_text() if self.journal.exists() else ""
        return done, calls, journal

    def starts(self, calls):
        return [c for c in calls if c.startswith("systemctl start ")]


class KickUpdateTest(unittest.TestCase):

    def test_a_valid_kick_starts_the_unit_without_waiting_through_sudo_that_cannot_prompt(self):
        rig = Rig(self)

        done, calls, journal = rig.run("kick 0.1.1130")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"sudo -n {rig.dir / 'systemctl'} start --no-block totum-update.service", calls)
        self.assertEqual(1, len([c for c in calls if c.startswith("sudo ")]))
        self.assertIn("started totum-update.service for 0.1.1130 without waiting (it was inactive)", done.stdout)
        self.assertIn("logger -t totum-kick -- started totum-update.service for 0.1.1130", journal)
        self.assertIn("request: 'kick 0.1.1130'", journal)

    def test_with_no_overrides_it_runs_sudo_n_systemctl_and_logger_by_their_plain_names(self):
        rig = Rig(self)

        done, calls, journal = rig.run(
            "kick 0.1.1130",
            TOTUM_SUDO=None,
            TOTUM_SYSTEMCTL=None,
            TOTUM_LOGGER=None,
            PATH=f"{rig.dir}{os.pathsep}{os.environ['PATH']}",
        )

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["systemctl is-active totum-update.service"], [c for c in calls if "is-active" in c])
        self.assertEqual(
            ["sudo -n systemctl start --no-block totum-update.service"], [c for c in calls if c.startswith("sudo ")]
        )
        self.assertIn("systemctl start --no-block totum-update.service", calls)
        self.assertIn("logger -t totum-kick -- request: 'kick 0.1.1130'", journal)
        self.assertIn("logger -t totum-kick -- started totum-update.service for 0.1.1130", journal)

    def test_an_already_running_unit_is_started_again_as_a_no_op_and_says_so(self):
        rig = Rig(self, state="activating")

        done, calls, _ = rig.run("kick 0.1.1130")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(1, len(rig.starts(calls)))
        self.assertIn("was already running (state=activating), so starting it again does nothing", done.stdout)
        self.assertIn("the timer's next run deploys it", done.stdout)

    def test_the_unit_name_can_be_overridden(self):
        rig = Rig(self)

        done, calls, _ = rig.run("kick 0.1.5", TOTUM_KICK_UNIT="other.service")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"sudo -n {rig.dir / 'systemctl'} start --no-block other.service", calls)

    def test_anything_but_kick_and_a_release_number_is_refused_and_starts_nothing(self):
        requests = {
            "no command": "",
            "garbage": "rm -rf /",
            "a shell": "bash",
            "kick alone": "kick",
            "kick and a space": "kick ",
            "extra words": "kick 0.1.1130 now",
            "two spaces": "kick  0.1.1130",
            "a v prefix": "kick v0.1.1130",
            "two numbers": "kick 0.1",
            "four numbers": "kick 0.1.2.3",
            "a leading zero": "kick 0.01.5",
            "a second line": "kick 0.1.1130\nreboot",
            "a command after it": "kick 0.1.1130;reboot",
            "another verb": "deploy 0.1.1130",
            "upper case": "KICK 0.1.1130",
        }
        for label, request in requests.items():
            with self.subTest(label):
                rig = Rig(self)

                done, calls, journal = rig.run(request)

                self.assertEqual(REFUSED, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], rig.starts(calls))
                self.assertEqual([], [c for c in calls if c.startswith("sudo ")])
                self.assertIn("refused:", done.stdout)
                self.assertIn("Nothing was started", journal)

    def test_no_ssh_command_at_all_is_refused(self):
        rig = Rig(self)

        done, calls, _ = rig.run(None)

        self.assertEqual(REFUSED, done.returncode)
        self.assertEqual([], calls)
        self.assertIn("refused: no command was given", done.stdout)

    def test_a_refused_request_is_logged_on_one_line_however_it_was_split(self):
        rig = Rig(self)

        done, _, journal = rig.run("kick 0.1.1\nreboot")

        self.assertEqual(REFUSED, done.returncode)
        self.assertIn("request: 'kick 0.1.1 reboot' (17 characters)", done.stdout)
        self.assertNotIn("\nreboot", journal)

    def test_sudo_failing_exits_non_zero_with_its_reason(self):
        rig = Rig(self, start_exit=1, start_says="sudo: a password is required")

        done, calls, journal = rig.run("kick 0.1.1130")

        self.assertEqual(NOT_STARTED, done.returncode)
        self.assertEqual(1, len(rig.starts(calls)))
        self.assertIn(
            "could not start totum-update.service for 0.1.1130 (exit 1: sudo: a password is required)", done.stdout
        )
        self.assertIn("could not start", journal)
        self.assertNotIn("started totum-update.service", done.stdout)

    def test_a_missing_sudo_exits_non_zero_with_its_reason(self):
        rig = Rig(self)

        done, _, _ = rig.run("kick 0.1.1130", TOTUM_SUDO=str(rig.dir / "no-such-sudo"))

        self.assertEqual(NOT_STARTED, done.returncode)
        self.assertIn("could not start totum-update.service for 0.1.1130 (exit 127", done.stdout)

    def test_a_journal_that_refuses_a_line_does_not_stop_the_kick(self):
        rig = Rig(self)
        rig.fake("logger", "exit 1\n")

        done, calls, _ = rig.run("kick 0.1.1130")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(1, len(rig.starts(calls)))
        self.assertIn("(the journal did not take that line)", done.stdout)


if __name__ == "__main__":
    unittest.main()
