"""Tries today's gate and the new one in turn on a COPY of the data folder: today's, new, today's, new.

    python3 pi-far-tv-rehearsal.py <today's server.py> <the new server.py> <a copy of the data folder>

It writes to the folder, so never give it the real one. It prints numbers only: no names, no tokens.
"""
import contextlib
import hashlib
import json
import os
import secrets
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

REAL = "/var/lib/totum-auth"
TV = "tv-00000000-0000-4000-8000-000000000001"
VISITOR = "tv-00000000-0000-4000-8000-000000000002"


def own(tv):
    return {"X-Original-URI": f"/fetch/tv/{tv}/screen/poll"}


@contextlib.contextmanager
def running(script, folder):
    with socket.socket() as free:
        free.bind(("127.0.0.1", 0))
        base = f"http://127.0.0.1:{free.getsockname()[1]}"
    env = {**os.environ, "DATA": folder, "PORT": base.rsplit(":", 1)[1], "TOKEN_DAYS": "30"}
    service = subprocess.Popen([sys.executable, script], env=env, stdout=subprocess.DEVNULL)

    def call(path, token=None, headers=None, form=None):
        data = urllib.parse.urlencode(form).encode() if form is not None else None
        sent = {**({"X-Totum-Token": token} if token else {}), **(headers or {})}
        try:
            with urllib.request.urlopen(urllib.request.Request(base + path, data=data, headers=sent), timeout=5) as reply:
                return reply.status, reply.read().decode()
        except urllib.error.HTTPError as e:
            return e.code, ""

    try:
        deadline = time.monotonic() + 30
        while True:
            try:
                call("/health")
                break
            except urllib.error.URLError:
                if service.poll() is not None or time.monotonic() > deadline:
                    raise SystemExit("❌ the service did not come up")
                time.sleep(0.1)
        yield call
    finally:
        service.terminate()
        service.wait()


def expect(what, wanted, got):
    if wanted != got:
        raise SystemExit(f"❌ {what}: expected {wanted}, got {got}")
    print(f"   ok: {what}")


def read(folder):
    with open(os.path.join(folder, "devices.json")) as f:
        return json.load(f)


def without_use(devices):
    return sorted(json.dumps({k: v for k, v in d.items() if k != "lastUsed"}, sort_keys=True) for d in devices)


def main(old, new, folder):
    if os.path.realpath(folder) == REAL:
        raise SystemExit("❌ that is the real folder. Give a copy")
    phone = secrets.token_hex(32)
    now = time.time()
    alive = [d for d in read(folder) if now - d["lastUsed"] < 29 * 86400]
    me = {"id": "rehearse", "name": "rehearsal", "hash": hashlib.sha256(phone.encode()).hexdigest(), "created": now, "lastUsed": now}
    with open(os.path.join(folder, "devices.json"), "w") as f:
        json.dump(alive + [me], f, indent=1)
    before = without_use(read(folder))
    shared = ""
    if os.path.exists(os.path.join(folder, "token")):
        with open(os.path.join(folder, "token")) as f:
            shared = f.read().strip()
    retired = os.path.exists(os.path.join(folder, "legacy-retired"))
    print(f"{len(alive)} device(s) that are in use, the old shared token is {'retired' if retired else 'still accepted'}")
    keys = {}
    for turn, (name, script) in enumerate((("today's gate", old), ("the new gate", new), ("back to today's gate", old), ("the new gate again", new))):
        print(name)
        with running(script, folder) as call:
            expect("a signed-in phone gets in", 204, call("/check", phone)[0])
            expect("nobody gets in without a token", 401, call("/check")[0])
            expect("nobody gets in with a wrong token", 401, call("/check", "f" * 64)[0])
            if shared and retired:
                expect("the old shared token is refused", 401, call("/check", shared)[0])
            listed = [d for d in json.loads(call("/auth/devices", phone)[1]) if not d.get("tv")]
            expect("every phone is listed", len(before), len(listed))
            over = call(f"/standing?tv={VISITOR}")[0]
            if turn == 0:
                expect("today's gate knows no /standing", 404, over)
            if turn == 1:
                expect("the new gate says itself that a TV is over", 410, over)
                for tv, stay in ((TV, "mine"), (VISITOR, "visit")):
                    keys[tv] = json.loads(call("/auth/tv", phone, form={"id": tv, "name": "rehearsal", "stay": stay})[1])["token"]
            if turn == 2:
                expect("today's gate says 404 of a TV that was let in, so its queue stays", 404, over)
                expect("today's gate lets no TV in", [401, 401], [call("/check", key, own(tv))[0] for tv, key in keys.items()])
            if turn in (1, 3):
                expect("a TV gets in at its own door", [204, 204], [call("/check", key, own(tv))[0] for tv, key in keys.items()])
                live = f"/fetch/tv/{TV}/c/{'0' * 16}/live/0/"
                expect("a live stream opens as deep as it goes and no deeper", [204, 403, 403], [call("/check", keys[TV], {"X-Original-URI": live + end})[0] for end in ("7", "7/1", "..")])
                expect("both TVs stand", [200, 200], [call(f"/standing?tv={tv}")[0] for tv in keys])
                expect("a TV gets in nowhere else", [403, 403, 403], [call("/check", keys[TV], {"X-Original-URI": u})[0] for u in ("/ts/x", "/auth/devices", own(VISITOR)["X-Original-URI"])])
                expect("a TV lists no devices", 401, call("/auth/devices", keys[TV])[0])
            if turn == 3:
                expect("all TVs are signed out at once", {"signedOut": 2}, json.loads(call("/auth/tvs/signout", phone, form={})[1]))
                expect("the new gate says that they are over", [410, 410], [call(f"/standing?tv={tv}")[0] for tv in keys])
                expect("their keys are dead", [401, 401], [call("/check", key, own(tv))[0] for tv, key in keys.items()])
        expect("no device was changed, lost or added", before, without_use(read(folder)))
    print("✅ both gates run on this folder, in either order")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        raise SystemExit(__doc__)
    main(*sys.argv[1:])
