"""Per-device tokens for the totum. gate.

nginx asks /check before every request to totum.<domain> (auth_request). A device gets its token by
signing in through totumauth.<domain>, which Google gates; the token is shown to this service only once,
and only its SHA-256 is stored, with the device's name and when it was last used. A device unused for
TOKEN_DAYS days is forgotten. The old shared token is accepted until /data/legacy-retired exists.

An app that sends a state and a challenge to /signin gets a link holding that state and a code. It swaps
the code at /auth/exchange, with the verifier the challenge was made from, for its token. A code works
once, for CODE_SECONDS seconds. An app that sends neither gets its token in the link, as before.

A signed-in device can let a Totum TV in at /auth/tv (ADR 332). A TV's token opens only what IS_A_TVS_OWN
names, under that TV's own id. TVs are kept in tvs.json, away from the devices: a version of this file that
knows no TVs would take one found in devices.json for a device, and open everything to it.

    python3 server.py                 serve
    python3 server.py devices         list devices and TVs
    python3 server.py revoke <id>     sign one device or TV out
    python3 server.py retire-legacy   stop accepting the old shared token
"""
import base64
import hashlib
import hmac
import html
import json
import math
import os
import re
import secrets
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, quote, urlsplit

DATA = os.environ.get("DATA", "/data")
PORT = int(os.environ.get("PORT", "8097"))
TOKEN_DAYS = int(os.environ.get("TOKEN_DAYS", "30"))
TV_DAYS = 180
MAX_DEVICES = 20
MAX_TVS = 8
TOUCH_EVERY_S = 600
LOG_EVERY_S = 600
DAY_S = 86400
CODE_SECONDS = 300
MAX_CODES = 20
MAX_BODY = 4096
EXCHANGE = "/auth/exchange"
STATE = re.compile(r"[A-Za-z0-9_-]{16,128}")
CHALLENGE = re.compile(r"[A-Za-z0-9_-]{43}")
TV_ID = r"tv-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
IS_A_TV_ID = re.compile(TV_ID)
IS_A_HASH = re.compile(r"[0-9a-f]{64}")
FILE = r"[A-Za-z0-9_-][A-Za-z0-9._-]{0,80}"
IS_A_TVS_OWN = re.compile(
    rf"/fetch/tv/(?P<tv>{TV_ID})/(?:screen/(?:hello|poll|state|do|bye)|c/[0-9a-f]{{16,64}}/{FILE}(?:/{FILE})?)"
)
SECRET_LOOKING = re.compile(r"[0-9a-f]{16,}")


def log(message):
    print(time.strftime("%Y-%m-%d %H:%M:%S ") + message, flush=True)


def digest(token):
    return hashlib.sha256(token.encode()).hexdigest()


def clean_name(name, unnamed="a device"):
    return (name or "").strip()[:60] or unnamed


def is_a_tv(entry):
    return (
        isinstance(entry, dict)
        and all(isinstance(entry.get(k), str) for k in ("id", "name", "hash", "letInBy", "mark"))
        and IS_A_TV_ID.fullmatch(entry["id"]) is not None
        and IS_A_HASH.fullmatch(entry["hash"]) is not None
        and all(type(entry.get(k)) in (int, float) and math.isfinite(entry[k]) for k in ("created", "lastUsed"))
    )


def is_the_tvs_own(tv_id, original_uri):
    """Judged on the address as it was sent: nothing is decoded or tidied, so what is not written plainly is refused."""
    asked = IS_A_TVS_OWN.fullmatch(original_uri or "")
    return asked is not None and asked["tv"] == tv_id


def read_secret(name):
    try:
        with open(os.path.join(DATA, name)) as f:
            return f.read().strip()
    except FileNotFoundError:
        return ""


