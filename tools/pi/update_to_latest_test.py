import os
import re
import shutil
import signal
import stat
import subprocess
import tempfile
import time
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("update-to-latest.sh")
DEPLOY = Path(__file__).with_name("deploy-when-idle.sh")
UNITS = Path(__file__).resolve().parents[2] / "server" / "systemd"
IDLE = '{"targets":[{"target":{"id":"lg","label":"LG TV"},"playing":false,"starting":false}]}'
PLAYING = '{"targets":[{"target":{"id":"lg","label":"LG TV"},"playing":true,"starting":false}]}'
HELD = 75
BAD_SETTING = 2
STALE = 10
DOWN = 12
UNWRITABLE = 13
BUSY_TOO_LONG = 14
UNSYNCED = 15
HOUR = 3600


def health(version):
    return '{"ok":true,"version":"%s","youTubeBackOffs":[]}' % version


def latest(tag, prerelease=False, draft=False, leave_out=()):
    fields = {"tag_name": '"%s"' % tag, "prerelease": str(prerelease).lower(), "draft": str(draft).lower()}
    return "{" + ",".join('"%s":%s' % (k, v) for k, v in fields.items() if k not in leave_out) + "}"


class Rig:
    def __init__(self, test):
        self.dir = Path(tempfile.mkdtemp(prefix="update-latest-"))
        test.addCleanup(self.close)
        self.children = self.dir / "children"
        self.units = self.dir / "units"
        self.units.mkdir()
        for name in ("totum-tv-arp.service", "totum-tv-arp.sh", "totum-update.service", "totum-update.timer"):
            (self.units / name).write_text("")
        self.calls = self.dir / "calls.txt"
        self.state = self.dir / "last-ok"
        self.down = self.dir / "totum-update-health-down"
        self.busy = self.dir / "totum-update-busy-since"
        self.answers = self.dir / "answers"
        self.answers.mkdir()
        (self.dir / "clone").mkdir()
        (self.dir / "clone" / "docker-compose.yml").write_text("compose\n")
        self.pending = self.dir / "totum-update-pending"
        self.bad = self.dir / "totum-update-bad-release"
        self.fake("curl", self.curl_body())
        self.fake(
            "deploy",
            f'if [ "$1" = --finish ]; then echo finish >> "{self.calls}"; rm -f "{self.dir}/totum-update-pending"; '
            'exit "${FAKE_FINISH_EXIT:-0}"; fi\n'
            f'echo "deploy $@ only-if-pi-older=${{TOTUM_ONLY_IF_PI_OLDER:-unset}}" >> "{self.calls}"\n'
            f'echo "server-down=${{TOTUM_SERVER_DOWN:-unset}}" >> "{self.calls}"\n'
            "exit ${FAKE_DEPLOY_EXIT:-0}\n",
        )
        self.unsynced = self.dir / "unsynced"
        self.uptime = self.dir / "uptime"
        self.uptime.write_text("864000.25 3000000.10\n")
        self.fake(
            "timedatectl",
            f'echo "timedatectl $@" >> "{self.calls}"\n'
            + self.stdin_probe("timedatectl")
            + self.mode_probe("timedatectl stdout", 1)
            + self.mode_probe("timedatectl stderr", 2)
            + '[ -n "${FAKE_NTP_SLEEP:-}" ] && exec sleep "$FAKE_NTP_SLEEP"\n'
            'if [ -n "${FAKE_NTP_IGNORE_TERM:-}" ]; then trap "" TERM; exec sleep "$FAKE_NTP_IGNORE_TERM"; fi\n'
            'echo "${FAKE_NTP-yes}"\n'
            '[ -n "${FAKE_NTP_STDERR:-}" ] && echo "$FAKE_NTP_STDERR" >&2\n'
            "exit ${FAKE_NTP_EXIT:-0}\n",
        )
        self.fake(
            "docker",
            f'echo "docker $@" >> "{self.calls}"\n[ "$1" = logs ] && exit 0\n'
            'if [ "$1" = inspect ]; then\n'
            + self.stdin_probe("inspect")
            + self.mode_probe("inspect stdout", 1)
            + '  [ -n "${FAKE_INSPECT_SLEEP:-}" ] && exec sleep "$FAKE_INSPECT_SLEEP"\n'
            '  if [ -n "${FAKE_INSPECT_FORK:-}" ]; then\n'
            f'    setsid sleep "$FAKE_INSPECT_FORK" & echo $! >> "{self.children}"; wait; exit 0\n'
            "  fi\n"
            '  if [ -n "${FAKE_INSPECT_IGNORE_TERM:-}" ]; then\n'
            '    trap "" TERM; exec sleep "$FAKE_INSPECT_IGNORE_TERM"\n'
            "  fi\n"
            '  if [ -n "${FAKE_INSPECT_EXIT:-}" ]; then echo "Error: No such object: $4" >&2; exit "$FAKE_INSPECT_EXIT"; fi\n'
            '  case "$3" in\n'
            '    *Config.Image*) echo "${FAKE_CONTAINER_IMAGE:-totum-fetch:0.1.1076}"; exit 0 ;;\n'
            '    *State.Status*) echo "${FAKE_STATE:-running healthy}"; exit 0 ;;\n'
            '    *.Image*) echo sha256:0ld; exit 0 ;;\n'
            "  esac\n"
            '  echo "${FAKE_RESTARTS:-0}"; exit 0\n'
            "fi\n"
            'case "$1" in ps) echo totum-fetch; exit 0 ;; tag | image) exit 0 ;; esac\n'
            f'echo "TOTUM_VERSION=$TOTUM_VERSION" >> "{self.calls}"\n'
            'if [ "$2" = -f ]; then\n'
            f'  : > "{self.dir}/backed"\n'
            f'  printf \'{{"ok":true,"version":"%s"}}\' "$TOTUM_VERSION" > "{self.answers}/back.0"\n'
            '  exit "${FAKE_BACK_EXIT:-0}"\n'
            "fi\n"
            f'rm -f "{self.dir}/backed"\n'
            f': > "{self.dir}/composed"\n'
            f'ls "{self.answers}"/built.[0-9]* >/dev/null 2>&1 || '
            f'printf \'{{"ok":true,"version":"%s"}}\' "$TOTUM_VERSION" > "{self.answers}/built.0"\n'
            "exit 0\n",
        )
        self.fake(
            "git",
            f'echo "git $@" >> "{self.calls}"\n'
            'case "$1" in symbolic-ref) echo main ;; rev-list) echo 0 ;; esac\n'
            "exit 0\n",
        )
        self.fake("flock", f'echo "flock $@" >> "{self.calls}"\nexit ${{FAKE_FLOCK_EXIT:-0}}\n')
        self.fake(
            "sleep",
            f'echo "sleep $1" >> "{self.calls}"\n'
            f'read up rest < "{self.uptime}"\n'
            f'echo "$((${{up%%.*}} + $1)).25 0" > "{self.uptime}"\n'
            "exit 0\n",
        )
        self.fake(
            "systemctl",
            f'echo "systemctl $@" >> "{self.calls}"\n'
            + self.stdin_probe("systemctl")
            + self.mode_probe("systemctl stdout", 1)
            + 'if [ "$1" = is-enabled ]; then\n'
            + f'  n=$(cat "{self.dir}/is-enabled.n" 2>/dev/null || echo 0)\n'
            + f'  echo $((n + 1)) > "{self.dir}/is-enabled.n"\n'
            + '  if [ -n "${FAKE_TIMER_LATER:-}" ] && [ "$n" -ge "${FAKE_TIMER_FROM:-1}" ]; then\n'
            + '    printf "%b" "$FAKE_TIMER_LATER"; exit 1\n'
            + "  fi\n"
            + '  [ -n "${FAKE_TIMER_SLEEP:-}" ] && exec sleep "$FAKE_TIMER_SLEEP"\n'
            + '  printf "%b" "${FAKE_TIMER-enabled\\n}"\n'
            + '  [ -n "${FAKE_TIMER_THEN_SLEEP:-}" ] && exec sleep "$FAKE_TIMER_THEN_SLEEP"\n'
            + '  exit "${FAKE_TIMER_EXIT:-0}"\n'
            + "fi\n"
            + '[ -n "${FAKE_SYSTEMCTL_SLEEP:-}" ] && exec sleep "$FAKE_SYSTEMCTL_SLEEP"\n'
            "printf '%b\\n' \"${FAKE_RELOAD-no\\n\\nno\\n\\nno}\"\n"
            "exit ${FAKE_SYSTEMCTL_EXIT:-0}\n",
        )

    def close(self):
        if self.children.exists():
            for pid in self.children.read_text().split():
                try:
                    os.kill(int(pid), signal.SIGKILL)
                except ProcessLookupError:
                    pass
        shutil.rmtree(self.dir, ignore_errors=True)

    def stdin_probe(self, name):
        return (
            '[ -n "${FAKE_READ_STDIN:-}" ] && got=$(cat) && [ -n "$got" ] && '
            f'echo "{name} read stdin: $got" >> "{self.calls}"\n'
        )

    def mode_probe(self, name, fd):
        return (
            '[ -n "${FAKE_STAT_SCRATCH:-}" ] && '
            f'echo "{name} mode $(stat -L -c %a /proc/$$/fd/{fd})" >> "{self.calls}"\n'
        )

    def fake(self, name, body):
        path = self.dir / name
        path.write_text("#!/bin/sh\n" + body)
        path.chmod(path.stat().st_mode | stat.S_IEXEC)

    def curl_body(self):
        return (
            f'echo "curl $@" >> "{self.calls}"\n'
            'case "$*" in\n'
            "  *8772/health*) kind=health ;;\n"
            "  *8772/targets*) kind=targets ;;\n"
            "  *releases/latest*) kind=latest ;;\n"
            '  *) echo "unexpected url: $*" >&2; exit 9 ;;\n'
            "esac\n"
            f'[ "$kind" = health ] && [ -f "{self.dir}/composed" ] && kind=built\n'
            f'[ "$kind" = built ] && [ -f "{self.dir}/backed" ] && kind=back\n'
            'case "$*" in *http_code*) w=1 ;; *) w= ;; esac\n'
            f'n=$(cat "{self.dir}/curl-$kind.n" 2>/dev/null || echo 0)\n'
            f'echo $((n + 1)) > "{self.dir}/curl-$kind.n"\n'
            f'f="{self.answers}/$kind.$n"\n'
            '[ -f "$f" ] || f=$(ls "' + str(self.answers) + '"/$kind.[0-9]* 2>/dev/null | sort | tail -n 1)\n'
            'if [ "$kind" = health ] && [ -n "${FAKE_HEALTH_SWITCH_AT:-}" ]; then\n'
            f'  polls=$(cat "{self.dir}/curl-targets.n" 2>/dev/null || echo 0)\n'
            f'  if [ "$polls" -ge "$FAKE_HEALTH_SWITCH_AT" ]; then f="{self.answers}/health.after"; '
            f'else f="{self.answers}/health.before"; fi\n'
            "fi\n"
            'if [ -z "$f" ]; then first="EXIT 7"; else first=$(head -n 1 "$f"); fi\n'
            'case "$first" in\n'
            '  "EXIT "*)\n'
            '    echo "curl: (${first#EXIT }) failed" >&2\n'
            '    [ -n "$w" ] && printf "\\n000"\n'
            '    exit "${first#EXIT }" ;;\n'
            '  "STATUS "*) status=${first#STATUS }; body=$(sed 1d "$f") ;;\n'
            '  *) status=200; body=$(cat "$f") ;;\n'
            "esac\n"
            'if [ -n "$w" ]; then printf "%s\\n%s" "$body" "$status"; exit 0; fi\n'
            'case "$status" in\n'
            '  2??) printf "%s" "$body"; exit 0 ;;\n'
            '  *) echo "curl: (22) The requested URL returned error: $status" >&2; exit 22 ;;\n'
            "esac\n"
        )

    def answer(self, kind, *texts):
        for index, text in enumerate(texts):
            (self.answers / f"{kind}.{index}").write_text(text)

    def last_ok(self, seconds_ago):
        self.state.write_text("%d\n" % (time.time() - seconds_ago))

    def recorded_age(self, record=None):
        return time.time() - int((record or self.state).read_text().split()[0])

    def down_since(self, seconds_ago, note=""):
        self.down.write_text("%d%s\n" % (time.time() - seconds_ago, " " + note if note else ""))

    def failed_here(self, release, tries, seconds_ago):
        self.bad.write_text("%s %d %d\n" % (release, tries, time.time() - seconds_ago))

    def busy_since(self, seconds_ago):
        self.busy.write_text("%d\n" % (time.time() - seconds_ago))

    def up_for(self, seconds):
        self.uptime.write_text("%d.42 %d.10\n" % (seconds, seconds * 3))

    def run(self, real_deploy=False, limit=60, stdin_text=None, umask=None, script=SCRIPT, **extra):
        env = {
            **{k: v for k, v in os.environ.items() if not k.startswith("TOTUM_")},
            "TOTUM_CURL": str(self.dir / "curl"),
            "TOTUM_DEPLOY": str(DEPLOY if real_deploy else self.dir / "deploy"),
            "TOTUM_DOCKER": str(self.dir / "docker"),
            "TOTUM_GIT": str(self.dir / "git"),
            "TOTUM_FLOCK": str(self.dir / "flock"),
            "TOTUM_SLEEP": str(self.dir / "sleep"),
            "TOTUM_DEPLOY_DIR": str(self.dir / "clone"),
            "TOTUM_DEPLOY_LOCK": str(self.dir / "deploy.lock"),
            "TOTUM_UPDATE_STATE": str(self.state),
            "TOTUM_TIMEDATECTL": str(self.dir / "timedatectl"),
            "TOTUM_UPTIME_FILE": str(self.uptime),
            "TOTUM_UNSYNCED_STATE": str(self.unsynced),
            "TOTUM_SYSTEMCTL": str(self.dir / "systemctl"),
            "TOTUM_UNIT_DIR": str(self.units),
            "TOTUM_WENT_BACK_NOTE": str(self.dir / "went-back.txt"),
            **extra,
        }
        env = {k: v for k, v in env.items() if v is not None}
        done = subprocess.run(
            ["sh", str(script)],
            env=env,
            capture_output=True,
            text=True,
            timeout=limit,
            input=stdin_text,
            preexec_fn=None if umask is None else (lambda: os.umask(umask)),
        )
        calls = self.calls.read_text().splitlines() if self.calls.exists() else []
        return done, calls


