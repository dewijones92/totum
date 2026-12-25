"""The audio service with the real ffmpeg of its own image. It knows a broken stream by three sentences that ffmpeg says,
and it holds and ends a real process, so the fake one in server_test.py cannot show that either still works.

Run inside the image, as .github/workflows/totum-audio.yml does. The films are tones made here, and what stands in for
the torrent server is below: nothing leaves the container. Most of the time is waiting, so each test has a process of its
own beside the others. With the name of one (`RealFfmpegCheck.test_…`) only that one runs.
"""
import hashlib
import importlib.util
import os
import re
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

spec = importlib.util.spec_from_file_location("server", os.environ.get("SERVER_PY", "/app/server.py"))
server = importlib.util.module_from_spec(spec)
spec.loader.exec_module(server)

MB = server.MB
FILMS = {}
AT_ONCE = 4
# For each of server.CUT_SHORT, in its order: a film and a break that makes ffmpeg say it.
SAID_WHEN = (("short", "closed"), ("transport", "reset"), ("short", "reset"))


def make_film(name, seconds, tone, container="mka"):
    path = FILMS[name] = os.path.join(os.environ["FILMS_DIR"], f"{name}.{container}")
    if os.path.exists(path):
        return
    subprocess.run(
        ["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", f"sine=frequency={tone}:duration={seconds}",
         "-ac", "6", "-c:a", "ac3", "-b:a", "640k", path],
        check=True,
    )


def setUpModule():
    if "FILMS_DIR" not in os.environ:
        os.environ["FILMS_DIR"] = tempfile.mkdtemp()
    make_film("long", 260, 440)
    make_film("short", 100, 660)
    make_film("transport", 100, 660, "ts")