class TokenFile:
    """Whoever holds a token of one kind: the hash of it, the name and when it was last used."""

    def __init__(self, path, clock, days, most, word):
        self.path = path
        self.clock = clock
        self.ttl = days * DAY_S
        self.most = most
        self.word = word
        self.lock = threading.Lock()
        self.loaded = None
        self.devices = []
        self._refresh()

    def _mtime(self):
        try:
            return os.stat(self.path).st_mtime_ns
        except FileNotFoundError:
            return None

    def _refresh(self):
        stamp = self._mtime()
        if stamp == self.loaded and self.loaded is not None:
            return
        try:
            self.devices = self._read()
        except FileNotFoundError:
            self.devices = []
        self.loaded = stamp

    def _read(self):
        with open(self.path) as f:
            return json.load(f)

    def _save(self):
        tmp = self.path + ".tmp"
        with open(tmp, "w") as f:
            json.dump(self.devices, f, indent=1)
        os.chmod(tmp, 0o600)
        os.replace(tmp, self.path)
        self.loaded = self._mtime()

    def _expire(self):
        now = self.clock()
        gone = [d for d in self.devices if now - d["lastUsed"] > self.ttl]
        for d in gone:
            log(f"{self.word} {d['id']} \"{d['name']}\" forgotten: unused for {int((now - d['lastUsed']) / DAY_S)} days")
        if gone:
            self.devices = [d for d in self.devices if d not in gone]
            self._save()

    def _let_in(self, is_replaced, how, **facts):
        token = secrets.token_hex(32)
        now = self.clock()
        with self.lock:
            self._refresh()
            self._expire()
            replaced = [d for d in self.devices if is_replaced(d)]
            self.devices = [d for d in self.devices if d not in replaced]
            self.devices.sort(key=lambda d: d["lastUsed"])
            while len(self.devices) >= self.most:
                dropped = self.devices.pop(0)
                log(f"{self.word} {dropped['id']} \"{dropped['name']}\" dropped: more than {self.most} of them")
            device = {**facts, "hash": digest(token), "created": now, "lastUsed": now}
            self.devices.append(device)
            self._save()
        log(f"{self.word} {device['id']} \"{device['name']}\" {how}" + (f", replacing {replaced[0]['id']}" if replaced else ""))
        return token, device

    def find(self, token):
        if not token:
            return None
        wanted = digest(token)
        now = self.clock()
        with self.lock:
            self._refresh()
            for d in self.devices:
                if hmac.compare_digest(d["hash"], wanted):
                    if now - d["lastUsed"] > self.ttl:
                        return None
                    if now - d["lastUsed"] > TOUCH_EVERY_S:
                        d["lastUsed"] = now
                        self._save()
                    return d
        return None

    def revoke(self, device_id):
        with self.lock:
            self._refresh()
            before = len(self.devices)
            self.devices = [d for d in self.devices if d["id"] != device_id]
            if len(self.devices) == before:
                return False
            self._save()
        log(f"{self.word} {device_id} signed out")
        return True

    def listing(self, current_id=None):
        with self.lock:
            self._refresh()
            self._expire()
            return [
                {
                    "id": d["id"],
                    "name": d["name"],
                    "created": int(d["created"]),
                    "lastUsed": int(d["lastUsed"]),
                    "expires": int(d["lastUsed"] + self.ttl),
                    "current": d["id"] == current_id,
                    **self._more(d),
                }
                for d in sorted(self.devices, key=lambda d: -d["lastUsed"])
            ]

    def _more(self, device):
        return {}


class Devices(TokenFile):
    def __init__(self, path, clock=time.time, days=TOKEN_DAYS):
        super().__init__(path, clock, days, MAX_DEVICES, "device")

    def mint(self, name):
        name = clean_name(name)
        return self._let_in(lambda d: d["name"].lower() == name.lower(), "signed in", id=secrets.token_hex(4), name=name)


