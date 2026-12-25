import json
import os
import shutil
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent.parent / "triage.sh"

FAKE_SSH = """#!/usr/bin/env bash
shift
printf '%s\\n' "$*" >> "$FAKE_SSH_LOG"
case "$*" in
  docker*) echo 10.0.0.9 ;;
  *) cat "$FAKE_SSH_REPLY" ;;
esac
"""

FAKE_CURL = """#!/usr/bin/env bash
printf '%s\\n' "$*" >> "$FAKE_CURL_LOG"
cat "$FAKE_SSH_REPLY"
"""


def fake_commands(folder, sink_is_near=False):
    fakes = {
        "ssh": FAKE_SSH,
        "curl": FAKE_CURL,
        "getent": f"#!/usr/bin/env bash\nexit {0 if sink_is_near else 2}\n",
    }
    for name, body in fakes.items():
        (folder / name).write_text(body)
        (folder / name).chmod(0o755)


def report(report_id, considered):
    return {
        "id": report_id,
        "kind": "diagnostics",
        "app_version": "0.1.555",
        "state": "triaged" if considered else "new",
        "considered": considered,
        "has_state": False,
        "screenshots": 0,
        "has_note": False,
        "findings": [],
    }


@unittest.skipUnless(shutil.which("bash") and shutil.which("python3"), "needs bash and python3")
class TriageConsideredTest(unittest.TestCase):
    def run_considered(self, reply, *args):
        work = Path(tempfile.mkdtemp())
        fake_commands(work)
        (work / "reply.json").write_text(json.dumps(reply))
        env = dict(
            os.environ,
            PATH=f"{work}:{os.environ['PATH']}",
            FAKE_SSH_LOG=str(work / "log"),
            FAKE_SSH_REPLY=str(work / "reply.json"),
        )
        result = subprocess.run(
            ["bash", str(SCRIPT), "considered", *args], env=env, capture_output=True, text=True, check=True
        )
        return result.stdout, (work / "log").read_text()

    def test_with_no_date_it_asks_for_every_unconsidered_report(self):
        reply = {"reports": [report("a", False)], "unconsidered": 1, "unconsidered_total": 1, "unconsidered_hidden": 0}

        _, asked = self.run_considered(reply)

        self.assertIn("unconsidered=all", asked)

    def test_an_explicit_date_is_the_window_and_does_not_ask_for_more(self):
        reply = {"reports": [], "unconsidered": 0, "unconsidered_total": 0, "unconsidered_hidden": 0}

        _, asked = self.run_considered(reply, "2026-10-01")

        self.assertIn("since=2026-10-01", asked)
        self.assertNotIn("unconsidered=all", asked)

    def test_the_footer_states_the_server_wide_count(self):
        reply = {
            "reports": [report("a", False), report("b", True)],
            "unconsidered": 1,
            "unconsidered_total": 20,
            "unconsidered_hidden": 0,
        }

        out, _ = self.run_considered(reply)

        self.assertIn("20 unconsidered server-wide", out)
        self.assertNotIn("OUTSIDE this window", out)

    def test_a_window_that_hides_an_unconsidered_report_says_so_loudly(self):
        reply = {
            "reports": [report("a", False)],
            "unconsidered": 1,
            "unconsidered_total": 20,
            "unconsidered_hidden": 19,
        }

        out, _ = self.run_considered(reply, "2026-11-01")

        self.assertIn("19 UNCONSIDERED report(s) are OUTSIDE this window", out)

    def test_a_store_that_is_nearly_full_says_so_and_one_with_room_does_not(self):
        reply = {"reports": [], "unconsidered": 0, "unconsidered_total": 0, "unconsidered_hidden": 0}
        mb = 1024 * 1024

        full, _ = self.run_considered({**reply, "reports_bytes": 500 * mb, "reports_limit_bytes": 512 * mb})
        roomy, _ = self.run_considered({**reply, "reports_bytes": 59 * mb, "reports_limit_bytes": 512 * mb})

        self.assertIn("THE REPORTS TAKE 500 OF 512 MB", full)
        self.assertNotIn("THE REPORTS TAKE", roomy)

    def test_a_server_that_predates_the_total_is_called_out(self):
        reply = {"reports": [report("a", False)], "unconsidered": 1}

        out, _ = self.run_considered(reply)

        self.assertIn("PREDATES unconsidered_total", out)


