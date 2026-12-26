import http.server, os, re, sys
class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def do_HEAD(self): self.do_GET(True)
    def do_GET(self, head=False):
        p = self.path.lstrip("/").split("?")[0]
        if not os.path.isfile(p): self.send_response(404); self.send_header("Content-Length", "0"); self.end_headers(); return
        size = os.path.getsize(p); m = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        a, b = (int(m[1]), int(m[2]) if m[2] else size - 1) if m else (0, size - 1)
        b = min(b, size - 1); self.send_response(206 if m else 200)
        if m: self.send_header("Content-Range", f"bytes {a}-{b}/{size}")
        self.send_header("Accept-Ranges", "bytes"); self.send_header("Content-Length", str(b - a + 1))
        self.send_header("Content-Type", "application/vnd.apple.mpegurl" if p.endswith("m3u8") else "video/mp4"); self.end_headers()
        if not head:
            with open(p, "rb") as f: f.seek(a); self.wfile.write(f.read(b - a + 1))
os.chdir(sys.argv[1]); http.server.ThreadingHTTPServer(("127.0.0.1", 9000), H).serve_forever()
