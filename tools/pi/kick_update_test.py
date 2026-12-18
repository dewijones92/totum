import os
import shutil
import stat
import subprocess
import tempfile
import time
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("kick-update.sh")
REFUSED = 2
NOT_STARTED = 3
HELD = 4


class Rig:
    def __init__(self, test, state="inactive", start_exit=0, start_says=""):
        self.dir = Path(tempfile.mkdtemp(prefix="kick-update-"))
        test.addCleanup(shutil.rmtree, self.dir, True)
        self.calls = self.dir / "calls.txt"
        self.journal = self.dir / "journal.txt"
        self.probes = self.dir / "probes.txt"
        self.fake(
            "systemctl",
            f'echo "systemctl $*" >> "{self.calls}"\n'
            'if [ "$1" = is-enabled ]; then\n'
            f'  echo "stdout $(stat -L -c %F /proc/$$/fd/1) stdin $(stat -L -c %F /proc/$$/fd/0)" >> "{self.probes}"\n'
            '  [ -n "${FAKE_TIMER_STDERR:-}" ] && echo "$FAKE_TIMER_STDERR" >&2\n'
            '  [ -n "${FAKE_TIMER_SLEEP:-}" ] && exec sleep "$FAKE_TIMER_SLEEP"\n'
            '  if [ -n "${FAKE_TIMER_IGNORE_TERM:-}" ]; then trap "" TERM; exec sleep "$FAKE_TIMER_IGNORE_TERM"; fi\n'
            '  printf "%b" "${FAKE_TIMER-enabled\\n}"\n'
            '  [ -n "${FAKE_TIMER_THEN_SLEEP:-}" ] && exec sleep "$FAKE_TIMER_THEN_SLEEP"\n'
            '  exit "${FAKE_TIMER_EXIT:-0}"\n'
            "fi\n"
            'if [ "$1" = is-active ]; then\n'
            '  [ -n "${FAKE_ACTIVE_SLEEP:-}" ] && exec sleep "$FAKE_ACTIVE_SLEEP"\n'
            f'  echo "{state}"; [ "{state}" = active ] && exit 0; exit 3\n'
            "fi\n"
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

    def sudos(self, calls):
        return [c for c in calls if c.startswith("sudo ")]

    def asked(self, calls):
        return [c for c in calls if " is-enabled " in c]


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
        self.assertEqual(
            [
                "systemctl is-enabled totum-update.timer",
                "systemctl is-active totum-update.service",
                f"sudo -n {rig.dir / 'systemctl'} start --no-block totum-update.service",
                "systemctl start --no-block totum-update.service",
            ],
            calls,
        )
        self.assertIn("totum-update.timer is enabled, so updates are not held", journal)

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
        self.assertEqual(["systemctl is-enabled totum-update.timer"], rig.asked(calls))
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

    def test_the_timer_asked_is_the_one_the_updater_asks_unless_the_kick_names_its_own(self):
        for extra, timer in (
            ({"TOTUM_UPDATE_TIMER": "other.timer"}, "other.timer"),
            ({"TOTUM_UPDATE_TIMER": "other.timer", "TOTUM_KICK_TIMER": "kick.timer"}, "kick.timer"),
        ):
            with self.subTest(extra=extra):
                rig = Rig(self)

                done, calls, _ = rig.run("kick 0.1.1130", **extra)

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertEqual([f"systemctl is-enabled {timer}"], rig.asked(calls))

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
                self.assertEqual([], calls)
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
        rig = Rig(self, start_exit=1, start_says="Failed to start totum-update.service: Access denied")

        done, calls, journal = rig.run("kick 0.1.1130")

        self.assertEqual(NOT_STARTED, done.returncode)
        self.assertEqual(1, len(rig.starts(calls)))
        self.assertIn(
            "could not start totum-update.service for 0.1.1130 (exit 1: Failed to start totum-update.service: Access "
            "denied)",
            done.stdout,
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

    def test_a_timer_that_is_not_enabled_holds_the_update_and_sudo_is_never_called(self):
        for answer, code, state in (
            ("disabled\\n", "1", "disabled"),
            ("masked\\n", "1", "masked"),
            ("masked-runtime\\n", "1", "masked-runtime"),
            ("linked\\n", "1", "linked"),
            ("static\\n", "0", "static"),
            ("indirect\\n", "0", "indirect"),
            ("alias\\n", "0", "alias"),
            ("enabled-runtime\\n", "0", "enabled-runtime"),
            ("Enabled\\n", "0", "Enabled"),
            ("enabled \\n", "0", "enabled "),
            ("enabledx\\n", "0", "enabledx"),
            ("enabled\\nenabled\\n", "0", "enabled enabled"),
        ):
            with self.subTest(answer=answer, code=code):
                rig = Rig(self)

                done, calls, journal = rig.run("kick 0.1.1130", FAKE_TIMER=answer, FAKE_TIMER_EXIT=code)

                self.assertEqual(HELD, done.returncode, done.stdout + done.stderr)
                self.assertEqual(["systemctl is-enabled totum-update.timer"], calls)
                self.assertEqual([], rig.sudos(calls))
                self.assertIn(f"the update timer is {state}, so updates are held; nothing started", done.stdout)
                self.assertIn(f"is-enabled totum-update.timer exit {code}, for 0.1.1130", journal)
                self.assertNotIn("started totum-update.service", done.stdout)

    def test_a_timer_query_that_fails_or_times_out_holds_the_update_and_sudo_is_never_called(self):
        unread = "could not read whether totum-update.timer is enabled ("
        cases = {
            "no answer": ({"FAKE_TIMER": "", "FAKE_TIMER_EXIT": "1"}, "exit 1, stdout '')"),
            "enabled but failing": ({"FAKE_TIMER_EXIT": "1"}, "exit 1, stdout 'enabled')"),
            "a hang": ({"FAKE_TIMER_SLEEP": "30"}, "(timed out after 1 s, stdout '')"),
            "a hang that ignores TERM": (
                {"FAKE_TIMER_IGNORE_TERM": "30"},
                "(timed out after 1 s, and killed 1 s later because it ignored TERM, stdout '')",
            ),
            "timeout itself failing": ({"FAKE_TIMEOUT_EXIT": "125"}, "exit 125, stdout 'enabled')"),
            "a partial answer, then a hang": (
                {"FAKE_TIMER": "disabled\\n", "FAKE_TIMER_THEN_SLEEP": "30"},
                "(timed out after 1 s, stdout 'disabled')",
            ),
            "timeout failing after a partial answer": (
                {"FAKE_TIMER": "disabled\\n", "FAKE_TIMER_EXIT": "1", "FAKE_TIMEOUT_EXIT": "125"},
                "exit 125, stdout 'disabled')",
            ),
        }
        for label, (extra, said) in cases.items():
            with self.subTest(label):
                rig = Rig(self)
                rig.fake(
                    "timeout",
                    'code=${FAKE_TIMEOUT_EXIT:-}\n'
                    'if [ -n "$code" ]; then timeout "$@"; exit "$code"; fi\n'
                    'exec timeout "$@"\n',
                )
                started = time.monotonic()

                done, calls, journal = rig.run(
                    "kick 0.1.1130",
                    TOTUM_TIMEOUT=str(rig.dir / "timeout"),
                    TOTUM_SYSTEMD_TIMEOUT_SECONDS="1",
                    TOTUM_KILL_AFTER_SECONDS="1",
                    **extra,
                )

                self.assertEqual(HELD, done.returncode, done.stdout + done.stderr)
                self.assertLess(time.monotonic() - started, 5)
                self.assertEqual(["systemctl is-enabled totum-update.timer"], calls)
                self.assertEqual([], rig.sudos(calls))
                self.assertIn(unread, done.stdout)
                self.assertIn(said, done.stdout)
                self.assertIn("refusing, as a hold must fail safe; nothing started for 0.1.1130", journal)

    def test_a_missing_systemctl_holds_the_update_and_says_why(self):
        rig = Rig(self)
        missing = rig.dir / "no-such-systemctl"

        done, calls, _ = rig.run("kick 0.1.1130", TOTUM_SYSTEMCTL=str(missing))

        self.assertEqual(HELD, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], calls)
        self.assertIn(f"could not read whether totum-update.timer is enabled ({missing} exit 127", done.stdout)

    def test_the_timers_stderr_is_logged_and_its_answer_is_read_from_a_file_with_no_stdin(self):
        rig = Rig(self)

        done, _, journal = rig.run(
            "kick 0.1.1130", FAKE_TIMER="disabled\\n", FAKE_TIMER_EXIT="1", FAKE_TIMER_STDERR="a notice\nsecond line"
        )

        self.assertEqual(HELD, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"{rig.dir / 'systemctl'} wrote to stderr: a notice second line", journal)
        self.assertIn("the update timer is disabled, so updates are held", done.stdout)
        probe = rig.probes.read_text()
        self.assertTrue(probe.startswith("stdout regular"), probe)
        self.assertIn("stdin character special file", probe)

    def test_the_timer_and_the_unit_are_asked_under_timeout_with_their_own_limits(self):
        for extra, expected in (
            (
                {},
                [
                    "timeout -k 5 10 {systemctl} is-enabled totum-update.timer",
                    "timeout -k 5 10 {systemctl} is-active totum-update.service",
                ],
            ),
            (
                {
                    "TOTUM_KICK_TIMER": "other.timer",
                    "TOTUM_KICK_UNIT": "other.service",
                    "TOTUM_SYSTEMD_TIMEOUT_SECONDS": "3",
                    "TOTUM_KILL_AFTER_SECONDS": "2",
                },
                [
                    "timeout -k 2 3 {systemctl} is-enabled other.timer",
                    "timeout -k 2 3 {systemctl} is-active other.service",
                ],
            ),
        ):
            with self.subTest(extra=extra):
                rig = Rig(self)
                rig.fake("timeout", f'echo "timeout $@" >> "{rig.calls}"\nexec timeout "$@"\n')

                done, calls, _ = rig.run("kick 0.1.1130", TOTUM_TIMEOUT=str(rig.dir / "timeout"), **extra)

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertEqual(
                    [line.format(systemctl=rig.dir / "systemctl") for line in expected],
                    [c for c in calls if c.startswith("timeout ")],
                )
                self.assertEqual(1, len(rig.starts(calls)))

    def test_a_unit_state_that_cannot_be_read_is_said_and_the_unit_is_started_anyway(self):
        for label, state, extra, said in (
            ("a hang", "inactive", {"FAKE_ACTIVE_SLEEP": "30"}, "(timed out after 1 s, stdout '')"),
            ("no answer", "", {}, "exit 3, stdout '')"),
        ):
            with self.subTest(label):
                rig = Rig(self, state=state)
                started = time.monotonic()

                done, calls, journal = rig.run(
                    "kick 0.1.1130", TOTUM_SYSTEMD_TIMEOUT_SECONDS="1", TOTUM_KILL_AFTER_SECONDS="1", **extra
                )

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertLess(time.monotonic() - started, 5)
                self.assertIn("could not read whether totum-update.service is already running (", done.stdout)
                self.assertIn(said, done.stdout)
                self.assertIn("starting it anyway, as start does nothing to a unit that is already running", journal)
                self.assertEqual(1, len(rig.starts(calls)))
                self.assertIn("started totum-update.service for 0.1.1130 without waiting (it was unknown)", done.stdout)

    def test_without_mktemp_the_answer_goes_in_a_new_file_in_the_scratch_folder_or_nothing_is_asked(self):
        rig = Rig(self)
        rig.fake("mktemp-fails", "exit 1\n")
        scratch = rig.dir / "scratch"
        scratch.mkdir()

        done, calls, _ = rig.run(
            "kick 0.1.1130", TOTUM_MKTEMP=str(rig.dir / "mktemp-fails"), TOTUM_SCRATCH_DIR=str(scratch)
        )

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(1, len(rig.starts(calls)))
        self.assertEqual([], list(scratch.iterdir()))

        rig = Rig(self)
        rig.fake("mktemp-fails", "exit 1\n")

        done, calls, _ = rig.run(
            "kick 0.1.1130", TOTUM_MKTEMP=str(rig.dir / "mktemp-fails"), TOTUM_SCRATCH_DIR=str(rig.dir / "no-such")
        )

        self.assertEqual(HELD, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], calls)
        self.assertIn("not asked: could not make a temporary file for its answer", done.stdout)
        self.assertIn("(not asked, as there was no temporary file for its answer, stdout '')", done.stdout)

    def test_a_timeout_setting_that_is_not_a_whole_number_of_at_least_1_starts_nothing(self):
        for name in ("TOTUM_SYSTEMD_TIMEOUT_SECONDS", "TOTUM_KILL_AFTER_SECONDS"):
            for value, said in (
                ("0", "is 0, below its least useful value of 1"),
                ("5s", "is '5s', not a whole number"),
            ):
                with self.subTest(name=name, value=value):
                    rig = Rig(self)

                    done, calls, _ = rig.run("kick 0.1.1130", **{name: value})

                    self.assertEqual(REFUSED, done.returncode, done.stdout + done.stderr)
                    self.assertEqual([], calls)
                    self.assertIn(f"{name} {said}", done.stdout)


if __name__ == "__main__":
    unittest.main()
