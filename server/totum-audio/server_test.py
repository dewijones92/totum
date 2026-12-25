"""The audio service against a fake ffmpeg: what is made once is kept, and what failed is made again.

Run: python3 server/totum-audio/server_test.py (preflight finds and runs it, so CI does too).
"""
import os
import re
import shutil
import signal
import socket
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import server  # noqa: E402

FAKE_FFMPEG = """#!/bin/sh
for out; do :; done
dir=$(dirname "$out")
echo $$ >> "$FAKE_FFMPEG_DIR/starts"
mode=$(cat "$FAKE_FFMPEG_DIR/mode")
[ "$mode" = fails ] && exit 1
if [ "$mode" = goes-on ]; then
  trap 'echo sound > "$dir/index1.ts"; printf "#EXTINF:6.0,\\nindex1.ts\\n#EXT-X-ENDLIST\\n" >> "$out"; exit 255' TERM
fi
echo sound > "$dir/index0.ts"
printf '#EXTM3U\\n#EXTINF:6.0,\\nindex0.ts\\n' > "$out"
while [ "$mode" = goes-on ]; do sleep 0.05; done
[ "$mode" = finds-the-room-full ] && { : > "$out"; exit 0; }
printf '#EXT-X-ENDLIST\\n' >> "$out"
[ "$mode" = breaks-off ] && echo '[http @ 0x1] Stream ends prematurely at 100, should be 300' >&2
[ "$mode" = grumbles ] && echo '[hls @ 0x1] non monotonically increasing dts to muxer' >&2
exit 0
"""


class AudioServiceTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir, ignore_errors=True)
        ffmpeg = os.path.join(self.dir, "ffmpeg")
        with open(ffmpeg, "w") as f:
            f.write(FAKE_FFMPEG)
        os.chmod(ffmpeg, 0o755)
        old_path = os.environ["PATH"]
        self.addCleanup(os.environ.__setitem__, "PATH", old_path)
        os.environ["PATH"] = self.dir + os.pathsep + old_path
        os.environ["FAKE_FFMPEG_DIR"] = self.dir
        server.WORK = os.path.join(self.dir, "work")
        self.addCleanup(self.stop_jobs)
        http = ThreadingHTTPServer(("127.0.0.1", 0), server.Handler)
        self.base = f"http://127.0.0.1:{http.server_address[1]}/audio"
        threading.Thread(target=http.serve_forever, args=(0.02,), daemon=True).start()
        self.addCleanup(http.server_close)
        self.addCleanup(http.shutdown)

    def stop_jobs(self):
        for job in list(server._jobs.values()):
            job.stop()
        server._jobs.clear()

    def ffmpeg(self, mode):
        with open(os.path.join(self.dir, "mode"), "w") as f:
            f.write(mode)

    def starts(self):
        with open(os.path.join(self.dir, "starts")) as f:
            return len(f.readlines())

    def get(self, path):
        try:
            with urllib.request.urlopen(f"{self.base}/{path}", timeout=20) as reply:
                return reply.status, reply.read()
        except urllib.error.HTTPError as e:
            with e:
                return e.code, e.read()

    def make(self, key, megabytes):
        """What ffmpeg would have made by now. The room is counted in bytes, so a file with a hole will do."""
        with open(os.path.join(server.WORK, key, "index9.ts"), "wb") as f:
            f.truncate(megabytes * server.MB)

    def playing(self, key):
        self.ffmpeg("goes-on")
        self.assertEqual(200, self.get(f"{key.replace('-', '/')}/index.m3u8")[0])
        return server._jobs[key]

    def is_held(self, job):
        with open(f"/proc/{job.proc.pid}/stat") as f:
            return f.read().rsplit(")", 1)[1].split()[0] == "T"

    def wait_until(self, what):
        until = time.time() + 10
        while not what() and time.time() < until:
            time.sleep(0.02)
        self.assertTrue(what())

    def play_to_the_end(self, key):
        self.assertEqual(200, self.get(f"{key.replace('-', '/')}/index.m3u8")[0])
        server._jobs[key].proc.wait(timeout=20)

    def test_a_finished_audio_is_served_again_and_not_made_again(self):
        self.ffmpeg("finishes")
        self.play_to_the_end("abc-1")

        self.assertEqual((200, b"sound\n"), self.get("abc/1/index0.ts"))
        self.assertEqual(200, self.get("abc/1/index.m3u8")[0])
        self.assertEqual(1, self.starts())

    def test_a_failed_ffmpeg_is_started_again(self):
        self.ffmpeg("fails")
        self.assertEqual(502, self.get("abc/1/index.m3u8")[0])
        self.ffmpeg("finishes")

        self.assertEqual(200, self.get("abc/1/index.m3u8")[0])
        self.assertEqual(2, self.starts())

    def test_an_audio_cut_short_by_a_broken_stream_is_made_again(self):
        self.ffmpeg("breaks-off")
        self.play_to_the_end("abc-1")
        self.assertEqual(0, server._jobs["abc-1"].proc.returncode)
        self.ffmpeg("finishes")

        self.assertEqual(200, self.get("abc/1/index.m3u8")[0])
        self.assertEqual(2, self.starts())
        self.assertEqual(200, self.get("abc/1/index.m3u8")[0])
        self.assertEqual(2, self.starts())

    def test_a_complaint_that_is_not_about_the_stream_does_not_make_it_again(self):
        self.ffmpeg("grumbles")
        self.play_to_the_end("abc-1")

        self.assertEqual(200, self.get("abc/1/index.m3u8")[0])
        self.assertEqual(1, self.starts())

    def test_a_long_pause_keeps_the_finished_audio_played_last(self):
        self.ffmpeg("finishes")
        self.play_to_the_end("abc-1")

        server.reap_once(time.time() + server.KEEP_SECONDS - 60)
        self.assertEqual((200, b"sound\n"), self.get("abc/1/index0.ts"))
        self.assertEqual(1, self.starts())

        server.reap_once(time.time() + server.KEEP_SECONDS + 60)
        self.assertEqual({}, server._jobs)
        self.assertFalse(os.path.exists(os.path.join(server.WORK, "abc-1")))

    def test_an_abandoned_unfinished_one_is_stopped_after_the_idle_time(self):
        self.ffmpeg("goes-on")
        self.assertEqual(200, self.get("abc/1/index.m3u8")[0])
        job = server._jobs["abc-1"]

        server.reap_once(time.time() + server.IDLE_SECONDS - 60)
        self.assertTrue(job.alive)
        server.reap_once(time.time() + server.IDLE_SECONDS + 60)

        self.assertFalse(job.alive)
        self.assertEqual({}, server._jobs)

    def test_only_the_last_one_played_is_kept(self):
        self.ffmpeg("finishes")
        self.play_to_the_end("abc-1")
        self.play_to_the_end("def-2")

        server.reap_once(time.time() + server.HEARD_SECONDS_WHOLE + 60)

        self.assertEqual(["def-2"], list(server._jobs))
        self.assertFalse(os.path.exists(os.path.join(server.WORK, "abc-1")))

    def test_looking_at_another_torrent_does_not_take_the_place_of_the_one_played_last(self):
        self.ffmpeg("finishes")
        self.play_to_the_end("abc-1")
        self.assertEqual(202, self.get("def/2/start")[0])
        server._jobs["def-2"].proc.wait(timeout=20)

        server.reap_once(time.time() + server.IDLE_SECONDS + 60)

        self.assertEqual(["abc-1"], list(server._jobs))

    def test_a_sound_that_fills_the_room_is_stopped_and_its_playlist_says_so(self):
        job = self.playing("abc-1")
        self.make("abc-1", server.ROOM_BYTES // server.MB - 1)
        server.keep_room(time.time())
        self.assertFalse(job.told_to_stop)

        self.make("abc-1", server.ROOM_BYTES // server.MB)
        server.keep_room(time.time())
        job.proc.wait(timeout=10)

        playlist = b"#EXTM3U\n#EXTINF:6.0,\nindex0.ts\n#EXTINF:6.0,\nindex1.ts\n#EXT-X-TOTUM-NO-MORE-ROOM\n"
        self.assertEqual((200, playlist), self.get("abc/1/index.m3u8"))
        self.assertEqual(202, self.get("abc/1/start")[0])
        self.assertEqual((200, b"sound\n"), self.get("abc/1/index1.ts"))
        self.assertEqual(1, self.starts())

    def test_the_token_goes_on_the_pieces_of_a_sound_that_ran_out_and_not_on_its_last_line(self):
        job = self.playing("abc-1")
        self.make("abc-1", server.ROOM_BYTES // server.MB)
        server.keep_room(time.time())
        job.proc.wait(timeout=10)

        playlist = b"#EXTM3U\n#EXTINF:6.0,\nindex0.ts?t=1\n#EXTINF:6.0,\nindex1.ts?t=1\n#EXT-X-TOTUM-NO-MORE-ROOM\n"
        self.assertEqual((200, playlist), self.get("abc/1/index.m3u8?t=1"))

    def test_a_whole_sound_keeps_its_end_mark_and_says_nothing_of_room(self):
        self.ffmpeg("finishes")
        self.play_to_the_end("abc-1")
        self.make("abc-1", server.ROOM_BYTES // server.MB)
        server.keep_room(time.time())

        self.assertEqual((200, b"#EXTM3U\n#EXTINF:6.0,\nindex0.ts\n#EXT-X-ENDLIST\n"), self.get("abc/1/index.m3u8"))

    def test_an_ffmpeg_that_ended_well_with_an_empty_playlist_did_not_finish(self):
        self.ffmpeg("finds-the-room-full")
        self.play_to_the_end("abc-1")
        self.assertTrue(server._jobs["abc-1"].failed)
        self.ffmpeg("finishes")

        self.assertIn(b"index0.ts", self.get("abc/1/index.m3u8")[1])

    def test_a_long_pause_keeps_a_sound_that_ran_out(self):
        job = self.playing("abc-1")
        self.make("abc-1", server.ROOM_BYTES // server.MB)
        server.keep_room(time.time())
        job.proc.wait(timeout=10)

        server.reap_once(time.time() + server.KEEP_SECONDS - 60)

        self.assertEqual(["abc-1"], list(server._jobs))

    def test_one_that_was_only_looked_at_goes_first_when_the_room_is_full(self):
        heard = self.playing("abc-1")
        self.assertEqual(202, self.get("def/2/start")[0])
        self.make("abc-1", server.ROOM_BYTES // server.MB - 10)
        self.make("def-2", 10)

        server.keep_room(time.time())

        self.assertEqual(["abc-1"], list(server._jobs))
        self.assertFalse(heard.told_to_stop or self.is_held(heard))

    def test_the_film_listened_to_before_goes_and_the_new_one_goes_on(self):
        self.playing("abc-1")
        new = self.playing("def-2")
        self.make("abc-1", server.ROOM_BYTES // server.MB - 50)
        self.make("def-2", 50)
        now = time.time()
        server.keep_room(now)
        self.assertEqual(["abc-1", "def-2"], list(server._jobs))
        self.wait_until(lambda: self.is_held(new))

        new.played = now + server.HEARD_SECONDS_OPEN
        server.keep_room(now + server.HEARD_SECONDS_OPEN + 1)

        self.assertEqual(["def-2"], list(server._jobs))
        self.wait_until(lambda: not self.is_held(new))
        self.assertFalse(new.told_to_stop)

    def test_two_films_heard_at_once_both_keep_every_piece_and_the_new_one_does_not_wait_for_ever(self):
        first = self.playing("abc-1")
        self.make("abc-1", server.ROOM_BYTES // server.MB)
        server.keep_room(time.time())
        first.proc.wait(timeout=10)
        second = self.playing("def-2")
        self.make("def-2", server.START_BYTES // server.MB - 1)
        now = time.time()
        server.keep_room(now)
        self.assertFalse(self.is_held(second), "it may always make its start")

        self.make("def-2", server.START_BYTES // server.MB)
        for second_on in range(server.HEARD_SECONDS_OPEN + 2):
            first.played = second.played = now + second_on
            server.keep_room(now + second_on)

        second.proc.wait(timeout=10)
        self.assertEqual(["abc-1", "def-2"], list(server._jobs))
        for key in ("abc/1", "def/2"):
            self.assertIn(server.NO_MORE_ROOM, self.get(f"{key}/index.m3u8")[1])
            self.assertEqual((200, b"sound\n"), self.get(f"{key}/index0.ts"))

    def test_the_film_listened_to_first_has_the_whole_room_whatever_the_second_does(self):
        first = self.playing("abc-1")
        second = self.playing("def-2")
        self.make("abc-1", 100)
        self.make("def-2", server.START_BYTES // server.MB + 10)
        now = time.time()
        for megabytes in (100, 300, server.ROOM_BYTES // server.MB - 1):
            self.make("abc-1", megabytes)
            for _ in range(server.HEARD_SECONDS_OPEN):
                now += 1
                first.played = second.played = now
                server.keep_room(now)
                self.assertFalse(first.told_to_stop or first.waiting_since, f"the first at {megabytes} MB")
        self.assertFalse(self.is_held(first))
        self.assertTrue(second.told_to_stop)

        self.make("abc-1", server.ROOM_BYTES // server.MB)
        server.keep_room(now)

        self.assertTrue(first.told_to_stop)

    def test_a_second_film_goes_on_when_the_first_is_whole_and_both_fit(self):
        self.ffmpeg("finishes")
        self.play_to_the_end("abc-1")
        self.make("abc-1", 100)
        second = self.playing("def-2")
        self.make("def-2", 300)

        server.keep_room(time.time())

        self.assertEqual(["abc-1", "def-2"], list(server._jobs))
        self.assertFalse(second.told_to_stop or second.waiting_since)

    def test_the_first_film_is_still_the_first_when_a_broken_stream_makes_it_again(self):
        self.ffmpeg("breaks-off")
        self.play_to_the_end("abc-1")
        second = self.playing("def-2")
        first = self.playing("abc-1")
        self.assertEqual(3, self.starts())
        self.make("abc-1", server.START_BYTES // server.MB + 1)
        self.make("def-2", server.START_BYTES // server.MB + 1)

        server.keep_room(time.time())

        self.assertFalse(first.waiting_since)
        self.assertTrue(second.waiting_since)

    def beside_a_whole_film_that_is_heard_all_the_while(self, seconds, fetched_all):
        self.ffmpeg("finishes")
        self.play_to_the_end("abc-1")
        self.make("abc-1", server.ROOM_BYTES // server.MB - 10)
        second = self.playing("def-2")
        self.make("def-2", server.START_BYTES // server.MB)
        if fetched_all:
            self.assertEqual(200, self.get("def/2/index0.ts")[0])
        now = time.time()
        for second_on in range(seconds):
            server._jobs["abc-1"].played = second.played = now + second_on
            server.keep_room(now + second_on)
        return second

    def test_a_held_film_with_pieces_left_to_fetch_waits_for_as_long_as_a_whole_one_counts_as_heard(self):
        held = self.beside_a_whole_film_that_is_heard_all_the_while(server.HEARD_SECONDS_WHOLE, fetched_all=False)

        self.assertFalse(held.told_to_stop)
        self.assertTrue(self.is_held(held))

    def test_a_held_film_whose_listener_has_fetched_all_there_is_says_so_before_the_player_runs_dry(self):
        held = self.beside_a_whole_film_that_is_heard_all_the_while(server.HEARD_SECONDS_OPEN + 2, fetched_all=True)

        self.assertTrue(held.told_to_stop)

    def test_the_time_a_film_waited_before_anyone_played_it_does_not_count(self):
        first = self.playing("abc-1")
        self.assertEqual(202, self.get("def/2/start")[0])
        warmed_up = server._jobs["def-2"]
        self.make("def-2", server.START_BYTES // server.MB)
        now = time.time()
        for second_on in range(200):
            first.played = now + second_on
            server.keep_room(now + second_on)
        self.wait_until(lambda: self.is_held(warmed_up))

        warmed_up.played = warmed_up.first_played = now + 200
        server.keep_room(now + 200)

        self.assertFalse(warmed_up.told_to_stop)

    def test_a_sound_whose_stream_broke_off_is_never_said_to_be_whole(self):
        self.ffmpeg("breaks-off")
        self.play_to_the_end("abc-1")
        job = server._jobs["abc-1"]
        with open(os.path.join(job.dir, "index.m3u8"), "rb") as f:
            made = f.read()

        self.assertIn(server.END, made)
        self.assertEqual(b"#EXTM3U\n#EXTINF:6.0,\nindex0.ts\n", job.playlist(made))

    def test_stopping_the_service_leaves_no_held_ffmpeg_behind(self):
        self.ffmpeg("goes-on")
        with socket.socket() as free:
            free.bind(("127.0.0.1", 0))
            port = free.getsockname()[1]
        service = subprocess.Popen(
            [sys.executable, server.__file__],
            env={**os.environ, "PORT": str(port), "WORK_DIR": server.WORK},
        )
        self.addCleanup(service.kill)
        self.base = f"http://127.0.0.1:{port}/audio"
        self.wait_until(lambda: self.answers("abc/1/index.m3u8"))
        with open(os.path.join(self.dir, "starts")) as f:
            ffmpeg = int(f.read())
        os.kill(ffmpeg, signal.SIGSTOP)

        service.terminate()

        self.assertEqual(0, service.wait(timeout=10))
        self.wait_until(lambda: not os.path.exists(f"/proc/{ffmpeg}"))

    def answers(self, path):
        try:
            return self.get(path)[0] == 200
        except OSError:
            return False

    def test_a_whole_sound_with_minutes_of_it_held_by_the_player_is_still_heard(self):
        self.ffmpeg("finishes")
        self.play_to_the_end("abc-1")
        self.playing("def-2")
        self.make("def-2", server.ROOM_BYTES // server.MB)
        now = time.time() + 240
        server._jobs["def-2"].played = server._jobs["def-2"].touched = now

        server.keep_room(now)
        server.reap_once(now)

        self.assertEqual(["abc-1", "def-2"], list(server._jobs))

    def test_a_job_that_waits_can_be_stopped(self):
        self.playing("abc-1")
        waiting = self.playing("def-2")
        self.make("abc-1", server.ROOM_BYTES // server.MB)
        self.make("def-2", server.START_BYTES // server.MB)
        server.keep_room(time.time())
        self.wait_until(lambda: self.is_held(waiting))

        before = time.time()
        waiting.stop()

        self.assertLess(time.time() - before, 4)
        self.assertFalse(waiting.alive)
        self.assertFalse(os.path.exists(f"/proc/{waiting.proc.pid}"))

    def test_the_room_is_smaller_than_the_tmpfs_it_is_in(self):
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "docker-compose.yml")) as f:
            tmpfs = int(re.search(r"/tmp/totum-audio:size=(\d+)m", f.read()).group(1))

        self.assertLessEqual((server.ROOM_BYTES + server.START_BYTES + server.SPARE_BYTES) // server.MB, tmpfs - 16)

    def test_the_phone_reads_the_line_this_service_writes(self):
        phone = os.path.join(
            os.path.dirname(os.path.abspath(__file__)), "../../core/playback/src/main/kotlin",
            "com/dewijones92/totum/playback/SoundOnlyRanOut.kt",
        )
        with open(phone) as f:
            self.assertIn(f'"{server.NO_MORE_ROOM.decode()}"', f.read())


if __name__ == "__main__":
    unittest.main()
