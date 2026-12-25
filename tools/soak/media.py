#!/usr/bin/env python3
"""The media a player soak plays, and the server that hands it out over a link that can go weak or drop.

Usage: media.py FOLDER    (makes the files with ffmpeg)
"""
import http.server
import os
import re
import subprocess
import sys
import threading
import time
import urllib.parse

HERE = os.path.dirname(os.path.abspath(__file__))
PIECE = 16 * 1024
TYPES = {".mp4": "video/mp4", ".m4a": "audio/mp4", ".mp3": "audio/mpeg", ".webm": "video/webm", ".mkv": "video/x-matroska"}

TONE_S, GAP_S = 1, 2
PAUSES_S = 60
QUEUE_S = 60


def _tone(hz):
    return f"aevalsrc='0.3*sin(2*PI*{hz}*t)+0.05*sin(2*PI*{hz * 3}*t)':s=48000"


def _pauses(seconds):
    return f"aevalsrc='0.4*sin(2*PI*440*t)*lt(mod(t,{TONE_S + GAP_S}),{TONE_S})':s=48000:d={seconds}"


def _picture(seconds, size="854x480"):
    return f"testsrc2=size={size}:rate=30:duration={seconds}"


H264 = ["-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", "-g", "60", "-b:v", "1500k", "-maxrate", "1800k",
        "-bufsize", "3000k"]
AAC = ["-c:a", "aac", "-b:a", "128k", "-ac", "2"]
FRAGMENTED = ["-movflags", "+dash+global_sidx+frag_keyframe"]


def recipes(folder):
    at = lambda name: os.path.join(folder, name)
    return [
        ["-f", "lavfi", "-i", _tone(330), "-t", "900", "-c:a", "libmp3lame", "-b:a", "128k", at("podcast.mp3")],
        ["-f", "lavfi", "-i", _picture(300), "-f", "lavfi", "-i", _tone(300), "-t", "300", *H264, *AAC,
         "-movflags", "+faststart", at("muxed.mp4")],
        ["-f", "lavfi", "-i", _picture(150), "-f", "lavfi", "-i", _tone(260), "-t", "150", "-c:v", "libvpx-vp9",
         "-deadline", "realtime", "-cpu-used", "8", "-row-mt", "1", "-b:v", "1200k", "-g", "60", "-an", at("picture.webm"),
         "-map", "1:a", "-t", "150", "-c:a", "libopus", "-b:a", "128k", "-ac", "2", at("sound.webm")],
        ["-f", "lavfi", "-i", _pauses(PAUSES_S), "-t", str(PAUSES_S), *AAC, at("pauses.m4a")],
        ["-f", "lavfi", "-i", _picture(PAUSES_S), "-f", "lavfi", "-i", _pauses(PAUSES_S), "-t", str(PAUSES_S), *H264, *AAC,
         "-movflags", "+faststart", at("pauses.mp4")],
        *[["-f", "lavfi", "-i", _tone(200 + 60 * n), "-t", str(QUEUE_S), *AAC, at(f"queue{n}.m4a")] for n in range(1, 5)],
    ]


def from_muxed(folder):
    at = lambda name: os.path.join(folder, name)
    return [
        ["-i", at("muxed.mp4"), "-map", "0:v", "-c", "copy", *FRAGMENTED, at("picture.mp4")],
        ["-i", at("muxed.mp4"), "-map", "0:a", "-c", "copy", *FRAGMENTED, at("sound.m4a")],
        ["-i", at("muxed.mp4"), "-t", "180", "-c:v", "copy", "-c:a", "ac3", "-ac", "6", "-b:a", "384k", at("film-plain.mkv")],
    ]


def make(folder):
    os.makedirs(folder, exist_ok=True)
    for batch in (recipes(folder), from_muxed(folder)):
        running = [subprocess.Popen(["ffmpeg", "-y", "-nostdin", "-loglevel", "error", *args]) for args in batch]
        failed = [args for args, process in zip(batch, running) if process.wait() != 0]
        if failed:
            sys.exit(f"ffmpeg failed: {failed}")
    subprocess.run([sys.executable, os.path.join(HERE, "..", "formats", "mkv_relayout.py"), "tracks-end",
                    os.path.join(folder, "film-plain.mkv"), os.path.join(folder, "film.mkv")], check=True)
    os.remove(os.path.join(folder, "film-plain.mkv"))
    for name in sorted(os.listdir(folder)):
        print(f"{os.path.getsize(os.path.join(folder, name)):>12} {name}")


class Link:
    """What stands between the phone and the files: a rate shared by every connection, and an off switch."""

    def __init__(self, clock=time.monotonic, sleep=time.sleep):
        self._lock = threading.Lock()
        self._clock, self._sleep = clock, sleep
        self._bytes_per_s = None
        self._free_at = 0.0
        self.up = True

    def rate(self, kbps):
        with self._lock:
            self._bytes_per_s = None if kbps is None else kbps * 1000 / 8
            self._free_at = self._clock()

    def restore(self):
        self.rate(None)
        self.up = True

    def carry(self, count):
        """Waits as long as `count` bytes take. False when the link has gone."""
        with self._lock:
            if not self.up:
                return False
            if self._bytes_per_s is None:
                return True
            now = self._clock()
            self._free_at = max(self._free_at, now) + count / self._bytes_per_s
            wait = self._free_at - now
        self._sleep(wait)
        return self.up


def byte_range(header, size):
    """(first, last) of a Range header, or None when the whole file is meant. Past the end gives an empty range."""
    found = re.match(r"bytes=(\d*)-(\d*)$", header or "")
    if not found or found.groups() == ("", ""):
        return None
    first, last = found.groups()
    if first == "":
        return max(0, size - int(last)), size - 1
    return int(first), min(int(last), size - 1) if last else size - 1


class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):
        link = self.server.link
        name = os.path.basename(urllib.parse.urlsplit(self.path).path)
        path = os.path.join(self.server.folder, name)
        if not link.up:
            self.close_connection = True
            return
        if not os.path.isfile(path):
            self.send_error(404)
            return
        size = os.path.getsize(path)
        wanted = byte_range(self.headers.get("Range"), size)
        first, last = wanted or (0, size - 1)
        if first > last:
            self.send_response(416)
            self.send_header("Content-Range", f"bytes */{size}")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        self.send_response(206 if wanted else 200)
        self.send_header("Content-Type", TYPES.get(os.path.splitext(name)[1], "application/octet-stream"))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(last - first + 1))
        if wanted:
            self.send_header("Content-Range", f"bytes {first}-{last}/{size}")
        self.end_headers()
        left = last - first + 1
        with open(path, "rb") as media:
            media.seek(first)
            while left > 0:
                piece = media.read(min(PIECE, left))
                if not link.carry(len(piece)):
                    self.close_connection = True
                    return
                self.wfile.write(piece)
                left -= len(piece)

    def log_message(self, *_):
        pass


class Server(http.server.ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, folder, port=0):
        super().__init__(("127.0.0.1", port), Handler)
        self.folder, self.link = folder, Link()
        threading.Thread(target=self.serve_forever, daemon=True).start()

    def handle_error(self, request, client_address):
        if not isinstance(sys.exc_info()[1], ConnectionError):
            super().handle_error(request, client_address)

    def url(self, name, tag=""):
        """The address the emulator uses for this machine, stating the length the way YouTube's addresses do."""
        size = os.path.getsize(os.path.join(self.folder, name))
        return f"http://10.0.2.2:{self.server_port}/{name}?clen={size}&k={tag}"


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    make(sys.argv[1])