class StandIn(BaseHTTPRequestHandler):
    """A film over HTTP at a steady pace, from any place in it. It can break off, politely or not."""

    pace = 2 * MB
    breaks = {}
    open = {}

    def log_message(self, *args):
        pass

    def do_GET(self):
        name = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)["link"][0]
        size = os.path.getsize(FILMS[name])
        begins = int(re.match(r"bytes=(\d+)-", self.headers.get("Range", "bytes=0-")).group(1))
        self.send_response(206 if "Range" in self.headers else 200)
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(size - begins))
        self.send_header("Content-Range", f"bytes {begins}-{size - 1}/{size}")
        self.end_headers()
        self.open.setdefault(name, []).append(self.connection)
        with open(FILMS[name], "rb") as film:
            film.seek(begins)
            while part := film.read(self.pace // 20):
                try:
                    self.wfile.write(part)
                except OSError:
                    return
                how = self.breaks.get(name)
                if how and begins < size // 2 < film.tell():
                    del self.breaks[name]
                    return break_off(self.connection, how)
                time.sleep(0.05)


def break_off(connection, how):
    if how == "reset":
        connection.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
        connection.shutdown(socket.SHUT_RDWR)
    else:
        connection.shutdown(socket.SHUT_WR)


class Listener:
    """A player: it asks for the playlist again and again, and remembers each length it was told is the whole."""

    def __init__(self, case, film, fetches=False):
        self.case, self.film, self.fetches = case, film, fetches
        self.said_whole, self.listens, self.fetched = [], True, set()
        self.thread = threading.Thread(target=self.run, daemon=True)
        self.thread.start()

    def stop(self):
        self.listens = False
        self.thread.join(timeout=60)

    def run(self):
        while self.listens:
            try:
                playlist = self.case.get(f"{self.film}/1/index.m3u8")
                if server.END in playlist:
                    self.said_whole.append(length_of(playlist))
                for piece in pieces_of(playlist) if self.fetches else ():
                    if piece not in self.fetched:
                        self.case.get(f"{self.film}/1/{piece}")
                        self.fetched.add(piece)
            except OSError as e:
                print(f"{self.film}: {e}", flush=True)
            time.sleep(0.3)


def pieces_of(playlist):
    return [line for line in playlist.decode().splitlines() if line.endswith(".ts")]


def length_of(playlist):
    return round(sum(float(second) for second in re.findall(r"#EXTINF:([\d.]+)", playlist.decode())), 1)


class RealFfmpegCheck(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        films = ThreadingHTTPServer(("127.0.0.1", 0), StandIn)
        service = ThreadingHTTPServer(("127.0.0.1", 0), server.Handler)
        for http in (films, service):
            threading.Thread(target=http.serve_forever, daemon=True).start()
        server.TORRSERVER = f"http://127.0.0.1:{films.server_address[1]}"
        cls.base = f"http://127.0.0.1:{service.server_address[1]}/audio"
        threading.Thread(target=server.look_after, daemon=True).start()

    def setUp(self):
        server.ROOM_BYTES, server.START_BYTES, server.SPARE_BYTES = 12 * MB, 4 * MB, 4 * MB
        server.HEARD_SECONDS_OPEN, server.HEARD_SECONDS_WHOLE = 6, 60
        self.listeners = []
        StandIn.breaks, StandIn.open, StandIn.pace = {}, {}, 2 * MB

    def tearDown(self):
        for listener in self.listeners:
            listener.stop()
        with server._lock:
            for job in list(server._jobs.values()):
                server._drop(job, "the test is over")
        self.assertEqual([], self.ffmpegs(), "an ffmpeg was left behind")

    def ffmpegs(self):
        return [line for line in subprocess.run(["ps", "-o", "stat,args"], capture_output=True, text=True).stdout.splitlines()
                if f"{server.WORK}/" in line and not line.startswith("Z")]

    def get(self, path):
        with urllib.request.urlopen(f"{self.base}/{path}", timeout=60) as reply:
            return reply.read()

    def listen(self, film, **how):
        listener = Listener(self, film, **how)
        self.listeners.append(listener)
        self.wait_until(lambda: f"{film}-1" in server._jobs, "it never began")
        return listener, server._jobs[f"{film}-1"]

    def wait_until(self, what, otherwise, seconds=40):
        until = time.time() + seconds
        while not what():
            self.assertLess(time.time(), until, otherwise)
            time.sleep(0.1)

    def the_sound(self, film):
        """Decodes what a player gets. Every piece must be there, and as long as the playlist says."""
        playlist = self.get(f"{film}/1/index.m3u8")
        folder = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, folder)
        for piece in pieces_of(playlist):
            data = self.get(f"{film}/1/{piece}")
            self.assertTrue(data, f"{piece} is empty")
            with open(os.path.join(folder, piece), "wb") as f:
                f.write(data)
        with open(os.path.join(folder, "all.m3u8"), "wb") as f:
            f.write(playlist.replace(server.END, b"") + server.END + b"\n")
        decoded = subprocess.run(
            ["ffmpeg", "-v", "error", "-i", f.name, "-f", "s16le", "-ac", "1", "-ar", "8000", "-"], capture_output=True,
        )
        self.assertEqual(b"", decoded.stderr)
        self.assertAlmostEqual(length_of(playlist), len(decoded.stdout) / 16_000, delta=0.3)
        print(f"{film}: {len(pieces_of(playlist))} pieces, {length_of(playlist)} s, ends in {playlist.splitlines()[-1]}")
        return playlist, hashlib.md5(decoded.stdout).hexdigest()

    def test_a_sound_that_fills_the_room_is_stopped_with_every_piece_whole_and_its_playlist_says_so(self):
        listener, job = self.listen("long")
        self.wait_until(lambda: not job.alive, "it was never stopped")

        self.assertTrue(job.ran_out)
        playlist, _ = self.the_sound("long")
        self.assertEqual(server.NO_MORE_ROOM, playlist.splitlines()[-1])
        self.assertEqual([], listener.said_whole)

    def test_a_film_that_was_held_sounds_the_same_as_one_that_never_waited(self):
        first, long = self.listen("long")
        self.wait_until(lambda: long.size > MB, "nothing was made")
        first.stop()
        _, short = self.listen("short")
        self.wait_until(lambda: short.waiting_since, "it was never held")
        self.assertTrue([line for line in self.ffmpegs() if line.startswith("T")], self.ffmpegs())
        self.wait_until(lambda: short.finished, "it never went on")
        held = self.the_sound("short")

        with server._lock:
            server._drop(short, "made again without a wait")
        _, straight = self.listen("short")
        self.wait_until(lambda: straight.finished, "it was never whole")

        self.assertEqual(held, self.the_sound("short"))
        self.assertEqual(100, round(length_of(held[0])))

    def test_the_film_listened_to_first_is_never_held_and_the_second_is_not_held_for_ever(self):
        _, first = self.listen("long")
        self.wait_until(lambda: first.size > MB, "nothing was made")
        _, second = self.listen("short")
        held = []
        self.wait_until(lambda: held.append(first.waiting_since) or not (first.alive or second.alive), "held for ever")

        self.assertEqual({None}, set(held))
        self.assertTrue(first.ran_out and second.ran_out)
        self.assertGreaterEqual(first.size, server.ROOM_BYTES)
        for film in ("long", "short"):
            self.assertEqual(server.NO_MORE_ROOM, self.the_sound(film)[0].splitlines()[-1])

    def test_a_second_film_says_so_soon_once_its_listener_has_fetched_all_of_it(self):
        server.ROOM_BYTES = 10 * MB
        _, first = self.listen("short")
        self.wait_until(lambda: first.finished, "the first was never whole")
        _, second = self.listen("long", fetches=True)
        self.wait_until(lambda: second.waiting_since, "it was never held")
        since = second.waiting_since

        self.wait_until(lambda: second.ran_out, "its playlist never said so", seconds=server.HEARD_SECONDS_WHOLE / 2)

        self.assertGreater(time.time() - since, server.HEARD_SECONDS_OPEN)
        self.assertEqual(server.NO_MORE_ROOM, self.get("long/1/index.m3u8").splitlines()[-1])

    def test_a_film_whose_stream_is_closed_while_it_is_held_is_made_again_and_never_called_whole_before(self):
        self.breaks_off_while_held("closed")

    def test_a_film_whose_stream_is_reset_while_it_is_held_is_made_again_and_never_called_whole_before(self):
        self.breaks_off_while_held("reset")

    def breaks_off_while_held(self, how):
        first, long = self.listen("long")
        self.wait_until(lambda: long.size > MB, "nothing was made")
        first.stop()
        listener, held = self.listen("short")
        self.wait_until(lambda: held.waiting_since, "it was never held")
        break_off(StandIn.open["short"][-1], how)
        self.wait_until(lambda: not held.alive, "it never went on")
        self.assertTrue(held.failed, "it does not count as broken off")

        self.wait_until(lambda: listener.said_whole, "it was never whole")

        self.assertEqual({100}, {round(length) for length in listener.said_whole})

    def test_the_first_film_keeps_its_place_when_its_stream_breaks_off_and_it_is_made_again(self):
        StandIn.breaks = {"long": "closed"}
        _, broken = self.listen("long")
        self.wait_until(lambda: broken.size > MB, "nothing was made")
        _, second = self.listen("short")
        self.wait_until(lambda: broken.failed, "it never broke off")
        self.wait_until(lambda: server._jobs["long-1"] is not broken, "it was never made again")
        again, held = server._jobs["long-1"], []

        self.wait_until(lambda: held.append(again.waiting_since) or not again.alive, "it was never made")

        self.assertEqual({None}, set(held))
        self.assertGreaterEqual(again.size, server.ROOM_BYTES)

    def test_each_sentence_the_service_looks_for_is_one_that_this_ffmpeg_says(self):
        """Each alone: ffmpeg mostly says two of them at once, and the other one would hide that one has changed."""
        StandIn.pace = 40 * MB
        sentences = server.CUT_SHORT
        self.addCleanup(setattr, server, "CUT_SHORT", sentences)
        for sentence, (film, how) in zip(sentences, SAID_WHEN, strict=True):
            with self.subTest(sentence.decode()):
                server.CUT_SHORT = (sentence,)
                StandIn.breaks = {film: how}
                job = server.Job(f"{film}-1", film, "1")
                self.addCleanup(job.stop)
                job.proc.wait(timeout=20)

                self.assertEqual(0, job.proc.returncode, "it no longer ends well, so the sentences may not be needed")
                self.assertTrue(job.failed, f"a {film} film whose stream is {how} half way counts as whole")
                with open(os.path.join(job.dir, "index.m3u8"), "rb") as made:
                    body = made.read()
                self.assertIn(server.END, body, "ffmpeg no longer marks a broken sound as whole, so nothing needs to hide it")
                self.assertNotIn(server.END, job.playlist(body))


def run_side_by_side():
    names = unittest.defaultTestLoader.getTestCaseNames(RealFfmpegCheck)
    setUpModule()

    def run(name):
        return subprocess.run(
            [sys.executable, __file__, f"RealFfmpegCheck.{name}"], capture_output=True, text=True,
            env={**os.environ, "WORK_DIR": os.path.join(server.WORK, name)},
        )

    with ThreadPoolExecutor(AT_ONCE) as pool:
        results = list(pool.map(run, names))
    for result in results:
        print(f"{result.stderr.strip()}\n\n{result.stdout.strip()}\n")
    red = [name for name, result in zip(names, results) if result.returncode != 0]
    print(f"{len(names)} tests, red: {', '.join(red) or 'none'}")
    return 1 if red else 0


if __name__ == "__main__":
    if sys.argv[1:]:
        unittest.main(verbosity=2)
    sys.exit(run_side_by_side())
