import base64
import contextlib
import hashlib
import io
import json
import os
import socket
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.parse
import urllib.request
from http.server import ThreadingHTTPServer
from unittest import mock

sys.path.insert(0, os.path.dirname(__file__))
import server  # noqa: E402


def challenge_of(verifier):
    return base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()


with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "tv-addresses.json")) as table_file:
    TABLE = json.load(table_file)
TV, OTHER_TV, SESSION = TABLE["tv"], TABLE["other"], TABLE["session"]


def written_out(address):
    for name, value in (
        ("{tv}", TV), ("{TV}", TV.upper()), ("{other}", OTHER_TV),
        ("{session}", SESSION), ("{SESSION}", SESSION.upper()), ("{session cut short}", SESSION[:-1]),
    ):
        address = address.replace(name, value)
    return address


A_TVS_OWN = [written_out(address) for address in TABLE["own"]]
NOT_A_TVS_OWN = {kind: [written_out(address) for address in addresses] for kind, addresses in TABLE["not"].items()}


class Clock:
    def __init__(self):
        self.now = 1_000_000.0

    def __call__(self):
        return self.now


@contextlib.contextmanager
def the_service_on(folder, days=30):
    """The service as the Pi starts it, on this folder. Gives what calls it: the status and the body for a path and a token."""
    with socket.socket() as free:
        free.bind(("127.0.0.1", 0))
        base = f"http://127.0.0.1:{free.getsockname()[1]}"
    script = os.path.join(os.path.dirname(os.path.abspath(__file__)), "server.py")
    env = {**os.environ, "DATA": folder, "PORT": base.rsplit(":", 1)[1], "TOKEN_DAYS": str(days)}
    running = subprocess.Popen([sys.executable, script], env=env, stdout=subprocess.DEVNULL)

    def call(path, token=None, headers=None, form=None):
        data = urllib.parse.urlencode(form).encode() if form is not None else None
        sent = {**({"X-Totum-Token": token} if token else {}), **(headers or {})}
        try:
            with urllib.request.urlopen(urllib.request.Request(base + path, data=data, headers=sent), timeout=5) as reply:
                return reply.status, reply.read().decode()
        except urllib.error.HTTPError as e:
            return e.code, ""

    def is_up():
        try:
            return call("/health")[0] == 200
        except urllib.error.URLError:
            return False

    try:
        deadline = time.monotonic() + 20
        while not is_up():
            if running.poll() is not None or time.monotonic() > deadline:
                raise AssertionError("the service did not come up")
            time.sleep(0.05)
        yield call
    finally:
        running.kill()
        running.wait()


class DevicesAndGateTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.path = os.path.join(self.dir, "devices.json")
        self.clock = Clock()
        self.devices = server.Devices(self.path, clock=self.clock, days=30)
        self.retired = False
        self.tvs = server.Tvs(os.path.join(self.dir, "tvs.json"), clock=self.clock)
        self.gate = server.Gate(self.devices, self.tvs, "LEGACY", lambda: self.retired, clock=self.clock)

    def test_a_signed_in_device_passes_and_a_stranger_does_not(self):
        token, device = self.devices.mint("Pixel 7")
        self.assertEqual(("device", device["id"]), (self.gate.check(token, "/ts/x")[0], device["id"]))
        self.assertEqual("refused", self.gate.check("nope", "/ts/x")[0])
        self.assertEqual("refused", self.gate.check("", "/ts/x")[0])

    def test_a_device_token_in_a_link_is_refused(self):
        token, _ = self.devices.mint("Pixel 7")
        self.assertEqual("refused", self.gate.check("", f"/ts/stream/a.mkv?play&totumToken={token}")[0])

    def test_the_old_shared_token_works_in_header_or_link_until_retired(self):
        self.assertEqual("legacy", self.gate.check("LEGACY", "/x")[0])
        self.assertEqual("legacy", self.gate.check("", "/ts/stream/a.mkv?play&totumToken=LEGACY")[0])
        self.retired = True
        self.assertEqual("refused", self.gate.check("LEGACY", "/x")[0])
        self.assertEqual("refused", self.gate.check("", "/ts/stream/a.mkv?totumToken=LEGACY")[0])

    def test_signing_in_again_on_the_same_device_retires_its_old_token(self):
        old, _ = self.devices.mint("Pixel 7")
        new, _ = self.devices.mint("pixel 7")
        self.assertIsNone(self.devices.find(old))
        self.assertIsNotNone(self.devices.find(new))
        self.assertEqual(1, len(self.devices.listing()))

    def test_a_device_unused_for_the_whole_window_is_forgotten_and_use_keeps_it(self):
        kept, _ = self.devices.mint("used")
        idle, _ = self.devices.mint("idle")
        for _ in range(4):
            self.clock.now += 10 * server.DAY_S
            self.assertIsNotNone(self.devices.find(kept))
        self.assertIsNone(self.devices.find(idle))
        self.assertEqual(["used"], [d["name"] for d in self.devices.listing()])

    def test_a_revoke_from_another_process_is_seen_at_once(self):
        token, device = self.devices.mint("lost phone")
        other = server.Devices(self.path, clock=self.clock, days=30)
        os.utime(self.path, ns=(1, 1))
        self.assertTrue(other.revoke(device["id"]))
        self.assertIsNone(self.devices.find(token))

    def test_only_a_hash_of_each_token_is_stored(self):
        token, _ = self.devices.mint("Pixel 7")
        with open(self.path) as f:
            stored = f.read()
        self.assertNotIn(token, stored)
        self.assertIn(server.digest(token), stored)
        self.assertEqual(0o600, os.stat(self.path).st_mode & 0o777)


class TvGateTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.clock = Clock()
        self.devices = server.Devices(os.path.join(self.dir, "devices.json"), clock=self.clock, days=30)
        self.tvs = server.Tvs(os.path.join(self.dir, "tvs.json"), clock=self.clock)
        self.gate = server.Gate(self.devices, self.tvs, "LEGACY", lambda: False, clock=self.clock)
        self.token, _ = self.tvs.mint(TV, "Living room", "Pixel 7", server.MINE)

    def outcome(self, address, token=None):
        return self.gate.check(self.token if token is None else token, address)[0]

    def test_a_tv_opens_its_own_screen_calls_and_its_own_streams(self):
        for address in A_TVS_OWN:
            with self.subTest(address):
                self.assertEqual("tv", self.outcome(address))

    def test_a_tv_opens_nothing_else(self):
        for kind, addresses in NOT_A_TVS_OWN.items():
            for address in addresses:
                with self.subTest(kind, address=address):
                    self.assertEqual("tv out of bounds", self.outcome(address))

    def test_the_same_addresses_are_shut_without_a_token_and_open_to_a_phone(self):
        phone, _ = self.devices.mint("Pixel 7")
        for address in A_TVS_OWN:
            self.assertEqual("refused", self.outcome(address, ""), address)
            self.assertEqual("refused", self.outcome(address, "f" * 64), address)
            self.assertEqual("device", self.outcome(address, phone), address)

    def test_a_tvs_token_with_the_old_shared_one_in_the_link_opens_no_more(self):
        self.assertEqual("tv out of bounds", self.outcome("/ts/stream/a.mkv?totumToken=LEGACY"))

    def test_a_tvs_token_in_a_link_is_refused(self):
        self.assertEqual("refused", self.outcome(f"/fetch/tv/{TV}/screen/poll?totumToken={self.token}", ""))

    def test_two_tvs_of_one_name_both_stay_and_each_opens_only_its_own(self):
        other, _ = self.tvs.mint(OTHER_TV, "Living room", "Pixel 7")
        self.assertEqual("tv", self.outcome(f"/fetch/tv/{TV}/screen/poll"))
        self.assertEqual("tv", self.outcome(f"/fetch/tv/{OTHER_TV}/screen/poll", other))
        self.assertEqual("tv out of bounds", self.outcome(f"/fetch/tv/{TV}/screen/poll", other))

    def test_letting_a_tv_in_again_ends_its_older_token(self):
        newer, _ = self.tvs.mint(TV, "Renamed", "Tablet")
        self.assertEqual("refused", self.outcome(f"/fetch/tv/{TV}/screen/poll"))
        self.assertEqual("tv", self.outcome(f"/fetch/tv/{TV}/screen/poll", newer))
        self.assertEqual(["Renamed"], [tv["name"] for tv in self.tvs.listing()])

    def test_a_tv_is_kept_for_180_days_from_its_last_call(self):
        self.clock.now += 179 * server.DAY_S
        self.assertEqual("tv", self.outcome(f"/fetch/tv/{TV}/screen/poll"))
        self.clock.now += 180 * server.DAY_S
        self.assertEqual("tv", self.outcome(f"/fetch/tv/{TV}/screen/poll"))
        self.assertIsNotNone(self.tvs.standing(TV))
        self.clock.now += 180 * server.DAY_S + 1
        self.assertIsNone(self.tvs.standing(TV))
        self.assertEqual("refused", self.outcome(f"/fetch/tv/{TV}/screen/poll"))
        self.assertEqual(["unused for 180 days"], [tv["endedBy"] for tv in self.tvs.listing()])

    def test_only_a_hash_is_stored_and_not_where_an_older_version_looks_for_devices(self):
        with open(os.path.join(self.dir, "tvs.json")) as f:
            stored = f.read()
        self.assertNotIn(self.token, stored)
        self.assertIn(server.digest(self.token), stored)
        self.assertEqual(0o600, os.stat(os.path.join(self.dir, "tvs.json")).st_mode & 0o777)
        self.devices.mint("Pixel 7")
        with open(os.path.join(self.dir, "devices.json")) as f:
            self.assertEqual(["Pixel 7"], [d["name"] for d in json.load(f)])
        self.assertIsNone(self.devices.find(self.token))

    def test_many_tvs_push_out_no_phone_and_the_one_unused_longest_makes_room(self):
        phone, _ = self.devices.mint("Pixel 7")
        for n in range(server.MAX_TVS):
            self.clock.now += 1
            self.tvs.mint(f"{TV[:-2]}a{n}", f"TV {n}", "Pixel 7")
        self.assertEqual("device", self.outcome("/ts/x", phone))
        self.assertEqual("refused", self.outcome(f"/fetch/tv/{TV}/screen/poll"))
        self.assertEqual(server.MAX_TVS, len(self.tvs.listing()))

    def test_the_log_says_which_tv_went_out_of_bounds_and_holds_no_secret(self):
        said = io.StringIO()
        with contextlib.redirect_stdout(said):
            self.outcome(f"/audio/{'ab' * 32}/x?totumToken={self.token}")
            self.outcome("/fetch/ask")
        self.assertIn(TV, said.getvalue())
        self.assertIn("/audio/.../x", said.getvalue())
        self.assertNotIn("ab" * 32, said.getvalue())
        self.assertNotIn(self.token, said.getvalue())
        self.assertEqual(1, len(said.getvalue().splitlines()))