class Tvs(TokenFile):
    def __init__(self, path, clock=time.time, days=TV_DAYS):
        super().__init__(path, clock, days, MAX_TVS, "tv")

    def _read(self):
        """A file that cannot be used is put aside and counts as no TVs: it must never keep a phone out."""
        try:
            found = super()._read()
            if not (isinstance(found, list) and all(is_a_tv(d) for d in found)):
                raise ValueError("it does not hold a list of TVs")
            return found
        except FileNotFoundError:
            raise
        except (OSError, ValueError, RecursionError) as unusable:
            aside = f"{self.path}.unreadable-{int(self.clock())}"
            try:
                os.replace(self.path, aside)
                kept = f"kept as {os.path.basename(aside)}"
            except OSError as stays:
                kept = f"it could not be put aside ({type(stays).__name__})"
            log(f"the TVs could not be read ({type(unusable).__name__}), so none is let in until a phone does: {kept}")
            return []

    def mint(self, tv_id, name, let_in_by):
        return self._let_in(
            lambda d: d["id"] == tv_id,
            f"let in by \"{let_in_by}\"",
            id=tv_id,
            name=clean_name(name, "a TV"),
            letInBy=let_in_by,
            mark=secrets.token_hex(4),
        )

    def standing(self, tv_id):
        """The mark of this TV's present token, or None when it has none. A new token has a new mark."""
        now = self.clock()
        with self.lock:
            self._refresh()
            for d in self.devices:
                if d["id"] == tv_id and now - d["lastUsed"] <= self.ttl:
                    return d["mark"]
        return None

    def _more(self, device):
        return {"tv": True, "letInBy": device["letInBy"]}


class Codes:
    """Sign-ins the browser has finished and the app has not collected yet. In memory only."""

    def __init__(self, clock=time.monotonic):
        self.clock = clock
        self.lock = threading.Lock()
        self.waiting = {}

    def issue(self, name, challenge):
        code = secrets.token_urlsafe(32)
        now = self.clock()
        with self.lock:
            self.waiting = {k: v for k, v in self.waiting.items() if v[2] > now}
            while len(self.waiting) >= MAX_CODES:
                self.waiting.pop(next(iter(self.waiting)))
            self.waiting[digest(code)] = (name, challenge, now + CODE_SECONDS)
        return code

    def redeem(self, code, verifier):
        """The device name the code was issued for, or None. A code is spent by the first try."""
        with self.lock:
            name, challenge, until = self.waiting.pop(digest(code), (None, "", 0))
        if name is None or self.clock() >= until:
            return None
        made = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
        return name if hmac.compare_digest(made, challenge) else None


class Gate:
    """The decision /check makes, separate from HTTP so it can be tested without a socket."""

    def __init__(self, devices, tvs, legacy_token, legacy_retired, clock=time.time):
        self.devices = devices
        self.tvs = tvs
        self.legacy_token = legacy_token
        self.legacy_retired = legacy_retired
        self.clock = clock
        self.counts = {"device": 0, "tv": 0, "legacy": 0, "exchange": 0, "tv out of bounds": 0, "refused": 0}
        self.logged_at = clock()
        self.out_of_bounds_logged_at = None

    def check(self, header_token, original_uri):
        device = self.devices.find(header_token)
        if device:
            return self._count("device", device)
        tv = self.tvs.find(header_token)
        if tv:
            if is_the_tvs_own(tv["id"], original_uri):
                return self._count("tv", tv)
            self._say_out_of_bounds(tv, original_uri)
            return self._count("tv out of bounds", tv)
        if self.legacy_token and not self.legacy_retired():
            query = parse_qs(urlsplit(original_uri or "").query).get("totumToken", [""])[0]
            for offered in (header_token, query):
                if offered and hmac.compare_digest(offered, self.legacy_token):
                    return self._count("legacy", None)
        if original_uri == EXCHANGE:
            return self._count("exchange", None)
        return self._count("refused", None)

    def _say_out_of_bounds(self, tv, original_uri):
        now = self.clock()
        if self.out_of_bounds_logged_at is not None and now - self.out_of_bounds_logged_at < LOG_EVERY_S:
            return
        self.out_of_bounds_logged_at = now
        path = SECRET_LOOKING.sub("...", (original_uri or "").split("?")[0])[:80]
        log(f"tv {tv['id']} \"{tv['name']}\" asked for {path!r}, which is not its own: refused")

    def _count(self, outcome, device):
        self.counts[outcome] += 1
        now = self.clock()
        if now - self.logged_at >= LOG_EVERY_S:
            log("checks in the last %ds: %s" % (now - self.logged_at, ", ".join(f"{k}={v}" for k, v in self.counts.items())))
            self.counts = {k: 0 for k in self.counts}
            self.logged_at = now
        return outcome, device


