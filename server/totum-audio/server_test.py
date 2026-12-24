"""The audio service against a fake ffmpeg: what is made once is kept, and what failed is made again.

Run: python3 server/totum-audio/server_test.py (preflight finds and runs it, so CI does too).
"""
import os
import shutil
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
echo started >> "$FAKE_FFMPEG_DIR/starts"
mode=$(cat "$FAKE_FFMPEG_DIR/mode")
[ "$mode" = fails ] && exit 1
echo sound > "$dir/index0.ts"
printf '#EXTM3U\\nindex0.ts\\n' > "$out"
[ "$mode" = goes-on ] && exec sleep 60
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
        threading.Thread(target=http.serve_forever, daemon=True).start()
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
            return e.code, e.read()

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

        server.reap_once(time.time() + server.IDLE_SECONDS + 60)

        self.assertEqual(["def-2"], list(server._jobs))
        self.assertFalse(os.path.exists(os.path.join(server.WORK, "abc-1")))

    def test_looking_at_another_torrent_does_not_take_the_place_of_the_one_played_last(self):
        self.ffmpeg("finishes")
        self.play_to_the_end("abc-1")
        self.assertEqual(202, self.get("def/2/start")[0])
        server._jobs["def-2"].proc.wait(timeout=20)

        server.reap_once(time.time() + server.IDLE_SECONDS + 60)

        self.assertEqual(["abc-1"], list(server._jobs))


if __name__ == "__main__":
    unittest.main()
