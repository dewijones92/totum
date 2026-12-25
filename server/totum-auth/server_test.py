import base64
import hashlib
import json
import os
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.parse
import urllib.request
from http.server import ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(__file__))
import server  # noqa: E402


def challenge_of(verifier):
    return base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()


class Clock:
    def __init__(self):
        self.now = 1_000_000.0

    def __call__(self):
        return self.now


class DevicesAndGateTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.path = os.path.join(self.dir, "devices.json")
        self.clock = Clock()
        self.devices = server.Devices(self.path, clock=self.clock, days=30)
        self.retired = False
        self.gate = server.Gate(self.devices, "LEGACY", lambda: self.retired, clock=self.clock)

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


class HttpTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.devices = server.Devices(os.path.join(self.dir, "devices.json"))
        gate = server.Gate(self.devices, "", lambda: True)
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
        for other in ("/auth/exchange/", "/auth/exchange?x=1", "/auth/exchange/../ts/", "/auth/devices", "//auth/exchange"):
            self.assertEqual(401, self.call("/check", headers={"X-Original-URI": other})[0], other)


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
        gate = server.Gate(devices, "LEGACY", lambda: bool(retired))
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
