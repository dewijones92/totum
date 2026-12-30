#!/usr/bin/env python3
"""Sends film after film to CastBay in different ways, and counts how often the new one never gets the screen."""
import http.server, os, pathlib, re, subprocess, sys, threading, time, urllib.request, urllib.parse, json
sys.path.insert(0, "tools/ci/real-apps")
from driver import screen, second_on, shell

OUT = pathlib.Path(sys.argv[1]); FILM = sys.argv[2]; TIMES = int(sys.argv[3])
DESCRIPTION = os.environ["TOTUM_RECEIVER_DESCRIPTION"]
PORT = 8899

class Quiet(http.server.SimpleHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def __init__(self, *a, **k): super().__init__(*a, directory=FILM, **k)
    def log_message(self, *a): pass
threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", PORT), Quiet).serve_forever, daemon=True).start()

said = urllib.request.urlopen(DESCRIPTION, timeout=10).read().decode()
path = re.search(r"AVTransport:1</serviceType>.*?<controlURL>(.*?)</controlURL>", said, re.S).group(1)
CONTROL = urllib.parse.urljoin(DESCRIPTION, path)
AV = "urn:schemas-upnp-org:service:AVTransport:1"

def tell(action, **more):
    inside = "".join(f"<{k}>{v}</{k}>" for k, v in {"InstanceID": 0, **more}.items())
    body = ('<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
            's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>'
            f'<u:{action} xmlns:u="{AV}">{inside}</u:{action}></s:Body></s:Envelope>')
    ask = urllib.request.Request(CONTROL, body.encode(), {"Content-Type": 'text/xml; charset="utf-8"', "SOAPACTION": f'"{AV}#{action}"'})
    return urllib.request.urlopen(ask, timeout=20).read().decode()

def state(): return re.search(r"<CurrentTransportState>(.*?)<", tell("GetTransportInfo")).group(1)

def send(way, n):
    began = time.monotonic(); seen = []
    if way != "without a stop": tell("Stop")
    if way == "waits for STOPPED":
        while time.monotonic() - began < 3:
            now = state(); seen.append((now, round((time.monotonic() - began) * 1000)))
            if now in ("STOPPED", "NO_MEDIA_PRESENT"): break
            time.sleep(0.02)
    if way == "half a second": time.sleep(0.5)
    tell("SetAVTransportURI", CurrentURI=f"http://10.0.2.2:{PORT}/film.m3u8?n={n}", CurrentURIMetaData="")
    tell("Play", Speed=1)
    return seen, round((time.monotonic() - began) * 1000)

def moves(limit=5):
    until = time.monotonic() + limit; looks = []
    while time.monotonic() < until:
        now = second_on(screen(), wide=0.2)
        if looks and now is not None and looks[-1] is not None and now != looks[-1] : return True, looks + [now]
        looks.append(now); time.sleep(0.4)
    return False, looks

def surfaces():
    log = shell("logcat -d -v epoch | grep -E 'waiting 2 s for the next|CastBayHls: Playing|eglQueryContext\\(|SurfaceUtils: connecting to surface .*reason connectToSurface$' || true")
    at = {}; after = False; got = []
    for line in log.splitlines():
        t = float(line.split()[0])
        if "waiting 2 s" in line: at["stopped"] = t
        elif "Playing" in line: at["playing"] = t; after = True; got = []
        elif after: got.append("placeholder" if "egl" in line else "surface")
    gap = round((at["playing"] - at["stopped"]) * 1000) if {"playing", "stopped"} <= at.keys() else None
    return gap, got

rows = []
tell("SetAVTransportURI", CurrentURI=f"http://10.0.2.2:{PORT}/film.m3u8", CurrentURIMetaData=""); tell("Play", Speed=1)
print("the first film moves:", moves(20), flush=True)
ways = ["as now", "waits for STOPPED", "without a stop", "half a second"]
LOADS = [int(x) for x in sys.argv[4].split(",")]
for busy in LOADS:
    load = subprocess.Popen(["adb", "shell", " ".join(["(while :; do :; done) &"] * busy) + " wait"]) if busy else None
    for n in range(TIMES):
        for way in ways:
            shell("logcat -c")
            try:
                seen, took = send(way, f"{busy}-{n}-{way.split()[0]}")
                time.sleep(0.9); ok, looks = moves(); gap, got = surfaces()
            except Exception as e:  # noqa: BLE001
                seen, took, ok, looks, gap, got = [], None, None, [str(e)], None, []
            row = dict(busy=busy, way=way, ok=ok, looks=looks, gap=gap, got=got, seen=seen, took=took); rows.append(row)
            print(json.dumps(row), flush=True)
            if ok is False:
                (OUT / f"stood-{len(rows)}.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
                (OUT / f"stood-{len(rows)}.txt").write_text(shell("logcat -d", limit=30))
                tell("Stop"); time.sleep(4)
                tell("SetAVTransportURI", CurrentURI=f"http://10.0.2.2:{PORT}/film.m3u8", CurrentURIMetaData=""); tell("Play", Speed=1)
                print("   after 4 s of nothing it moves again:", moves(15)[0], flush=True)
    if load: load.kill(); shell("pkill -f 'while :' || true")
print("SUMMARY")
for busy in LOADS:
    for way in ways:
        mine = [r for r in rows if r["busy"] == busy and r["way"] == way]
        stood = [r for r in mine if r["ok"] is False]; gaps = sorted(r["gap"] for r in mine if r["gap"] is not None)
        waits = sorted(r["seen"][-1][1] for r in mine if r["seen"])
        print(f"=> busy={busy} {way}: {len(mine)} sent, {len(stood)} stood still, errors {sum(r['ok'] is None for r in mine)}, "
              f"stopped to playing {gaps[:3]}..{gaps[-1:]} ms, STOPPED heard after {waits[len(waits)//2:len(waits)//2+1]} (longest {waits[-1:]}) ms, "
              f"stood with gaps {[r['gap'] for r in stood]}")
