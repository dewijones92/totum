import fcntl
import json
import os
import shutil
import stat
import subprocess
import tempfile
import time
import unittest
from datetime import datetime
from pathlib import Path

SCRIPT = Path(__file__).with_name("deploy-when-idle.sh")
IDLE = '{"targets":[{"target":{"id":"phone-speaker","label":"Soundmic"},"playing":false,"starting":false}]}'
PLAYING = '{"targets":[{"target":{"id":"lg","label":"LG TV"},"playing":true,"starting":false}]}'
STARTING = '{"targets":[{"target":{"id":"lg","label":"LG TV"},"playing":false,"starting":true}]}'
HELD = 75
PULL = "git pull --ff-only -q origin main"
WEEK = "2026-52"
BUILD = f"docker compose build --build-arg PACKAGES_WEEK={WEEK}"
NO_RELEASE = '{"ok":true}'


def health(version):
    return '{"ok":true,"version":"%s"}' % version


def shown(version):
    return json.dumps(json.loads('"%s"' % version))


class DeployWhenIdleTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp(prefix="deploy-idle-"))
        self.addCleanup(shutil.rmtree, self.dir, True)
        self.calls = self.dir / "calls.txt"
        self.fds = self.dir / "fds.txt"
        self.lock = self.dir / "deploy.lock"
        self.down = self.dir / "totum-update-health-down"
        self.clock = self.dir / "uptime"
        self.clock.write_text("1000.00 4000.00\n")
        self.max_times = self.dir / "max-times"
        self.answers = self.dir / "answers"
        self.answers.mkdir()
        self.fake("curl", self.curl_body())
        self.fake("docker", self.docker_body())
        self.fake("git", self.git_body())
        self.fake(
            "sleep", self.fd_note("sleep") + f'echo "sleep $1" >> "{self.calls}"\n' + self.advance("$1") + "exit 0\n"
        )
        self.fake("python", self.fd_note("python") + f'echo "python" >> "{self.calls}"\nexec python3 "$@"\n')
        self.fake(
            "df",
            self.fd_note("df")
            + f'echo "df $@" >> "{self.calls}"\n'
            + self.counter("df")
            + 'printf "Filesystem 1024-blocks Used Available Capacity Mounted on\\n"\n'
            + 'printf "/dev/root 1 1 %s 99%% /\\n" "$((1024 * (100 + n)))"\n',
        )
        self.fake("flock", f'echo "flock $@" >> "{self.calls}"\nexit ${{FAKE_FLOCK_EXIT:-0}}\n')
        self.fake("systemctl", self.systemctl_body())
        (self.dir / "deploy").mkdir()
        self.compose = self.dir / "deploy" / "docker-compose.yml"
        self.compose.write_text("old compose\n")
        self.previous = self.dir / "totum-update-previous"
        self.good = self.dir / "totum-update-good-compose"
        self.pending = self.dir / "totum-update-pending"
        self.bad = self.dir / "totum-update-bad-release"
        self.note = self.dir / "went-back.txt"

    def fake(self, name, body):
        path = self.dir / name
        path.write_text("#!/bin/sh\n" + body)
        path.chmod(path.stat().st_mode | stat.S_IEXEC)

    def fd_note(self, name):
        return f'if [ -e /proc/$$/fd/9 ]; then echo "{name} fd9=open" >> "{self.fds}"; fi\n'

    def sequence(self, name, values):
        for index, value in enumerate(values):
            (self.answers / f"{name}.{index}").write_text(value)

    def advance(self, seconds):
        return f'read up rest < "{self.clock}"; echo "$((${{up%%.*}} + {seconds})).00 0" > "{self.clock}"\n'

    def max_times_seen(self):
        return [int(t) for t in self.max_times.read_text().split()] if self.max_times.exists() else []

    def counter(self, name):
        return (
            f'n=$(cat "{self.dir}/{name}.n" 2>/dev/null || echo 0)\n'
            f'echo $((n + 1)) > "{self.dir}/{name}.n"\n'
        )

    def curl_body(self):
        return (
            self.fd_note("curl")
            + 'case "$*" in *health*) kind=health ;; *) kind=targets ;; esac\n'
            + 'fail_on_http=\n'
            + 'for a in "$@"; do case $a in -f*) fail_on_http=1 ;; esac; done\n'
            + f'if [ "$kind" = health ] && [ -f "{self.dir}/composed" ]; then\n'
            + '  built=built\n'
            + f'  [ -f "{self.dir}/backed" ] && built=back\n'
            + f'  echo "curl health-$built" >> "{self.calls}"\n'
            + '  prev=\n'
            + f'  for a in "$@"; do [ "$prev" = --max-time ] && echo "$a" >> "{self.max_times}"; prev=$a; done\n'
            + '  if [ -n "${FAKE_BUILT_SECONDS:-}" ]; then '
            + self.advance("FAKE_BUILT_SECONDS")
            + "  fi\n"
            + self.counter("curl-$built")
            + f'  f="{self.answers}/$built.$n"\n'
            + '  [ -f "$f" ] || f=$(ls "' + str(self.answers) + '"/$built.[0-9]* 2>/dev/null | sort | tail -n 1)\n'
            + "else\n"
            + f'  echo "curl $kind" >> "{self.calls}"\n'
            + self.counter("curl-$kind")
            + f'  f="{self.answers}/$kind.$n"\n'
            + '  [ -f "$f" ] || f=$(ls "' + str(self.answers) + '"/$kind.[0-9]* 2>/dev/null | sort | tail -n 1)\n'
            + '  if [ "$kind" = health ] && [ -n "${FAKE_HEALTH_SWITCH_AT:-}" ]; then\n'
            + f'    polls=$(cat "{self.dir}/curl-targets.n" 2>/dev/null || echo 0)\n'
            + f'    if [ "$polls" -ge "$FAKE_HEALTH_SWITCH_AT" ]; then f="{self.answers}/health.after"; '
            + f'else f="{self.answers}/health.before"; fi\n'
            + "  fi\n"
            + "fi\n"
            + 'if [ -z "$f" ]; then echo "curl: (7) Failed to connect" >&2; exit 7; fi\n'
            + 'first=$(head -n 1 "$f")\n'
            + 'case "$first" in\n'
            + '  "STATUS "*) status=${first#STATUS }; body=$(sed 1d "$f") ;;\n'
            + '  *) status=200; body=$(cat "$f") ;;\n'
            + "esac\n"
            + 'if [ "$body" = FAIL ]; then echo "curl: (7) Failed to connect" >&2; exit 7; fi\n'
            + 'case "$status" in 2??) printf "%s" "$body"; exit 0 ;; esac\n'
            + 'if [ -n "$fail_on_http" ]; then\n'
            + '  echo "curl: (22) The requested URL returned error: $status" >&2; exit 22\n'
            + "fi\n"
            + 'printf "%s" "$body"\n'
            + "exit 0\n"
        )

    def docker_body(self):
        return (
            self.fd_note("docker")
            + f'echo "docker $@" >> "{self.calls}"\n'
            + 'if [ "$1" = "logs" ]; then\n'
            + '  if [ -n "${FAKE_LOGS_EXIT:-}" ]; then\n'
            + '    echo "permission denied while trying to connect to the docker API" >&2; exit "$FAKE_LOGS_EXIT"\n'
            + "  fi\n"
            + f'  n=$(cat "{self.dir}/docker.n" 2>/dev/null || echo 0)\n'
            + f'  echo $((n + 1)) > "{self.dir}/docker.n"\n'
            + f'  f="{self.answers}/logs.$n"\n'
            + '  [ -f "$f" ] || f=$(ls "' + str(self.answers) + '"/logs.* | sort | tail -n 1)\n'
            + '  cat "$f"\n'
            + "  exit 0\n"
            + "fi\n"
            + 'case "$1" in\n'
            + '  ps) echo "${FAKE_PS-totum-fetch}"; exit "${FAKE_PS_EXIT:-0}" ;;\n'
            + "  inspect)\n"
            + '    if [ -n "${FAKE_INSPECT_EXIT:-}" ]; then\n'
            + '      echo "no answer from dockerd"; exit "$FAKE_INSPECT_EXIT"\n'
            + "    fi\n"
            + '    case "$3" in\n'
            + '      *Config.Image*) printf "%b" "${FAKE_USED:-sha256:new totum-fetch:0.1.1130\\n}"\n'
            + '        exit "${FAKE_USED_EXIT:-0}" ;;\n'
            + '      *State.Status*) echo "${FAKE_STATE:-running healthy}" ;;\n'
            + '      *) echo "${FAKE_IMAGE:-sha256:0ld}" ;;\n'
            + "    esac\n"
            + "    exit 0 ;;\n"
            + '  info) echo /var/lib/docker; exit 0 ;;\n'
            + "  image)\n"
            + '    if [ "$2" = ls ]; then printf "%b" "${FAKE_IMAGES:-}"; exit "${FAKE_IMAGES_EXIT:-0}"; fi\n'
            + '    if [ "$3" = "totum-fetch:${FAKE_RM_REFUSED:-none}" ]; then\n'
            + '      echo "conflict: unable to remove repository reference" >&2; exit 1\n'
            + "    fi\n"
            + '    echo "Untagged: $3"; exit 0 ;;\n'
            + "  tag)\n"
            + '    [ -n "${FAKE_TAG_EXIT:-}" ] && echo "no space left on device" >&2\n'
            + '    exit "${FAKE_TAG_EXIT:-0}" ;;\n'
            + "esac\n"
            + f'echo "TOTUM_VERSION=${{TOTUM_VERSION:-}}" >> "{self.calls}"\n'
            + 'if [ -z "${TOTUM_VERSION:-}" ]; then\n'
            + '  echo "required variable TOTUM_VERSION is missing a value" >&2; exit 1\n'
            + "fi\n"
            + '[ "$2" = build ] && exit "${FAKE_BUILD_EXIT:-0}"\n'
            + 'if [ "$2" = -f ]; then\n'
            + f'  cp "$3" "{self.dir}/compose-gone-back-with"\n'
            + '  if [ -n "${FAKE_KILL_AT_BACK:-}" ]; then kill -9 $PPID; exit 1; fi\n'
            + f'  : > "{self.dir}/composed"; : > "{self.dir}/backed"\n'
            + f'  ls "{self.answers}"/back.[0-9]* >/dev/null 2>&1 || '
            + f'printf \'{{"ok":true,"version":"%s"}}\' "$TOTUM_VERSION" > "{self.answers}/back.0"\n'
            + '  exit "${FAKE_BACK_EXIT:-0}"\n'
            + "fi\n"
            + f'rm -f "{self.dir}/backed"\n'
            + f': > "{self.dir}/composed"\n'
            + 'if [ -n "${FAKE_KILL_AT_UP:-}" ]; then kill -9 $PPID; exit 1; fi\n'
            + f'ls "{self.answers}"/built.[0-9]* >/dev/null 2>&1 || '
            + f'printf \'{{"ok":true,"version":"%s"}}\' "$TOTUM_VERSION" > "{self.answers}/built.0"\n'
            + "exit ${FAKE_UP_EXIT:-0}\n"
        )

    def systemctl_body(self):
        return (
            self.fd_note("systemctl")
            + f'echo "systemctl $@" >> "{self.calls}"\n'
            + self.counter("is-enabled")
            + 'if [ -n "${FAKE_TIMER_LATER:-}" ] && [ "$n" -ge "${FAKE_TIMER_FROM:-1}" ]; then\n'
            + '  printf "%b" "$FAKE_TIMER_LATER"; exit "${FAKE_TIMER_LATER_EXIT:-1}"\n'
            + "fi\n"
            + '[ -n "${FAKE_TIMER_SLEEP:-}" ] && exec sleep "$FAKE_TIMER_SLEEP"\n'
            + 'printf "%b" "${FAKE_TIMER-enabled\\n}"\n'
            + 'exit "${FAKE_TIMER_EXIT:-0}"\n'
        )

    def git_body(self):
        return (
            self.fd_note("git")
            + f'echo "git $@" >> "{self.calls}"\n'
            + 'case "$1" in\n'
            + "  symbolic-ref)\n"
            + self.counter("git-branch")
            + '    if [ -n "${FAKE_DETACHED:-}" ]; then\n'
            + '      echo "fatal: ref HEAD is not a symbolic ref" >&2; exit 128\n'
            + "    fi\n"
            + '    if [ "$n" -ge 1 ] && [ -n "${FAKE_BRANCH_LATER:-}" ]; then echo "$FAKE_BRANCH_LATER"; exit 0; fi\n'
            + '    echo "${FAKE_BRANCH:-main}" ;;\n'
            + "  status)\n"
            + self.counter("git-status")
            + '    dirty=${FAKE_DIRTY:-}\n'
            + '    [ "$n" -ge 1 ] && [ -n "${FAKE_DIRTY_LATER:-}" ] && dirty=$FAKE_DIRTY_LATER\n'
            + '    printf "%s" "$dirty" ;;\n'
            + '  fetch) failing=${FAKE_FETCH_EXIT:-} ;;\n'
            + '  rev-list) echo "${FAKE_AHEAD:-0}" ;;\n'
            + '  pull)\n'
            + '    failing=${FAKE_PULL_EXIT:-}\n'
            + '    [ -n "${FAKE_PULL_COMPOSE:-}" ] && echo "$FAKE_PULL_COMPOSE" > docker-compose.yml\n'
            + '    [ -n "${FAKE_PULL_OVERWRITES:-}" ] && echo "exit 99" > "$FAKE_PULL_OVERWRITES" ;;\n'
            + "esac\n"
            + 'if [ -n "${failing:-}" ]; then echo "fatal: unable to access" >&2; exit "$failing"; fi\n'
            + "exit 0\n"
        )

    def run_script(self, *args, script=SCRIPT, **extra):
        env = {
            **{k: v for k, v in os.environ.items() if not k.startswith("TOTUM_")},
            "TOTUM_DEPLOY_DIR": str(self.dir / "deploy"),
            "TOTUM_CURL": str(self.dir / "curl"),
            "TOTUM_DOCKER": str(self.dir / "docker"),
            "TOTUM_GIT": str(self.dir / "git"),
            "TOTUM_SLEEP": str(self.dir / "sleep"),
            "TOTUM_PYTHON": str(self.dir / "python"),
            "TOTUM_FLOCK": str(self.dir / "flock"),
            "TOTUM_DF": str(self.dir / "df"),
            "TOTUM_SYSTEMCTL": str(self.dir / "systemctl"),
            "TOTUM_DEPLOY_LOCK": str(self.lock),
            "TOTUM_UPDATE_STATE": str(self.dir / "last-ok"),
            "TOTUM_POLL_SECONDS": "60",
            "TOTUM_MAX_WAIT_MINUTES": "5",
            "TOTUM_UPTIME_FILE": str(self.clock),
            "TOTUM_WENT_BACK_NOTE": str(self.note),
            "TOTUM_PACKAGES_WEEK": WEEK,
            **extra,
        }
        env = {k: v for k, v in env.items() if v is not None}
        done = subprocess.run(["sh", str(script), *args], env=env, capture_output=True, text=True, timeout=60)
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
        self.assertNotIn("sleep 60", calls)
        build, up = calls.index(BUILD), calls.index("docker compose up -d")
        self.assertEqual(["curl targets"], [c for c in calls[build:up] if c.startswith("curl ")], "re-checked")
        self.assertIn("docker logs --since 10m totum-fetch", calls[build:up])
        self.assertLess(up, calls.index("curl health-built"))
        self.assertEqual([BUILD, "docker compose up -d"], [c for c in calls if "compose" in c])
        self.assertEqual("TOTUM_VERSION=0.1.912", calls[build + 1], "build is given the release")
        self.assertEqual("TOTUM_VERSION=0.1.912", calls[up + 1], "up is given the release")
        self.assertIn("done: totum-fetch answers on http://127.0.0.1:8772/health with 0.1.912 after 0s", done.stdout)

    def test_the_build_is_told_the_week_so_two_releases_in_one_week_share_their_system_packages(self):
        for release in ("0.1.912", "0.1.913"):
            with self.subTest(release=release):
                self.setUp()
                self.quiet()
                weeks = {datetime.now().strftime("%G-%V")}

                done, calls = self.run_script(release, TOTUM_PACKAGES_WEEK=None)

                weeks.add(datetime.now().strftime("%G-%V"))
                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                build = next(c for c in calls if c.startswith("docker compose build"))
                self.assertIn(build, [f"docker compose build --build-arg PACKAGES_WEEK={week}" for week in weeks])

    def test_the_fake_compose_refuses_an_empty_release_on_build_and_up_as_the_compose_file_does(self):
        for step in (["build"], ["up", "-d"]):
            for value in ("", None):
                with self.subTest(step=step, value=value):
                    env = {k: v for k, v in os.environ.items() if k != "TOTUM_VERSION"}
                    if value is not None:
                        env["TOTUM_VERSION"] = value

                    done = subprocess.run(
                        [str(self.dir / "docker"), "compose", *step], env=env, capture_output=True, text=True
                    )

                    self.assertNotEqual(0, done.returncode)
                    self.assertIn("TOTUM_VERSION is missing a value", done.stderr)
                    self.assertFalse((self.dir / "composed").exists())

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
        self.assertIn("2 [cast-target] line(s) about nothing being served not counted", done.stdout)

    def test_the_lines_of_the_lighter_power_checks_count_as_quiet_unless_something_plays(self):
        asks = "[cast-target] dewidebug a phone asks again after 609906ms; every device is checked now\n"
        slower = "[cast-target] dewidebug LG TV: its power is now checked every 60000ms "
        quicker = "[cast-target] dewidebug LG TV: its power is now checked every 5000ms "
        for lines, code in (
            (slower + "[no phone asked for 609906ms, playing or paused=false]\n", 0),
            (asks + quicker + "[no phone asked for 3ms, playing or paused=false]\n", 0),
            (quicker + "[no phone asked for 609906ms, playing or paused=true]\n", 1),
            (asks + "[cast-target] LG TV: ASLEEP -> ON (power check)\n", 1),
        ):
            with self.subTest(lines=lines):
                self.setUp()
                self.sequence("targets", [IDLE])
                self.sequence("logs", [lines])

                done, calls = self.run_script("--check")

                self.assertEqual(code, done.returncode, done.stdout + done.stderr)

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

    def test_an_unreadable_targets_answer_is_its_own_fault_never_quiet_and_never_busy(self):
        self.sequence("targets", ["FAIL"])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912", TOTUM_MAX_WAIT_MINUTES="60")

        self.assertEqual(7, done.returncode, done.stdout + done.stderr)
        self.assertIn("cannot read", done.stdout)
        self.assertIn("This is not the same as busy", done.stdout)
        self.assertNotIn("sleep 60", calls)
        self.assertFalse(self.deployed(calls))

    def test_unreadable_container_logs_are_their_own_fault_never_busy(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", TOTUM_MAX_WAIT_MINUTES="60", FAKE_LOGS_EXIT="1")

        self.assertEqual(7, done.returncode, done.stdout + done.stderr)
        self.assertIn(
            "cannot read the logs of totum-fetch (permission denied while trying to connect to the docker API)",
            done.stdout,
        )
        self.assertNotIn("sleep 60", calls)
        self.assertFalse(self.deployed(calls))

    def test_check_says_when_it_cannot_tell(self):
        self.quiet()

        done, calls = self.run_script("--check", FAKE_LOGS_EXIT="1")

        self.assertEqual(7, done.returncode, done.stdout + done.stderr)

    def test_check_changes_nothing_and_says_quiet(self):
        self.quiet()

        done, calls = self.run_script("--check")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("quiet:", done.stdout)
        self.assertFalse(self.deployed(calls))
        self.assertFalse(any(c.startswith("git ") for c in calls))
        self.assertFalse(any(c.startswith("flock ") for c in calls), "--check takes no lock")

    def test_a_release_is_required_and_must_be_a_release_number(self):
        for bad in ((), ("latest",), ("0.1.01131",), ("0.1.1234567890",), ("0.1.0-dev",), ("0.1.1130\n0.1.01131",)):
            with self.subTest(args=bad):
                done, calls = self.run_script(*bad)
                self.assertEqual(2, done.returncode, done.stdout)
                self.assertFalse(self.deployed(calls))

    def test_a_failed_compose_has_its_own_exit_code_whatever_compose_exits(self):
        for step, fault in (("build", "FAKE_BUILD_EXIT"), ("up", "FAKE_UP_EXIT")):
            for compose in ("1", "3", "5", "75"):
                with self.subTest(step=step, compose=compose):
                    self.setUp()
                    self.quiet()

                    done, calls = self.run_script("0.1.912", **{fault: compose})

                    self.assertEqual(8, done.returncode, done.stdout + done.stderr)
                    self.assertIn(f"docker compose {step} exited {compose} (this script exits 8 for it)", done.stdout)
                    self.assertEqual(step == "up", "docker compose up -d" in calls, "a failed build replaces nothing")

    def test_the_script_holds_no_timer_or_cron_and_only_asks_systemd_whether_updates_are_held(self):
        text = SCRIPT.read_text()
        for word in ("crontab", "at -f", "nohup", "&\n", "systemd-run", "$systemctl_cmd"):
            self.assertNotIn(word, text)
        self.assertNotRegex(text, r"systemctl\S*\s+(start|stop|enable|disable|restart|reload|daemon-reload|mask)\b")
        self.assertIn('timer_hold "$timer"', text)

    def test_the_lock_lives_in_the_clones_git_folder_by_default(self):
        self.quiet()

        done, calls = self.run_script("--check", TOTUM_DEPLOY_LOCK=None)

        repo = os.path.normpath(os.path.abspath(SCRIPT.parent.parent.parent))
        self.assertIn(f"lock={repo}/.git/totum-deploy.lock", done.stdout)

    def test_the_health_down_record_is_the_updaters_by_default(self):
        self.quiet()

        done, calls = self.run_script("--check", TOTUM_UPDATE_STATE=None)

        repo = os.path.normpath(os.path.abspath(SCRIPT.parent.parent.parent))
        self.assertIn(f"health-down={repo}/.git/totum-update-health-down", done.stdout)

    def test_the_health_wait_defaults_to_5_minutes_polled_every_10_seconds(self):
        self.quiet()

        done, calls = self.run_script("--check")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("healthy-within=5min healthy-poll=10s", done.stdout)

    def test_a_numeric_setting_that_is_not_a_whole_number_stops_before_anything(self):
        settings = (
            ("TOTUM_HEALTHY_MINUTES", "five", "not a whole number"),
            ("TOTUM_HEALTHY_POLL_SECONDS", "0", "below its least useful value of 1"),
            ("TOTUM_POLL_SECONDS", "0", "below its least useful value of 1"),
            ("TOTUM_QUIET_MINUTES", "010", "not a whole number"),
            ("TOTUM_MAX_WAIT_MINUTES", "1h", "not a whole number"),
            ("TOTUM_SYSTEMD_TIMEOUT_SECONDS", "0", "below its least useful value of 1"),
            ("TOTUM_KILL_AFTER_SECONDS", "5s", "not a whole number"),
        )
        for name, value, said in settings:
            with self.subTest(name=name, value=value):
                self.quiet()

                done, calls = self.run_script("0.1.912", **{name: value})

                self.assertEqual(2, done.returncode, done.stdout + done.stderr)
                self.assertIn(name, done.stdout)
                self.assertIn(said, done.stdout)
                self.assertEqual([], calls)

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

    @unittest.skipIf(shutil.which("flock") is None, "no flock on this machine")
    def test_with_the_real_flock_a_free_lock_is_taken_and_the_deploy_goes_on(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", TOTUM_FLOCK="flock")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertTrue(self.deployed(calls))

    @unittest.skipIf(shutil.which("flock") is None, "no flock on this machine")
    def test_with_the_real_flock_a_second_deploy_is_refused_while_one_holds_the_lock(self):
        self.quiet()
        self.lock.touch()
        with open(self.lock) as holder:
            fcntl.flock(holder, fcntl.LOCK_EX | fcntl.LOCK_NB)

            done, calls = self.run_script("0.1.912", TOTUM_FLOCK="flock")

        self.assertEqual(HELD, done.returncode, done.stdout + done.stderr)
        self.assertIn("another deploy holds", done.stdout)
        self.assertFalse(self.deployed(calls))
        self.assertFalse(any(c.startswith("git ") for c in calls))

    @unittest.skipIf(shutil.which("flock") is None, "no flock on this machine")
    def test_with_the_real_flock_a_lock_file_it_cannot_write_still_locks(self):
        self.quiet()
        self.lock.touch()
        self.lock.chmod(0o444)

        done, calls = self.run_script("0.1.912", TOTUM_FLOCK="flock")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertTrue(self.deployed(calls))

    def test_no_child_inherits_the_lock(self):
        self.sequence("targets", [PLAYING, IDLE])
        self.sequence("logs", [""])
        self.sequence("health", [health("0.1.1")])
        self.sequence("built", ["FAIL", health("0.1.912")])
        images = "0.1.912 sha256:new\\n0.1.4 sha256:d\\n0.1.3 sha256:c\\n0.1.2 sha256:b\\n"

        done, calls = self.run_script("0.1.912", TOTUM_ONLY_IF_PI_OLDER="1", FAKE_IMAGES=images)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertTrue(self.deployed(calls))
        children = (
            "curl health",
            "curl targets",
            "curl health-built",
            "sleep 60",
            "sleep 10",
            "python",
            PULL,
            "systemctl is-enabled totum-update.timer",
            "docker image rm totum-fetch:0.1.2",
            "df -Pk /var/lib/docker",
        )
        for child in (*children, BUILD, "docker compose up -d"):
            self.assertIn(child, calls, "each kind of child ran, so the check below covers it")
        self.assertEqual("", self.fds.read_text() if self.fds.exists() else "", done.stdout)

    def test_a_clone_with_changes_deploys_nothing_and_never_waits(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_DIRTY=" M server/totum-fetch/docker-compose.yml\n")

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn("branch='main'", done.stdout)
        self.assertIn("changed-tracked-files=' M server/totum-fetch/docker-compose.yml", done.stdout)
        self.assertIn("git status --porcelain --untracked-files=no", calls)
        self.assertNotIn("curl targets", calls)
        self.assertNotIn(PULL, calls)
        self.assertFalse(self.deployed(calls))

    def test_a_clone_off_main_deploys_nothing_and_never_waits(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_BRANCH="feat/something")

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn("branch='feat/something'", done.stdout)
        self.assertNotIn("curl targets", calls)
        self.assertNotIn(PULL, calls)
        self.assertFalse(self.deployed(calls))

    def test_a_detached_clone_deploys_nothing(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_DETACHED="1")

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn("branch='none (detached or unreadable)'", done.stdout)
        self.assertFalse(self.deployed(calls))

    def test_a_clone_with_unpushed_commits_deploys_nothing(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_AHEAD="2")

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn("commits-ahead-of-origin/main='2'", done.stdout)
        self.assertIn("git fetch -q origin main", calls)
        self.assertIn("git rev-list --count origin/main..HEAD", calls)
        self.assertNotIn(PULL, calls)
        self.assertFalse(self.deployed(calls))

    def test_a_clone_that_leaves_main_while_it_waits_is_caught_before_the_pull(self):
        self.sequence("targets", [PLAYING, IDLE])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912", FAKE_BRANCH_LATER="feat/something")

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn("sleep 60", calls)
        self.assertIn("branch='feat/something'", done.stdout)
        self.assertNotIn(PULL, calls)
        self.assertFalse(self.deployed(calls))

    def test_a_clone_changed_while_it_waits_is_caught_before_the_pull(self):
        self.sequence("targets", [PLAYING, IDLE])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912", FAKE_DIRTY_LATER=" M tools/pi/deploy-when-idle.sh\n")

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn("changed-tracked-files=' M tools/pi/deploy-when-idle.sh", done.stdout)
        self.assertNotIn(PULL, calls)
        self.assertFalse(self.deployed(calls))

    def test_a_failed_fetch_or_pull_has_its_own_exit_code(self):
        for fault in ("FAKE_FETCH_EXIT", "FAKE_PULL_EXIT"):
            with self.subTest(fault=fault):
                self.setUp()
                self.quiet()

                done, calls = self.run_script("0.1.912", **{fault: "128"})

                self.assertEqual(9, done.returncode, done.stdout + done.stderr)
                self.assertIn("(fatal: unable to access)", done.stdout)
                self.assertFalse(self.deployed(calls))

    def test_a_plain_deploy_by_hand_reads_the_pis_release_only_to_remember_it_never_to_compare_it(self):
        self.quiet()
        self.sequence("health", [health("0.1.1135")])

        done, calls = self.run_script("0.1.912")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertLess(calls.index(PULL), calls.index("curl health"))
        self.assertIn("remembered 0.1.1135 to go back to", done.stdout)
        self.assertTrue(self.deployed(calls))

    def test_asked_to_deploy_only_onto_an_older_pi_it_builds_when_the_pi_is_still_older(self):
        self.quiet()
        self.sequence("health", [health("0.1.1076")])

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("the Pi still runs 0.1.1076, older than 0.1.1130", done.stdout)
        self.assertIn("TOTUM_VERSION=0.1.1130", calls)
        self.assertLess(calls.index("curl health"), calls.index(PULL), "the re-check comes before the pull")

    def test_asked_to_deploy_only_onto_an_older_pi_it_never_goes_back_and_never_pulls(self):
        self.quiet()
        self.sequence("health", [health("0.1.1135")])

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(5, done.returncode, done.stdout + done.stderr)
        self.assertIn("the Pi now runs 0.1.1135, newer than 0.1.1130", done.stdout)
        self.assertNotIn(PULL, calls)
        self.assertFalse(self.deployed(calls))

    def test_asked_to_deploy_only_onto_an_older_pi_it_skips_the_same_release(self):
        self.quiet()
        self.sequence("health", [health("0.1.1130")])

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(5, done.returncode, done.stdout + done.stderr)
        self.assertIn("the Pi already runs 0.1.1130", done.stdout)
        self.assertNotIn(PULL, calls)
        self.assertFalse(self.deployed(calls))

    def test_asked_to_deploy_only_onto_an_older_pi_an_unreadable_release_deploys_nothing(self):
        self.quiet()

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(6, done.returncode, done.stdout + done.stderr)
        self.assertIn("cannot read http://127.0.0.1:8772/health before the pull", done.stdout)
        self.assertNotIn(PULL, calls)
        self.assertFalse(self.deployed(calls))

    def test_the_re_check_reads_the_pi_after_the_wait_not_before_it(self):
        self.sequence("targets", [PLAYING, PLAYING, IDLE])
        self.sequence("logs", [""])
        (self.answers / "health.before").write_text(health("0.1.1076"))
        (self.answers / "health.after").write_text(health("0.1.1135"))

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1", FAKE_HEALTH_SWITCH_AT="3")

        self.assertEqual(5, done.returncode, done.stdout + done.stderr)
        self.assertEqual(2, calls.count("sleep 60"))
        self.assertIn("the Pi now runs 0.1.1135, newer than 0.1.1130", done.stdout)
        self.assertFalse(self.deployed(calls))

    def test_on_the_timers_route_an_enabled_timer_is_asked_before_the_pull_and_again_before_compose_up(self):
        self.quiet()
        self.sequence("health", [health("0.1.1076")])

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        asked = [i for i, c in enumerate(calls) if c == "systemctl is-enabled totum-update.timer"]
        self.assertEqual(2, len(asked), calls)
        self.assertLess(calls.index("curl health"), asked[0], "the hold is asked after the Pi's release")
        self.assertLess(asked[0], calls.index(PULL))
        self.assertLess(calls.index(BUILD), asked[1])
        self.assertLess(asked[1], calls.index("docker compose up -d"))
        self.assertIn("totum-update.timer is enabled, so updates are not held (before the pull)", done.stdout)
        self.assertIn(
            "totum-update.timer is enabled, so updates are not held (the last check, just before docker compose up "
            "-d; a hold set after it does not stop this replacement)",
            done.stdout,
        )

    def test_on_the_timers_route_a_hold_stops_it_before_the_pull(self):
        for answer in ("disabled\\n", "masked\\n"):
            with self.subTest(answer=answer):
                self.setUp()
                self.quiet()
                self.sequence("health", [health("0.1.1076")])

                done, calls = self.run_script(
                    "0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1", FAKE_TIMER=answer, FAKE_TIMER_EXIT="1"
                )

                self.assertEqual(16, done.returncode, done.stdout + done.stderr)
                self.assertIn(
                    f"the update timer is {answer[:-2]}, so updates are held; nothing deployed (is-enabled "
                    "totum-update.timer exit 1, before the pull). The clone was not pulled and nothing was built.",
                    done.stdout,
                )
                self.assertNotIn(PULL, calls)
                self.assertNotIn(BUILD, calls)
                self.assertFalse(self.deployed(calls))

    def test_on_the_timers_route_a_hold_set_during_the_build_stops_it_before_compose_up(self):
        self.quiet()
        self.sequence("health", [health("0.1.1076")])

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1", FAKE_TIMER_LATER="disabled\\n")

        self.assertEqual(16, done.returncode, done.stdout + done.stderr)
        self.assertIn(PULL, calls)
        self.assertIn(BUILD, calls)
        self.assertNotIn("docker compose up -d", calls)
        self.assertIn(
            "the update timer is disabled, so updates are held; nothing deployed (is-enabled totum-update.timer "
            "exit 1, the last check, just before docker compose up -d;",
            done.stdout,
        )
        self.assertIn("0.1.1130 was built but not started; totum-fetch still runs what it ran.", done.stdout)
        self.assertFalse(self.down.exists(), "nothing was replaced, so no health grace starts")

    def test_on_the_timers_route_a_hold_that_cannot_be_read_is_refused(self):
        unread = "so it is not known whether updates are held; refusing, as a hold must fail safe."
        for name, extra, step in (
            ("no answer", {"FAKE_TIMER": "", "FAKE_TIMER_EXIT": "1"}, "pull"),
            ("enabled but failing", {"FAKE_TIMER_EXIT": "1"}, "pull"),
            (
                "a hang",
                {"FAKE_TIMER_SLEEP": "30", "TOTUM_SYSTEMD_TIMEOUT_SECONDS": "1", "TOTUM_KILL_AFTER_SECONDS": "1"},
                "pull",
            ),
            ("no systemctl", {"TOTUM_SYSTEMCTL": "{dir}/no-such-systemctl"}, "pull"),
            ("failing at the last check", {"FAKE_TIMER_LATER": "enabled\\n", "FAKE_TIMER_LATER_EXIT": "1"}, "up"),
        ):
            with self.subTest(name=name):
                self.setUp()
                self.quiet()
                self.sequence("health", [health("0.1.1076")])
                extra = {k: v.replace("{dir}", str(self.dir)) for k, v in extra.items()}

                done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1", **extra)

                self.assertEqual(17, done.returncode, done.stdout + done.stderr)
                self.assertIn("could not read whether totum-update.timer is enabled (", done.stdout)
                self.assertIn(unread, done.stdout)
                self.assertEqual(step == "up", PULL in calls)
                self.assertEqual(step == "up", BUILD in calls)
                self.assertNotIn("docker compose up -d", calls)

    def test_a_deploy_by_hand_never_asks_about_the_hold_and_is_never_held(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", FAKE_TIMER="disabled\\n", FAKE_TIMER_EXIT="1")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertFalse(any(c.startswith("systemctl ") for c in calls), calls)
        self.assertIn("docker compose up -d", calls)
        self.assertNotIn("updates are held", done.stdout)

    def test_busy_again_after_the_pull_pulls_but_does_not_rebuild(self):
        self.sequence("targets", [IDLE, PLAYING])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912")

        self.assertEqual(3, done.returncode, done.stdout + done.stderr)
        self.assertIn(PULL, calls)
        self.assertIn("busy again after the pull (playing or starting on: LG TV); not building", done.stdout)
        self.assertFalse(self.deployed(calls))

    def test_busy_again_after_the_build_builds_but_replaces_nothing(self):
        for busy, said in (
            ([PLAYING], "playing or starting on: LG TV"),
            ([IDLE], "1 log line(s) of serving in the last 10 min, the last: [home] serving film.mkv"),
        ):
            with self.subTest(said=said):
                self.setUp()
                self.sequence("targets", [IDLE, IDLE, *busy])
                self.sequence("logs", ["", "", "[home] serving film.mkv bytes 0-99 of 100\n"])

                done, calls = self.run_script("0.1.912")

                self.assertEqual(3, done.returncode, done.stdout + done.stderr)
                self.assertIn(BUILD, calls)
                self.assertNotIn("docker compose up -d", calls)
                self.assertNotIn("curl health-built", calls)
                self.assertIn(f"built but not replaced: busy again ({said}", done.stdout)

    def test_targets_unreadable_after_the_build_replace_nothing(self):
        self.sequence("targets", [IDLE, IDLE, "FAIL"])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912")

        self.assertEqual(7, done.returncode, done.stdout + done.stderr)
        self.assertIn(BUILD, calls)
        self.assertNotIn("docker compose up -d", calls)
        self.assertIn("This is not the same as busy", done.stdout)

    def test_a_pattern_grep_cannot_apply_makes_the_logs_unreadable_never_quiet(self):
        serving = "[home] serving film.mkv bytes 0-99 of 100\n"
        for setting, check in (("TOTUM_NOT_SERVED_PATTERN", "not-served"), ("TOTUM_SERVED_PATTERN", "served")):
            for args in (("0.1.912",), ("--check",)):
                with self.subTest(setting=setting, args=args):
                    self.setUp()
                    self.sequence("targets", [IDLE])
                    self.sequence("logs", [serving])

                    done, calls = self.run_script(*args, **{setting: "["})

                    self.assertEqual(7, done.returncode, done.stdout + done.stderr)
                    self.assertIn(f"grep could not apply the {check} pattern '[' ({setting})", done.stdout)
                    self.assertIn("(grep exit 2)", done.stdout)
                    self.assertFalse(self.deployed(calls))
                    self.assertNotIn(PULL, calls)

    def test_targets_unreadable_after_the_pull_pulls_but_does_not_rebuild(self):
        self.sequence("targets", [IDLE, "FAIL"])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912")

        self.assertEqual(7, done.returncode, done.stdout + done.stderr)
        self.assertIn(PULL, calls)
        self.assertIn("This is not the same as busy", done.stdout)
        self.assertFalse(self.deployed(calls))

    def test_targets_answering_an_http_error_with_a_json_body_is_unreadable_not_quiet(self):
        self.sequence("targets", ['STATUS 500\n{"targets":[]}'])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912")

        self.assertEqual(7, done.returncode, done.stdout + done.stderr)
        self.assertIn("The requested URL returned error: 500", done.stdout)
        self.assertNotIn(PULL, calls)
        self.assertFalse(self.deployed(calls))

    def test_targets_answering_json_with_no_list_of_targets_is_unreadable_not_quiet(self):
        for answer in ("{}", '{"ok":true}', '{"targets":null}', '{"targets":"none"}', "[]"):
            with self.subTest(answer=answer):
                self.setUp()
                self.sequence("targets", [answer])
                self.sequence("logs", [""])

                done, calls = self.run_script("0.1.912")

                self.assertEqual(7, done.returncode, done.stdout + done.stderr)
                self.assertIn("was not readable JSON with a list of targets", done.stdout)
                self.assertFalse(self.deployed(calls))

    def test_an_empty_list_of_targets_is_quiet(self):
        self.sequence("targets", ['{"targets":[]}'])
        self.sequence("logs", [""])

        done, calls = self.run_script("0.1.912")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertTrue(self.deployed(calls))

    def test_the_pis_release_answered_with_an_http_error_is_unreadable_before_the_pull(self):
        self.quiet()
        self.sequence("health", ['STATUS 500\n' + health("0.1.1076")])

        done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(6, done.returncode, done.stdout + done.stderr)
        self.assertIn("The requested URL returned error: 500", done.stdout)
        self.assertNotIn(PULL, calls)
        self.assertFalse(self.deployed(calls))

    def test_a_rebuilt_container_that_never_answers_is_deployed_but_not_healthy(self):
        self.quiet()
        self.sequence("built", ["FAIL"])

        done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="1")

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertTrue(self.deployed(calls))
        self.assertEqual(7, calls.count("curl health-built"))
        self.assertEqual(6, calls.count("sleep 10"))
        self.assertIn("deployed but not healthy: totum-fetch was rebuilt on 0.1.912, but after 60s", done.stdout)
        self.assertIn("cannot be read (curl: (7) Failed to connect)", done.stdout)

    def test_a_rebuilt_container_that_never_answers_starts_the_updaters_health_grace(self):
        self.quiet()
        self.sequence("built", ["FAIL"])

        done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="1")

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"recorded http://127.0.0.1:8772/health as first seen down now in {self.down}", done.stdout)
        self.assertLess(time.time() - int(self.down.read_text().strip()), 60)

    def test_an_earlier_down_record_keeps_its_time_and_loses_its_answered_mark(self):
        first_seen = "%d" % (time.time() - 600)
        for note, said in (
            (" answered", "removed the answered mark from"),
            ("", "already records http://127.0.0.1:8772/health as down; left as it is"),
        ):
            with self.subTest(note=note):
                self.setUp()
                self.quiet()
                self.sequence("built", ["FAIL"])
                self.down.write_text(first_seen + note + "\n")

                done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="1")

                self.assertEqual(11, done.returncode, done.stdout + done.stderr)
                self.assertEqual(first_seen, self.down.read_text().strip())
                self.assertIn(said, done.stdout)

    def test_a_down_record_that_cannot_be_written_is_said_and_still_exits_11(self):
        self.quiet()
        self.sequence("built", ["FAIL"])
        down = self.dir / "no-such-folder" / "down"

        done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="1", TOTUM_HEALTH_DOWN_STATE=str(down))

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"could not write {down}", done.stdout)
        self.assertIn("is not recorded; update-to-latest.sh's grace will count from its next run", done.stdout)

    def test_a_rebuilt_container_reporting_another_release_is_deployed_but_not_healthy(self):
        self.quiet()
        self.sequence("built", [health("0.1.911")])

        done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="1")

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertIn("reports '0.1.911'", done.stdout)
        self.assertFalse(self.down.exists(), "a container that answers is not down")

    def test_a_rebuilt_container_answering_an_http_error_is_not_healthy_whatever_its_body_says(self):
        self.quiet()
        self.sequence("built", ["STATUS 500\n" + health("0.1.912")])

        done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="1")

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertIn("The requested URL returned error: 500", done.stdout)

    def test_a_rebuilt_container_that_starts_slowly_is_waited_for(self):
        self.quiet()
        self.sequence("built", ["FAIL", "FAIL", health("0.1.912")])

        done, calls = self.run_script("0.1.912")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(2, calls.count("sleep 10"))
        self.assertIn("with 0.1.912 after 20s", done.stdout)

    def test_the_health_wait_counts_the_time_its_requests_take(self):
        self.quiet()
        self.sequence("built", ["FAIL"])

        done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="1", FAKE_BUILT_SECONDS="10")

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertEqual(4, calls.count("curl health-built"), "requests at 0, 20 and 40 s, and a last one at 60 s")
        self.assertEqual(3, calls.count("sleep 10"))
        self.assertEqual([10, 10, 10, 1], self.max_times_seen())
        self.assertIn("but after 70s", done.stdout)

    def test_each_health_request_and_sleep_is_capped_to_the_time_left(self):
        self.quiet()
        self.sequence("health", [NO_RELEASE])
        self.sequence("built", ["FAIL"])

        done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="1", TOTUM_HEALTHY_POLL_SECONDS="25")

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["sleep 25", "sleep 25", "sleep 10"], [c for c in calls if c.startswith("sleep ")])
        self.assertEqual([10, 10, 10, 1], self.max_times_seen())
        self.assertIn("but after 60s", done.stdout)

    def fake_wall_clock(self):
        real_date = shutil.which("date")
        tools = self.dir / "wall-clock"
        tools.mkdir()
        date = tools / "date"
        date.write_text(
            "#!/bin/sh\n"
            f'if [ "$1" = +%s ]; then read up rest < "{self.clock}"; echo "${{up%%.*}}"; exit 0; fi\n'
            f'exec "{real_date}" "$@"\n'
        )
        date.chmod(0o755)
        return f"{tools}{os.pathsep}{os.environ['PATH']}"

    def test_with_no_uptime_the_health_wait_is_timed_by_the_wall_clock(self):
        self.quiet()
        self.sequence("health", [NO_RELEASE])
        self.sequence("built", ["FAIL"])
        missing = self.dir / "no-uptime-here"

        done, calls = self.run_script(
            "0.1.912",
            TOTUM_HEALTHY_MINUTES="1",
            TOTUM_HEALTHY_POLL_SECONDS="25",
            TOTUM_UPTIME_FILE=str(missing),
            PATH=self.fake_wall_clock(),
        )

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"timed by the wall clock, as {missing} is unreadable", done.stdout)
        self.assertEqual(["sleep 25", "sleep 25", "sleep 10"], [c for c in calls if c.startswith("sleep ")])
        self.assertIn("but after 60s", done.stdout)

    def test_uptime_that_appears_during_the_wait_is_not_mixed_with_the_wall_clock(self):
        self.quiet()
        self.sequence("health", [NO_RELEASE])
        self.sequence("built", ["FAIL"])
        late = self.dir / "uptime-later"
        self.fake(
            "sleep",
            f'echo "sleep $1" >> "{self.calls}"\n' + self.advance("$1") + f'echo "5.00 0" > "{late}"\nexit 0\n',
        )

        done, calls = self.run_script(
            "0.1.912",
            TOTUM_HEALTHY_MINUTES="1",
            TOTUM_HEALTHY_POLL_SECONDS="25",
            TOTUM_UPTIME_FILE=str(late),
            PATH=self.fake_wall_clock(),
        )

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["sleep 25", "sleep 25", "sleep 10"], [c for c in calls if c.startswith("sleep ")])
        self.assertIn("but after 60s", done.stdout)

    def test_uptime_lost_during_the_wait_ends_it_rather_than_switching_to_the_wall_clock(self):
        self.quiet()
        self.sequence("health", [NO_RELEASE])
        self.sequence("built", ["FAIL"])
        self.fake("sleep", f'echo "sleep $1" >> "{self.calls}"\nrm -f "{self.clock}"\nexit 0\n')

        done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="1", TOTUM_HEALTHY_POLL_SECONDS="25")

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["sleep 25"], [c for c in calls if c.startswith("sleep ")])
        self.assertIn(f"{self.clock} could not be read during the wait", done.stdout)
        self.assertIn("counting the wait as over", done.stdout)
        self.assertIn("but after 60s", done.stdout)

    def test_a_reply_that_arrives_after_the_limit_does_not_count(self):
        self.quiet()

        done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="1", FAKE_BUILT_SECONDS="70")

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertEqual(1, calls.count("curl health-built"), "the first request is made at once")
        self.assertIn("reports 0.1.912, but only after the limit of 60 s", done.stdout)
        self.assertFalse(self.down.exists(), "a container that answers is not down")

    def test_a_release_with_a_newline_a_return_or_a_nul_is_not_a_release(self):
        for version in ("0.1.912\\n", "0.1.912\\r", "0.1.912\\u0000", "0.1.9\\u000012", "\\u00000.1.912"):
            with self.subTest(version=version):
                self.setUp()
                self.quiet()
                self.sequence("built", [health(version)])

                done, calls = self.run_script("0.1.912", TOTUM_HEALTHY_MINUTES="0")

                self.assertEqual(11, done.returncode, done.stdout + done.stderr)
                self.assertIn(f"reports '{shown(version)}'", done.stdout)

    def test_a_pi_release_with_a_newline_a_return_or_a_nul_is_unreadable_before_the_pull(self):
        for version in ("0.1.1076\\n", "0.1.1076\\r", "0.1.1076\\u0000", "0.1.10\\u000076", "\\u00000.1.1076"):
            with self.subTest(version=version):
                self.setUp()
                self.quiet()
                self.sequence("health", [health(version)])

                done, calls = self.run_script("0.1.1130", TOTUM_ONLY_IF_PI_OLDER="1")

                self.assertEqual(6, done.returncode, done.stdout + done.stderr)
                self.assertIn(
                    f"the Pi's release before the pull is '{shown(version)}', not a release number", done.stdout
                )
                self.assertNotIn(PULL, calls)
                self.assertFalse(self.deployed(calls))

    def older_pi(self):
        self.quiet()
        self.sequence("health", [health("0.1.1076")])

    def answer_afresh(self, name, values):
        for old in self.answers.glob(f"{name}.[0-9]*"):
            old.unlink()
        (self.dir / f"curl-{name}.n").unlink(missing_ok=True)
        self.sequence(name, values)

    def update(self, *args, **extra):
        self.calls.unlink(missing_ok=True)
        return self.run_script(*(args or ("0.1.1130",)), TOTUM_HEALTHY_MINUTES="1", **extra)

    def went_back(self, calls):
        return [c for c in calls if c.startswith("docker compose -f ")]

    def bad_line(self):
        return self.bad.read_text().split()[:2]

    def test_before_the_build_it_remembers_the_healthy_release_its_image_and_the_compose_file_it_ran_with(self):
        self.older_pi()

        done, calls = self.update(FAKE_PULL_COMPOSE="new compose", FAKE_IMAGE="sha256:abc")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual("# 0.1.1076 sha256:abc\nold compose\n", self.previous.read_text())
        tagged = calls.index("docker tag sha256:abc totum-fetch:previous")
        self.assertLess(tagged, calls.index(BUILD))
        self.assertEqual("# 0.1.1130\nnew compose\n", self.good.read_text())
        self.assertEqual([], self.went_back(calls))
        for record in (self.pending, self.bad, self.note):
            self.assertFalse(record.exists(), record)

    def test_a_release_that_is_not_healthy_goes_back_to_the_remembered_image_and_compose_file(self):
        self.older_pi()
        self.sequence("built", ["FAIL"])

        done, calls = self.update(FAKE_PULL_COMPOSE="new compose")

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertIn("deployed but not healthy: totum-fetch was rebuilt on 0.1.1130", done.stdout)
        self.assertIn("went back: 0.1.1130 was not healthy, and totum-fetch answers on", done.stdout)
        back = (
            f"docker compose -f {self.previous} --project-directory {self.dir}/deploy "
            "up -d --no-build --force-recreate"
        )
        self.assertEqual([back], self.went_back(calls))
        after = calls[calls.index("docker compose up -d"):]
        self.assertIn("docker tag sha256:0ld totum-fetch:0.1.1076", after)
        self.assertEqual("TOTUM_VERSION=0.1.1076", after[after.index(back) + 1])
        self.assertFalse(any(c.startswith("git ") for c in after), "no network")
        self.assertNotIn(BUILD, after)
        self.assertIn("old compose", (self.dir / "compose-gone-back-with").read_text())
        self.assertEqual(["0.1.1130", "1"], self.bad_line())
        self.assertEqual("0.1.1130 0.1.1076\n", self.note.read_text())
        self.assertEqual("# 0.1.1076\nold compose\n", self.good.read_text())
        self.assertFalse(self.pending.exists())
        self.assertFalse(self.down.exists(), "the server answers again, so it is not down")

    def test_it_goes_back_with_the_compose_file_the_release_came_up_with_not_one_a_later_pull_brought(self):
        self.older_pi()
        self.sequence("built", ["FAIL"])
        self.good.write_text("# 0.1.1076\ncame up with this\n")

        done, calls = self.update()

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertIn("came up with this", (self.dir / "compose-gone-back-with").read_text())
        self.assertNotIn("old compose", (self.dir / "compose-gone-back-with").read_text())

    def test_a_compose_up_that_fails_goes_back_unless_the_old_container_still_answers(self):
        for built, replaced in (("FAIL", 1), (health("0.1.1076"), 0)):
            with self.subTest(built=built):
                self.setUp()
                self.older_pi()
                self.sequence("built", [built])

                done, calls = self.update(FAKE_UP_EXIT="1")

                self.assertEqual(18, done.returncode, done.stdout + done.stderr)
                self.assertEqual(replaced, len(self.went_back(calls)))
                self.assertEqual(["0.1.1130", "1"], self.bad_line())
                self.assertFalse(self.pending.exists())

    def test_going_back_that_fails_too_has_its_own_exit_and_the_next_run_tries_again(self):
        for name, extra in (("up", {"FAKE_BACK_EXIT": "1"}), ("health", {})):
            with self.subTest(name=name):
                self.setUp()
                self.older_pi()
                self.sequence("built", ["FAIL"])
                self.sequence("back", ["FAIL"])

                done, calls = self.update(**extra)

                self.assertEqual(19, done.returncode, done.stdout + done.stderr)
                self.assertIn("going back failed too", done.stdout)
                self.assertEqual("0.1.1130 going-back\n", self.pending.read_text())
                self.assertTrue(self.down.exists(), "the updater's grace starts here")

                self.answer_afresh("back", ["FAIL", "FAIL", health("0.1.1076")])
                done, calls = self.update("--finish")

                self.assertEqual(18, done.returncode, done.stdout + done.stderr)
                self.assertEqual(1, len(self.went_back(calls)))
                self.assertEqual(["0.1.1130", "1"], self.bad_line(), "one failure is counted once")
                self.assertFalse(self.pending.exists())

    def test_killed_half_way_through_going_back_the_next_run_goes_back(self):
        self.older_pi()
        self.sequence("built", ["FAIL"])

        done, calls = self.update(FAKE_KILL_AT_BACK="1")

        self.assertEqual(-9, done.returncode, done.stdout + done.stderr)
        self.assertEqual("0.1.1130 going-back\n", self.pending.read_text())

        done, calls = self.update("--finish")

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertIn("(it was going-back); finishing that first", done.stdout)
        self.assertEqual(1, len(self.went_back(calls)))
        self.assertFalse(any(c.startswith("sleep ") for c in calls), "it does not wait for the bad release again")
        self.assertFalse(any(c.startswith("git ") for c in calls))
        self.assertEqual(["0.1.1130", "1"], self.bad_line())
        self.assertFalse(self.pending.exists())

    def test_killed_just_after_the_old_image_came_back_the_next_run_only_notes_it(self):
        self.older_pi()
        self.sequence("built", [health("0.1.1076")])
        (self.dir / "composed").touch()
        self.previous.write_text("# 0.1.1076 sha256:0ld\nold compose\n")
        self.pending.write_text("0.1.1130 starting\n")

        done, calls = self.update("--finish")

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.went_back(calls))
        self.assertEqual(["0.1.1130", "1"], self.bad_line())
        self.assertFalse(self.pending.exists())

    def test_killed_while_the_new_release_was_starting_the_next_run_waits_for_it_before_it_goes_back(self):
        for built, code, backs in ((["FAIL", health("0.1.1130")], 0, 0), (["FAIL"], 18, 1)):
            with self.subTest(code=code):
                self.setUp()
                self.older_pi()

                done, calls = self.update(FAKE_KILL_AT_UP="1")

                self.assertEqual(-9, done.returncode, done.stdout + done.stderr)
                self.assertEqual("0.1.1130 starting\n", self.pending.read_text())

                self.answer_afresh("built", built)
                done, calls = self.update("--finish")

                self.assertEqual(code, done.returncode, done.stdout + done.stderr)
                self.assertEqual(backs, len(self.went_back(calls)))
                self.assertFalse(self.pending.exists())
                self.assertEqual(bool(backs), self.bad.exists())

    def test_finish_takes_the_lock_and_does_nothing_when_nothing_is_unfinished_or_another_release_runs(self):
        for pending, said in ((None, "no deploy was left unfinished"), ("0.1.1130 starting\n", "left alone")):
            with self.subTest(pending=pending):
                self.setUp()
                self.sequence("health", [health("0.1.1140")])
                if pending:
                    self.pending.write_text(pending)

                done, calls = self.update("--finish")

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn(said, done.stdout)
                self.assertIn(f"flock -n -E {HELD} 9", calls)
                self.assertFalse(any(c.startswith("docker ") for c in calls), calls)
                self.assertFalse(self.pending.exists())

    def test_the_first_run_ever_with_nothing_healthy_to_remember_has_nothing_to_go_back_to(self):
        self.quiet()
        self.sequence("built", ["FAIL"])

        done, calls = self.update()

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertIn("nothing was remembered earlier, so if 0.1.1130 is not healthy there is no way back", done.stdout)
        self.assertEqual(3, calls.count("curl health"), "a deploy by hand asks three times, then goes on")
        self.assertIn("there is nothing to go back to", done.stdout)
        self.assertEqual([], self.went_back(calls))
        self.assertEqual(["0.1.1130", "1"], self.bad_line())

        done, calls = self.update("--finish")

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertEqual("", done.stderr)

        self.answer_afresh("built", [health("0.1.1130")])
        done, calls = self.update("--finish")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertFalse(self.pending.exists())
        self.assertFalse(self.bad.exists(), "it was only slow, so it is not bad after all")

    def test_a_live_server_whose_health_fails_once_is_still_remembered(self):
        self.quiet()
        self.sequence("health", [health("0.1.1076"), "FAIL", health("0.1.1076")])
        self.sequence("built", ["FAIL"])

        done, calls = self.update(TOTUM_ONLY_IF_PI_OLDER="1")

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertIn("(try 1 of 3: curl: (7) Failed to connect)", done.stdout)
        self.assertEqual(1, calls.count("sleep 5"))
        self.assertEqual("0.1.1130 0.1.1076\n", self.note.read_text())

    def test_on_the_timers_route_a_live_server_whose_release_stays_unread_is_never_replaced(self):
        for later, reads in (("FAIL", 4), ("STATUS 500\nbroken", 4), (NO_RELEASE, 2)):
            for down in ("0", "1"):
                with self.subTest(later=later, down=down):
                    self.setUp()
                    self.quiet()
                    self.sequence("health", [health("0.1.1076"), later])
                    self.previous.write_text("# 0.1.1070 sha256:older\nolder compose\n")

                    done, calls = self.update(TOTUM_ONLY_IF_PI_OLDER="1", TOTUM_SERVER_DOWN=down)

                    self.assertEqual(20, done.returncode, done.stdout + done.stderr)
                    self.assertIn("/targets answers, but http://127.0.0.1:8772/health gave no release", done.stdout)
                    self.assertIn("Nothing was built or replaced, totum-fetch still runs what it ran", done.stdout)
                    self.assertEqual(reads, calls.count("curl health"))
                    self.assertFalse(self.deployed(calls))
                    self.assertFalse(self.pending.exists())

    def test_what_is_running_that_cannot_be_remembered_is_never_replaced(self):
        def folder(record):
            record.mkdir()

        for name, extra, prepare, said in (
            ("disk full at the tag", {"FAKE_TAG_EXIT": "1"}, None, "as totum-fetch:previous (no space left on device"),
            ("docker silent", {"FAKE_INSPECT_EXIT": "1"}, None, "could not say which image totum-fetch runs"),
            ("an odd image", {"FAKE_IMAGE": "totum-fetch"}, None, "docker gave 'totum-fetch' as the image"),
            ("record unwritable", {}, lambda: folder(self.previous), "totum-update-previous could not be written"),
            ("no compose file", {}, lambda: self.compose.unlink(), "its compose file is empty or unreadable"),
        ):
            with self.subTest(name=name):
                self.setUp()
                self.older_pi()
                if prepare:
                    prepare()

                done, calls = self.update(**extra)

                self.assertEqual(20, done.returncode, done.stdout + done.stderr)
                self.assertIn(said, done.stdout)
                self.assertIn("Nothing was built or replaced, totum-fetch still runs 0.1.1076", done.stdout)
                self.assertFalse(self.deployed(calls))

    def test_a_deploy_that_could_not_be_finished_after_a_kill_is_not_started(self):
        self.older_pi()
        self.pending.mkdir()

        done, calls = self.update()

        self.assertEqual(20, done.returncode, done.stdout + done.stderr)
        self.assertIn(BUILD, calls)
        self.assertNotIn("docker compose up -d", calls)

    def test_a_bad_release_that_cannot_be_noted_stays_pending_until_it_can(self):
        self.older_pi()
        self.sequence("built", ["FAIL"])
        self.bad.mkdir()

        done, calls = self.update()

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertIn("could not be noted as bad", done.stdout)
        self.assertEqual("0.1.1130 starting\n", self.pending.read_text())

        self.bad.rmdir()
        done, calls = self.update("--finish")

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.went_back(calls))
        self.assertEqual(["0.1.1130", "1"], self.bad_line())
        self.assertFalse(self.pending.exists())

    def test_a_second_failure_is_counted_and_a_newer_release_that_works_clears_it_but_an_older_one_does_not(self):
        self.older_pi()
        self.sequence("built", ["FAIL"])
        self.bad.write_text("0.1.1130 1 1000000000\n")

        done, calls = self.update()

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["0.1.1130", "2"], self.bad_line())

        for release, kept in (("0.1.1100", True), ("0.1.1131", False)):
            (self.dir / "composed").unlink()
            self.answer_afresh("built", [health(release)])
            done, calls = self.update(release)
            self.assertEqual(0, done.returncode, done.stdout + done.stderr)
            self.assertEqual(kept, self.bad.exists(), release)
            self.assertFalse(self.note.exists())

    def test_it_does_not_go_back_while_a_target_plays_through_the_release_that_is_not_healthy(self):
        self.sequence("targets", [IDLE, IDLE, IDLE, PLAYING])
        self.sequence("logs", [""])
        self.sequence("health", [health("0.1.1076")])
        self.sequence("built", ["STATUS 500\nbroken"])

        done, calls = self.update()

        self.assertEqual(11, done.returncode, done.stdout + done.stderr)
        self.assertIn("not going back to 0.1.1076 yet: 0.1.1130 is not healthy but it is in use", done.stdout)
        self.assertEqual([], self.went_back(calls))
        self.assertTrue(self.pending.exists())

    def test_a_server_that_is_down_is_replaced_only_when_asked_for_and_docker_agrees(self):
        gone = {"FAKE_PS": ""}
        for name, targets, extra, code, said in (
            ("no container", "FAIL", gone, 0, "there is no container totum-fetch"),
            ("exited", "FAIL", {"FAKE_STATE": "exited unhealthy"}, 0, "'exited unhealthy'"),
            ("crash loop", "FAIL", {"FAKE_STATE": "restarting unhealthy"}, 0, "'restarting unhealthy'"),
            ("runs but answers nobody", "FAIL", {"FAKE_STATE": "running unhealthy"}, 0, "'running unhealthy'"),
            ("never got up", "FAIL", {"FAKE_STATE": "running starting"}, 0, "'running starting'"),
            ("docker calls it healthy", "FAIL", {"FAKE_STATE": "running healthy"}, 7, "'running healthy'"),
            ("no health check", "FAIL", {"FAKE_STATE": "running none"}, 7, "'running none'"),
            ("paused", "FAIL", {"FAKE_STATE": "paused unhealthy"}, 7, "'paused unhealthy'"),
            ("docker silent", "FAIL", {"FAKE_PS_EXIT": "1"}, 7, "docker could not say whether totum-fetch is there"),
            ("no state", "FAIL", {"FAKE_INSPECT_EXIT": "1"}, 7, "docker could not say what state totum-fetch is in"),
            ("an HTTP error", "STATUS 500\nbroken", gone, 7, "something answers there (curl exit 22)"),
            ("no list of targets", "{}", gone, 7, "was not readable JSON with a list of targets"),
            ("not asked for", "FAIL", {**gone, "TOTUM_SERVER_DOWN": "0"}, 7, "cannot read"),
        ):
            with self.subTest(name=name):
                self.setUp()
                self.sequence("targets", [targets])
                self.sequence("logs", [""])

                done, calls = self.update(**{"TOTUM_SERVER_DOWN": "1", "TOTUM_ONLY_IF_PI_OLDER": "1", **extra})

                self.assertEqual(code, done.returncode, done.stdout + done.stderr)
                self.assertIn(said, done.stdout)
                self.assertEqual(code == 0, "docker compose up -d" in calls)

    def test_a_server_that_stopped_answering_but_served_something_just_now_is_still_busy(self):
        self.sequence("targets", ["FAIL"])
        self.sequence("logs", ["[home] serving film.mkv bytes 0-99 of 100\n"])

        done, calls = self.update(TOTUM_SERVER_DOWN="1", FAKE_STATE="running unhealthy")

        self.assertEqual(3, done.returncode, done.stdout + done.stderr)
        self.assertFalse(self.deployed(calls))

    def test_from_a_server_that_was_down_a_bad_release_goes_back_to_the_one_remembered_earlier(self):
        self.sequence("targets", ["FAIL"])
        self.sequence("logs", [""])
        self.sequence("built", ["FAIL"])
        self.previous.write_text("# 0.1.1070 sha256:older\nolder compose\n")

        done, calls = self.update(TOTUM_SERVER_DOWN="1", FAKE_STATE="exited none")

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertIn("0.1.1070, remembered earlier, stays the one to go back to", done.stdout)
        self.assertIn("docker tag sha256:older totum-fetch:0.1.1070", calls)
        self.assertEqual("0.1.1130 0.1.1070\n", self.note.read_text())

    def test_going_back_leaves_no_child_holding_the_lock(self):
        self.older_pi()
        self.sequence("built", ["FAIL"])

        done, calls = self.update()

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        for child in ("docker tag", "docker inspect", "docker compose -f"):
            self.assertTrue(any(c.startswith(child) for c in calls), child)
        self.assertEqual("", self.fds.read_text() if self.fds.exists() else "", done.stdout)

    def images(self, *releases, remembered="0.1.1076"):
        named = {"0.1.1130": "sha256:new", remembered: "sha256:0ld", "previous": "sha256:0ld", "<none>": "sha256:x"}
        named.update((release, f"sha256:{release}") for release in releases)
        return "".join(f"{tag} {image}\\n" for tag, image in named.items())

    def removed(self, calls):
        return [c.removeprefix("docker image rm totum-fetch:") for c in calls if c.startswith("docker image rm")]

    def test_after_a_good_update_the_fifth_release_removes_exactly_one_image_and_the_fourth_none(self):
        for older, gone in ((("0.1.1050", "0.1.1049"), []), (("0.1.1050", "0.1.1049", "0.1.1048"), ["0.1.1048"])):
            with self.subTest(older=older):
                self.setUp()
                self.older_pi()

                done, calls = self.update(FAKE_IMAGES=self.images(*older))

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertEqual(gone, self.removed(calls))
                self.assertFalse(any("prune" in c or " -f totum" in c or "--force " in c for c in calls), calls)
                if gone:
                    self.assertIn(
                        "removed totum-fetch:0.1.1048 (1 of 1), free space 101 MB before, 102 MB after", done.stdout
                    )
                    self.assertIn(
                        "removed 1 of 1; free space in /var/lib/docker 100 MB before, 103 MB after", done.stdout
                    )
                    gone_at = calls.index("docker image rm totum-fetch:0.1.1048")
                    self.assertLess(calls.index("curl health-built"), gone_at, "only once it is proved healthy")

    def test_the_first_run_removes_the_whole_pile_oldest_first_counting_releases_as_numbers(self):
        self.older_pi()
        pile = [f"0.1.{n}" for n in range(995, 1006)]

        done, calls = self.update(FAKE_IMAGES=self.images(*reversed(pile)))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(pile[:-2], self.removed(calls))
        self.assertIn("removed 9 of 9", done.stdout)

    def test_an_image_that_is_in_use_newer_or_not_a_release_is_never_removed(self):
        self.older_pi()
        used = "sha256:new totum-fetch:0.1.1130\\nsha256:0.1.1001 other-name\\nsha256:moved totum-fetch:0.1.1002\\n"
        listed = self.images("0.1.1200", "0.1.1050", "0.1.1049", "0.1.1003", "0.1.1002", "0.1.1001", "debug", "0.1")

        done, calls = self.update(FAKE_IMAGES=listed, FAKE_USED=used)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["0.1.1003"], self.removed(calls))
        self.assertIn("0.1.1002 (a container uses it), 0.1.1001 (a container uses it)", done.stdout)

    def test_the_image_to_go_back_to_is_kept_however_old_it_is(self):
        self.quiet()
        self.sequence("health", ["FAIL"])
        self.previous.write_text("# 0.1.900 sha256:0ld\nold compose\n")

        done, calls = self.update(FAKE_IMAGES=self.images("0.1.1050", "0.1.1049", "0.1.1048", remembered="0.1.900"))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["0.1.1048"], self.removed(calls))
        self.assertIn("0.1.900 (to go back to)", done.stdout)

    def test_an_update_that_did_not_end_well_removes_no_image(self):
        pile = self.images("0.1.1050", "0.1.1049", "0.1.1048")
        for name, built, back, extra, code in (
            ("went back", "FAIL", None, {}, 18),
            ("going back failed too", "FAIL", "FAIL", {}, 19),
            ("the build failed", None, None, {"FAKE_BUILD_EXIT": "1"}, 8),
            ("the record of the try is still there", None, None, {"FAKE_PENDING_STAYS": "1"}, 0),
        ):
            with self.subTest(name=name):
                self.setUp()
                self.older_pi()
                if built:
                    self.sequence("built", [built])
                if back:
                    self.sequence("back", [back])
                if "FAKE_PENDING_STAYS" in extra:
                    self.fake("rm", 'case "$*" in *pending*) exit 1 ;; esac\nexec /bin/rm "$@"\n')
                    extra = {"PATH": f"{self.dir}:{os.environ['PATH']}"}

                done, calls = self.update(FAKE_IMAGES=pile, **extra)

                self.assertEqual(code, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.removed(calls))

    def test_when_docker_does_not_say_what_there_is_or_what_is_used_nothing_is_removed_and_the_update_stays_good(self):
        pile = self.images("0.1.1050", "0.1.1049", "0.1.1048")
        for extra in ({"FAKE_IMAGES_EXIT": "1"}, {"FAKE_PS_EXIT": "1"}, {"FAKE_PS": ""}, {"FAKE_USED_EXIT": "1"}):
            with self.subTest(extra=extra):
                self.setUp()
                self.older_pi()

                done, calls = self.update(FAKE_IMAGES=pile, **extra)

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.removed(calls))
                self.assertIn("old images: none removed, as docker could not", done.stdout)

    def test_an_image_docker_will_not_remove_is_said_and_the_next_one_still_goes(self):
        self.older_pi()

        done, calls = self.update(
            FAKE_IMAGES=self.images("0.1.1050", "0.1.1049", "0.1.1048", "0.1.1047"), FAKE_RM_REFUSED="0.1.1047"
        )

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["0.1.1047", "0.1.1048"], self.removed(calls))
        self.assertIn("docker kept totum-fetch:0.1.1047 (1 of 2): conflict", done.stdout)
        self.assertIn("removed 1 of 2", done.stdout)

    def test_when_something_starts_to_play_the_rest_of_the_pile_waits_for_the_next_good_update(self):
        self.older_pi()
        self.sequence("targets", [IDLE, IDLE, IDLE, IDLE, PLAYING])

        done, calls = self.update(FAKE_IMAGES=self.images(*(f"0.1.{n}" for n in range(1000, 1006))))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["0.1.1000"], self.removed(calls))
        self.assertIn("stopping here, the rest goes after the next good update (playing or starting on", done.stdout)

    def test_the_new_releases_own_start_up_lines_do_not_keep_the_old_images_but_something_sent_does(self):
        start = (
            "[cast-target] configured 1 cast target(s): LG TV=192.0.2.30 over Chromecast first\n"
            "[cast] server listening on port 8771\n"
            "[cast-target] the browser page is served at http://192.0.2.10:8771/ (listening on 8771)\n"
            "[cast] dewidebug audio cache: removed 2 leftover folder(s) from an earlier run\n"
            "[cast-out] dewidebug the public cast gate listens on 8773 and serves only /cast-out/<link>/\n"
            "[cast-out] dewidebug casting away from home is ON: links are https://cast.example/<link>/manifest.mpd\n"
            "[cast-target] LG TV: power wakes it, can switch off\n"
        )
        for sent, gone in (
            ("", ["0.1.1048"]),
            ("[home] serving film.mkv bytes 0-99 of 100\n", []),
            ("[jellyfin] stream abc whole -> 200\n", []),
            ("[cast-out] dewidebug session 1a2b GET v1.m4s -> 206 in 40ms (request 3, 900KB served so far)\n", []),
        ):
            with self.subTest(sent=sent):
                self.setUp()
                self.older_pi()
                self.sequence("logs", ["", "", "", start + sent])

                done, calls = self.update(FAKE_IMAGES=self.images("0.1.1050", "0.1.1049", "0.1.1048"))

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertEqual(gone, self.removed(calls), done.stdout)
                if sent:
                    self.assertIn("stopping here, the rest goes after the next good update (1 log line", done.stdout)

    def test_a_killed_update_that_the_next_run_finds_healthy_removes_old_images_then(self):
        self.older_pi()
        pile = self.images("0.1.1050", "0.1.1049", "0.1.1048")
        done, calls = self.update(FAKE_KILL_AT_UP="1", FAKE_IMAGES=pile)
        self.assertEqual([], self.removed(calls))
        self.sequence("built", [health("0.1.1130")])

        done, calls = self.update("--finish", FAKE_IMAGES=pile)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["0.1.1048"], self.removed(calls))

    def test_a_pull_that_rewrites_the_script_in_place_does_not_change_the_run_going_on(self):
        for exit_code, built in ((0, None), (18, ["FAIL"])):
            with self.subTest(exit_code=exit_code):
                self.setUp()
                copy = self.dir / "tools" / "pi"
                copy.mkdir(parents=True)
                for name in ("deploy-when-idle.sh", "releases.sh"):
                    shutil.copy(SCRIPT.with_name(name), copy / name)
                self.older_pi()
                if built:
                    self.sequence("built", built)
                script = copy / "deploy-when-idle.sh"

                done, calls = self.update(
                    script=script, FAKE_PULL_OVERWRITES=str(script), TOTUM_SCRATCH_DIR=str(self.dir)
                )

                self.assertEqual("exit 99\n", script.read_text(), "the pull really rewrote it")
                self.assertEqual(exit_code, done.returncode, done.stdout + done.stderr)


if __name__ == "__main__":
    unittest.main()
