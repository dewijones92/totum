#!/usr/bin/env python3
"""Audio-only HLS for TorrServer streams — the data-saving half of Listen mode.

A torrent is one file carrying both tracks, so a phone listening to one still pulls the video.
Measured on this Pi: 15.2 MB/min for the whole stream against 2.1 MB/min for the audio alone.
This remuxes the audio out (a stream COPY, never a transcode) and serves it as HLS, which
ExoPlayer can seek natively — a piped remux cannot, and that was the only real objection.

One ffmpeg per hash:index, started on demand and reaped when nobody is listening. The reaping
is the part that matters: an orphaned ffmpeg per abandoned tap would be a slow leak on a Pi
that is 88% full. What was listened to last is kept longer once it is whole, so a long pause
does not make it all again.

The pieces live in a room of fixed size. ffmpeg does not notice a full one: it exits 0 and leaves an
empty playlist. So it is stopped before that, and the playlist then says so in a line of its own.
"""
import os
import shutil
import signal
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

TORRSERVER = os.environ.get("TORRSERVER", "http://localhost:8090")
WORK = os.environ.get("WORK_DIR", "/tmp/totum-audio")
PORT = int(os.environ.get("PORT", "8099"))

# Long enough to survive a pause or a walk between rooms; short enough that an abandoned tap
# costs a couple of minutes of one ffmpeg rather than the uptime of the Pi.
IDLE_SECONDS = int(os.environ.get("IDLE_SECONDS", "180"))
# The audio last listened to, once ffmpeg has finished it, costs only its room in the tmpfs. That is
# the Pi's memory, which is short, so it is kept for a pause and not for an evening: long enough that
# going on late in an episode after a break does not wait for the whole of it again.
# Only that one: anything else goes after IDLE_SECONDS, so a new stream has the room it always had.
KEEP_SECONDS = int(os.environ.get("KEEP_SECONDS", "1800"))
# The first segment took ~25s cold in testing, so a play that arrives before the warm-up waits
# rather than 404s. Beyond this something is genuinely wrong and saying so beats hanging.
FIRST_SEGMENT_TIMEOUT = int(os.environ.get("FIRST_SEGMENT_TIMEOUT", "60"))
SEGMENT_SECONDS = "6"
MB = 1024 * 1024
# All jobs together, below the 512 MB of the tmpfs in docker-compose.yml: about 87 minutes of a 640 kb/s sound, about
# 36 of DTS, and more than any film of an ordinary 128 to 224 kb/s one.
ROOM_BYTES = int(os.environ.get("ROOM_MB", "440")) * MB
# What the others may make beside the film that was listened to first, about 7 minutes at 640 kb/s, so that a second one
# starts while the first still has the room.
START_BYTES = int(os.environ.get("START_MB", "40")) * MB
# The room is looked at once a second, so the others can be a little over their share. That is not the first one's loss.
SPARE_BYTES = int(os.environ.get("SPARE_MB", "16")) * MB
# How long a play may be silent and still be heard. A player asks for a playlist that is still open every few seconds.
# Its first answer can take FIRST_SEGMENT_TIMEOUT. Of a whole one it asks for pieces only, and it holds up to 4 minutes
# of them.
HEARD_SECONDS_OPEN = 90
HEARD_SECONDS_WHOLE = 300
END = b"#EXT-X-ENDLIST"
# Read by the phone (SoundOnlyRanOut.kt). A player that does not know it passes over it.
NO_MORE_ROOM = b"#EXT-X-TOTUM-NO-MORE-ROOM"
# ffmpeg exits 0 also when its input broke off half way: it says so on stderr, closes the playlist and
# calls it done. The first is its http reader's, the second its demuxer's, the third the Matroska
# reader's, which hides a broken connection from the second (read in ffmpeg's own source, 8.0).
CUT_SHORT = (b"Stream ends prematurely", b"Error during demuxing", b"Read error")

_jobs = {}
_lock = threading.Lock()