@unittest.skipUnless(shutil.which("bash") and shutil.which("python3"), "needs bash and python3")
class TriageRouteTest(unittest.TestCase):
    def asked(self, sink_is_near):
        work = Path(tempfile.mkdtemp())
        reply = {"reports": [], "unconsidered": 0, "unconsidered_total": 0, "unconsidered_hidden": 0}
        fake_commands(work, sink_is_near)
        (work / "reply.json").write_text(json.dumps(reply))
        env = dict(
            os.environ,
            PATH=f"{work}:{os.environ['PATH']}",
            FAKE_SSH_LOG=str(work / "ssh.log"),
            FAKE_CURL_LOG=str(work / "curl.log"),
            FAKE_SSH_REPLY=str(work / "reply.json"),
        )
        subprocess.run(["bash", str(SCRIPT), "considered"], env=env, capture_output=True, text=True, check=True)
        return [(work / log).read_text() if (work / log).exists() else "" for log in ("ssh.log", "curl.log")]

    def test_a_container_that_shares_a_network_with_the_sink_asks_it_directly_and_never_uses_ssh(self):
        ssh, curl = self.asked(sink_is_near=True)

        self.assertEqual("", ssh)
        self.assertIn("http://totum-crashlog:9140/api/considered", curl)

    def test_from_anywhere_else_it_goes_over_ssh_to_the_one_address_on_the_main_network(self):
        ssh, curl = self.asked(sink_is_near=False)

        self.assertEqual("", curl)
        self.assertIn("bin_private", ssh)
        self.assertIn("http://10.0.0.9:9140/api/considered", ssh)


@unittest.skipUnless(shutil.which("bash") and shutil.which("python3"), "needs bash and python3")
class TriageStateTest(unittest.TestCase):
    REPORT = "20261203T101500-abcdef12"
    DUMP = bytes.fromhex("1f8b0800") + b"not really a dump"

    def setUp(self):
        self.work = Path(tempfile.mkdtemp())
        self.home = self.work / "home"
        self.cwd = self.work / "repo"
        self.home.mkdir()
        self.cwd.mkdir()
        fake_commands(self.work)
        (self.work / "reply.bin").write_bytes(self.DUMP)

    def run_state(self, *args, state_dir=None):
        env = dict(
            os.environ,
            HOME=str(self.home),
            PATH=f"{self.work}:{os.environ['PATH']}",
            FAKE_SSH_LOG=str(self.work / "log"),
            FAKE_SSH_REPLY=str(self.work / "reply.bin"),
        )
        env.pop("TOTUM_STATE_DIR", None)
        if state_dir is not None:
            env["TOTUM_STATE_DIR"] = str(state_dir)
        return subprocess.run(
            ["bash", str(SCRIPT), "state", self.REPORT, *args],
            env=env,
            cwd=self.cwd,
            capture_output=True,
            text=True,
            check=True,
        )

    def mode(self, path):
        return stat.S_IMODE(path.stat().st_mode)

    def test_with_no_file_the_dump_goes_to_a_private_folder_and_nothing_lands_in_the_working_directory(self):
        result = self.run_state()

        saved = self.home / "state-dumps" / f"{self.REPORT}.json.gz"
        self.assertEqual(self.DUMP, saved.read_bytes())
        self.assertEqual([], list(self.cwd.iterdir()))
        self.assertIn(str(saved), result.stdout)

    def test_the_private_folder_is_mode_700_and_the_file_mode_600(self):
        self.run_state()

        folder = self.home / "state-dumps"
        self.assertEqual(0o700, self.mode(folder))
        self.assertEqual(0o600, self.mode(folder / f"{self.REPORT}.json.gz"))

    def test_totum_state_dir_names_the_folder(self):
        elsewhere = self.work / "elsewhere"

        result = self.run_state(state_dir=elsewhere)

        saved = elsewhere / f"{self.REPORT}.json.gz"
        self.assertEqual(self.DUMP, saved.read_bytes())
        self.assertEqual(0o700, self.mode(elsewhere))
        self.assertEqual(0o600, self.mode(saved))
        self.assertIn(str(saved), result.stdout)
        self.assertFalse((self.home / "state-dumps").exists())

    def test_an_explicit_file_is_still_written_where_it_is_asked(self):
        target = self.work / "chosen.json.gz"

        result = self.run_state(str(target))

        self.assertEqual(self.DUMP, target.read_bytes())
        self.assertEqual(0o600, self.mode(target))
        self.assertIn(str(target), result.stdout)
        self.assertFalse((self.home / "state-dumps").exists())

    def test_a_reply_that_is_not_a_dump_saves_nothing_private_and_fails(self):
        (self.work / "reply.bin").write_bytes(b'{"error": "considered"}')

        with self.assertRaises(subprocess.CalledProcessError):
            self.run_state()