class TvStayTest(unittest.TestCase):
    def setUp(self):
        self.path = os.path.join(tempfile.mkdtemp(), "tvs.json")
        self.clock = Clock()
        self.tvs = server.Tvs(self.path, clock=self.clock)
        self.token, _ = self.tvs.mint(TV, "Attic", "Pixel 7", server.VISIT)

    def is_let_in(self, token=None):
        return self.tvs.find(token or self.token) is not None

    def calls_for(self, seconds, every=3600):
        for _ in range(int(seconds // every)):
            self.clock.now += every
            self.assertTrue(self.is_let_in())

    def ended_by(self):
        return [tv.get("endedBy") for tv in self.tvs.listing()]

    def stored(self):
        with open(self.path) as f:
            return json.load(f)

    def store(self, entries):
        with open(self.path, "w") as f:
            json.dump(entries, f)
        self.clock.now += 1
        os.utime(self.path, ns=(int(self.clock.now), int(self.clock.now)))

    def test_a_visit_ends_to_the_second_after_24_hours_however_much_the_tv_calls(self):
        self.calls_for(23 * 3600)
        self.clock.now += 3599
        self.assertTrue(self.is_let_in())
        self.assertEqual({"stay": "visit", "leftS": 1}, {k: v for k, v in self.tvs.standing(TV).items() if k != "mark"})
        self.clock.now += 1
        self.assertFalse(self.is_let_in())
        self.assertIsNone(self.tvs.standing(TV))
        self.assertEqual(["the visit is over"], self.ended_by())

    def test_a_visit_ends_after_6_hours_without_a_call(self):
        self.calls_for(2 * 3600)
        self.clock.now += server.VISIT_IDLE_S - 1
        self.assertIsNotNone(self.tvs.standing(TV))
        self.clock.now += 1
        self.assertFalse(self.is_let_in())
        self.assertEqual(["a visit, and not heard from for 6 hours"], self.ended_by())

    def test_a_tv_that_was_off_all_the_time_keeps_only_a_dead_key(self):
        self.clock.now += 10 * server.DAY_S
        self.assertFalse(self.is_let_in())
        self.assertIsNone(self.tvs.standing(TV))

    def test_an_ended_visit_stays_ended_when_the_clock_goes_back(self):
        self.clock.now += server.VISIT_S
        self.assertIsNone(self.tvs.standing(TV))
        self.clock.now -= server.VISIT_S // 2
        self.assertFalse(self.is_let_in())

    def test_a_clock_before_the_visit_began_opens_nothing(self):
        self.clock.now -= server.CLOCK_SLACK_S
        self.assertTrue(self.is_let_in())
        self.clock.now -= 1
        self.assertFalse(self.is_let_in())

    def test_staying_longer_gives_24_hours_from_then_with_the_same_key(self):
        mark = self.tvs.standing(TV)["mark"]
        self.calls_for(20 * 3600)
        self.assertIsNotNone(self.tvs.stay_longer(TV))
        self.assertEqual({"mark": mark, "stay": "visit", "leftS": server.VISIT_S}, self.tvs.standing(TV))
        self.calls_for(23 * 3600)
        self.clock.now += 3600
        self.assertFalse(self.is_let_in())

    def test_only_a_running_visit_can_stay_longer(self):
        self.tvs.mint(OTHER_TV, "Living room", "Pixel 7", server.MINE)
        self.assertIsNone(self.tvs.stay_longer(OTHER_TV))
        self.assertIsNone(self.tvs.stay_longer("nobody"))
        self.clock.now += server.VISIT_S
        self.assertIsNone(self.tvs.stay_longer(TV))
        self.assertFalse(self.is_let_in())

    def test_an_entry_that_does_not_say_is_a_visit_that_begins_now_and_only_once(self):
        self.clock.now += 3 * server.DAY_S
        entry = {k: v for k, v in self.stored()[0].items() if k not in ("stay", "until")}
        for unsaid in ({}, {"stay": "for ever"}, {"stay": "visit"}, {"stay": "visit", "until": "never"}):
            with self.subTest(unsaid):
                self.store([{**entry, **unsaid}])
                self.assertEqual(("visit", server.VISIT_S), tuple(self.tvs.standing(TV)[k] for k in ("stay", "leftS")))
                self.clock.now += 3600
                again = server.Tvs(self.path, clock=self.clock)
                self.assertEqual(server.VISIT_S - 3600, again.standing(TV)["leftS"])

    def test_an_ended_tv_is_listed_for_30_days_with_no_key_that_fits(self):
        self.assertTrue(self.tvs.revoke(TV))
        self.assertFalse(self.is_let_in())
        self.assertNotIn(server.digest(self.token), json.dumps(self.stored()))
        self.assertEqual(["signed out"], self.ended_by())
        self.assertTrue(self.tvs.revoke(TV))
        self.clock.now += server.ENDED_KEPT_S
        self.assertEqual(["signed out"], self.ended_by())
        self.clock.now += 1
        self.assertEqual([], self.tvs.listing())

    def test_an_ended_tv_makes_room_before_one_that_is_let_in(self):
        self.clock.now += 1
        for n in range(server.MAX_TVS - 1):
            self.tvs.mint(f"{TV[:-2]}a{n}", f"TV {n}", "Pixel 7", server.MINE)
        self.tvs.revoke(f"{TV[:-2]}a6")
        self.tvs.mint(OTHER_TV, "Porch", "Pixel 7", server.MINE)
        self.assertTrue(self.is_let_in())
        self.assertNotIn(f"{TV[:-2]}a6", [tv["id"] for tv in self.tvs.listing()])

    def test_letting_an_ended_tv_in_again_gives_it_one_new_entry(self):
        self.tvs.revoke(TV)
        anew, _ = self.tvs.mint(TV, "Attic", "Pixel 7", server.MINE)
        self.assertTrue(self.is_let_in(anew))
        self.assertEqual([("mine", None)], [(tv["stay"], tv.get("ended")) for tv in self.tvs.listing()])

    def test_signing_out_everywhere_ends_every_tv_of_either_kind(self):
        mine, _ = self.tvs.mint(OTHER_TV, "Living room", "Pixel 7", server.MINE)
        self.assertEqual(2, self.tvs.end_all())
        self.assertEqual((False, False), (self.is_let_in(), self.is_let_in(mine)))
        self.assertEqual(["signed out"] * 2, self.ended_by())
        self.assertEqual(0, self.tvs.end_all())


class DamagedTvFileTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.path = os.path.join(self.dir, "tvs.json")
        self.clock = Clock()
        self.devices = server.Devices(os.path.join(self.dir, "devices.json"), clock=self.clock)
        self.phone, _ = self.devices.mint("Pixel 7")
        self.tv, _ = server.Tvs(self.path, clock=self.clock).mint(TV, "Living room", "Pixel 7")
        with open(self.path) as f:
            self.whole = f.read()

    def damaged(self):
        entry = json.loads(self.whole)[0]
        yield "empty", ""
        yield "half of it", self.whole[: len(self.whole) // 2]
        yield "not text", b"\xff\xfe\x00"
        yield "no list", json.dumps(entry)
        yield "nothing", "null"
        yield "an entry that is no TV", json.dumps([entry, "x"])
        yield "an id that is no TV's", json.dumps([{**entry, "id": "x"}])
        yield "a time that never ends", json.dumps([{**entry, "lastUsed": float("nan")}])
        yield "an end that never ends", json.dumps([{**entry, "ended": float("inf")}])
        yield "a hash that is none", json.dumps([{**entry, "hash": "\u00e9"}])
        for field in entry.keys() - {"stay", "until"}:
            yield f"no {field}", json.dumps([entry, {k: v for k, v in entry.items() if k != field}])

    def write(self, content):
        with open(self.path, "wb") as f:
            f.write(content if isinstance(content, bytes) else content.encode())
        self.clock.now += 1
        os.utime(self.path, ns=(int(self.clock.now), int(self.clock.now)))

    def assert_phones_pass_and_a_tv_can_be_let_in(self, tvs):
        gate = server.Gate(self.devices, tvs, "", lambda: True, clock=self.clock)
        own = f"/fetch/tv/{TV}/screen/poll"
        self.assertEqual("device", gate.check(self.phone, "/ts/x")[0])
        self.assertEqual("refused", gate.check(self.tv, own)[0])
        self.assertEqual([], tvs.listing())
        anew, _ = tvs.mint(TV, "Living room", "Pixel 7")
        self.assertEqual("tv", gate.check(anew, own)[0])
        self.assertEqual("tv", server.Gate(self.devices, server.Tvs(self.path, clock=self.clock), "", lambda: True).check(anew, own)[0])

    def test_a_damaged_file_at_the_start_keeps_no_phone_out_is_said_once_and_kept(self):
        for kind, content in self.damaged():
            with self.subTest(kind):
                self.write(content)
                said = io.StringIO()
                with contextlib.redirect_stdout(said):
                    tvs = server.Tvs(self.path, clock=self.clock)
                    for _ in range(3):
                        self.assertIsNone(tvs.find(self.tv))
                self.assertEqual(1, len(said.getvalue().splitlines()), said.getvalue())
                with open(f"{self.path}.unreadable-{int(self.clock.now)}", "rb") as f:
                    self.assertEqual(content if isinstance(content, bytes) else content.encode(), f.read())
                self.assert_phones_pass_and_a_tv_can_be_let_in(tvs)

    def test_a_file_damaged_while_the_gate_runs_keeps_no_phone_out(self):
        for kind, content in self.damaged():
            with self.subTest(kind):
                self.write(self.whole)
                tvs = server.Tvs(self.path, clock=self.clock)
                self.assertIsNotNone(tvs.find(self.tv))
                self.write(content)
                self.assert_phones_pass_and_a_tv_can_be_let_in(tvs)

    @unittest.skipIf(os.geteuid() == 0, "root reads a file whatever its permissions say")
    def test_a_file_that_may_not_be_read_keeps_no_phone_out(self):
        os.chmod(self.path, 0)
        self.assert_phones_pass_and_a_tv_can_be_let_in(server.Tvs(self.path, clock=self.clock))

    def test_a_file_that_cannot_even_be_put_aside_is_said_once_and_keeps_no_phone_out(self):
        self.write("")
        said = io.StringIO()
        with contextlib.redirect_stdout(said), mock.patch("server.os.replace", side_effect=PermissionError):
            tvs = server.Tvs(self.path, clock=self.clock)
            for _ in range(3):
                self.assertIsNone(tvs.find(self.tv))
        self.assertEqual(1, len(said.getvalue().splitlines()), said.getvalue())
        self.assert_phones_pass_and_a_tv_can_be_let_in(tvs)

    def test_the_service_itself_comes_up_with_a_damaged_file(self):
        self.write(self.whole[:20])
        with the_service_on(self.dir, days=36500) as call:
            self.assertEqual(204, call("/check", self.phone)[0])


class TodaysFolderTest(unittest.TestCase):
    """The gate before this one knew no TVs. Its folder has to do, and what this one writes has to do for it, if the Pi goes back."""

    DEVICE = {"id": str, "name": str, "hash": str, "created": (int, float), "lastUsed": (int, float)}

    def setUp(self):
        self.dir = tempfile.mkdtemp()
        now = time.time()
        self.phones = {f"{n}" * 64: f"Phone {n}" for n in range(3)}
        self.before = [
            {"id": f"0000000{n}", "name": name, "hash": server.digest(token), "created": now - 40 * server.DAY_S, "lastUsed": now - days * server.DAY_S}
            for n, ((token, name), days) in enumerate(zip(self.phones.items(), (0, 1, 29)))
        ]
        self.write("devices.json", json.dumps(self.before, indent=1))
        self.write("token", "LEGACY\n")
        self.write("legacy-retired", "")
        self.write("signin-gate", "GATE\n")
        os.mkdir(os.path.join(self.dir, "snippets"))

    def write(self, name, content):
        with open(os.path.join(self.dir, name), "w") as f:
            f.write(content)

    def devices(self):
        with open(os.path.join(self.dir, "devices.json")) as f:
            return json.load(f)

    def test_the_service_starts_on_it_and_every_phone_stays_signed_in(self):
        with the_service_on(self.dir) as call:
            for token in self.phones:
                self.assertEqual(204, call("/check", token)[0])
            for stranger in (None, "f" * 64, "LEGACY"):
                self.assertEqual(401, call("/check", stranger)[0])
            self.assertEqual(401, call("/check", None, {"X-Original-URI": "/ts/x?totumToken=LEGACY"})[0])
            listed = json.loads(call("/auth/devices", next(iter(self.phones)))[1])
            self.assertEqual(sorted(self.phones.values()), sorted(d["name"] for d in listed))
            self.assertEqual(200, call("/signin?device=Tablet", None, {"X-Totum-Signin-Gate": "GATE"})[0])
        kept = [{k: v for k, v in d.items() if k != "lastUsed"} for d in self.devices()]
        for d in self.before:
            self.assertIn({k: v for k, v in d.items() if k != "lastUsed"}, kept)

    def test_what_it_writes_is_what_the_one_before_reads_and_no_tv_is_in_it(self):
        phone, other, _ = self.phones
        with the_service_on(self.dir) as call:
            for stay in (server.MINE, server.VISIT):
                tv = json.loads(call("/auth/tv", phone, form={"id": TV, "name": "Living room", "stay": stay})[1])
                self.assertEqual(204, call("/check", tv["token"], {"X-Original-URI": f"/fetch/tv/{TV}/screen/poll"})[0])
            self.assertEqual(200, call("/signin?device=Tablet", None, {"X-Totum-Signin-Gate": "GATE"})[0])
            self.assertEqual(204, call("/auth/signout", other, form={})[0])
        written = self.devices()
        self.assertEqual(["Phone 0", "Phone 2", "Tablet"], sorted(d["name"] for d in written))
        for d in written:
            self.assertEqual(self.DEVICE.keys(), d.keys())
            for field, kind in self.DEVICE.items():
                self.assertIsInstance(d[field], kind)
        self.assertNotIn(server.digest(tv["token"]), json.dumps(written))


class HttpTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.devices = server.Devices(os.path.join(self.dir, "devices.json"))
        self.tvs = server.Tvs(os.path.join(self.dir, "tvs.json"))
        gate = server.Gate(self.devices, self.tvs, "", lambda: True)
        handler = server.handler_for(gate, self.devices, "GATE", "PROWLARR")
        self.httpd = ThreadingHTTPServer(("127.0.0.1", 0), handler)
        threading.Thread(target=self.httpd.serve_forever, daemon=True).start()
        self.base = f"http://127.0.0.1:{self.httpd.server_address[1]}"

    def tearDown(self):
        self.httpd.shutdown()
        self.httpd.server_close()

    def call(self, path, method="GET", headers=None, form=None):
        data = urllib.parse.urlencode(form).encode() if form is not None else None
        request = urllib.request.Request(self.base + path, data=data, method=method, headers=headers or {})
        try:
            with urllib.request.urlopen(request) as reply:
                return reply.status, reply.read().decode()
        except urllib.error.HTTPError as e:
            return e.code, ""

    def sign_in(self, name="Pixel 7"):
        code, page = self.call(f"/signin?device={urllib.parse.quote(name)}", headers={"X-Totum-Signin-Gate": "GATE"})
        self.assertEqual(200, code)
        return page.split("token=")[1].split("&")[0]

    def test_signing_in_needs_the_gated_host(self):
        self.assertEqual(403, self.call("/signin?device=x")[0])
        self.assertEqual(403, self.call("/signin?device=x", headers={"X-Totum-Signin-Gate": "guess"})[0])

    def test_a_signed_in_device_passes_the_check_lists_devices_and_can_sign_out(self):
        token = self.sign_in()
        self.assertEqual(204, self.call("/check", headers={"X-Totum-Token": token})[0])
        self.assertEqual(401, self.call("/check")[0])
        code, body = self.call("/auth/devices", headers={"X-Totum-Token": token})
        self.assertEqual((200, ["Pixel 7"]), (code, [d["name"] for d in json.loads(body)]))
        self.assertEqual(204, self.call("/auth/signout", "POST", {"X-Totum-Token": token})[0])
        self.assertEqual(401, self.call("/check", headers={"X-Totum-Token": token})[0])

    def test_the_sign_in_page_hands_over_the_token_and_the_prowlarr_key(self):
        _, page = self.call("/signin?device=Pixel%207", headers={"X-Totum-Signin-Gate": "GATE"})
        self.assertIn("totum://auth?token=", page)
        self.assertIn("key=PROWLARR", page)
        self.assertIn("Pixel 7", page)


    def let_in(self, phone, tv_id=TV, name="Living room", **more):
        code, body = self.call("/auth/tv", "POST", {"X-Totum-Token": phone}, {"id": tv_id, "name": name, **more})
        self.assertEqual(200, code)
        return json.loads(body)

    def check(self, token, address):
        return self.call("/check", headers={"X-Totum-Token": token, "X-Original-URI": address})[0]

    def test_a_phone_lets_a_tv_in_and_the_tv_opens_only_its_own(self):
        answer = self.let_in(self.sign_in())
        self.assertEqual((TV, "visit"), (answer["id"], answer["stay"]))
        self.assertAlmostEqual(server.VISIT_S, answer["leftS"], delta=60)
        self.assertEqual(204, self.check(answer["token"], f"/fetch/tv/{TV}/screen/poll"))
        self.assertEqual(403, self.check(answer["token"], "/fetch/ask"))
        self.assertEqual(403, self.check(answer["token"], f"/fetch/tv/{OTHER_TV}/screen/poll"))
        self.assertEqual(403, self.check(answer["token"], ""))
        self.assertEqual(401, self.check("f" * 64, f"/fetch/tv/{TV}/screen/poll"))

    def test_a_phone_says_whether_a_tv_is_its_own_or_a_visit(self):
        phone = self.sign_in()
        mine = self.let_in(phone, stay="mine")
        self.assertEqual("mine", mine["stay"])
        self.assertAlmostEqual(180 * server.DAY_S, mine["leftS"], delta=60)
        self.assertEqual("visit", self.let_in(phone, OTHER_TV, stay="visit")["stay"])
        header = {"X-Totum-Token": phone}
        self.assertEqual(400, self.call("/auth/tv", "POST", header, {"id": TV, "name": "x", "stay": "for ever"})[0])
        self.assertEqual(204, self.check(mine["token"], f"/fetch/tv/{TV}/screen/poll"))
        _, body = self.call("/auth/devices", headers=header)
        listed = {d["id"]: d for d in json.loads(body) if d.get("tv")}
        self.assertEqual({TV: "mine", OTHER_TV: "visit"}, {tv_id: d["stay"] for tv_id, d in listed.items()})
        self.assertNotIn("until", listed[TV])
        self.assertAlmostEqual(listed[OTHER_TV]["created"] + server.VISIT_S, listed[OTHER_TV]["until"], delta=2)

    def test_a_phone_lets_a_visit_stay_longer_and_signs_out_of_every_tv(self):
        phone = self.sign_in()
        header = {"X-Totum-Token": phone}
        visit, mine = self.let_in(phone), self.let_in(phone, OTHER_TV, stay="mine")
        code, body = self.call("/auth/tv/longer", "POST", header, {"id": TV})
        self.assertEqual((200, TV, "visit"), (code, json.loads(body)["id"], json.loads(body)["stay"]))
        self.assertEqual(404, self.call("/auth/tv/longer", "POST", header, {"id": OTHER_TV})[0])
        self.assertEqual(404, self.call("/auth/tv/longer", "POST", header)[0])
        self.assertEqual((200, '{"signedOut": 2}'), self.call("/auth/tvs/signout", "POST", header))
        for tv_id, tv in ((TV, visit), (OTHER_TV, mine)):
            self.assertEqual(401, self.check(tv["token"], f"/fetch/tv/{tv_id}/screen/poll"))
        self.assertEqual(204, self.check(phone, "/fetch/ask"))

    def test_a_tv_mints_lists_and_revokes_nothing_even_past_the_gate(self):
        phone = self.sign_in()
        tv = {"X-Totum-Token": self.let_in(phone)["token"]}
        self.assertEqual(401, self.call("/auth/tv", "POST", tv, {"id": OTHER_TV, "name": "x"})[0])
        self.assertEqual(401, self.call("/auth/devices", headers=tv)[0])
        self.assertEqual(401, self.call(f"/auth/revoke?id={TV}", "POST", tv)[0])
        self.assertEqual(401, self.call(f"/auth/revoke?id={self.devices.listing()[0]['id']}", "POST", tv)[0])
        self.assertEqual(401, self.call("/auth/signout", "POST", tv)[0])
        self.assertEqual(401, self.call("/auth/tv/longer", "POST", tv, {"id": TV})[0])
        self.assertEqual(401, self.call("/auth/tvs/signout", "POST", tv)[0])
        self.assertEqual((1, [None]), (len(self.devices.listing()), [d.get("ended") for d in self.tvs.listing()]))

    def test_nobody_but_a_signed_in_device_lets_a_tv_in(self):
        for headers in ({}, {"X-Totum-Token": "f" * 64}, {"X-Totum-Token": "LEGACY"}):
            self.assertEqual(401, self.call("/auth/tv", "POST", headers, {"id": TV, "name": "x"})[0])
        self.assertEqual([], self.tvs.listing())

    def test_a_name_that_is_no_tvs_id_is_refused(self):
        phone = {"X-Totum-Token": self.sign_in()}
        for tv_id in ("", "x", "tv-", TV.upper(), TV + "/../ask", TV + "\n", "../" + TV):
            self.assertEqual(400, self.call("/auth/tv", "POST", phone, {"id": tv_id, "name": "x"})[0], tv_id)
        self.assertEqual(400, self.call("/auth/tv", "POST", phone)[0])
        self.assertEqual([], self.tvs.listing())

    def test_every_phone_lists_the_tvs_and_any_of_them_takes_one_back(self):
        first, second = self.sign_in("Pixel 7"), self.sign_in("Tablet")
        tv = self.let_in(first)["token"]
        self.assertEqual(204, self.call("/auth/signout", "POST", {"X-Totum-Token": first})[0])
        self.assertEqual(204, self.check(tv, f"/fetch/tv/{TV}/screen/poll"))
        _, body = self.call("/auth/devices", headers={"X-Totum-Token": second})
        self.assertEqual(
            [("Tablet", None, None), ("Living room", True, "Pixel 7")],
            [(d["name"], d.get("tv"), d.get("letInBy")) for d in json.loads(body)],
        )
        self.assertNotIn("mark", body)
        self.assertNotIn("hash", body)
        self.assertEqual(204, self.call(f"/auth/revoke?id={TV}", "POST", {"X-Totum-Token": second})[0])
        self.assertEqual(401, self.check(tv, f"/fetch/tv/{TV}/screen/poll"))

    def what_it_says_of(self, tv_id):
        with self.assertRaises(urllib.error.HTTPError) as answer:
            urllib.request.urlopen(f"{self.base}/standing?tv={tv_id}")
        return answer.exception.code, json.loads(answer.exception.read())

    def test_standing_tells_the_pi_when_a_tv_was_taken_back_or_let_in_anew(self):
        phone = self.sign_in()
        self.assertEqual((410, {"over": True}), self.what_it_says_of(TV))
        for no_tv in ("/standing", "/standing?tv=", "/standing?tv=x", f"/standing?tv={TV}x"):
            self.assertEqual((404, ""), self.call(no_tv), "only a TV can be over")
        first = self.let_in(phone)["token"]
        said = json.loads(self.call(f"/standing?tv={TV}")[1])
        self.assertEqual({"mark", "stay", "leftS"}, said.keys())
        self.assertEqual(said["mark"], json.loads(self.call(f"/standing?tv={TV}")[1])["mark"])
        self.assertNotIn(said["mark"], first)
        self.let_in(phone)
        self.assertNotEqual(said["mark"], json.loads(self.call(f"/standing?tv={TV}")[1])["mark"])
        self.call(f"/auth/revoke?id={TV}", "POST", {"X-Totum-Token": phone})
        self.assertEqual((410, {"over": True}), self.what_it_says_of(TV))

    def finish_in_the_browser(self, verifier="v" * 64, name="Pixel%207"):
        path = f"/signin?device={name}&state={'s' * 22}&challenge={challenge_of(verifier)}"
        code, page = self.call(path, headers={"X-Totum-Signin-Gate": "GATE"})
        self.assertEqual(200, code)
        return page

    def code_in(self, page):
        return page.split("code=")[1].split('"')[0]

    def swap(self, code, verifier):
        return self.call(server.EXCHANGE, "POST", form={"code": code, "code_verifier": verifier})

    def test_a_link_with_a_code_carries_the_apps_state_and_no_token_or_key(self):
        page = self.finish_in_the_browser()
        self.assertIn("totum://auth?state=" + "s" * 22 + "&amp;code=", page)
        self.assertNotIn("token=", page)
        self.assertNotIn("PROWLARR", page)
        self.assertEqual([], self.devices.listing())

    def test_the_app_swaps_its_code_for_a_token_that_works(self):
        code, body = self.swap(self.code_in(self.finish_in_the_browser()), "v" * 64)
        self.assertEqual(200, code)
        answer = json.loads(body)
        self.assertEqual("PROWLARR", answer["key"])
        self.assertEqual(204, self.call("/check", headers={"X-Totum-Token": answer["token"]})[0])
        self.assertEqual(["Pixel 7"], [d["name"] for d in self.devices.listing()])

    def test_a_code_works_once_and_only_with_its_own_verifier(self):
        code = self.code_in(self.finish_in_the_browser())
        self.assertEqual(200, self.swap(code, "v" * 64)[0])
        self.assertEqual(400, self.swap(code, "v" * 64)[0])
        self.assertEqual(400, self.swap(self.code_in(self.finish_in_the_browser()), "w" * 64)[0])
        self.assertEqual(1, len(self.devices.listing()))

    def test_a_state_or_challenge_the_app_would_not_make_is_refused(self):
        for query in ("state=abc&challenge=" + "c" * 43, "state=" + "s" * 22, "state=" + "s" * 22 + "&challenge=x"):
            self.assertEqual(400, self.call("/signin?device=x&" + query, headers={"X-Totum-Signin-Gate": "GATE"})[0])
        self.assertEqual([], self.devices.listing())

    def test_the_exchange_is_the_one_path_the_gate_lets_through_without_a_token(self):
        self.assertEqual(204, self.call("/check", headers={"X-Original-URI": "/auth/exchange"})[0])
        for other in ("/auth/exchange/", "/auth/exchange?x=1", "/auth/exchange/../ts/", "/auth/devices", "/auth/tv", "//auth/exchange"):
            self.assertEqual(401, self.call("/check", headers={"X-Original-URI": other})[0], other)


class CommandLineTest(unittest.TestCase):
    def test_the_pi_lists_and_signs_out_a_tv_as_it_does_a_device(self):
        folder = tempfile.mkdtemp()
        kept, server.DATA = server.DATA, folder
        try:
            server.Devices(os.path.join(folder, "devices.json")).mint("Pixel 7")
            server.Tvs(os.path.join(folder, "tvs.json")).mint(TV, "Living room", "Pixel 7")
            said = io.StringIO()
            with contextlib.redirect_stdout(said):
                server.main(["server.py", "devices"])
                self.assertEqual(0, server.main(["server.py", "revoke", TV]))
                self.assertEqual(1, server.main(["server.py", "revoke", OTHER_TV]))
                server.main(["server.py", "devices"])
            self.assertIn("Pixel 7", said.getvalue())
            self.assertIn("Living room", said.getvalue())
            self.assertIn("over: signed out", said.getvalue())
        finally:
            server.DATA = kept


class CodesTest(unittest.TestCase):
    def test_a_code_is_good_for_five_minutes_and_the_oldest_makes_room(self):
        clock = Clock()
        codes = server.Codes(clock=clock)
        kept = codes.issue("a", challenge_of("v"))
        clock.now += server.CODE_SECONDS - 1
        self.assertEqual("a", codes.redeem(kept, "v"))
        late = codes.issue("b", challenge_of("v"))
        clock.now += server.CODE_SECONDS
        self.assertIsNone(codes.redeem(late, "v"))
        first = codes.issue("first", challenge_of("v"))
        for n in range(server.MAX_CODES):
            codes.issue(str(n), challenge_of("v"))
        self.assertEqual(server.MAX_CODES, len(codes.waiting))
        self.assertIsNone(codes.redeem(first, "v"))


class OldAppSignInTest(unittest.TestCase):
    def test_a_request_naming_no_device_gets_the_old_token_until_retired_and_then_mints_nothing(self):
        devices = server.Devices(os.path.join(tempfile.mkdtemp(), "devices.json"))
        retired = []
        tvs = server.Tvs(os.path.join(tempfile.mkdtemp(), "tvs.json"))
        gate = server.Gate(devices, tvs, "LEGACY", lambda: bool(retired))
        httpd = ThreadingHTTPServer(("127.0.0.1", 0), server.handler_for(gate, devices, "GATE", "K"))
        threading.Thread(target=httpd.serve_forever, daemon=True).start()
        url = f"http://127.0.0.1:{httpd.server_address[1]}/signin"
        try:
            request = urllib.request.Request(url, headers={"X-Totum-Signin-Gate": "GATE"})
            with urllib.request.urlopen(request) as reply:
                self.assertIn("token=LEGACY", reply.read().decode())
            self.assertEqual([], devices.listing())
            retired.append(True)
            with self.assertRaises(urllib.error.HTTPError) as refused:
                urllib.request.urlopen(request)
            self.assertEqual(400, refused.exception.code)
            self.assertEqual([], devices.listing())
        finally:
            httpd.shutdown()
            httpd.server_close()


if __name__ == "__main__":
    unittest.main()