class Job:
    def __init__(self, key, torrent_hash, index):
        self.key = key
        self.dir = os.path.join(WORK, key)
        self.touched = time.time()
        # When it was last PLAYED: a warm-up touches it too, and is no listener.
        self.played = 0
        self.first_played = 0
        self.asked_up_to = -1
        self.cut_short = False
        self.told_to_stop = False
        self.waiting_since = None
        self.size = 0
        self.measured_whole = False
        os.makedirs(self.dir, exist_ok=True)
        source = f"{TORRSERVER}/stream?link={torrent_hash}&index={index}&play"
        self.proc = subprocess.Popen(
            [
                "ffmpeg", "-nostdin", "-loglevel", "error",
                "-i", source,
                # ONE audio track, the first. A release often carries several — commentary, a
                # second language — and `-vn` alone copies them all, which doubled the data on
                # the very first test. Copy, not encode: the Pi's CPU is never the constraint.
                "-map", "0:a:0", "-c:a", "copy",
                "-f", "hls",
                "-hls_time", SEGMENT_SECONDS,
                # Keep every segment listed, so seeking backwards works for the whole episode.
                "-hls_list_size", "0",
                os.path.join(self.dir, "index.m3u8"),
            ],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.PIPE,
        )
        self.errors = threading.Thread(target=self._read_errors, daemon=True)
        self.errors.start()

    def _read_errors(self):
        with self.proc.stderr as lines:
            for line in lines:
                if not self.cut_short and any(sign in line for sign in CUT_SHORT):
                    self.cut_short = True
                    log(f"{self.key}: the torrent's stream broke off, so this audio is not whole")

    @property
    def alive(self):
        return self.proc.poll() is None

    @property
    def ran_out(self):
        """Stopped for want of room. One that came to its own end in the same moment did not run out."""
        return self.told_to_stop and self.proc.poll() != 0

    @property
    def finished(self):
        if self.proc.poll() != 0:
            return False
        # Its last words may still be on their way when it has just gone.
        self.errors.join(timeout=2)
        return not self.cut_short and self._has_its_end()

    @property
    def failed(self):
        return not self.alive and not self.finished and not self.ran_out

    @property
    def quiet_limit(self):
        return HEARD_SECONDS_WHOLE if self.finished else HEARD_SECONDS_OPEN

    def heard(self, now):
        """The one answer to whether somebody listens to this: what is heard is never dropped for another."""
        return self.played > 0 and now - self.played <= self.quiet_limit

    def _its_playlist(self):
        try:
            with open(os.path.join(self.dir, "index.m3u8"), "rb") as f:
                return f.read()
        except OSError:
            return b""

    def _has_its_end(self):
        return END in self._its_playlist()

    def waited_long_enough(self, now, others):
        """Until each of the others would no longer count as heard. Less, when its own listener has fetched all there is:
        the line has to be in the playlist before what the player holds has run out."""
        waited = now - self.waiting_since
        nothing_left = self.asked_up_to + 1 >= self._its_playlist().count(b"#EXTINF")
        limit = max(other.quiet_limit for other in others)
        return waited > (min(limit, HEARD_SECONDS_OPEN) if nothing_left else limit)

    def measure(self):
        if self.measured_whole:
            return
        done = not self.alive
        total = 0
        with os.scandir(self.dir) as files:
            for file in files:
                try:
                    total += file.stat().st_size
                except FileNotFoundError:
                    pass
        self.size = total
        self.measured_whole = done

    def playlist(self, body):
        """An end mark tells the player that the film is over, so only a whole sound has one. ffmpeg also writes it when its
        input broke off, or when it was stopped for want of room, and that last one has a line of its own."""
        if self.finished:
            return body
        lines = [line for line in body.splitlines() if line != END]
        return b"\n".join(lines + ([NO_MORE_ROOM] if self.ran_out else []) + [b""])

    def wait_for_room(self, now):
        if self.waiting_since is None:
            self.waiting_since = now
            self.proc.send_signal(signal.SIGSTOP)
            log(f"{self.key}: waits at {self.size // MB} MB, the room is taken by another that is heard")

    def go_on(self):
        if self.waiting_since is not None:
            self.waiting_since = None
            self.proc.send_signal(signal.SIGCONT)
            log(f"{self.key}: goes on, there is room again")

    def run_out(self, why):
        log(f"{self.key}: stopped at {self.size // MB} MB, {why}; its playlist says there is no more room")
        self.told_to_stop = True
        self.proc.terminate()
        self.proc.send_signal(signal.SIGCONT)

    def stop(self):
        if self.alive:
            self.proc.terminate()
            # A held one gets the first signal only when it goes on.
            self.proc.send_signal(signal.SIGCONT)
            try:
                self.proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                self.proc.kill()
        shutil.rmtree(self.dir, ignore_errors=True)


