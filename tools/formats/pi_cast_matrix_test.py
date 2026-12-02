#!/usr/bin/env python3
import http.server
import importlib.util
import io
import json
import os
import pathlib
import socket
import sys
import tempfile
import threading
import time
import unittest
import urllib.parse
import urllib.request
from contextlib import redirect_stdout

HERE = pathlib.Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("pi_cast_matrix", HERE / "pi-cast-matrix.py")
matrix = importlib.util.module_from_spec(spec)
spec.loader.exec_module(matrix)


def free_port():
    probe = socket.socket()
    probe.bind(("127.0.0.1", 0))
    port = probe.getsockname()[1]
    probe.close()
    return port


class FakePi:
    """Just enough of the Pi's loopback API: /targets, /targets/queue and /targets/control."""

    def __init__(self, ids, behaviours):
        self.requests = []
        self.states = {i: self.idle(i) for i in ids}
        self.started = {}
        self.behaviours = behaviours
        outer = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def reply(self, body):
                data = json.dumps(body).encode()
                self.send_response(200)
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

            def do_GET(self):
                outer.requests.append(("GET", self.path))
                for target, state in outer.states.items():
                    title = (state["entries"] or [{"item": {"title": ""}}])[0]["item"]["title"]
                    if outer.started.get(target) and state["playing"] and outer.behaviours.get(target + ":" + title) != "stuck":
                        state["positionMs"] = int((time.time() - outer.started[target]) * 1000)
                self.reply({"targets": list(outer.states.values())})

            def do_POST(self):
                body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
                parsed = urllib.parse.urlparse(self.path)
                target = urllib.parse.parse_qs(parsed.query)["id"][0]
                outer.requests.append(("POST", self.path, body))
                state = outer.states[target]
                if parsed.path == "/targets/queue":
                    outer.queued(target, state, body)
                else:
                    state["playing"] = False
                self.reply(state)

        self.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.server.daemon_threads = True
        self.port = self.server.server_address[1]
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    @staticmethod
    def idle(target):
        return {"target": {"id": target, "label": target.upper(), "kind": "TV"}, "entries": [], "at": -1, "playing": False,
                "starting": False, "positionMs": 0, "problem": None, "trouble": None, "captions": {"offered": [], "shown": None}}

    def queued(self, target, state, body):
        item = body["items"][0]
        urllib.request.Request(item["mediaUrl"], headers={"Range": "bytes=0-9"})
        with urllib.request.urlopen(urllib.request.Request(item["mediaUrl"], headers={"Range": "bytes=0-9"})) as fetched:
            fetched.read()
        what = self.behaviours.get(target + ":" + item["title"], "plays")
        state.update(entries=[{"item": item}], at=0, problem=None, positionMs=0, durationMs=item["durationMs"])
        if what == "fails":
            state.update(playing=False, problem="couldn't start this")
        else:
            state.update(playing=True, problem="gets sound only: its video is X" if what == "sound" else None)
            self.started[target] = time.time()

    def stop(self):
        self.server.shutdown()
        self.server.server_close()


def make_corpus(root, names):
    manifest = {"files": []}
    for name in names:
        (root / (name + ".mkv")).write_bytes(bytes(range(256)) * 40)
        manifest["files"].append({
            "id": name, "file": name + ".mkv", "group": "t", "why": "", "tags": ["core"],
            "expect": {"format": "matroska", "duration_s": 20, "audio": [{"codec": "aac", "channels": 2}],
                       "subtitles": [], "video": {"codec": "h264", "width": 1280, "height": 720}},
        })
    (root / "manifest.json").write_text(json.dumps(manifest))


def volume_script(root, exit_code_file):
    script = root / "vol.py"
    script.write_text(
        "import sys\n"
        "open(%r, 'a').write(' '.join(sys.argv[1:]) + '\\n')\n"
        "sys.exit(int(open(%r).read() or 0))\n" % (str(root / "volume.log"), str(exit_code_file)))
    return "%s %s {id} {host}" % (sys.executable, script)


class HarnessTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = pathlib.Path(self.tmp.name)
        self.corpus = self.root / "corpus"
        self.corpus.mkdir()
        make_corpus(self.corpus, ["ok", "sound", "bad", "stuck"])
        self.exit_code = self.root / "exit"
        self.exit_code.write_text("0")
        self.pi = FakePi(["tv", "bar"], {"tv:sound": "sound", "tv:bad": "fails", "tv:stuck": "stuck"})
        self.addCleanup(self.pi.stop)
        self.addCleanup(self.tmp.cleanup)

    def run_main(self, *extra, targets="tv=10.0.0.1,bar=10.0.0.2"):
        arguments = ["--corpus", str(self.corpus), "--targets", targets, "--base", "http://127.0.0.1:%d" % self.pi.port,
                     "--hold", "0.6", "--poll", "0.1", "--settle", "0", "--start-timeout", "4",
                     "--serve-host", "127.0.0.1", "--serve-port", str(free_port()), "--out", str(self.root / "out")]
        out = io.StringIO()
        with redirect_stdout(out):
            code = matrix.main(arguments + list(extra))
        return code, out.getvalue()

    def test_it_refuses_to_start_without_a_volume_command_and_touches_nothing(self):
        code, said = self.run_main()
        self.assertEqual(matrix.EXIT_USAGE, code)
        self.assertIn("no volume command", said)
        self.assertEqual([], self.pi.requests)

    def test_a_target_with_no_command_of_its_own_and_no_default_is_named(self):
        command = volume_script(self.root, self.exit_code)
        code, said = self.run_main("--volume-cmd", "tv=" + command)
        self.assertEqual(matrix.EXIT_USAGE, code)
        self.assertIn("bar", said)
        self.assertEqual([], self.pi.requests)

    def test_a_host_template_for_a_target_with_no_host_is_refused(self):
        command = volume_script(self.root, self.exit_code)
        code, said = self.run_main("--volume-cmd", command, targets="tv=10.0.0.1,bar")
        self.assertEqual(matrix.EXIT_USAGE, code)
        self.assertIn("needs {host}", said)

    def test_a_volume_that_does_not_read_back_low_stops_everything_before_anything_plays(self):
        command = volume_script(self.root, self.exit_code)
        self.exit_code.write_text("1")
        code, said = self.run_main("--volume-cmd", command)
        self.assertEqual(matrix.EXIT_VOLUME, code)
        self.assertIn("nothing was played", said)
        self.assertEqual([], [r for r in self.pi.requests if r[0] == "POST"])

    def test_every_play_is_preceded_by_its_targets_volume_check_with_the_host_filled_in(self):
        command = volume_script(self.root, self.exit_code)
        code, _ = self.run_main("--volume-cmd", command, "--only", "ok")
        self.assertEqual(0, code)
        checks = (self.root / "volume.log").read_text().splitlines()
        self.assertEqual(["tv 10.0.0.1", "bar 10.0.0.2", "tv 10.0.0.1", "bar 10.0.0.2"], checks)

    def test_a_full_run_records_a_column_per_target_and_the_right_mark_for_each_outcome(self):
        command = volume_script(self.root, self.exit_code)
        code, said = self.run_main("--volume-cmd", command)
        self.assertEqual(0, code, said)
        document = json.loads((self.root / "out" / "pi-cast-matrix.json").read_text())
        self.assertEqual(["tv", "bar"], [t["id"] for t in document["targets"]])
        marks = {f["id"]: {t: r["mark"] for t, r in f["results"].items()} for f in document["files"]}
        self.assertEqual(matrix.PLAYS, marks["ok"]["tv"])
        self.assertEqual(matrix.SOUND_ONLY, marks["sound"]["tv"])
        self.assertEqual(matrix.FAILS, marks["bad"]["tv"])
        self.assertEqual(matrix.STUCK, marks["stuck"]["tv"])
        self.assertEqual(matrix.PLAYS, marks["ok"]["bar"])
        fetched = [f for f in document["files"] if f["id"] == "ok"][0]["results"]["tv"]["fetched"]
        self.assertGreaterEqual(fetched["requests"], 1)
        table = (self.root / "out" / "pi-cast-matrix.md").read_text()
        self.assertIn("TV (`tv`)", table)
        self.assertIn("BAR (`bar`)", table)
        stops = [r for r in self.pi.requests if r[0] == "POST" and r[1].startswith("/targets/control")]
        self.assertEqual(8, len(stops))

    def test_a_target_the_pi_does_not_list_stops_the_run_before_anything_plays(self):
        command = volume_script(self.root, self.exit_code)
        code, said = self.run_main("--volume-cmd", command, targets="tv=10.0.0.1,ghost=10.0.0.3")
        self.assertEqual(matrix.EXIT_TARGETS, code)
        self.assertIn("ghost", said)
        self.assertEqual([], [r for r in self.pi.requests if r[0] == "POST"])


class PartsTest(unittest.TestCase):
    def test_targets_parse_with_and_without_hosts(self):
        self.assertEqual([("lg-tv", "192.168.0.219"), ("kodi", None)], matrix.parse_targets("lg-tv=192.168.0.219,kodi"))
        with self.assertRaises(ValueError):
            matrix.parse_targets("a=b c")
        with self.assertRaises(ValueError):
            matrix.parse_targets("a,a")

    def test_volume_commands_name_targets_or_set_a_default(self):
        named, default = matrix.parse_volume_commands(["lg-tv,living-room=docker exec x {host} 0.02", "echo {id}"])
        self.assertEqual({"lg-tv": "docker exec x {host} 0.02", "living-room": "docker exec x {host} 0.02"}, named)
        self.assertEqual("echo {id}", default)
        self.assertEqual(["docker", "exec", "x", "192.168.0.13", "0.02"],
                         matrix.volume_command_for("living-room", "192.168.0.13", named, default))
        self.assertEqual(["echo", "kodi"], matrix.volume_command_for("kodi", None, named, default))
        self.assertIsNone(matrix.volume_command_for("kodi", None, named, None))

    def test_byte_ranges(self):
        self.assertIsNone(matrix.parse_range(None, 100))
        self.assertEqual((0, 9), matrix.parse_range("bytes=0-9", 100))
        self.assertEqual((90, 99), matrix.parse_range("bytes=90-", 100))
        self.assertEqual((90, 99), matrix.parse_range("bytes=-10", 100))
        self.assertEqual((0, 99), matrix.parse_range("bytes=0-500", 100))
        self.assertIs(False, matrix.parse_range("bytes=100-", 100))

    def test_classification(self):
        moving = [(0.0, 1000), (10.0, 12500)]
        self.assertEqual(matrix.PLAYS, matrix.classify(True, moving, None, None)[0])
        self.assertEqual(matrix.SOUND_ONLY, matrix.classify(True, moving, "x gets sound only: its video is AV1", None)[0])
        self.assertEqual(matrix.NOTE, matrix.classify(True, moving, "something else", None)[0])
        self.assertEqual(matrix.STUCK, matrix.classify(True, [(0.0, 1000), (10.0, 1100)], None, None)[0])
        self.assertEqual(matrix.FAILS, matrix.classify(False, [], "couldn't start", None)[0])
        self.assertEqual(matrix.FAILS, matrix.classify(False, [], None, {"reason": "off"})[0])


if __name__ == "__main__":
    unittest.main()