class UpdateToLatestTest(unittest.TestCase):
    def setUp(self):
        self.rig = Rig(self)

    def deploys(self, calls):
        return [c for c in calls if c.startswith("deploy ")]

    def pi_on(self, pi, tag="v0.1.1130", **latest_fields):
        self.rig = Rig(self)
        self.rig.answer("health", health(pi))
        self.rig.answer("latest", latest(tag, **latest_fields))

    def test_a_newer_latest_is_handed_to_deploy_when_idle_asking_it_to_check_the_pi_again(self):
        self.pi_on("0.1.1076")

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["deploy 0.1.1130 only-if-pi-older=1"], self.deploys(calls))
        self.assertIn("the Pi runs '0.1.1076'; GitHub's Latest is 'v0.1.1130'", done.stdout)
        self.assertIn("Latest 0.1.1130 is newer than the Pi's 0.1.1076", done.stdout)
        self.assertIn("done: deploy-when-idle deployed 0.1.1130", done.stdout)
        self.assertLess(self.rig.recorded_age(), 60, "a deploy is a successful check")

    def test_an_enabled_timer_is_asked_before_the_pi_and_again_just_before_the_hand_off(self):
        self.pi_on("0.1.1076")

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        asked = [i for i, c in enumerate(calls) if c == "systemctl is-enabled totum-update.timer"]
        self.assertEqual(2, len(asked), calls)
        first_curl = next(i for i, c in enumerate(calls) if c.startswith("curl "))
        self.assertLess(asked[0], first_curl, "the first hold check comes before the Pi or GitHub is asked")
        self.assertLess(asked[1], calls.index("deploy 0.1.1130 only-if-pi-older=1"))
        self.assertGreater(asked[1], max(i for i, c in enumerate(calls) if c.startswith("curl ")))
        self.assertIn("totum-update.timer is enabled, so updates are not held (at the start", done.stdout)
        self.assertIn(
            "totum-update.timer is enabled, so updates are not held (just before handing 0.1.1130", done.stdout
        )
        self.assertIn("hold-timer=totum-update.timer", done.stdout)

    def test_a_timer_switched_off_holds_the_update_asks_nothing_else_and_records_nothing(self):
        for answer, code in (("disabled\\n", "1"), ("masked\\n", "1"), ("static\\n", "0"), ("linked\\n", "0")):
            with self.subTest(answer=answer):
                self.pi_on("0.1.1076")
                self.rig.last_ok(HOUR)
                state = answer[:-2]

                done, calls = self.rig.run(FAKE_TIMER=answer, FAKE_TIMER_EXIT=code)

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn(
                    f"the update timer is {state}, so updates are held; nothing deployed "
                    f"(is-enabled totum-update.timer exit {code}, at the start",
                    done.stdout,
                )
                self.assertIn("A hold is not a fault: the unit does not fail and no successful check", done.stdout)
                self.assertEqual([], self.deploys(calls))
                self.assertFalse(any(c.startswith(("curl ", "docker ")) for c in calls), calls)
                self.assertEqual(["systemctl is-enabled totum-update.timer"], [c for c in calls if "systemctl" in c])
                self.assertGreater(self.rig.recorded_age(), HOUR - 60, "a hold records no successful check")
                self.assertFalse(self.rig.down.exists())

    def test_a_long_hold_never_fails_the_unit(self):
        self.pi_on("0.1.1076")
        self.rig.last_ok(30 * HOUR)

        done, calls = self.rig.run(FAKE_TIMER="disabled\\n", FAKE_TIMER_EXIT="1")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("so updates are held; nothing deployed", done.stdout)
        self.assertNotIn("no successful check for", done.stdout)

    def test_a_timer_state_that_cannot_be_read_is_refused_as_a_passing_fault(self):
        refused = "not known whether updates are held; refusing, as a hold must fail safe: nothing was deployed"
        for name, extra, said in (
            ("no answer", {"FAKE_TIMER": "", "FAKE_TIMER_EXIT": "1"}, "systemctl exit 1, stdout ''"),
            ("enabled but failing", {"FAKE_TIMER_EXIT": "1"}, "systemctl exit 1, stdout 'enabled'"),
            (
                "a hang",
                {"FAKE_TIMER_SLEEP": "30", "TOTUM_SYSTEMD_TIMEOUT_SECONDS": "1"},
                "(timed out after 1 s, stdout",
            ),
            ("no systemctl", {"TOTUM_SYSTEMCTL": "{dir}/no-such-systemctl"}, "no-such-systemctl exit 127, stdout ''"),
            (
                "a partial answer, then a hang",
                {"FAKE_TIMER": "disabled\\n", "FAKE_TIMER_THEN_SLEEP": "30", "TOTUM_SYSTEMD_TIMEOUT_SECONDS": "1"},
                "(timed out after 1 s, stdout 'disabled'",
            ),
        ):
            for hours, code in ((1, 0), (7, STALE)):
                with self.subTest(name=name, hours=hours):
                    self.pi_on("0.1.1076")
                    self.rig.last_ok(hours * HOUR)
                    extra = {k: v.replace("{dir}", str(self.rig.dir)) for k, v in extra.items()}

                    done, calls = self.rig.run(limit=20, **extra)

                    self.assertEqual(code, done.returncode, done.stdout + done.stderr)
                    self.assertIn("could not read whether totum-update.timer is enabled (", done.stdout)
                    self.assertIn(said, done.stdout)
                    self.assertIn(refused, done.stdout)
                    self.assertEqual([], self.deploys(calls))
                    self.assertFalse(any(c.startswith(("curl ", "docker ")) for c in calls), calls)
                    self.assertGreater(self.rig.recorded_age(), hours * HOUR - 60, "a refusal is no successful check")

    def test_a_timer_switched_off_after_the_first_check_is_caught_before_the_hand_off(self):
        self.pi_on("0.1.1076")
        self.rig.last_ok(HOUR)

        done, calls = self.rig.run(FAKE_TIMER_LATER="disabled\\n")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("totum-update.timer is enabled, so updates are not held (at the start", done.stdout)
        self.assertIn(
            "the update timer is disabled, so updates are held; nothing deployed (is-enabled totum-update.timer exit "
            "1, just before handing 0.1.1130",
            done.stdout,
        )
        self.assertTrue(any("releases/latest" in c for c in calls), "GitHub was asked between the two checks")
        self.assertEqual(2, calls.count("systemctl is-enabled totum-update.timer"))
        self.assertEqual([], self.deploys(calls))
        self.assertGreater(self.rig.recorded_age(), HOUR - 60)

    def test_the_same_release_deploys_nothing_and_says_up_to_date(self):
        self.pi_on("0.1.1130")

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertIn("up to date: the Pi already runs Latest 0.1.1130", done.stdout)
        self.assertLess(self.rig.recorded_age(), 60)

    def test_a_pi_ahead_of_latest_deploys_nothing(self):
        for pi in ("0.1.1131", "0.2.1", "1.0.0"):
            with self.subTest(pi=pi):
                self.pi_on(pi)

                done, calls = self.rig.run()

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.deploys(calls))
                self.assertIn(f"the Pi is ahead: it runs {pi}, newer than Latest 0.1.1130", done.stdout)
                self.assertLess(self.rig.recorded_age(), 60)

    def test_releases_are_compared_as_numbers_not_as_text(self):
        self.pi_on("0.1.999")
        done, calls = self.rig.run()
        self.assertEqual(["deploy 0.1.1130 only-if-pi-older=1"], self.deploys(calls))

        self.pi_on("0.1.1130", tag="v0.1.999")
        done, calls = self.rig.run()
        self.assertEqual([], self.deploys(calls))
        self.assertIn("the Pi is ahead", done.stdout)

    def test_a_newer_minor_wins_over_a_bigger_last_number(self):
        self.pi_on("0.1.1130", tag="v0.2.1")

        done, calls = self.rig.run()

        self.assertEqual(["deploy 0.2.1 only-if-pi-older=1"], self.deploys(calls))

    def test_latest_must_say_prerelease_false_and_draft_false(self):
        for fields, said in (
            ({"prerelease": True}, "prerelease=true draft=false"),
            ({"draft": True}, "prerelease=false draft=true"),
            ({"leave_out": ("prerelease",)}, "prerelease=unsaid draft=false"),
            ({"leave_out": ("draft",)}, "prerelease=false draft=unsaid"),
            ({"prerelease": '"false"'}, 'prerelease="false" draft=false'),
            ({"draft": '"false"'}, 'prerelease=false draft="false"'),
            ({"prerelease": 0}, "prerelease=0 draft=false"),
        ):
            with self.subTest(said=said):
                self.pi_on("0.1.1076", tag="v0.1.1135", **fields)

                done, calls = self.rig.run()

                self.assertEqual(4, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.deploys(calls))
                self.assertIn(f"says {said}; the Pi follows stable releases only", done.stdout)

    def test_a_network_fault_reaching_github_passes(self):
        for answer, said in (
            ("EXIT 6", "curl exit 6, could not resolve the host"),
            ("EXIT 7", "curl exit 7, could not connect"),
            ("EXIT 28", "curl exit 28, timed out"),
            ("EXIT 35", "curl exit 35"),
            ("EXIT 52", "curl exit 52"),
            ("EXIT 56", "curl exit 56"),
            ("STATUS 429\n{}", "HTTP 429"),
            ("STATUS 503\n<html>unicorn</html>", "HTTP 503"),
        ):
            with self.subTest(said=said):
                self.rig = Rig(self)
                self.rig.last_ok(HOUR)
                self.rig.answer("health", health("0.1.1076"))
                self.rig.answer("latest", answer)

                done, calls = self.rig.run()

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.deploys(calls))
                self.assertIn("cannot read GitHub's Latest release", done.stdout)
                self.assertIn(said, done.stdout)
                self.assertIn("the last successful check was 60 min ago", done.stdout)

    def test_any_other_fault_reaching_github_needs_a_person(self):
        for answer, said in (
            ("STATUS 403\n{}", "HTTP 403"),
            ("STATUS 404\n{\"message\":\"Not Found\"}", "HTTP 404"),
            ("EXIT 60", "curl exit 60"),
        ):
            with self.subTest(said=said):
                self.rig = Rig(self)
                self.rig.last_ok(60)
                self.rig.answer("health", health("0.1.1076"))
                self.rig.answer("latest", answer)

                done, calls = self.rig.run()

                self.assertEqual(4, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.deploys(calls))
                self.assertIn(said, done.stdout)
                self.assertIn("this does not pass by itself", done.stdout)

    def test_no_curl_at_all_needs_a_person(self):
        done, calls = self.rig.run(TOTUM_CURL=str(self.rig.dir / "no-such-curl"))

        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn("curl exit 127", done.stdout)

    def test_garbage_from_github_passes_and_says_why(self):
        self.rig.last_ok(60)
        self.rig.answer("health", health("0.1.1076"))
        self.rig.answer("latest", "<html>rate limited</html>")

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], self.deploys(calls))
        self.assertIn("was not readable JSON (<html>rate limited</html>)", done.stdout)

    def test_a_tag_that_is_not_a_release_number_needs_a_person(self):
        for tag in (
            "",
            "v0.1.01131",
            "v0.1.1234567890",
            "v0.1",
            "v0.1.1130\\n0.1.01131",
            "v0.1.1130\\n",
            "v0.1.1130\\n\\n",
            "v0.1.1130\\r",
            "v0.1.1130\\u0000",
            "v0.1.11\\u000030",
            "\\u0000v0.1.1130",
            "v\\u00000.1.1130",
        ):
            with self.subTest(tag=tag):
                self.pi_on("0.1.1076", tag=tag)

                done, calls = self.rig.run()

                self.assertEqual(4, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.deploys(calls))
                self.assertIn("is not v and a release number", done.stdout)

    def test_health_first_seen_unreachable_passes_without_asking_github_and_starts_its_grace(self):
        for answer in ("EXIT 7", "STATUS 502\nbad gateway"):
            with self.subTest(answer=answer):
                self.rig = Rig(self)
                self.rig.last_ok(60)
                self.rig.answer("health", answer)
                self.rig.answer("latest", latest("v0.1.1130"))

                done, calls = self.rig.run()

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.deploys(calls))
                self.assertIn("cannot read http://127.0.0.1:8772/health", done.stdout)
                self.assertIn("first seen down now: recorded in", done.stdout)
                self.assertIn("unreachable for 0 min of the 30 min allowed", done.stdout)
                self.assertIn("the Pi's release is not known", done.stdout)
                self.assertLess(self.rig.recorded_age(self.rig.down), 60)
                self.assertFalse(any("releases/latest" in c for c in calls))

    def test_health_unreachable_within_its_grace_passes_and_keeps_the_first_time(self):
        self.rig.last_ok(60)
        self.rig.down_since(29 * 60)
        self.rig.answer("health", "EXIT 7")

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("unreachable for 29 min of the 30 min allowed", done.stdout)
        self.assertGreater(self.rig.recorded_age(self.rig.down), 29 * 60 - 5)

    def test_health_unreachable_past_its_grace_fails_even_with_a_recent_good_check(self):
        for answer in ("EXIT 7", "STATUS 502\nbad gateway"):
            with self.subTest(answer=answer):
                self.rig = Rig(self)
                self.rig.last_ok(60)
                self.rig.down_since(31 * 60)
                self.rig.answer("health", answer)

                done, calls = self.rig.run()

                self.assertEqual(DOWN, done.returncode, done.stdout + done.stderr)
                self.assertIn("has been unreachable for 31 min (limit 30 min", done.stdout)
                self.assertIn("which does not pass by itself", done.stdout)
                self.assertEqual([], self.deploys(calls))
                asked = any("releases/latest" in c for c in calls)
                self.assertEqual(answer == "EXIT 7", asked, "an HTTP error is an answer, so the server is not down")

    def test_the_grace_can_be_set(self):
        self.rig.last_ok(60)
        self.rig.down_since(11 * 60)
        self.rig.answer("health", "EXIT 7")

        done, calls = self.rig.run(TOTUM_HEALTH_GRACE_MINUTES="10")

        self.assertEqual(DOWN, done.returncode, done.stdout + done.stderr)

    def test_the_first_answer_from_health_marks_the_down_record_and_records_no_successful_check(self):
        self.pi_on("0.1.1130")
        self.rig.last_ok(HOUR)
        self.rig.down_since(25 * 60)
        first_seen = self.rig.down.read_text().split()[0]

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(f"{first_seen} answered", self.rig.down.read_text().strip(), "the first time is kept")
        self.assertIn("answers again, after being first seen down 25 min ago", done.stdout)
        self.assertIn("stays, marked answered, until it answers on a second run in a row", done.stdout)
        self.assertIn("not recording a successful check", done.stdout)
        self.assertGreater(self.rig.recorded_age(), HOUR - 60, "a run that only just recovered is not a good check")

    def test_a_second_answer_in_a_row_clears_the_down_record_and_records_the_check(self):
        self.pi_on("0.1.1130")
        self.rig.last_ok(HOUR)
        self.rig.down_since(25 * 60)

        first, _ = self.rig.run()
        done, calls = self.rig.run()

        self.assertEqual(0, first.returncode, first.stdout + first.stderr)
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertFalse(self.rig.down.exists())
        self.assertIn("answered on two runs in a row, after being first seen down 25 min ago", done.stdout)
        self.assertLess(self.rig.recorded_age(), 60)

    def test_a_container_that_answers_once_then_falls_over_keeps_its_first_down_time(self):
        self.pi_on("0.1.1130")
        self.rig.last_ok(60)
        self.rig.down_since(31 * 60)

        answered, _ = self.rig.run()
        self.rig.answer("health", "EXIT 7")
        done, calls = self.rig.run(FAKE_CONTAINER_IMAGE="totum-fetch:0.1.1130")

        self.assertEqual(0, answered.returncode, answered.stdout + answered.stderr)
        self.assertEqual(DOWN, done.returncode, done.stdout + done.stderr)
        self.assertIn("answered on the last run but not on this one", done.stdout)
        self.assertIn("has been unreachable for 31 min (limit 30 min", done.stdout)

    def test_a_fall_after_one_answer_within_the_grace_drops_the_mark_and_keeps_the_time(self):
        self.rig.last_ok(60)
        self.rig.down_since(20 * 60, note="answered")
        first_seen = self.rig.down.read_text().split()[0]
        self.rig.answer("health", "EXIT 7")

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(first_seen, self.rig.down.read_text().strip())
        self.assertIn("unreachable for 20 min of the 30 min allowed", done.stdout)

    def test_a_health_answer_that_needs_a_person_drops_the_answered_mark_and_keeps_the_time(self):
        for answer, note in (("STATUS 404\nnot found", "answered"), ("EXIT 60", "answered"), ("STATUS 403\nno", "")):
            with self.subTest(answer=answer, note=note):
                self.pi_on("0.1.1130")
                self.rig.last_ok(60)
                self.rig.down_since(20 * 60, note=note)
                first_seen = self.rig.down.read_text().split()[0]
                self.rig.answer("health", answer)

                done, calls = self.rig.run()

                self.assertEqual(4, done.returncode, done.stdout + done.stderr)
                self.assertEqual(first_seen, self.rig.down.read_text().strip())
                self.assertEqual(bool(note), "removed the answered mark from" in done.stdout, done.stdout)
                self.assertFalse(any("releases/latest" in c for c in calls))

    def test_a_health_answer_without_a_release_drops_the_answered_mark_keeps_the_time_and_asks_github_nothing(self):
        for answer, said in (
            ("<html>nginx</html>", "was not readable JSON (<html>nginx</html>)"),
            ('{"ok":true,"version":', "was not readable JSON ("),
            (health("0.1.912\\u0000"), "the Pi's release '\"0.1.912\\u0000\"' from"),
            (health("dev"), "the Pi's release '\"dev\"' from"),
            ('{"ok":true}', "the Pi's release '' from"),
        ):
            with self.subTest(answer=answer):
                self.rig = Rig(self)
                self.rig.answer("latest", "EXIT 7")
                self.rig.last_ok(60)
                self.rig.down_since(20 * 60, note="answered")
                first_seen = self.rig.down.read_text().split()[0]
                self.rig.answer("health", answer)

                done, calls = self.rig.run()

                self.assertEqual(4, done.returncode, done.stdout + done.stderr)
                self.assertEqual(first_seen, self.rig.down.read_text().strip(), "the time is kept, the mark is not")
                self.assertIn(said, done.stdout)
                self.assertIn("removed the answered mark from", done.stdout)
                self.assertIn("GitHub was not asked", done.stdout)
                self.assertFalse(any("releases/latest" in c for c in calls))
                self.assertEqual([], self.deploys(calls))

                self.rig.answer("health", health("0.1.1130"))
                self.rig.answer("latest", latest("v0.1.1130"))
                first, _ = self.rig.run()

                self.assertEqual(0, first.returncode, first.stdout + first.stderr)
                self.assertEqual(f"{first_seen} answered", self.rig.down.read_text().strip())
                self.assertIn("answers again, after being first seen down", first.stdout)

                second, _ = self.rig.run()

                self.assertEqual(0, second.returncode, second.stdout + second.stderr)
                self.assertIn("answered on two runs in a row", second.stdout)
                self.assertFalse(self.rig.down.exists())

    def test_an_answered_mark_on_a_time_that_is_not_digits_is_left_alone(self):
        for record in ("abc answered", "12ab answered", " answered", "-5 answered"):
            with self.subTest(record=record):
                self.pi_on("0.1.1130")
                self.rig.last_ok(60)
                self.rig.down.write_text(record + "\n")
                self.rig.answer("health", "STATUS 404\nnot found")

                done, calls = self.rig.run()

                self.assertEqual(4, done.returncode, done.stdout + done.stderr)
                self.assertEqual(record, self.rig.down.read_text().rstrip("\n"))
                self.assertNotIn("removed the answered mark from", done.stdout)

    @unittest.skipIf(os.geteuid() == 0, "root can write a read-only folder")
    def test_a_down_record_that_cannot_be_marked_or_cleared_fails_the_run(self):
        for note, said in (("", "could not write"), ("answered", "could not clear")):
            with self.subTest(note=note):
                self.pi_on("0.1.1130")
                folder = self.rig.dir / "read-only"
                folder.mkdir()
                down = folder / "down"
                down.write_text("%d%s\n" % (time.time() - 60, " " + note if note else ""))
                folder.chmod(0o555)
                try:
                    done, calls = self.rig.run(TOTUM_HEALTH_DOWN_STATE=str(down))
                finally:
                    folder.chmod(0o755)

                self.assertEqual(UNWRITABLE, done.returncode, done.stdout + done.stderr)
                self.assertIn(f"{said} {down}", done.stdout)
                self.assertTrue(down.exists())
                self.assertFalse(self.rig.state.exists(), "nothing is recorded as a good check")

    def test_a_dead_container_after_a_failed_build_is_replaced_by_latest_after_the_grace(self):
        self.pi_on("0.1.1076")
        self.rig.last_ok(60)
        done, calls = self.rig.run(FAKE_DEPLOY_EXIT="8")
        self.assertEqual(8, done.returncode, done.stdout + done.stderr)

        self.rig.answer("health", "EXIT 7")
        done, calls = self.rig.run()
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)

        self.rig.down_since(30 * 60)
        done, calls = self.rig.run(FAKE_DEPLOY_EXIT="8")
        self.assertEqual(8, done.returncode, done.stdout + done.stderr)
        self.assertEqual("server-down=1", calls[-2] if "show" in calls[-1] else calls[-1])

    def test_health_answering_from_something_else_needs_a_person(self):
        for answer, said in (("STATUS 404\nnot found", "HTTP 404"), ("<html>nginx</html>", "not readable JSON")):
            with self.subTest(said=said):
                self.rig = Rig(self)
                self.rig.answer("health", answer)
                self.rig.answer("latest", latest("v0.1.1130"))

                done, calls = self.rig.run()

                self.assertEqual(4, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.deploys(calls))
                self.assertIn(said, done.stdout)

    def test_a_debug_versionless_or_odd_pi_release_needs_a_person(self):
        for answer in (
            health("0.1.0-dev"),
            '{"ok":true}',
            health("0.1.01076"),
            health("0.1.1076\\n0.1.01076"),
            health("0.1.1076\\n"),
            health("0.1.1076\\r"),
            health("0.1.1076\\u0000"),
            health("0.1.10\\u000076"),
            health("\\u00000.1.1076"),
            '{"ok":true,"version":1076}',
        ):
            with self.subTest(answer=answer):
                self.rig = Rig(self)
                self.rig.answer("latest", latest("v0.1.1130"))
                self.rig.answer("health", answer)

                done, calls = self.rig.run()

                self.assertEqual(4, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], self.deploys(calls))
                self.assertIn("is not a release number", done.stdout)

    def test_what_deploy_when_idle_answers_is_said_mapped_and_recorded(self):
        for code, exit_code, said, records in (
            ("0", 0, "done: deploy-when-idle deployed 0.1.1130", True),
            ("3", 0, "busy, counted as a good check: the Pi answered", True),
            ("5", 0, "found the Pi no longer older than 0.1.1130", True),
            ("6", 0, "could not read the Pi's release before the pull", False),
            ("9", 0, "could not fetch or pull (a network blip passes", False),
            (str(HELD), 0, "another deploy holds the deploy lock", False),
            ("16", 0, "deploy-when-idle found updates held (the update timer switched off while it waited)", False),
            ("17", 0, "deploy-when-idle could not read whether updates are held, so it refused", False),
            ("11", 11, "deployed but not healthy", False),
            ("18", 18, "went back and the release before it answers again", False),
            ("19", 19, "going back failed too, so totum-fetch is down", False),
            ("20", 20, "deploy-when-idle exited 20", False),
            ("4", 4, "deploy-when-idle exited 4", False),
            ("7", 7, "deploy-when-idle exited 7", False),
            ("8", 8, "deploy-when-idle exited 8", False),
            ("1", 1, "deploy-when-idle exited 1", False),
        ):
            with self.subTest(code=code):
                self.pi_on("0.1.1076")
                self.rig.last_ok(HOUR)

                done, calls = self.rig.run(FAKE_DEPLOY_EXIT=code)

                self.assertEqual(exit_code, done.returncode, done.stdout + done.stderr)
                self.assertIn(said, done.stdout)
                if records:
                    self.assertLess(self.rig.recorded_age(), 60, "a successful check is recorded")
                else:
                    self.assertGreater(self.rig.recorded_age(), HOUR - 60, "the record is left as it was")

    def test_passing_faults_for_six_hours_fail_the_unit(self):
        for setup in ("github", "github garbage", "health", "deploy 6", "deploy 9", "deploy 17", "lock"):
            with self.subTest(setup=setup):
                self.pi_on("0.1.1076")
                self.rig.last_ok(6 * HOUR + 60)
                extra = {}
                if setup == "github":
                    self.rig.answer("latest", "EXIT 7")
                elif setup == "github garbage":
                    self.rig.answer("latest", "<html>rate limited</html>")
                elif setup == "health":
                    self.rig.answer("health", "EXIT 7")
                elif setup == "lock":
                    extra["FAKE_DEPLOY_EXIT"] = str(HELD)
                else:
                    extra["FAKE_DEPLOY_EXIT"] = setup.split()[1]

                done, calls = self.rig.run(**extra)

                self.assertEqual(STALE, done.returncode, done.stdout + done.stderr)
                self.assertIn("no successful check for 6 h 1 min (limit 6 h", done.stdout)

    def test_passing_faults_for_exactly_six_hours_fail_the_unit(self):
        self.pi_on("0.1.1076")
        self.rig.answer("latest", "EXIT 7")
        self.rig.last_ok(6 * HOUR + 20)

        done, calls = self.rig.run()

        self.assertEqual(STALE, done.returncode, done.stdout + done.stderr)
        self.assertIn("no successful check for 6 h 0 min (limit 6 h", done.stdout)

    def test_passing_faults_just_under_six_hours_still_pass(self):
        for setup in ("github", "deploy 9"):
            with self.subTest(setup=setup):
                self.pi_on("0.1.1076")
                self.rig.last_ok(6 * HOUR - 120)
                extra = {}
                if setup == "github":
                    self.rig.answer("latest", "EXIT 7")
                else:
                    extra["FAKE_DEPLOY_EXIT"] = "9"

                done, calls = self.rig.run(**extra)

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn("the last successful check was 358 min ago (failing after 6 h", done.stdout)

    def test_a_pi_busy_for_more_than_six_hours_is_not_a_fault(self):
        self.pi_on("0.1.1076")
        self.rig.last_ok(8 * HOUR)

        done, calls = self.rig.run(FAKE_DEPLOY_EXIT="3")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("busy, counted as a good check: the Pi answered", done.stdout)
        self.assertIn("first seen busy with 0.1.1130 waiting", done.stdout)
        self.assertLess(self.rig.recorded_age(), 60)
        self.assertLess(self.rig.recorded_age(self.rig.busy), 60)

    def test_busy_on_every_run_keeps_the_first_busy_time(self):
        self.pi_on("0.1.1076")
        self.rig.busy_since(47 * HOUR)

        done, calls = self.rig.run(FAKE_DEPLOY_EXIT="3")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("(busy for 2820 min of the 48 h allowed)", done.stdout)
        self.assertGreater(self.rig.recorded_age(self.rig.busy), 47 * HOUR - 60)

    def test_busy_for_two_days_with_no_deploy_needs_a_person(self):
        for hours, limit in ((48, None), (2, "1")):
            with self.subTest(hours=hours, limit=limit):
                self.pi_on("0.1.1076")
                self.rig.last_ok(60)
                self.rig.busy_since(hours * HOUR + 20)
                extra = {"TOTUM_BUSY_LIMIT_HOURS": limit} if limit else {}

                done, calls = self.rig.run(FAKE_DEPLOY_EXIT="3", **extra)

                self.assertEqual(BUSY_TOO_LONG, done.returncode, done.stdout + done.stderr)
                self.assertIn(f"busy on every run for {hours} h 0 min with no deploy (limit {limit or 48} h", done.stdout)
                self.assertIn("the serving pattern may be matching lines it should not", done.stdout)
                self.assertGreater(self.rig.recorded_age(), 30, "a fault is not recorded as a good check")

    def test_any_other_good_check_clears_the_busy_record(self):
        for pi, code in (("0.1.1130", "0"), ("0.1.1131", "0"), ("0.1.1076", "0"), ("0.1.1076", "5")):
            with self.subTest(pi=pi, code=code):
                self.pi_on(pi)
                self.rig.busy_since(40 * HOUR)

                done, calls = self.rig.run(FAKE_DEPLOY_EXIT=code)

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertFalse(self.rig.busy.exists())
                self.assertIn("the Pi is no longer held back by being in use", done.stdout)

    def test_a_passing_fault_leaves_the_busy_record_alone(self):
        self.pi_on("0.1.1076")
        self.rig.last_ok(60)
        self.rig.busy_since(40 * HOUR)

        done, calls = self.rig.run(FAKE_DEPLOY_EXIT=str(HELD))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertGreater(self.rig.recorded_age(self.rig.busy), 40 * HOUR - 60)

    def test_a_record_that_cannot_be_written_fails_the_run(self):
        for setup in ("up to date", "first passing fault", "health first seen down"):
            with self.subTest(setup=setup):
                self.pi_on("0.1.1130" if setup == "up to date" else "0.1.1076")
                if setup == "first passing fault":
                    self.rig.answer("latest", "EXIT 7")
                if setup == "health first seen down":
                    self.rig.answer("health", "EXIT 7")
                missing = self.rig.dir / "no-such-folder"

                done, calls = self.rig.run(TOTUM_UPDATE_STATE=str(missing / "last-ok"))

                self.assertEqual(UNWRITABLE, done.returncode, done.stdout + done.stderr)
                self.assertIn(f"could not write {missing}/", done.stdout)
                self.assertIn("a fault that lasts would pass for ever", done.stdout)

    def test_a_record_that_does_not_hold_what_was_written_fails_the_run(self):
        self.pi_on("0.1.1130")
        folder = self.rig.dir / "a-folder-not-a-file"
        folder.mkdir()

        done, calls = self.rig.run(TOTUM_UPDATE_STATE=str(folder))

        self.assertEqual(UNWRITABLE, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"could not write {folder} (or it did not hold", done.stdout)
        self.assertEqual([], list(folder.iterdir()), "nothing was moved into the folder")
        self.assertEqual([], list(folder.parent.glob(folder.name + ".*")), "no temporary file is left beside it")

    def test_a_record_that_cannot_be_moved_into_place_fails_the_run_and_leaves_no_temporary_file(self):
        self.pi_on("0.1.1130")
        tools = self.rig.dir / "mv-fails"
        tools.mkdir()
        mv = tools / "mv"
        mv.write_text(f'#!/bin/sh\necho "mv $@" >> "{self.rig.calls}"\nexit 1\n')
        mv.chmod(0o755)

        done, calls = self.rig.run(PATH=f"{tools}{os.pathsep}{os.environ['PATH']}")

        self.assertEqual(UNWRITABLE, done.returncode, done.stdout + done.stderr)
        self.assertTrue(any(c.startswith("mv -f ") for c in calls), "the fake mv was used")
        self.assertIn(f"could not write {self.rig.state} (or it did not hold", done.stdout)
        self.assertEqual([], list(self.rig.state.parent.glob(self.rig.state.name + ".*")))

    def test_a_record_that_is_not_digits_is_reset_with_a_clear_message(self):
        for record in ("abc", "12ab", "", "1700000000 something", "-5"):
            with self.subTest(record=record):
                self.pi_on("0.1.1076")
                self.rig.answer("latest", "EXIT 7")
                self.rig.state.write_text(record + "\n")

                done, calls = self.rig.run()

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn(f"holds '{record}'", done.stdout)
                self.assertIn("resetting it to now", done.stdout)
                self.assertNotIn("no record of a successful check", done.stdout)
                self.assertLess(abs(self.rig.recorded_age()), 60)

    def test_a_numeric_setting_that_is_not_a_whole_number_stops_before_anything(self):
        for name in (
            "TOTUM_STALE_HOURS",
            "TOTUM_HEALTH_GRACE_MINUTES",
            "TOTUM_BUSY_LIMIT_HOURS",
            "TOTUM_UNSYNCED_LIMIT_HOURS",
            "TOTUM_DOCKER_TIMEOUT_SECONDS",
            "TOTUM_SYSTEMD_TIMEOUT_SECONDS",
            "TOTUM_KILL_AFTER_SECONDS",
        ):
            for value in ("ten", "07", "-1", "1.5", "1234567890"):
                with self.subTest(name=name, value=value):
                    self.pi_on("0.1.1076")

                    done, calls = self.rig.run(**{name: value})

                    self.assertEqual(BAD_SETTING, done.returncode, done.stdout + done.stderr)
                    self.assertIn(f"{name} is '{value}', not a whole number", done.stdout)
                    self.assertEqual([], calls)
                    self.assertNotIn("Illegal number", done.stderr)

    def test_a_clock_not_yet_synced_judges_and_records_nothing(self):
        for answer in ("no", "", "maybe"):
            with self.subTest(answer=answer):
                self.pi_on("0.1.1076")
                self.rig.answer("health", "EXIT 7")
                self.rig.answer("latest", "EXIT 6")
                self.rig.last_ok(7 * HOUR)

                done, calls = self.rig.run(FAKE_NTP=answer)

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn(
                    f"the clock is not synced yet (NTPSynchronized={answer}); nothing judged or recorded", done.stdout
                )
                self.assertIn("timedatectl show -p NTPSynchronized --value", calls)
                self.assertFalse(any(c.startswith("curl ") for c in calls), calls)
                self.assertGreater(self.rig.recorded_age(), 7 * HOUR - 60)
                self.assertFalse(self.rig.down.exists())
                self.assertFalse(self.rig.busy.exists())

    def test_a_clock_that_cannot_be_checked_is_said_and_the_run_goes_on(self):
        for setup in ("fails", "missing"):
            with self.subTest(setup=setup):
                self.pi_on("0.1.1130")
                if setup == "fails":
                    extra = {"FAKE_NTP_EXIT": "1"}
                else:
                    extra = {"TOTUM_TIMEDATECTL": str(self.rig.dir / "no-such-timedatectl")}
                self.rig.unsynced.write_text("60\n")

                done, calls = self.rig.run(**extra)

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn("could not check whether the clock is synced", done.stdout)
                self.assertIn(f"the unsynced count in {self.rig.unsynced} is left as it was", done.stdout)
                self.assertEqual("60", self.rig.unsynced.read_text().strip())
                self.assertIn("up to date", done.stdout)
                self.assertLess(self.rig.recorded_age(), 60)

    def test_time_powered_off_does_not_count_towards_the_six_hours(self):
        for setup in ("health down", "dns down"):
            with self.subTest(setup=setup):
                self.pi_on("0.1.1076")
                self.rig.last_ok(8 * HOUR)
                self.rig.up_for(5 * 60)
                if setup == "health down":
                    self.rig.answer("health", "EXIT 7")
                else:
                    self.rig.answer("latest", "EXIT 6")

                done, calls = self.rig.run()

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn("booted 5 min ago", done.stdout)
                self.assertIn("min before this boot; counting its age from the boot instead (5 min ago)", done.stdout)
                self.assertIn("the last successful check was 5 min ago", done.stdout)

    def test_the_health_grace_and_the_busy_limit_start_no_earlier_than_boot(self):
        self.pi_on("0.1.1076")
        self.rig.last_ok(60)
        self.rig.down_since(31 * 60)
        self.rig.up_for(5 * 60)
        self.rig.answer("health", "EXIT 7")

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("unreachable for 5 min of the 30 min allowed", done.stdout)

        self.pi_on("0.1.1076")
        self.rig.busy_since(49 * HOUR)
        self.rig.up_for(5 * 60)

        done, calls = self.rig.run(FAKE_DEPLOY_EXIT="3")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("(busy for 5 min of the 48 h allowed)", done.stdout)

    def test_a_record_from_this_boot_is_aged_as_it_says(self):
        self.pi_on("0.1.1076")
        self.rig.answer("latest", "EXIT 6")
        self.rig.last_ok(6 * HOUR + 60)
        self.rig.up_for(7 * HOUR)

        done, calls = self.rig.run()

        self.assertEqual(STALE, done.returncode, done.stdout + done.stderr)
        self.assertNotIn("before this boot", done.stdout)

    def test_an_unreadable_uptime_is_said_and_ages_are_not_limited(self):
        for content in (None, "", "soon"):
            with self.subTest(content=content):
                self.pi_on("0.1.1076")
                self.rig.answer("latest", "EXIT 6")
                self.rig.last_ok(6 * HOUR + 60)
                missing = self.rig.dir / "no-such-uptime"
                if content is not None:
                    self.rig.uptime.write_text(content)

                done, calls = self.rig.run(**({"TOTUM_UPTIME_FILE": str(missing)} if content is None else {}))

                self.assertEqual(STALE, done.returncode, done.stdout + done.stderr)
                self.assertIn("could not read the time since boot", done.stdout)

    def test_every_run_logs_the_containers_restart_count_and_never_fails_on_it(self):
        for extra, said in (
            ({"FAKE_RESTARTS": "3"}, "totum-fetch restart-count=3"),
            ({"FAKE_INSPECT_EXIT": "1"}, "could not read totum-fetch's restart count (exit 1: Error: No such object"),
            ({"FAKE_RESTARTS": "7", "health": "EXIT 7"}, "totum-fetch restart-count=7"),
        ):
            with self.subTest(extra=extra):
                self.pi_on("0.1.1130")
                extra = dict(extra)
                if "health" in extra:
                    self.rig.answer("health", extra.pop("health"))

                done, calls = self.rig.run(**extra)

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn(said, done.stdout)
                self.assertIn("docker inspect -f {{.RestartCount}} totum-fetch", calls)
                self.assertFalse(any(c.startswith("TOTUM_VERSION=") for c in calls), "inspect builds nothing")
                health_read = next(i for i, c in enumerate(calls) if "8772/health" in c)
                self.assertLess(health_read, calls.index("docker inspect -f {{.RestartCount}} totum-fetch"))

    def test_a_docker_inspect_that_hangs_times_out_and_the_health_judgement_goes_on(self):
        self.pi_on("0.1.1130")
        started = time.monotonic()

        done, calls = self.rig.run(limit=20, FAKE_INSPECT_SLEEP="30", TOTUM_DOCKER_TIMEOUT_SECONDS="1")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertLess(time.monotonic() - started, 15)
        self.assertIn("totum-fetch restart count unreadable (timed out after 1 s", done.stdout)
        self.assertIn("up to date", done.stdout)
        self.assertLess(self.rig.recorded_age(), 60)

    def test_a_clock_that_never_syncs_fails_after_six_hours_of_uptime_and_a_sync_clears_it(self):
        self.pi_on("0.1.1130")
        self.rig.unsynced.write_text("60\n")
        self.rig.up_for(5 * HOUR)

        done, calls = self.rig.run(FAKE_NTP="no")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("unsynced for 299 min of uptime, of the 6 h allowed", done.stdout)
        self.assertFalse(any(c.startswith("curl ") for c in calls), calls)

        self.rig.up_for(7 * HOUR)
        done, calls = self.rig.run(FAKE_NTP="no")

        self.assertEqual(UNSYNCED, done.returncode, done.stdout + done.stderr)
        self.assertIn("the clock has not synced for 6 h 59 min (NTPSynchronized=no", done.stdout)
        self.assertIn("nothing can be judged", done.stdout)
        self.assertFalse(any(c.startswith("curl ") for c in calls), calls)
        self.assertEqual("60", self.rig.unsynced.read_text().strip())

        self.rig.up_for(7 * HOUR + 60)
        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"cleared {self.rig.unsynced}: the clock is synced", done.stdout)
        self.assertFalse(self.rig.unsynced.exists())
        self.assertIn("up to date", done.stdout)

    def test_the_unsynced_limit_can_be_set(self):
        self.pi_on("0.1.1130")
        self.rig.unsynced.write_text("0\n")
        self.rig.up_for(HOUR)

        done, calls = self.rig.run(FAKE_NTP="no", TOTUM_UNSYNCED_LIMIT_HOURS="1")

        self.assertEqual(UNSYNCED, done.returncode, done.stdout + done.stderr)
        self.assertIn("limit 1 h", done.stdout)

    def test_the_first_unsynced_run_records_the_uptime_and_counts_from_it(self):
        self.pi_on("0.1.1130")
        self.rig.up_for(7 * HOUR)

        done, calls = self.rig.run(FAKE_NTP="no")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(
            f"first seen unsynced now, at {7 * HOUR} s of uptime: recorded in {self.rig.unsynced}", done.stdout
        )
        self.assertEqual(str(7 * HOUR), self.rig.unsynced.read_text().strip())

    def test_an_unsynced_record_from_an_earlier_boot_or_unreadable_starts_again(self):
        for content, said in (
            (f"{7 * HOUR}\n", "so it is from an earlier boot; starting again from now"),
            ("soon\n", "which is not seconds of uptime; starting again from now"),
            ("", "which is not seconds of uptime; starting again from now"),
        ):
            with self.subTest(content=content):
                self.pi_on("0.1.1130")
                self.rig.unsynced.write_text(content)
                self.rig.up_for(300)

                done, calls = self.rig.run(FAKE_NTP="no")

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn(said, done.stdout)
                self.assertEqual("300", self.rig.unsynced.read_text().strip())

    def test_an_unsynced_clock_with_no_readable_uptime_cannot_be_counted_and_passes(self):
        self.pi_on("0.1.1130")
        self.rig.uptime.write_text("soon")

        done, calls = self.rig.run(FAKE_NTP="no")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("how long it has been unsynced cannot be counted", done.stdout)
        self.assertFalse(self.rig.unsynced.exists())

    def test_timedatectl_stderr_is_logged_on_its_own_and_not_read_as_the_answer(self):
        self.pi_on("0.1.1130")

        done, calls = self.rig.run(FAKE_NTP_STDERR="Warning: some notice")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("wrote to stderr: Warning: some notice", done.stdout)
        self.assertIn("up to date", done.stdout)
        self.assertNotIn("not synced", done.stdout)

    def test_the_unsynced_record_lives_in_the_runtime_folder_or_beside_the_last_ok_record(self):
        run_dir = self.rig.dir / "run"
        run_dir.mkdir()
        for runtime, expected in (
            (str(run_dir), run_dir / "totum-update-unsynced-since"),
            (str(self.rig.dir / "no-such-run"), self.rig.dir / "totum-update-unsynced-since"),
        ):
            with self.subTest(runtime=runtime):
                done, calls = self.rig.run(
                    TOTUM_UNSYNCED_STATE=None, XDG_RUNTIME_DIR=runtime, TOTUM_CURL=str(self.rig.dir / "no-such-curl")
                )

                self.assertIn(f"unsynced-since={expected} unsynced-limit=6h", done.stdout)

    def test_with_no_runtime_dir_set_it_uses_run_user_uid_only_when_writable(self):
        base = self.rig.dir / "run-user"
        mine = base / str(os.getuid())
        cases = [("writable", mine / "totum-update-unsynced-since"), ("missing", None)]
        if os.getuid() != 0:
            cases.append(("read-only", None))
        for state, expected in cases:
            with self.subTest(state=state):
                if state == "writable":
                    mine.mkdir(parents=True)
                elif state == "read-only":
                    mine.mkdir(parents=True, exist_ok=True)
                    mine.chmod(0o555)
                elif mine.exists():
                    mine.chmod(0o755)
                    mine.rmdir()

                done, calls = self.rig.run(
                    TOTUM_UNSYNCED_STATE=None,
                    XDG_RUNTIME_DIR=None,
                    TOTUM_RUNTIME_BASE=str(base),
                    TOTUM_CURL=str(self.rig.dir / "no-such-curl"),
                )

                where = expected or self.rig.dir / "totum-update-unsynced-since"
                self.assertIn(f"unsynced-since={where} unsynced-limit=6h", done.stdout)
        if mine.exists():
            mine.chmod(0o755)

    def test_a_docker_that_leaves_a_child_holding_its_output_does_not_hold_the_run(self):
        self.pi_on("0.1.1130")
        started = time.monotonic()

        done, calls = self.rig.run(limit=30, FAKE_INSPECT_FORK="6", TOTUM_DOCKER_TIMEOUT_SECONDS="1")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertLess(time.monotonic() - started, 5)
        self.assertIn("totum-fetch restart count unreadable (timed out after 1 s;", done.stdout)
        self.assertIn("up to date", done.stdout)

    def test_a_docker_that_ignores_term_is_killed_once_its_grace_is_over(self):
        self.pi_on("0.1.1130")
        started = time.monotonic()

        done, calls = self.rig.run(
            limit=20,
            FAKE_INSPECT_IGNORE_TERM="30",
            TOTUM_DOCKER_TIMEOUT_SECONDS="1",
            TOTUM_KILL_AFTER_SECONDS="1",
        )

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertLess(time.monotonic() - started, 5)
        self.assertIn("timed out after 1 s, and killed 1 s later because it ignored TERM", done.stdout)
        self.assertIn("up to date", done.stdout)

    def test_temporary_files_come_from_mktemp_else_the_record_folder(self):
        self.pi_on("0.1.1130")
        self.rig.fake("mktemp-fails", f'echo "mktemp $@" >> "{self.rig.calls}"\nexit 1\n')

        done, calls = self.rig.run(
            TOTUM_MKTEMP=str(self.rig.dir / "mktemp-fails"), FAKE_NTP_STDERR="Warning: a notice", FAKE_RESTARTS="4"
        )

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(5, calls.count("mktemp "), calls)
        self.assertIn("wrote to stderr: Warning: a notice", done.stdout)
        self.assertIn("totum-fetch restart-count=4", done.stdout)
        self.assertEqual([], sorted(p.name for p in self.rig.dir.glob(".totum-update-*")))

    def test_with_no_temporary_file_at_all_the_hold_cannot_be_read_so_nothing_else_is_asked_or_deployed(self):
        self.pi_on("0.1.1076")
        self.rig.last_ok(HOUR)
        self.rig.fake("mktemp-fails", "exit 1\n")

        done, calls = self.rig.run(
            TOTUM_MKTEMP=str(self.rig.dir / "mktemp-fails"),
            TOTUM_UNSYNCED_STATE=str(self.rig.dir / "no-such-folder" / "unsynced"),
        )

        here = self.rig.dir
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"{here}/timedatectl not asked: could not make a temporary file for its answer", done.stdout)
        self.assertIn(f"{here}/systemctl not asked: could not make a temporary file for its answer", done.stdout)
        self.assertIn("could not read whether totum-update.timer is enabled (not asked, as there was no", done.stdout)
        self.assertIn("refusing, as a hold must fail safe: nothing was deployed", done.stdout)
        self.assertEqual([], calls)
        self.assertGreater(self.rig.recorded_age(), HOUR - 60, "refused, so no successful check is recorded")

    def test_with_no_temporary_file_for_the_second_hold_check_nothing_is_handed_to_deploy(self):
        self.pi_on("0.1.1076")
        self.rig.last_ok(HOUR)
        self.rig.fake(
            "mktemp-four",
            f'n=$(cat "{self.rig.dir}/mktemp.n" 2>/dev/null || echo 0)\n'
            f'echo $((n + 1)) > "{self.rig.dir}/mktemp.n"\n'
            '[ "$n" -ge 4 ] && exit 1\n'
            f'f="{self.rig.dir}/scratch-$n"; : > "$f"; echo "$f"\n',
        )

        done, calls = self.rig.run(
            TOTUM_MKTEMP=str(self.rig.dir / "mktemp-four"),
            TOTUM_UNSYNCED_STATE=str(self.rig.dir / "no-such-folder" / "unsynced"),
        )

        here = self.rig.dir
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("timedatectl show -p NTPSynchronized --value", calls)
        self.assertIn("totum-update.timer is enabled, so updates are not held (at the start", done.stdout)
        self.assertIn("restart count not read", done.stdout)
        self.assertIn(f"{here}/systemctl not asked: could not make a temporary file for its answer", done.stdout)
        self.assertIn(
            "(not asked, as there was no temporary file for its answer, stdout '', just before handing", done.stdout
        )
        self.assertEqual(["systemctl is-enabled totum-update.timer"], [c for c in calls if c.startswith("systemctl ")])
        self.assertEqual([], self.deploys(calls))
        self.assertGreater(self.rig.recorded_age(), HOUR - 60, "refused, so no successful check is recorded")
        self.assertEqual([], sorted(p.name for p in here.glob("scratch-*")))

    def test_a_second_temporary_file_that_cannot_be_made_asks_nothing_and_leaves_no_file_behind(self):
        self.pi_on("0.1.1130")
        self.rig.fake(
            "mktemp-all-but-the-second",
            f'n=$(cat "{self.rig.dir}/mktemp.n" 2>/dev/null || echo 0)\n'
            f'echo $((n + 1)) > "{self.rig.dir}/mktemp.n"\n'
            '[ "$n" -eq 1 ] && exit 1\n'
            f'f="{self.rig.dir}/scratch-$n"; : > "$f"; echo "$f"\n',
        )

        done, calls = self.rig.run(
            TOTUM_MKTEMP=str(self.rig.dir / "mktemp-all-but-the-second"),
            TOTUM_UNSYNCED_STATE=str(self.rig.dir / "no-such-folder" / "unsynced"),
        )

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("timedatectl not asked: could not make a temporary file for its stderr", done.stdout)
        self.assertFalse(any(c.startswith("timedatectl ") for c in calls), calls)
        self.assertFalse((self.rig.dir / "scratch-0").exists())
        self.assertEqual([], sorted(p.name for p in self.rig.dir.glob("scratch-*")))
        self.assertIn("up to date", done.stdout)

    def test_the_unsynced_limit_and_the_docker_timeout_must_be_at_least_one(self):
        for name in (
            "TOTUM_UNSYNCED_LIMIT_HOURS",
            "TOTUM_DOCKER_TIMEOUT_SECONDS",
            "TOTUM_SYSTEMD_TIMEOUT_SECONDS",
            "TOTUM_KILL_AFTER_SECONDS",
        ):
            with self.subTest(name=name):
                done, calls = self.rig.run(**{name: "0"})

                self.assertEqual(BAD_SETTING, done.returncode, done.stdout + done.stderr)
                self.assertIn(f"{name} is 0, below its least useful value of 1", done.stdout)
                self.assertEqual([], calls)

    def test_a_timedatectl_that_hangs_is_timed_out_and_counts_as_one_that_failed(self):
        for extra, said in (
            ({"FAKE_NTP_SLEEP": "30"}, "could not check whether the clock is synced (timed out after 1 s, stdout"),
            (
                {"FAKE_NTP_IGNORE_TERM": "30"},
                "could not check whether the clock is synced (timed out after 1 s, and killed 1 s later because it "
                "ignored TERM, stdout",
            ),
        ):
            with self.subTest(extra=extra):
                self.pi_on("0.1.1130")
                self.rig.unsynced.write_text("60\n")
                started = time.monotonic()

                done, calls = self.rig.run(
                    limit=20, TOTUM_SYSTEMD_TIMEOUT_SECONDS="1", TOTUM_KILL_AFTER_SECONDS="1", **extra
                )

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertLess(time.monotonic() - started, 5)
                self.assertIn(said, done.stdout)
                self.assertIn(f"the unsynced count in {self.rig.unsynced} is left as it was", done.stdout)
                self.assertEqual("60", self.rig.unsynced.read_text().strip())
                self.assertIn("up to date", done.stdout)

    def test_timedatectl_systemctl_and_docker_inspect_each_run_under_timeout_with_their_own_limit(self):
        self.pi_on("0.1.1076")
        self.rig.fake("timeout", f'echo "timeout $@" >> "{self.rig.calls}"\nexec timeout "$@"\n')

        done, calls = self.rig.run(TOTUM_TIMEOUT=str(self.rig.dir / "timeout"))

        here = self.rig.dir
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("docker-timeout=20s systemd-timeout=10s kill-after=5s", done.stdout)
        self.assertEqual(
            [
                f"timeout -k 5 10 {here}/timedatectl show -p NTPSynchronized --value",
                f"timeout -k 5 10 {here}/systemctl is-enabled totum-update.timer",
                f"timeout -k 5 20 {here}/docker inspect -f {{{{.RestartCount}}}} totum-fetch",
                f"timeout -k 5 10 {here}/systemctl is-enabled totum-update.timer",
                f"timeout -k 5 10 {here}/systemctl show totum-tv-arp.service totum-update.service totum-update.timer "
                "-p NeedDaemonReload --value",
            ],
            [c for c in calls if c.startswith("timeout ")],
        )

    def test_after_a_deploy_it_says_when_the_unit_files_need_a_daemon_reload_and_never_runs_it(self):
        changed = "the unit files changed; run sudo systemctl daemon-reload (NeedDaemonReload=yes for:"
        unasked = "could not ask systemd whether the unit files in {dir}/units changed ("
        unread = "could not read systemd's answer about the unit files in {dir}/units ("
        same = "the unit files are as systemd loaded them (NeedDaemonReload, asked about:"
        for deploy, extra, said, code in (
            ("0", {"FAKE_RELOAD": "yes\\n\\nno\\n\\nno"}, changed + " totum-tv-arp.service;", 0),
            ("0", {"FAKE_RELOAD": "no\\n\\nno\\n\\nyes"}, changed + " totum-update.timer;", 0),
            ("11", {"FAKE_RELOAD": "no\\n\\nyes\\n\\nno"}, changed + " totum-update.service;", 11),
            ("0", {}, same + " totum-tv-arp.service=no totum-update.service=no totum-update.timer=no)", 0),
            ("0", {"FAKE_RELOAD": "yesterday\\n\\nno\\n\\nyes-ish"}, same + " totum-tv-arp.service=yesterday", 0),
            ("0", {"FAKE_RELOAD": "no\\n\\nyes"}, unread + "2 value(s) for 3 unit(s)", 0),
            ("0", {"FAKE_RELOAD": ""}, unread + "0 value(s) for 3 unit(s)", 0),
            ("0", {"FAKE_SYSTEMCTL_EXIT": "1"}, unasked + "{dir}/systemctl exit 1", 0),
            (
                "0",
                {"TOTUM_SYSTEMCTL": "{dir}/systemctl-with-no-show"},
                unasked + "{dir}/systemctl-with-no-show exit 127",
                0,
            ),
            (
                "0",
                {"FAKE_SYSTEMCTL_SLEEP": "30", "TOTUM_SYSTEMD_TIMEOUT_SECONDS": "1"},
                unasked + "timed out after 1 s",
                0,
            ),
        ):
            with self.subTest(deploy=deploy, extra=extra):
                self.pi_on("0.1.1076")
                self.rig.fake(
                    "systemctl-with-no-show",
                    f'[ "$1" = is-enabled ] && exec "{self.rig.dir}/systemctl" "$@"\n'
                    'echo "systemctl-with-no-show: not found" >&2\nexit 127\n',
                )
                extra = {k: v.replace("{dir}", str(self.rig.dir)) for k, v in extra.items()}
                said = said.replace("{dir}", str(self.rig.dir))

                done, calls = self.rig.run(limit=20, FAKE_DEPLOY_EXIT=deploy, **extra)

                self.assertEqual(code, done.returncode, done.stdout + done.stderr)
                self.assertIn(said, done.stdout)
                if not said.startswith(changed):
                    self.assertNotIn("run sudo systemctl daemon-reload", done.stdout)
                asked = [c for c in calls if c.startswith("systemctl ") and not c.startswith("systemctl is-enabled ")]
                self.assertTrue(all(c.startswith("systemctl show ") for c in asked), asked)
                self.assertFalse(any("daemon-reload" in c for c in calls), calls)
                if code == 0:
                    self.assertIn("done: deploy-when-idle deployed 0.1.1130", done.stdout)
                    self.assertLess(self.rig.recorded_age(), 60)

    def test_systemd_is_asked_about_the_unit_files_after_every_deploy_whatever_it_returned(self):
        changed = "the unit files changed; run sudo systemctl daemon-reload (NeedDaemonReload=yes for: totum-tv-arp"
        for deploy, code in (("3", 0), ("5", 0), ("9", 0), (str(HELD), 0), ("8", 8), ("4", 4), ("1", 1)):
            with self.subTest(deploy=deploy):
                self.pi_on("0.1.1076")
                self.rig.last_ok(60)

                done, calls = self.rig.run(FAKE_DEPLOY_EXIT=deploy, FAKE_RELOAD="yes\\n\\nno\\n\\nno")

                self.assertEqual(code, done.returncode, done.stdout + done.stderr)
                self.assertEqual(1, len([c for c in calls if c.startswith("systemctl show ")]), calls)
                self.assertIn(changed, done.stdout)

    def test_systemd_is_not_asked_when_nothing_was_handed_to_deploy(self):
        for pi in ("0.1.1130", "0.1.1135"):
            with self.subTest(pi=pi):
                self.pi_on(pi)

                done, calls = self.rig.run(FAKE_RELOAD="yes")

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertFalse(any(c.startswith("systemctl show ") for c in calls), calls)
                self.assertNotIn("unit files", done.stdout)

    def test_by_default_systemd_is_asked_about_every_unit_file_in_the_clones_server_systemd(self):
        self.pi_on("0.1.1076")
        kinds = (".service", ".timer", ".socket", ".path", ".target", ".mount")
        expected = sorted(p.name for p in UNITS.iterdir() if p.suffix in kinds)
        reload = "\\n\\n".join("no" for _ in expected)
        repo = os.path.normpath(os.path.abspath(SCRIPT.parent.parent.parent))

        done, calls = self.rig.run(TOTUM_UNIT_DIR=None, FAKE_RELOAD=reload)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"units={repo}/server/systemd", done.stdout)
        self.assertIn(f"systemctl show {' '.join(expected)} -p NeedDaemonReload --value", calls)
        self.assertGreater(len(expected), 2, "the other Pi units are asked about, not just the update's two")
        self.assertIn("totum-update.service=no totum-update.timer=no)", done.stdout)

    def test_no_command_it_runs_reads_the_callers_stdin(self):
        self.pi_on("0.1.1076")

        done, calls = self.rig.run(stdin_text="from-the-caller\n", FAKE_READ_STDIN="1")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(
            "systemctl show totum-tv-arp.service totum-update.service totum-update.timer -p NeedDaemonReload --value",
            calls,
        )
        self.assertIn("docker inspect -f {{.RestartCount}} totum-fetch", calls)
        self.assertEqual([], [c for c in calls if "read stdin" in c])

    def test_a_fallback_temporary_file_is_readable_by_its_owner_only(self):
        self.pi_on("0.1.1076")
        self.rig.fake("mktemp-fails", "exit 1\n")

        done, calls = self.rig.run(umask=0, FAKE_STAT_SCRATCH="1", TOTUM_MKTEMP=str(self.rig.dir / "mktemp-fails"))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        for probe in ("timedatectl stdout", "timedatectl stderr", "inspect stdout", "systemctl stdout"):
            self.assertIn(f"{probe} mode 600", calls)

    def test_a_fallback_temporary_file_never_takes_over_a_file_already_there(self):
        self.pi_on("0.1.1130")
        here = self.rig.dir
        victim = here / "victim"
        victim.write_text("victim\n")
        self.rig.fake(
            "mktemp-plants",
            "pid=$PPID\n"
            "while :; do\n"
            '  up=$(sed -n "s/^PPid:[[:space:]]*//p" /proc/$pid/status)\n'
            '  case $(tr "\\0" " " < /proc/$up/cmdline 2>/dev/null) in\n'
            "    *update-to-latest.sh*) pid=$up ;;\n"
            "    *) break ;;\n"
            "  esac\n"
            "done\n"
            f'if [ ! -e "{here}/planted.done" ]; then\n'
            f'  : > "{here}/planted.done"\n'
            f'  printf "planted\\n" > "{here}/.totum-update-ntp.$pid"\n'
            f'  ln -s "{victim}" "{here}/.totum-update-restarts.$pid"\n'
            "fi\n"
            "exit 1\n",
        )

        done, calls = self.rig.run(
            TOTUM_MKTEMP=str(here / "mktemp-plants"), FAKE_NTP_STDERR="Warning: a notice", FAKE_RESTARTS="4"
        )

        planted = list(here.glob(".totum-update-ntp.*"))
        linked = list(here.glob(".totum-update-restarts.*"))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(1, len(planted), sorted(p.name for p in here.iterdir()))
        self.assertEqual(1, len(linked), sorted(p.name for p in here.iterdir()))
        self.assertEqual("planted\n", planted[0].read_text())
        self.assertTrue(linked[0].is_symlink())
        self.assertEqual("victim\n", victim.read_text())
        self.assertIn("timedatectl not asked: could not make a temporary file for its answer", done.stdout)
        self.assertIn("restart count not read", done.stdout)
        self.assertNotIn("Warning: a notice", done.stdout)
        self.assertIn("up to date", done.stdout)

    def test_a_record_in_the_future_is_reset_to_now_and_said(self):
        self.pi_on("0.1.1076")
        self.rig.answer("latest", "EXIT 7")
        self.rig.last_ok(-30 * HOUR)

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn(
            "s in the future (a clock that jumped back?); it cannot be trusted, resetting it to now", done.stdout
        )
        self.assertLess(abs(self.rig.recorded_age()), 60)

    def test_a_record_too_large_or_with_a_leading_zero_is_reset_with_a_clear_message(self):
        for record in ("99999999999999999999999999", "0123", "1234567890123"):
            with self.subTest(record=record):
                self.pi_on("0.1.1076")
                self.rig.answer("latest", "EXIT 7")
                self.rig.state.write_text(record + "\n")

                done, calls = self.rig.run()

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn(f"holds '{record}', which is not a time this script can read", done.stdout)
                self.assertNotIn("Illegal number", done.stderr)
                self.assertNotIn("arithmetic", done.stderr)
                self.assertLess(abs(self.rig.recorded_age()), 60)

    def test_a_successful_check_after_long_faults_resets_the_clock(self):
        self.pi_on("0.1.1130")
        self.rig.last_ok(30 * HOUR)

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertLess(self.rig.recorded_age(), 60)

    def test_with_no_record_a_passing_fault_starts_the_clock(self):
        self.rig.answer("health", "EXIT 7")

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("no record of a successful check", done.stdout)
        self.assertLess(self.rig.recorded_age(), 60)

    def test_a_stale_limit_of_zero_fails_the_first_passing_fault_as_a_zero_grace_does(self):
        self.rig.answer("health", health("0.1.1076"))
        self.rig.answer("latest", "EXIT 7")

        done, calls = self.rig.run(TOTUM_STALE_HOURS="0")

        self.assertEqual(STALE, done.returncode, done.stdout + done.stderr)
        self.assertIn("no record of a successful check", done.stdout)
        self.assertIn("no successful check for 0 h 0 min (limit 0 h", done.stdout)
        self.assertLess(self.rig.recorded_age(), 60)
        self.assertEqual([], self.deploys(calls))

    def test_the_record_lives_in_the_clones_git_folder_by_default(self):
        done, calls = self.rig.run(TOTUM_UPDATE_STATE="", TOTUM_CURL=str(self.rig.dir / "no-such-curl"))

        repo = os.path.normpath(os.path.abspath(SCRIPT.parent.parent.parent))
        self.assertEqual(4, done.returncode, done.stdout + done.stderr)
        self.assertIn(f"state={repo}/.git/totum-update-last-ok", done.stdout)
        self.assertIn(f"health-down={repo}/.git/totum-update-health-down health-grace=30min", done.stdout)
        self.assertIn(f"busy-since={repo}/.git/totum-update-busy-since busy-limit=48h", done.stdout)

    def test_github_is_asked_for_latest_only_with_no_credentials(self):
        self.pi_on("0.1.1130")

        done, calls = self.rig.run()

        asked = [c for c in calls if "api.github.com" in c]
        self.assertEqual(1, len(asked), calls)
        self.assertIn("https://api.github.com/repos/dewijones92/totum/releases/latest", asked[0])
        self.assertIn("-A totum-pi-updater", asked[0])
        self.assertNotIn("Authorization", asked[0])
        self.assertNotIn("token", asked[0].lower())

    def test_a_release_that_was_not_healthy_here_is_skipped_and_the_unit_stays_failed(self):
        cases = ((1, 60, False), (1, 5 * HOUR, False), (1, 6 * HOUR + 60, True), (2, 90 * HOUR, False))
        for tries, age, handed in cases:
            with self.subTest(tries=tries, age=age):
                self.pi_on("0.1.1076")
                self.rig.last_ok(60)
                self.rig.failed_here("0.1.1130", tries, age)

                done, calls = self.rig.run()

                self.assertEqual(0 if handed else 18, done.returncode, done.stdout + done.stderr)
                self.assertEqual(handed, bool(self.deploys(calls)))
                self.assertEqual(handed, "so it gets its one more try" in done.stdout)
                self.assertEqual(not handed, "skipping 0.1.1130: 0.1.1130 was not healthy on this Pi" in done.stdout)

    def test_a_newer_release_than_the_bad_one_is_taken_at_once(self):
        self.pi_on("0.1.1076", tag="v0.1.1131")
        self.rig.failed_here("0.1.1130", 2, 60)

        done, calls = self.rig.run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["deploy 0.1.1131 only-if-pi-older=1"], self.deploys(calls))
        self.assertIn("server-down=0", calls)

    def test_a_deploy_left_unfinished_is_finished_before_the_pi_or_github_is_asked(self):
        for code, exit_code, said, goes_on in (
            ("0", 0, "nothing is left half done", True),
            ("18", 18, "finished it by going back to the release before", False),
            (str(HELD), 0, "another deploy holds the deploy lock, so it is the one to finish that", False),
            ("1", 1, "--finish exited 1", False),
        ):
            with self.subTest(code=code):
                self.pi_on("0.1.1130")
                self.rig.last_ok(60)
                self.rig.pending.write_text("0.1.1130 starting\n")

                done, calls = self.rig.run(FAKE_FINISH_EXIT=code)

                self.assertEqual(exit_code, done.returncode, done.stdout + done.stderr)
                self.assertIn(said, done.stdout)
                self.assertIn("finish", calls)
                self.assertFalse(any(c.startswith("curl ") for c in calls[: calls.index("finish")]))
                self.assertEqual(goes_on, any(c.startswith("curl ") for c in calls))

    def test_a_hold_leaves_an_unfinished_deploy_alone(self):
        self.pi_on("0.1.1076")
        self.rig.pending.write_text("0.1.1130 starting\n")

        done, calls = self.rig.run(FAKE_TIMER="disabled\\n", FAKE_TIMER_EXIT="1")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertNotIn("finish", calls)

    def test_when_going_back_failed_a_newer_release_is_taken_without_waiting_for_the_grace(self):
        for code in ("11", "19"):
            for tag, handed in (("v0.1.1131", True), ("v0.1.1130", False)):
                with self.subTest(code=code, tag=tag):
                    self.pi_on("0.1.1076", tag=tag)
                    self.rig.last_ok(60)
                    self.rig.answer("health", "EXIT 7")
                    self.rig.failed_here("0.1.1130", 1, 60)
                    self.rig.pending.write_text("0.1.1130 going-back\n")

                    done, calls = self.rig.run(FAKE_FINISH_EXIT=code)

                    self.assertEqual(0 if handed else int(code), done.returncode, done.stdout + done.stderr)
                    self.assertEqual(handed, bool(self.deploys(calls)))
                    self.assertEqual(handed, "server-down=1" in calls)

    def test_when_going_back_failed_a_server_that_answers_an_http_error_never_passes(self):
        for code in ("11", "19"):
            for down in (None, 60, 31 * 60):
                with self.subTest(code=code, down=down):
                    self.pi_on("0.1.1076", tag="v0.1.1131")
                    self.rig.last_ok(60)
                    self.rig.answer("health", "STATUS 500\nbroken")
                    self.rig.pending.write_text("0.1.1130 going-back\n")
                    if down:
                        self.rig.down_since(down)

                    done, calls = self.rig.run(FAKE_FINISH_EXIT=code)

                    self.assertEqual(int(code), done.returncode, done.stdout + done.stderr)
                    self.assertIn(f"--finish exited {code}), so this is no passing fault", done.stdout)
                    self.assertEqual([], self.deploys(calls))
                    self.assertGreater(self.rig.recorded_age(), 30, "no successful check is recorded")

    def test_a_deploy_that_replaced_the_container_ends_the_busy_spell_even_when_it_was_not_healthy(self):
        for code in ("11", "18", "19"):
            with self.subTest(code=code):
                self.pi_on("0.1.1076")
                self.rig.last_ok(60)
                self.rig.busy_since(72 * HOUR)

                done, calls = self.rig.run(FAKE_DEPLOY_EXIT=code)

                self.assertEqual(int(code), done.returncode, done.stdout + done.stderr)
                self.assertFalse(self.rig.busy.exists())

                done, calls = self.rig.run(FAKE_DEPLOY_EXIT="3")

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn("first seen busy with 0.1.1130 waiting", done.stdout)

    def test_a_deploy_finished_by_going_back_ends_the_busy_spell_too(self):
        for code in ("11", "18", "19"):
            with self.subTest(code=code):
                self.pi_on("0.1.1076")
                self.rig.answer("health", "EXIT 7")
                self.rig.busy_since(72 * HOUR)
                self.rig.failed_here("0.1.1130", 1, 60)
                self.rig.pending.write_text("0.1.1130 going-back\n")

                done, calls = self.rig.run(FAKE_FINISH_EXIT=code)

                self.assertEqual(int(code), done.returncode, done.stdout + done.stderr)
                self.assertFalse(self.rig.busy.exists())

    def test_a_server_down_past_its_grace_takes_only_a_release_newer_than_the_one_that_is_down(self):
        for image, extra, handed, said in (
            ("totum-fetch:0.1.1076", {}, True, "the container that is down is on 0.1.1076"),
            ("totum-fetch:0.1.1130", {}, False, "Latest 0.1.1130 is not newer than 0.1.1130, the release that is down"),
            ("totum-fetch:0.1.1135", {}, False, "Latest 0.1.1130 is not newer than 0.1.1135"),
            ("", {"FAKE_INSPECT_EXIT": "1"}, True, "none is remembered in"),
        ):
            with self.subTest(image=image):
                self.pi_on("0.1.1076")
                self.rig.last_ok(60)
                self.rig.answer("health", "EXIT 7")
                self.rig.down_since(31 * 60)

                done, calls = self.rig.run(FAKE_CONTAINER_IMAGE=image, **extra)

                self.assertEqual(0 if handed else DOWN, done.returncode, done.stdout + done.stderr)
                self.assertIn(said, done.stdout)
                self.assertEqual(handed, "server-down=1" in calls)

    def test_with_no_container_the_remembered_release_is_the_one_a_newer_latest_is_compared_with(self):
        for remembered, handed in (("0.1.1076", True), ("0.1.1130", False)):
            with self.subTest(remembered=remembered):
                self.pi_on("0.1.1076")
                self.rig.answer("health", "EXIT 7")
                self.rig.down_since(31 * 60)
                (self.rig.dir / "totum-update-previous").write_text(f"# {remembered} sha256:0ld\ncompose\n")

                done, calls = self.rig.run(FAKE_INSPECT_EXIT="1")

                self.assertEqual(0 if handed else DOWN, done.returncode, done.stdout + done.stderr)
                self.assertEqual(handed, "server-down=1" in calls)

    def test_a_server_that_is_down_never_passes_whatever_stops_its_replacement(self):
        for setup, code in (("github", DOWN), ("3", DOWN), ("6", DOWN), ("9", DOWN), (str(HELD), DOWN), ("7", 7)):
            with self.subTest(setup=setup):
                self.pi_on("0.1.1076")
                self.rig.last_ok(60)
                self.rig.answer("health", "EXIT 7")
                self.rig.down_since(31 * 60)
                extra = {} if setup == "github" else {"FAKE_DEPLOY_EXIT": setup}
                if setup == "github":
                    self.rig.answer("latest", "EXIT 6")

                done, calls = self.rig.run(**extra)

                self.assertEqual(code, done.returncode, done.stdout + done.stderr)
                self.assertGreater(self.rig.recorded_age(), 30, "no successful check is recorded")

    def test_a_pull_that_rewrites_the_script_in_place_does_not_change_the_run_going_on(self):
        self.pi_on("0.1.1076")
        copy = self.rig.dir / "tools" / "pi"
        copy.mkdir(parents=True)
        for name in ("update-to-latest.sh", "releases.sh"):
            shutil.copy(SCRIPT.with_name(name), copy / name)
        script = copy / "update-to-latest.sh"
        self.rig.fake("deploy", f'echo "exit 99" > "{script}"\nexit 0\n')

        done, calls = self.rig.run(script=script)

        self.assertEqual("exit 99\n", script.read_text(), "the deploy really rewrote it")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("done: deploy-when-idle deployed 0.1.1130", done.stdout)
        self.assertLess(self.rig.recorded_age(), 60)