def ensure(torrent_hash, index, playing):
    key = f"{torrent_hash}-{index}"
    with _lock:
        job = _jobs.get(key)
        # A FAILED ffmpeg is replaced rather than reused: the torrent may simply not have been
        # ready the first time, and a stale corpse would serve a truncated playlist forever.
        # One that ended well has made the whole audio, and must be left alone: until 2026-12-24
        # it counted as dead too, so its segments were deleted under the listener and made again.
        if job is not None and job.failed:
            log(f"{key}: ffmpeg ended with {job.proc.returncode}, cut short={job.cut_short}; starting again")
            job.stop()
            again = Job(key, torrent_hash, index)
            # Its listener is still the one who came first.
            again.played, again.first_played = job.played, job.first_played
            job = _jobs[key] = again
        if job is None:
            job = _jobs[key] = Job(key, torrent_hash, index)
        job.touched = time.time()
        if playing:
            job.played = job.touched
            job.first_played = job.first_played or job.played
        return job


def log(line):
    print(f"[totum-audio] {line}", flush=True)


def _drop(job, why):
    log(f"{job.key}: dropped, {why} (finished={job.finished}, ran out={job.ran_out}, {job.size // MB} MB)")
    job.stop()
    del _jobs[job.key]


def reap_once(now):
    with _lock:
        last = max((job for job in _jobs.values() if job.played), key=lambda job: job.played, default=None)
        for job in list(_jobs.values()):
            idle = now - job.touched
            limit = KEEP_SECONDS if job is last and (job.finished or job.ran_out) else IDLE_SECONDS
            if idle > limit and not job.heard(now):
                _drop(job, f"{idle:.0f}s idle, last played={job is last}")


def _used():
    return sum(job.size for job in _jobs.values())


def _first_to_go(now):
    """One that was only warmed up goes before one that was played, and the oldest first. The only one there stays."""
    if len(_jobs) < 2:
        return None
    unheard = [job for job in _jobs.values() if not job.heard(now)]
    return min(unheard, key=lambda job: (job.played, job.touched), default=None)


def _leader(now):
    """The film that was listened to first, of those that are heard. It has the room as if it were alone."""
    return min((job for job in _jobs.values() if job.heard(now)), key=lambda job: job.first_played, default=None)


def _may_go_on(job, leader):
    used = _used()
    if leader is None:
        return used < ROOM_BYTES
    if job is leader:
        return used < ROOM_BYTES + START_BYTES + SPARE_BYTES
    if used - leader.size < START_BYTES:
        return used < ROOM_BYTES + START_BYTES
    # What the leader will still need is not known until it is made.
    return not leader.alive and used < ROOM_BYTES


def _growing():
    return [job for job in _jobs.values() if job.alive and not job.told_to_stop]


def _short_of_room(now):
    leader = _leader(now)
    return _used() >= ROOM_BYTES or any(job.heard(now) and not _may_go_on(job, leader) for job in _growing())