def signin_page(token, prowlarr_key, device):
    return link_page("totum://auth?token=%s&key=%s&device=%s" % (token, quote(prowlarr_key), quote(device["id"])), device["name"])


def code_page(state, code, name):
    return link_page("totum://auth?state=%s&code=%s" % (quote(state), quote(code)), name)


def link_page(link, name):
    safe = html.escape(link, quote=True)
    return (
        '<!doctype html><meta charset="utf-8"><title>Totum</title>'
        f'<meta http-equiv="refresh" content="0;url={safe}">'
        '<body style="font-family:system-ui;padding:2rem">'
        f'<p>Signing Totum in as &ldquo;{html.escape(name)}&rdquo;&hellip;</p>'
        f'<p><a href="{safe}">Tap here if it does not open automatically.</a></p></body>'
    ).encode()


def legacy_page(token, prowlarr_key):
    link = "totum://auth?token=%s&key=%s" % (token, quote(prowlarr_key))
    safe = html.escape(link, quote=True)
    return (
        '<!doctype html><meta charset="utf-8"><title>Totum</title>'
        f'<meta http-equiv="refresh" content="0;url={safe}">'
        '<body style="font-family:system-ui;padding:2rem"><p>Signing Totum in&hellip;</p>'
        f'<p><a href="{safe}">Tap here if it does not open automatically.</a></p></body>'
    ).encode()