class UpdateThroughTheRealDeployTest(unittest.TestCase):
    def setUp(self):
        self.rig = Rig(self)
        self.rig.answer("latest", latest("v0.1.1130"))
        self.rig.answer("targets", IDLE)

    def test_a_pi_deployed_by_hand_while_the_update_waited_is_not_taken_back(self):
        self.rig.answer("targets", PLAYING, PLAYING, IDLE)
        (self.rig.answers / "health.before").write_text(health("0.1.1076"))
        (self.rig.answers / "health.after").write_text(health("0.1.1135"))

        done, calls = self.rig.run(real_deploy=True, FAKE_HEALTH_SWITCH_AT="3")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(2, calls.count("sleep 60"))
        self.assertIn("the Pi now runs 0.1.1135, newer than 0.1.1130", done.stdout)
        self.assertIn("found the Pi no longer older than 0.1.1130", done.stdout)
        self.assertFalse(any(c.startswith("TOTUM_VERSION=") for c in calls))
        self.assertFalse(any(c.startswith("git pull") for c in calls))

    def test_a_pi_still_older_at_the_build_is_updated(self):
        self.rig.answer("health", health("0.1.1076"))

        done, calls = self.rig.run(real_deploy=True)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("TOTUM_VERSION=0.1.1130", calls)
        self.assertIn(f"flock -n -E {HELD} 9", calls)
        self.assertIn("done: deploy-when-idle deployed 0.1.1130", done.stdout)

    def test_a_build_that_never_answers_starts_the_health_grace_at_the_failed_deploy(self):
        self.rig.answer("health", health("0.1.1076"))
        self.rig.answer("built", "EXIT 7")

        done, calls = self.rig.run(real_deploy=True, TOTUM_HEALTHY_MINUTES="1", FAKE_BACK_EXIT="1")

        self.assertEqual(19, done.returncode, done.stdout + done.stderr)
        self.assertIn("recorded http://127.0.0.1:8772/health as first seen down now", done.stdout)
        self.assertLess(self.rig.recorded_age(self.rig.down), 60)
        self.assertIn("going back failed too, so totum-fetch is down", done.stdout)

    def test_a_deploy_by_hand_holding_the_lock_makes_the_update_wait_for_the_next_run(self):
        self.rig.answer("health", health("0.1.1076"))
        self.rig.last_ok(60)

        done, calls = self.rig.run(real_deploy=True, FAKE_FLOCK_EXIT=str(HELD))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("another deploy holds the deploy lock", done.stdout)
        self.assertFalse(any(c.startswith("TOTUM_VERSION=") for c in calls))
        self.assertFalse(any(c.startswith("git pull") for c in calls))

    def test_a_hold_set_while_deploy_when_idle_waits_stops_it_before_the_pull(self):
        self.rig.answer("health", health("0.1.1076"))
        self.rig.last_ok(HOUR)

        done, calls = self.rig.run(real_deploy=True, FAKE_TIMER_LATER="disabled\\n", FAKE_TIMER_FROM="2")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(3, calls.count("systemctl is-enabled totum-update.timer"))
        self.assertIn("the update timer is disabled, so updates are held; nothing deployed", done.stdout)
        self.assertIn("before the pull). The clone was not pulled and nothing was built.", done.stdout)
        self.assertIn("deploy-when-idle found updates held", done.stdout)
        self.assertFalse(any(c.startswith("git pull") for c in calls))
        self.assertFalse(any(c.startswith("TOTUM_VERSION=") for c in calls))
        self.assertGreater(self.rig.recorded_age(), HOUR - 60)

    def test_a_hold_set_during_the_build_stops_it_before_docker_compose_up(self):
        self.rig.answer("health", health("0.1.1076"))
        self.rig.last_ok(HOUR)

        done, calls = self.rig.run(real_deploy=True, FAKE_TIMER_LATER="masked\\n", FAKE_TIMER_FROM="3")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(4, calls.count("systemctl is-enabled totum-update.timer"))
        self.assertTrue(any(c.startswith("git pull") for c in calls))
        self.assertTrue(any(c.startswith("docker compose build ") for c in calls), calls)
        self.assertNotIn("docker compose up -d", calls)
        self.assertIn("0.1.1130 was built but not started; totum-fetch still runs what it ran.", done.stdout)
        self.assertIn("deploy-when-idle found updates held", done.stdout)
        self.assertGreater(self.rig.recorded_age(), HOUR - 60)

    def test_a_bad_release_goes_back_is_skipped_on_the_next_run_and_a_newer_one_is_taken(self):
        self.rig.answer("health", health("0.1.1076"))
        self.rig.answer("built", "EXIT 7")

        done, calls = self.rig.run(real_deploy=True, TOTUM_HEALTHY_MINUTES="1")

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertIn("went back: 0.1.1130 was not healthy", done.stdout)
        self.assertIn("answers on http://127.0.0.1:8772/health with 0.1.1076 again", done.stdout)
        self.assertFalse(self.rig.down.exists())

        self.rig.calls.unlink()
        done, calls = self.rig.run(real_deploy=True)

        self.assertEqual(18, done.returncode, done.stdout + done.stderr)
        self.assertIn("skipping 0.1.1130", done.stdout)
        self.assertFalse(any("compose" in c or c.startswith("git ") for c in calls), calls)

        self.rig.answer("latest", latest("v0.1.1131"))
        self.rig.answer("built", health("0.1.1131"))
        done, calls = self.rig.run(real_deploy=True)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("done: deploy-when-idle deployed 0.1.1131", done.stdout)
        self.assertFalse(self.rig.bad.exists())
        self.assertFalse((self.rig.dir / "went-back.txt").exists())

    def test_a_server_down_past_its_grace_is_replaced_by_a_newer_release(self):
        for state, code in (("exited unhealthy", 0), ("running unhealthy", 0), ("running healthy", 7)):
            with self.subTest(state=state):
                self.setUp()
                self.rig.answer("health", "EXIT 7")
                self.rig.answer("targets", "EXIT 7")
                self.rig.down_since(31 * 60)

                done, calls = self.rig.run(real_deploy=True, FAKE_STATE=state)

                self.assertEqual(code, done.returncode, done.stdout + done.stderr)
                self.assertEqual(code == 0, "docker compose up -d" in calls)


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

    def test_the_service_lists_time_sync_target_where_systemd_waits_on_it(self):
        text = self.unit("totum-update.service")

        self.assertRegex(text, r"(?m)^After=.*\btime-sync\.target\b")
        self.assertRegex(text, r"(?m)^Wants=.*\btime-sync\.target\b")

    def test_the_service_keeps_the_unsynced_record_in_its_own_runtime_directory(self):
        text = self.unit("totum-update.service")

        self.assertRegex(text, r"(?m)^RuntimeDirectory=totum-update$")
        self.assertRegex(text, r"(?m)^RuntimeDirectoryPreserve=yes$")
        self.assertRegex(text, r"(?m)^Environment=TOTUM_UNSYNCED_STATE=%t/totum-update/unsynced-since$")

    def test_the_service_outlives_its_own_longest_wait_for_quiet(self):
        text = self.unit("totum-update.service")
        wait = int(re.search(r"^Environment=TOTUM_MAX_WAIT_MINUTES=(\d+)$", text, re.M).group(1))
        hours = int(re.search(r"^TimeoutStartSec=(\d+)h$", text, re.M).group(1))

        self.assertLessEqual(wait, 60, "the timer retries every 15 min, so a long wait buys nothing")
        self.assertGreaterEqual(hours * 60, wait + 60, "room for the pull and the build after the wait")

    def test_the_timer_runs_every_15_minutes_spread_out_and_catches_up(self):
        text = self.unit("totum-update.timer")

        self.assertIn("OnCalendar=*:0/15", text)
        self.assertRegex(text, r"(?m)^RandomizedDelaySec=\d+min$")
        self.assertIn("Persistent=true", text)
        self.assertIn("Unit=totum-update.service", text)


if __name__ == "__main__":
    unittest.main()