FAKE_SHOW_SSH = """#!/usr/bin/env bash
shift
case "$*" in
  docker*) echo 10.0.0.9 ;;
  */brief*) cat "$FAKE_BRIEF" ;;
  *) cat "$FAKE_SHOT" ;;
esac
"""


@unittest.skipUnless(shutil.which("bash") and shutil.which("python3"), "needs bash and python3")
class TriageShowTest(unittest.TestCase):
    REPORT = "20261203T101500-abcdef12"

    def setUp(self):
        self.work = Path(tempfile.mkdtemp())
        self.home = self.work / "home"
        self.cwd = self.work / "repo"
        self.home.mkdir()
        self.cwd.mkdir()
        fake_commands(self.work)
        (self.work / "ssh").write_text(FAKE_SHOW_SSH)

    def show(self, shot, *args, shots_dir=None):
        brief = {
            "id": self.REPORT, "kind": "diagnostics", "app_version": "0.1.1", "device": "d", "android": "16",
            "received_at": "2026-12-03T10:15:00", "git_commit": "abc", "exception": None, "message": None, "note": "",
            "screenshots": [{"n": 1, "name": "chosen-by-the-sender.txt"}], "has_state": False, "considered": False,
            "findings": 0,
        }
        (self.work / "brief").write_text(json.dumps(brief))
        (self.work / "shot").write_bytes(shot)
        env = dict(
            os.environ,
            HOME=str(self.home),
            PATH=f"{self.work}:{os.environ['PATH']}",
            FAKE_BRIEF=str(self.work / "brief"),
            FAKE_SHOT=str(self.work / "shot"),
        )
        env.pop("TOTUM_SHOTS_DIR", None)
        if shots_dir is not None:
            env["TOTUM_SHOTS_DIR"] = str(shots_dir)
        subprocess.run(
            ["bash", str(SCRIPT), "show", self.REPORT, *args],
            env=env, cwd=self.cwd, capture_output=True, text=True, check=True,
        )

    def files(self, folder):
        return {p.name: stat.S_IMODE(p.stat().st_mode) for p in folder.iterdir()}

    def test_with_no_folder_the_screenshots_go_to_a_private_one_and_nothing_lands_in_the_working_directory(self):
        self.show(b"\xff\xd8\xff-one-")

        shots = self.home / "report-shots"
        self.assertEqual(0o700, stat.S_IMODE(shots.stat().st_mode))
        self.assertEqual({"screenshot-1.jpg": 0o600}, self.files(shots / self.REPORT))
        self.assertEqual([], list(self.cwd.iterdir()))

    def test_the_ending_comes_from_the_bytes_and_never_from_the_name_in_the_report(self):
        for n, (shot, ending) in enumerate(
            [(b"\x89PNG\r\n\x1a\n-", "png"), (b"RIFF\x04\x00\x00\x00WEBP", "webp"), (b"only text", "bin")]
        ):
            self.show(shot, str(self.work / f"out-{n}"))
            self.assertEqual([f"screenshot-1.{ending}"], list(self.files(self.work / f"out-{n}")))

    def test_totum_shots_dir_names_the_folder(self):
        self.show(b"\xff\xd8\xff-one-", shots_dir=self.work / "elsewhere")

        self.assertEqual({"screenshot-1.jpg": 0o600}, self.files(self.work / "elsewhere" / self.REPORT))
        self.assertFalse((self.home / "report-shots").exists())


if __name__ == "__main__":
    unittest.main()