def handler_for(gate, devices, signin_secret, prowlarr_key, codes=None):
    codes = codes or Codes()

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def _send(self, code, body=b"", kind="text/plain", headers=()):
            self.send_response(code)
            self.send_header("Content-Type", kind)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            for k, v in headers:
                self.send_header(k, v)
            self.end_headers()
            if body:
                self.wfile.write(body)

        def _device(self):
            return devices.find(self.headers.get("X-Totum-Token", ""))

        def do_GET(self):
            url = urlsplit(self.path)
            query = parse_qs(url.query)
            if url.path == "/health":
                return self._send(200, b"ok")
            if url.path == "/check":
                outcome, device = gate.check(self.headers.get("X-Totum-Token", ""), self.headers.get("X-Original-URI", ""))
                if outcome == "refused":
                    return self._send(401)
                if outcome == "tv out of bounds":
                    return self._send(403)
                return self._send(204, headers=[("X-Totum-Device", device["id"] if device else outcome)])
            if url.path == "/standing":
                mark = gate.tvs.standing(query.get("tv", [""])[0])
                return self._send(200, mark.encode()) if mark else self._send(404)
            if url.path == "/signin":
                offered = self.headers.get("X-Totum-Signin-Gate", "")
                if not signin_secret or not hmac.compare_digest(offered, signin_secret):
                    log("signin refused: it did not come through the Google-gated host")
                    return self._send(403)
                if "device" not in query:
                    if gate.legacy_token and not gate.legacy_retired():
                        log("signin naming no device (an older app, or a browser's icon fetch): the old shared page")
                        return self._send(200, legacy_page(gate.legacy_token, prowlarr_key), "text/html; charset=utf-8")
                    log("signin naming no device refused: nothing minted")
                    return self._send(400, b"Sign in from the Totum app: it names this device.")
                if "state" in query or "challenge" in query:
                    return self._sign_in_with_a_code(query)
                token, device = devices.mint(query.get("device", [""])[0])
                return self._send(200, signin_page(token, prowlarr_key, device), "text/html; charset=utf-8")
            if url.path == "/auth/devices":
                device = self._device()
                if not device:
                    return self._send(401)
                body = json.dumps(devices.listing(device["id"]) + gate.tvs.listing()).encode()
                return self._send(200, body, "application/json")
            return self._send(404)

        def _sign_in_with_a_code(self, query):
            state, challenge = (query.get(k, [""])[0] for k in ("state", "challenge"))
            if not STATE.fullmatch(state) or not CHALLENGE.fullmatch(challenge):
                log("signin refused: its state or challenge is not one the app makes")
                return self._send(400, b"Start the sign-in again from the Totum app.")
            name = clean_name(query.get("device", [""])[0])
            log(f"signin for \"{name}\": a code is waiting for the app")
            return self._send(200, code_page(state, codes.issue(name, challenge), name), "text/html; charset=utf-8")

        def _form(self):
            try:
                length = int(self.headers.get("Content-Length", "0"))
            except ValueError:
                length = -1
            if not 0 < length <= MAX_BODY:
                return None
            return parse_qs(self.rfile.read(length).decode("utf-8", "replace"))

        def _let_a_tv_in(self, device):
            form = self._form()
            tv_id = (form or {}).get("id", [""])[0]
            if not IS_A_TV_ID.fullmatch(tv_id):
                log(f"device {device['id']} named no Totum TV to let in: nothing minted")
                return self._send(400)
            token, tv = gate.tvs.mint(tv_id, form.get("name", [""])[0], device["name"])
            body = json.dumps({"token": token, "id": tv["id"], "days": TV_DAYS}).encode()
            return self._send(200, body, "application/json")

        def _exchange(self):
            form = self._form()
            if form is None:
                return self._send(400)
            name = codes.redeem(form.get("code", [""])[0], form.get("code_verifier", [""])[0])
            if name is None:
                log("exchange refused: the code is unknown, spent, too old or not this app's")
                body = json.dumps({"error": "\u231b That sign-in has run out. Start it again."}).encode()
                return self._send(400, body, "application/json")
            token, device = devices.mint(name)
            body = json.dumps({"token": token, "key": prowlarr_key, "device": device["id"]}).encode()
            return self._send(200, body, "application/json")

        def do_POST(self):
            url = urlsplit(self.path)
            if url.path == EXCHANGE:
                return self._exchange()
            device = self._device()
            if not device:
                return self._send(401)
            if url.path == "/auth/signout":
                devices.revoke(device["id"])
                return self._send(204)
            if url.path == "/auth/revoke":
                target = parse_qs(url.query).get("id", [""])[0]
                return self._send(204 if devices.revoke(target) or gate.tvs.revoke(target) else 404)
            if url.path == "/auth/tv":
                return self._let_a_tv_in(device)
            return self._send(404)

    return Handler


def main(argv):
    devices = Devices(os.path.join(DATA, "devices.json"))
    tvs = Tvs(os.path.join(DATA, "tvs.json"))
    retired_flag = os.path.join(DATA, "legacy-retired")
    command = argv[1] if len(argv) > 1 else "serve"
    if command == "devices":
        for d in devices.listing() + tvs.listing():
            print(f"{d['id']}  {d['name']:<30} last used {time.strftime('%Y-%m-%d %H:%M', time.localtime(d['lastUsed']))}")
        return 0
    if command == "revoke":
        return 0 if devices.revoke(argv[2]) or tvs.revoke(argv[2]) else 1
    if command == "retire-legacy":
        open(retired_flag, "w").close()
        log("the old shared token is no longer accepted")
        return 0
    gate = Gate(devices, tvs, read_secret("token"), lambda: os.path.exists(retired_flag))
    server = ThreadingHTTPServer(("0.0.0.0", PORT), handler_for(gate, devices, read_secret("signin-gate"), read_secret("prowlarr-key")))
    log(f"totum-auth on :{PORT}: {len(devices.listing())} device(s), {len(tvs.devices)} TV(s), "
        f"old shared token {'retired' if os.path.exists(retired_flag) else 'still accepted'}")
    server.serve_forever()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
