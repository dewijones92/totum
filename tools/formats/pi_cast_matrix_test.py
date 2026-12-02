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
from unittest import mock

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

    def __init__(self, ids, behaviours, fetches=True):
        self.fetches = fetches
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
        if self.fetches:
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

    def run_main(self, *extra, targets="tv=10.0.0.1,bar=10.0.0.2", pi=None):
        arguments = ["--corpus", str(self.corpus), "--targets", targets, "--base", "http://127.0.0.1:%d" % (pi or self.pi).port,
                     "--hold", "0.6", "--poll", "0.1", "--settle", "0", "--start-timeout", "4", "--move-timeout", "1.5",
                     "--preflight-timeout", "3",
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
        self.assertEqual(["tv 10.0.0.1", "bar 10.0.0.2", "tv 10.0.0.1", "tv 10.0.0.1", "bar 10.0.0.2"], checks)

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
        self.assertEqual(9, len(stops), "eight plays and the one source probe are each stopped")

    def queue_posts(self, pi=None):
        return [r for r in (pi or self.pi).requests if r[0] == "POST" and r[1].startswith("/targets/queue")]

    def test_a_pi_that_never_fetches_from_the_harness_stops_the_run_after_one_probe_and_before_the_matrix(self):
        command = volume_script(self.root, self.exit_code)
        silent = FakePi(["tv", "bar"], {}, fetches=False)
        self.addCleanup(silent.stop)
        code, said = self.run_main("--volume-cmd", command, "--preflight-timeout", "1", pi=silent)
        posts = self.queue_posts(silent)
        self.assertEqual(1, len(posts), "only the probe may be queued, the matrix must not start: %s" % [p[2]["items"][0]["itemId"] for p in posts])
        self.assertTrue(posts[0][2]["items"][0]["itemId"].startswith("format-corpus-preflight:"), posts[0][2]["items"][0]["itemId"])
        self.assertEqual(matrix.EXIT_SOURCE, code, said)
        self.assertIn("--serve-port", said)
        self.assertIn("firewall", said)
        self.assertIn("nothing was fetched", said)
        stops = [r for r in silent.requests if r[0] == "POST" and r[1].startswith("/targets/control")]
        self.assertEqual(1, len(stops), "the probe is stopped before the harness gives up")
        self.assertFalse((self.root / "out" / "pi-cast-matrix.json").exists())

    def test_a_pi_that_fetches_passes_the_probe_which_is_stopped_before_the_matrix_queues_anything(self):
        command = volume_script(self.root, self.exit_code)
        code, said = self.run_main("--volume-cmd", command, "--only", "ok")
        self.assertEqual(0, code, said)
        sequence = [("queue", r[2]["items"][0]["itemId"]) if r[1].startswith("/targets/queue") else ("stop", r[1])
                    for r in self.pi.requests if r[0] == "POST"]
        self.assertEqual(("queue", "format-corpus-preflight:ok"), sequence[0])
        self.assertEqual("stop", sequence[1][0])
        self.assertEqual(("queue", "format-corpus:ok"), sequence[2])

    def test_the_probe_is_a_play_so_its_target_is_volume_checked_first(self):
        command = volume_script(self.root, self.exit_code)
        self.run_main("--volume-cmd", command, "--only", "ok")
        checks = (self.root / "volume.log").read_text().splitlines()
        self.assertEqual(["tv 10.0.0.1", "bar 10.0.0.2", "tv 10.0.0.1", "tv 10.0.0.1", "bar 10.0.0.2"], checks)

    def test_the_default_serve_port_is_one_the_pi_accepts_from_its_docker_bridge(self):
        self.assertEqual(8888, matrix.build_parser().parse_args(["--corpus", "c", "--targets", "t"]).serve_port)

    def test_a_target_the_pi_does_not_list_stops_the_run_before_anything_plays(self):
        command = volume_script(self.root, self.exit_code)
        code, said = self.run_main("--volume-cmd", command, targets="tv=10.0.0.1,ghost=10.0.0.3")
        self.assertEqual(matrix.EXIT_TARGETS, code)
        self.assertIn("ghost", said)
        self.assertEqual([], [r for r in self.pi.requests if r[0] == "POST"])


class FakeClock:
    def __init__(self):
        self.now = 1000.0

    def time(self):
        return self.now

    def sleep(self, seconds):
        self.now += seconds


class ScriptedTarget:
    """A target whose position is a function of the seconds since it was queued, run on a virtual clock."""

    def __init__(self, clock, position_ms):
        self.clock = clock
        self.position_ms = position_ms
        self.queued_at = None
        self.playing = False
        self.stops = 0

    def call(self, base, path, body=None, timeout=60):
        if path.startswith("/targets/queue"):
            self.queued_at, self.playing = self.clock.time(), True
        else:
            self.playing, self.stops = False, self.stops + 1
        return {"starting": False}

    def listed(self, base):
        seconds = self.clock.time() - self.queued_at
        return {"tv": {"target": {"id": "tv"}, "entries": [{"item": {"itemId": "format-corpus:f"}}], "at": 0,
                       "playing": self.playing, "starting": False, "problem": None, "trouble": None,
                       "positionMs": self.position_ms(seconds) if self.playing else 0, "durationMs": 20000}}


class StartDelayTest(unittest.TestCase):
    OPTIONS = {"hold": 15.0, "start_timeout": 90.0, "move_timeout": 30.0, "poll": 1.0, "settle": 0}
    ENTRY = {"id": "f", "file": "f.mkv", "expect": {"duration_s": 20}}

    def play(self, position_ms):
        clock = FakeClock()
        target = ScriptedTarget(clock, position_ms)
        with mock.patch.object(matrix, "call", target.call), mock.patch.object(matrix, "listed", target.listed), \
                mock.patch.object(matrix, "log"):
            result = matrix.play_one("http://pi", "tv", self.ENTRY, "http://harness/f.mkv", self.OPTIONS, matrix.ServeStats(), clock)
        return result, clock.time() - 1000.0

    def test_a_target_that_sits_at_zero_for_nine_seconds_then_plays_at_real_time_is_a_pass_with_its_start_delay(self):
        result, _ = self.play(lambda s: 0 if s < 9 else int((s - 9) * 1000))
        self.assertEqual(matrix.PLAYS, result["mark"], result["text"])
        self.assertIsNotNone(result.get("startDelaySec"), "the start delay must be recorded")
        self.assertAlmostEqual(9.0, result["startDelaySec"], delta=1.5)

    def test_the_hold_is_watched_after_the_first_movement_not_after_playing(self):
        result, _ = self.play(lambda s: 0 if s < 9 else int((s - 9) * 1000))
        last = result["samples"][-1][0]
        self.assertGreaterEqual(last - result["startDelaySec"], 14.0, "hold means 15 s after the first movement")

    def test_a_target_that_never_moves_is_stuck_and_the_wait_is_capped(self):
        result, elapsed = self.play(lambda s: 0)
        self.assertEqual(matrix.STUCK, result["mark"], result["text"])
        self.assertIsNone(result.get("startDelaySec", "missing"), "a target that never moved has no start delay")
        self.assertLess(elapsed, 45.0, "the wait for a first movement is capped by the move timeout, not the hold or the start timeout")

    def test_a_target_that_crawls_at_a_third_of_real_time_after_starting_is_stuck(self):
        result, _ = self.play(lambda s: 0 if s < 3 else int((s - 3) * 300))
        self.assertEqual(matrix.STUCK, result["mark"], result["text"])
        self.assertIsNotNone(result.get("startDelaySec"))
        self.assertAlmostEqual(3.0, result["startDelaySec"], delta=1.5)

    def test_a_target_that_plays_from_the_first_second_has_a_start_delay_of_about_one_poll(self):
        result, _ = self.play(lambda s: int(s * 1000))
        self.assertEqual(matrix.PLAYS, result["mark"], result["text"])
        self.assertLessEqual(result["startDelaySec"], 1.5)

    def test_the_report_shows_the_start_delay_next_to_the_mark_and_in_the_json(self):
        result, _ = self.play(lambda s: 0 if s < 9 else int((s - 9) * 1000))
        entry = dict(self.ENTRY, expect={"duration_s": 20, "audio": [{"codec": "aac", "channels": 2}], "subtitles": [],
                                         "video": {"codec": "h264", "width": 1280, "height": 720}})
        with tempfile.TemporaryDirectory() as out:
            matrix.write_report(out, [entry], {"f": {"tv": result}}, [("tv", None)], {"tv": {"target": {"label": "TV"}}}, time.time())
            document = json.loads((pathlib.Path(out) / "pi-cast-matrix.json").read_text())
            table = (pathlib.Path(out) / "pi-cast-matrix.md").read_text()
        self.assertAlmostEqual(result["startDelaySec"], document["files"][0]["results"]["tv"]["startDelaySec"])
        self.assertIn("%s %.1f s" % (matrix.PLAYS, result["startDelaySec"]), table)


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
        moving = [(float(s), 1000 + s * 1000) for s in range(0, 11)]
        self.assertEqual(matrix.PLAYS, matrix.classify(True, moving, None, None)[0])
        self.assertEqual(matrix.SOUND_ONLY, matrix.classify(True, moving, "x gets sound only: its video is AV1", None)[0])
        self.assertEqual(matrix.NOTE, matrix.classify(True, moving, "something else", None)[0])
        self.assertEqual(matrix.STUCK, matrix.classify(True, [(float(s), 1000) for s in range(0, 11)], None, None)[0])
        self.assertEqual(matrix.STUCK, matrix.classify(True, [(0.0, 1000), (10.0, 1100)], None, None)[0],
                         "one movement at the very end leaves no rate to judge")
        self.assertEqual(matrix.PLAYS, matrix.classify(True, [(float(s), 0 if s < 9 else (s - 9) * 1000) for s in range(0, 16)], None, None)[0],
                         "nine seconds of start-up then real time is a pass")
        self.assertAlmostEqual(9.0, matrix.start_delay([(float(s), 0 if s < 9 else (s - 9) * 1000 + 500) for s in range(0, 16)]))
        self.assertIsNone(matrix.start_delay([(0.0, 0), (1.0, 0)]))
        self.assertEqual(matrix.FAILS, matrix.classify(False, [], "couldn't start", None)[0])
        self.assertEqual(matrix.FAILS, matrix.classify(False, [], None, {"reason": "off"})[0])


if __name__ == "__main__":
    unittest.main()