def keep_room(now):
    """Drops what nobody hears when the room is needed. What may not go on is held while another is heard, and stopped
    when that one has been heard all the while. The film that was listened to first is never held for a later one."""
    with _lock:
        for job in _jobs.values():
            job.measure()
        while _short_of_room(now) and (unheard := _first_to_go(now)):
            _drop(unheard, "its room is needed")
        leader = _leader(now)
        for job in _growing():
            if job.size >= ROOM_BYTES:
                job.run_out("the room is full")
            elif _may_go_on(job, leader):
                job.go_on()
            elif job.waiting_since is None:
                job.wait_for_room(now)
            elif not job.heard(now):
                job.waiting_since = now
            elif job.waited_long_enough(now, [other for other in _jobs.values() if other is not job]):
                job.run_out("the other is still heard")


def stop_all():
    """A held ffmpeg does not hear that the service stops. The lock is kept, so that no request starts another."""
    _lock.acquire()
    for job in _jobs.values():
        log(f"{job.key}: stopped with the service (waiting={job.waiting_since is not None})")
        job.stop()


def look_after():
    ticks = 0
    while True:
        time.sleep(1)
        ticks += 1
        try:
            keep_room(time.time())
            if ticks % 30 == 0:
                reap_once(time.time())
        except Exception as e:  # noqa: BLE001 - without this thread nothing is ever stopped again
            log(f"looking after the jobs failed, tried again in a second: {type(e).__name__}: {e}")


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass  # nginx already logs; a second copy on a full Pi helps nobody.

    def do_GET(self):
        path, _, query = self.path.partition("?")
        parts = [p for p in path.split("/") if p]
        # /audio/<hash>/<index>/<file>   or   /audio/<hash>/<index>/start
        if len(parts) != 4 or parts[0] != "audio":
            return self._send(404, b"not found")
        _, torrent_hash, index, name = parts
        if not torrent_hash.isalnum() or not index.isdigit():
            return self._send(400, b"bad request")

        job = ensure(torrent_hash, index, playing=name != "start")

        # Warm-up call, made when a search result is opened: start the work and return at once,
        # so the ~25s to the first segment is spent while the file list is still on screen.
        if name == "start":
            return self._send(202, b"starting")

        # Only ever the playlist or a segment, and never a path from the request: anything else
        # would make this a file server for the whole Pi.
        if name == "index.m3u8":
            path = os.path.join(job.dir, "index.m3u8")
            kind = "application/vnd.apple.mpegurl"
        elif name.startswith("index") and name.endswith(".ts"):
            path = os.path.join(job.dir, os.path.basename(name))
            kind = "video/mp2t"
            if name[5:-3].isdigit():
                job.asked_up_to = max(job.asked_up_to, int(name[5:-3]))
        else:
            return self._send(404, b"not found")

        deadline = time.time() + (FIRST_SEGMENT_TIMEOUT if name == "index.m3u8" else 30)
        while not os.path.exists(path) and time.time() < deadline:
            if not job.alive and not os.path.exists(path):
                return self._send(502, b"remux failed")
            time.sleep(0.5)
        if not os.path.exists(path):
            return self._send(504, b"not ready")

        with open(path, "rb") as f:
            body = f.read()
        if name == "index.m3u8":
            body = job.playlist(body)

        # The playlist's segment lines are RELATIVE, and a relative URL does NOT inherit the
        # query string it was fetched with — so a player resolving "index0.ts" against
        # ".../index.m3u8?totumToken=X" asks for it with no token at all and the gate answers
        # 401. Measured, after an earlier comment here confidently claimed the opposite.
        # So the token this request arrived with is stamped onto every segment.
        if name == "index.m3u8" and query:
            body = b"\n".join(
                line + b"?" + query.encode() if line.endswith(b".ts") else line
                for line in body.split(b"\n")
            )

        self._send(200, body, kind)

    def _send(self, code, body, kind="text/plain"):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        # A growing playlist must never be cached, or seeking lands in a stale one.
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    os.makedirs(WORK, exist_ok=True)
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    threading.Thread(target=look_after, daemon=True).start()
    try:
        ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
    finally:
        stop_all()
