import os
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("deploy-when-idle.sh")
IDLE = '{"targets":[{"target":{"id":"phone-speaker","label":"Soundmic"},"playing":false,"starting":false}]}'
PLAYING = '{"targets":[{"target":{"id":"lg","label":"LG TV"},"playing":true,"starting":false}]}'
STARTING = '{"targets":[{"target":{"id":"lg","label":"LG TV"},"playing":false,"starting":true}]}'
HELD = 75


def health(version):
    return '{"ok":true,"version":"%s"}' % version


class DeployWhenIdleTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp(prefix="deploy-idle-"))
        self.calls = self.dir / "calls.txt"
        self.fds = self.dir / "fds.txt"
        self.lock = self.dir / "deploy.lock"
        self.answers = self.dir / "answers"
        self.answers.mkdir()
        self.fake("curl", self.curl_body())
        self.fake("docker", self.docker_body())
        self.fake("git", self.git_body())
        self.fake("sleep", f'echo "sleep $1" >> "{self.calls}"\nexit 0\n')
        self.fake("flock", f'echo "flock $@" >> "{self.calls}"\nexit ${{FAKE_FLOCK_EXIT:-0}}\n')
        (self.dir / "deploy").mkdir()

    def fake(self, name, body):
        path = self.dir / name
        path.write_text("#!/bin/sh\n" + body)
        path.chmod(path.stat().st_mode | stat.S_IEXEC)

    def fd_note(self, name):
        return f'if [ -e /proc/$$/fd/9 ]; then echo "{name} fd9=open" >> "{self.fds}"; fi\n'

    def sequence(self, name, values):
        for index, value in enumerate(values):
            (self.answers / f"{name}.{index}").write_text(value)

    def curl_body(self):
        return (
            self.fd_note("curl")
            + 'case "$*" in *health*) kind=health ;; *) kind=targets ;; esac\n'
            + f'echo "curl $kind" >> "{self.calls}"\n'
            + f'n=$(cat "{self.dir}/curl-$kind.n" 2>/dev/null || echo 0)\n'
            + f'echo $((n + 1)) > "{self.dir}/curl-$kind.n"\n'
            + f'f="{self.answers}/$kind.$n"\n'
            + '[ -f "$f" ] || f=$(ls "' + str(self.answers) + '"/$kind.* 2>/dev/null | sort | tail -n 1)\n'
            + 'if [ -z "$f" ]; then echo "curl: (7) Failed to connect" >&2; exit 7; fi\n'
            + 'cat "$f"\n'
            + '[ "$(cat "$f")" = "FAIL" ] && exit 7\n'
            + "exit 0\n"
        )

    def docker_body(self):
        return (
            self.fd_note("docker")
            + f'echo "docker $@" >> "{self.calls}"\n'
            + 'if [ "$1" = "logs" ]; then\n'
            + f'  n=$(cat "{self.dir}/docker.n" 2>/dev/null || echo 0)\n'
            + f'  echo $((n + 1)) > "{self.dir}/docker.n"\n'
            + f'  f="{self.answers}/logs.$n"\n'
            + '  [ -f "$f" ] || f=$(ls "' + str(self.answers) + '"/logs.* | sort | tail -n 1)\n'
            + '  cat "$f"\n'
            + "  exit 0\n"
            + "fi\n"
            + f'echo "TOTUM_VERSION=$TOTUM_VERSION" >> "{self.calls}"\n'
            + "exit ${FAKE_COMPOSE_EXIT:-0}\n"
        )

    def git_body(self):
        return (
            self.fd_note("git")
            + f'echo "git $@" >> "{self.calls}"\n'
            + 'case "$1" in\n'
            + "  symbolic-ref)\n"
            + '    if [ -n "${FAKE_DETACHED:-}" ]; then\n'
            + '      echo "fatal: ref HEAD is not a symbolic ref" >&2; exit 128\n'
            + "    fi\n"
            + '    echo "${FAKE_BRANCH:-main}" ;;\n'
            + '  status) printf "%s" "${FAKE_DIRTY:-}" ;;\n'
            + "esac\n"
            + "exit 0\n"
        )

    def run_script(self, *args, **extra):
        env = {
            **{k: v for k, v in os.environ.items() if not k.startswith("TOTUM_")},
            "TOTUM_DEPLOY_DIR": str(self.dir / "deploy"),
            "TOTUM_CURL": str(self.dir / "curl"),
            "TOTUM_DOCKER": str(self.dir / "docker"),
            "TOTUM_GIT": str(self.dir / "git"),
            "TOTUM_SLEEP": str(self.dir / "sleep"),
            "TOTUM_FLOCK": str(self.dir / "flock"),
            "TOTUM_DEPLOY_LOCK": str(self.lock),
            "TOTUM_POLL_SECONDS": "60",
            "TOTUM_MAX_WAIT_MINUTES": "5",
            **extra,
        }
        done = subprocess.run(["sh", str(SCRIPT), *args], env=env, capture_output=True, text=True)
        calls = self.calls.read_text().splitlines() if self.calls.exists() else []
        return done, calls

    def deployed(self, calls):
        return any(c.startswith("TOTUM_VERSION=") for c in calls)

    def quiet(self):
        self.sequence("targets", [IDLE])
        self.sequence("logs", [""])

    def test_deploys_at_once_when_nothing_plays_and_nothing_was_served(self):
        self.sequence("targets", [IDLE])
        self.sequence("logs", ["[targets] POST /targets/queue answered\n"])

        done, calls = self.run_script("0.1.912")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("quiet: nothing is playing or starting", done.stdout)
        self.assertIn("TOTUM_VERSION=0.1.912", calls)
        self.assertIn("git pull --ff-only -q origin main", calls)
        self.assertIn("docker compose up -d --build", calls)
        self.assertNotIn("sleep 60", calls)

    def test_waits_while_a_target_is_playing_then_deploys(self):
        self.sequence("targets", [PLAYING, STARTING, IDLE])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("busy: playing or starting on: LG TV", done.stdout)
        self.assertEqual(2, calls.count("sleep 60"))
        self.assertTrue(self.deployed(calls))

    def test_waits_while_something_was_served_in_the_last_ten_minutes(self):
        self.sequence("targets", [IDLE])
        self.sequence("logs", ["[home] serving film.mkv bytes 0-99 of 100\n", "[home] serving x\n", ""])

        done, calls = self.run_script("0.1.912")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("log line(s) of serving in the last 10 min", done.stdout)
        self.assertIn("docker logs --since 10m totum-fetch", calls)
        self.assertEqual(2, calls.count("sleep 60"))
        self.assertTrue(self.deployed(calls))

    def test_a_jellyfin_stream_and_a_cast_line_count_as_serving(self):
        self.sequence("targets", [IDLE])
        self.sequence("logs", ["[jellyfin] stream abc whole -> 200\n"])
        done, calls = self.run_script("--check")
        self.assertEqual(1, done.returncode, done.stdout)
        self.sequence("logs", ["[cast] server listening on port 1\n"])
        self.sequence("targets", [IDLE])
        (self.dir / "docker.n").unlink(missing_ok=True)
        for old in self.answers.glob("logs.*"):
            if old.name != "logs.0":
                old.unlink()
        done, calls = self.run_script("--check")
        self.assertEqual(1, done.returncode, done.stdout)

    def test_the_configured_cast_targets_line_alone_counts_as_quiet(self):
        self.sequence("targets", [IDLE])
        self.sequence(
            "logs",
            [
                "[cast-target] configured 3 cast target(s): LG TV=192.0.2.30 over Chromecast first, "
                "Kodi=192.0.2.31 over DLNA first, Fire Stick=192.0.2.32 over Chromecast first\n"
                "[cast-target] configured 3 cast target(s): LG TV=192.0.2.30 over Chromecast first "
                "[unchanged: seen 29 more time(s) in the last 30 min]\n"
                "[targets] POST /targets/queue answered\n"
            ],
        )

        done, calls = self.run_script("--check")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("quiet: nothing is playing or starting", done.stdout)
        self.assertIn("2 '[cast-target] configured' line(s) not counted as serving", done.stdout)

    def test_a_real_cast_target_line_beside_the_configured_line_still_counts_as_busy(self):
        self.sequence("targets", [IDLE])
        self.sequence(
            "logs",
            [
                "[cast-target] configured 3 cast target(s): LG TV=192.0.2.30 over Chromecast first\n"
                "[cast-target] LG TV: wake packets sent=2 of 2 to 192.0.2.30:9, 255.255.255.255:9\n"
            ],
        )

        done, calls = self.run_script("--check")

        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn("1 log line(s) of serving in the last 10 min", done.stdout)
        self.assertIn("the last: [cast-target] LG TV: wake packets sent=2", done.stdout)

    def test_gives_up_without_deploying_when_it_stays_busy(self):
        self.sequence("targets", [PLAYING])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912", TOTUM_MAX_WAIT_MINUTES="3")

        self.assertEqual(3, done.returncode, done.stdout + done.stderr)
        self.assertIn("giving up without deploying", done.stdout)
        self.assertEqual(3, calls.count("sleep 60"))
        self.assertFalse(self.deployed(calls))
        self.assertNotIn("git pull --ff-only -q origin main", calls)

    def test_an_unreadable_targets_answer_is_treated_as_busy_never_as_quiet(self):
        self.sequence("targets", ["FAIL"])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912", TOTUM_MAX_WAIT_MINUTES="1")

        self.assertEqual(3, done.returncode, done.stdout + done.stderr)
        self.assertIn("cannot read", done.stdout)
        self.assertFalse(self.deployed(calls))

    def test_check_changes_nothing_and_says_quiet(self):
        self.quiet()

        done, calls = self.run_script("--check")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("quiet:", done.stdout)
        self.assertFalse(self.deployed(calls))
        self.assertFalse(any(c.startswith("git ") for c in calls))
        self.assertFalse(any(c.startswith("flock ") for c in calls), "--check takes no lock")

    def test_a_release_is_required_and_must_be_a_release_number(self):
        for bad in ((), ("latest",), ("0.1.01131",), ("0.1.1234567890",), ("0.1.0-dev",)):
            with self.subTest(args=bad):
                done, calls = self.run_script(*bad)
                self.assertEqual(2, done.returncode, done.stdout)
                self.assertFalse(self.deployed(calls))

    def test_a_failed_compose_is_reported_with_its_exit_code(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_COMPOSE_EXIT="9")

        self.assertEqual(9, done.returncode, done.stdout + done.stderr)
        self.assertIn("docker compose exited 9", done.stdout)

    def test_the_script_holds_no_timer_or_cron(self):
        text = SCRIPT.read_text()
        for word in ("crontab", "systemctl", "at -f", "nohup", "&\n"):
            self.assertNotIn(word, text)

    def test_a_deploy_by_hand_takes_the_deploy_lock(self):
        self.quiet()

        done, calls = self.run_script("0.1.912")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"flock -n -E {HELD} 9", calls)
        self.assertLess(
            calls.index(f"flock -n -E {HELD} 9"), calls.index("curl targets"), "the lock comes before the wait"
        )
        self.assertTrue(self.lock.exists())

    def test_a_held_lock_deploys_nothing_and_says_so(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_FLOCK_EXIT=str(HELD))

        self.assertEqual(HELD, done.returncode, done.stdout + done.stderr)
        self.assertIn("another deploy holds", done.stdout)
        self.assertFalse(self.deployed(calls))
        self.assertFalse(any(c.startswith("git ") for c in calls))
        self.assertFalse(any(c.startswith("curl ") for c in calls))

    def test_a_broken_flock_is_not_mistaken_for_a_held_lock(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_FLOCK_EXIT="127")

        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertIn("exited 127, so it is not known whether another deploy is running", done.stdout)
        self.assertFalse(self.deployed(calls))

    def test_no_child_inherits_the_lock(self):
        self.quiet()
        self.sequence("health", [health("0.1.1")])

        done, calls = self.run_script("0.1.912", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertTrue(self.deployed(calls))
        self.assertIn("curl health", calls)
        self.assertEqual("", self.fds.read_text() if self.fds.exists() else "", done.stdout)

    def test_a_clone_with_changes_deploys_nothing(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_DIRTY=" M server/totum-fetch/docker-compose.yml\n")

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn("branch='main'", done.stdout)
        self.assertIn("changed-tracked-files=' M server/totum-fetch/docker-compose.yml", done.stdout)
        self.assertIn("git status --porcelain --untracked-files=no", calls)
        self.assertNotIn("git pull --ff-only -q origin main", calls)
        self.assertFalse(self.deployed(calls))

    def test_a_clone_off_main_deploys_nothing(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_BRANCH="feat/something")

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn("branch='feat/something'", done.stdout)
        self.assertNotIn("git pull --ff-only -q origin main", calls)
        self.assertFalse(self.deployed(calls))

    def test_a_detached_clone_deploys_nothing(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_DETACHED="1")

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn("branch='none (detached or unreadable)'", done.stdout)
        self.assertFalse(self.deployed(calls))

    def test_a_plain_deploy_by_hand_never_reads_the_pis_release(self):
        self.quiet()

        done, calls = self.run_script("0.1.912")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertNotIn("curl health", calls)
        self.assertTrue(self.deployed(calls))

    def test_asked_to_deploy_only_onto_an_older_pi_it_builds_when_the_pi_is_still_older(self):
        self.quiet()
        self.sequence("health", [health("0.1.1076")])

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("the Pi still runs 0.1.1076, older than 0.1.1130; building", done.stdout)
        self.assertIn("TOTUM_VERSION=0.1.1130", calls)
        self.assertLess(calls.index("curl health"), calls.index("TOTUM_VERSION=0.1.1130"))

    def test_asked_to_deploy_only_onto_an_older_pi_it_never_goes_back(self):
        self.quiet()
        self.sequence("health", [health("0.1.1135")])

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(5, done.returncode, done.stdout + done.stderr)
        self.assertIn("the Pi now runs 0.1.1135, newer than 0.1.1130", done.stdout)
        self.assertFalse(self.deployed(calls))

    def test_asked_to_deploy_only_onto_an_older_pi_it_skips_the_same_release(self):
        self.quiet()
        self.sequence("health", [health("0.1.1130")])

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(5, done.returncode, done.stdout + done.stderr)
        self.assertIn("the Pi already runs 0.1.1130", done.stdout)
        self.assertFalse(self.deployed(calls))

    def test_asked_to_deploy_only_onto_an_older_pi_an_unreadable_release_deploys_nothing(self):
        self.quiet()

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(6, done.returncode, done.stdout + done.stderr)
        self.assertIn("cannot read http://127.0.0.1:8772/health just before the build", done.stdout)
        self.assertFalse(self.deployed(calls))


if __name__ == "__main__":
    unittest.main()
