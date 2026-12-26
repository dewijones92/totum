import asyncio
import importlib
import io
import json
import os
import stat
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(__file__))
airplay_helper = importlib.import_module("airplay_helper")


class AuthenticationError(Exception):
    pass


class FakeDevice:
    def __init__(self):
        self.calls = []
        self.play_task = None
        self.name = "Fake LG"
        self.model = "DeviceModel.Unknown"
        self.info_now = {}
        self.started = None

    async def open(self):
        self.calls.append("open")

    def start(self, url, start_seconds):
        self.calls.append("start %s %s" % (url, start_seconds))
        self.started = asyncio.get_running_loop().create_future()
        self.play_task = self.started
        return self.started

    async def info(self):
        return self.info_now

    async def rate(self, value):
        self.calls.append("rate %s" % value)

    async def scrub(self, seconds):
        self.calls.append("scrub %s" % seconds)

    async def halt(self):
        self.calls.append("halt")
        if self.started and not self.started.done():
            self.started.set_result(None)

    async def close(self):
        self.calls.append("close")


class Said:
    def __init__(self):
        self.out = io.StringIO()

    def events(self):
        return [json.loads(line) for line in self.out.getvalue().splitlines()]

    def of(self, kind):
        return [e for e in self.events() if e["event"] == kind]


class PlayerTest(unittest.TestCase):
    def setUp(self):
        self.said = Said()
        self.patch = mock.patch.object(sys, "stdout", self.said.out)
        self.patch.start()
        self.addCleanup(self.patch.stop)
        mock.patch.object(airplay_helper, "POLL_SECONDS", 0.01).start()
        self.addCleanup(mock.patch.stopall)
        self.device = FakeDevice()
        self.player = airplay_helper.Player(self.device, "192.168.0.219")

    def run_async(self, steps):
        async def go():
            await steps()
            await asyncio.sleep(0.05)

        asyncio.run(go())

    def load(self, start_ms=0):
        return self.player.command(
            {"cmd": "load", "url": "http://pi/c/ab/hls.m3u8", "type": "x", "title": "Talk", "startMs": start_ms}
        )

    def test_a_load_starts_playing_at_its_own_second_and_says_it_is_buffering_for_that_item(self):
        async def steps():
            await self.load(start_ms=12500)

        self.run_async(steps)

        self.assertIn("start http://pi/c/ab/hls.m3u8 12.5", self.device.calls)
        first = self.said.of("status")[0]
        self.assertEqual("BUFFERING", first["state"])
        self.assertEqual("http://pi/c/ab/hls.m3u8", first["contentId"])

    def test_the_receivers_own_position_and_length_are_reported_while_it_plays(self):
        async def steps():
            await self.load()
            self.device.info_now = {"position": 7.5, "duration": 180.0, "rate": 1.0}
            await asyncio.sleep(0.05)

        self.run_async(steps)

        playing = [s for s in self.said.of("status") if s["state"] == "PLAYING"][-1]
        self.assertEqual(7500, playing["positionMs"])
        self.assertEqual(180000, playing["durationMs"])

    def test_a_rate_of_nothing_is_paused_and_no_length_is_still_buffering(self):
        async def steps():
            await self.load()
            self.device.info_now = {"position": 3.0, "duration": 60.0, "rate": 0.0}
            await asyncio.sleep(0.05)

        self.run_async(steps)

        self.assertEqual("PAUSED", self.said.of("status")[-1]["state"])

    def test_a_rate_of_nothing_with_an_empty_buffer_is_buffering_not_paused(self):
        async def steps():
            await self.load()
            self.device.info_now = {"position": 3.0, "duration": 60.0, "rate": 0.0, "playbackBufferEmpty": True}
            await asyncio.sleep(0.05)

        self.run_async(steps)

        self.assertEqual("BUFFERING", self.said.of("status")[-1]["state"])

    def test_an_item_that_ends_by_itself_is_finished_for_that_item(self):
        async def steps():
            await self.load()
            self.device.started.set_result(None)
            await asyncio.sleep(0.05)

        self.run_async(steps)

        last = self.said.of("status")[-1]
        self.assertEqual(("IDLE", "FINISHED"), (last["state"], last["idle"]))
        self.assertEqual("http://pi/c/ab/hls.m3u8", last["contentId"])

    def test_a_refusal_for_want_of_pairing_names_the_command_that_fixes_it(self):
        async def steps():
            await self.load()
            self.device.started.set_exception(AuthenticationError("status code: 470"))
            await asyncio.sleep(0.05)

        self.run_async(steps)

        message = self.said.of("error")[0]["message"]
        self.assertIn("totum airplay-pair 192.168.0.219", message)
        last = self.said.of("status")[-1]
        self.assertEqual(("IDLE", "ERROR"), (last["state"], last["idle"]))

    def test_stopping_is_not_reported_as_an_item_that_finished(self):
        async def steps():
            await self.load()
            await self.player.command({"cmd": "stop"})
            await asyncio.sleep(0.05)

        self.run_async(steps)

        self.assertIn("halt", self.device.calls)
        self.assertEqual([], [s for s in self.said.of("status") if s["state"] == "IDLE"])

    def test_pause_resume_and_seek_are_the_receivers_rate_and_scrub(self):
        async def steps():
            await self.load()
            await self.player.command({"cmd": "pause"})
            await self.player.command({"cmd": "resume"})
            await self.player.command({"cmd": "seek", "positionMs": 61000})

        self.run_async(steps)

        self.assertEqual(["rate 0.0", "rate 1.0", "scrub 61.0"], [c for c in self.device.calls if c.startswith(("rate", "scrub"))])

    def test_a_volume_is_never_sent_to_the_receiver_and_the_reason_is_noted(self):
        async def steps():
            await self.load()
            await self.player.command({"cmd": "volume", "percent": 90})

        self.run_async(steps)

        self.assertEqual([], [c for c in self.device.calls if "volume" in c])
        self.assertTrue(any("volume 90%" in n["message"] for n in self.said.of("note")))

    def test_a_second_load_stops_the_first_and_the_stopped_one_does_not_end_the_new_item(self):
        async def steps():
            await self.load()
            first = self.device.started
            await self.player.command(
                {"cmd": "load", "url": "http://pi/c/cd/hls.m3u8", "type": "x", "title": "Next", "startMs": 0}
            )
            self.assertTrue(first.done())

        self.run_async(steps)

        self.assertEqual([], [s for s in self.said.of("status") if s["state"] == "IDLE"])
        self.assertEqual(2, len([c for c in self.device.calls if c.startswith("start ")]))


class NotReadyYetDevice(FakeDevice):
    """A receiver that cannot take a seek until playback has started, like pyatv before its connection exists."""

    def __init__(self):
        super().__init__()
        self.ready = False

    async def scrub(self, seconds):
        self.calls.append("scrub %s ready=%s" % (seconds, self.ready))
        return self.ready


class SeekBeforeReadyTest(unittest.TestCase):
    def setUp(self):
        self.said = Said()
        patch = mock.patch.object(sys, "stdout", self.said.out)
        patch.start()
        self.addCleanup(patch.stop)
        mock.patch.object(airplay_helper, "POLL_SECONDS", 0.01).start()
        self.addCleanup(mock.patch.stopall)
        self.device = NotReadyYetDevice()
        self.player = airplay_helper.Player(self.device, "192.168.0.219")

    def run_async(self, steps):
        async def go():
            await steps()
            await asyncio.sleep(0.05)

        asyncio.run(go())

    def load(self, url="http://pi/c/ab/hls.m3u8"):
        return self.player.command({"cmd": "load", "url": url, "type": "x", "title": "Tin Stork 2", "startMs": 0})

    def starts_playing(self):
        self.device.ready = True
        self.device.info_now = {"position": 0.4, "duration": 5400.0, "rate": 1.0}

    def sent(self):
        return [c for c in self.device.calls if c.startswith("scrub") and c.endswith("ready=True")]

    def test_a_seek_before_the_receiver_is_ready_is_held_and_sent_once_it_plays(self):
        async def steps():
            await self.load()
            await self.player.command({"cmd": "seek", "positionMs": 1020285})
            self.starts_playing()
            await asyncio.sleep(0.05)

        self.run_async(steps)

        self.assertEqual(["scrub 1020.285 ready=True"], self.sent())
        notes = [n["message"] for n in self.said.of("note")]
        self.assertTrue(any("held" in n and "1020285ms" in n for n in notes))
        self.assertTrue(any("applied" in n for n in notes))

    def test_a_newer_seek_replaces_the_held_one(self):
        async def steps():
            await self.load()
            await self.player.command({"cmd": "seek", "positionMs": 1020285})
            await self.player.command({"cmd": "seek", "positionMs": 1061450})
            self.starts_playing()
            await asyncio.sleep(0.05)

        self.run_async(steps)

        self.assertEqual(["scrub 1061.45 ready=True"], self.sent())

    def test_a_new_load_clears_a_held_seek(self):
        async def steps():
            await self.load()
            await self.player.command({"cmd": "seek", "positionMs": 1020285})
            await self.load("http://pi/c/cd/hls.m3u8")
            self.starts_playing()
            await asyncio.sleep(0.05)

        self.run_async(steps)

        self.assertEqual([], self.sent())
        self.assertTrue(any("cleared: a new item is being loaded" in n["message"] for n in self.said.of("note")))


class CredentialsTest(unittest.TestCase):
    def test_credentials_are_stored_private_and_read_back_and_never_printed(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "airplay", "airplay-lg-tv.json")
            out = io.StringIO()

            with mock.patch.object(sys, "stdout", out):
                airplay_helper.Credentials(path).save("SECRET-HAP-STRING", "0D:12", "LG TV")
                loaded = airplay_helper.Credentials(path).load()

            self.assertEqual("SECRET-HAP-STRING", loaded)
            self.assertEqual(0o600, stat.S_IMODE(os.stat(path).st_mode))
            self.assertNotIn("SECRET", out.getvalue())

    def test_an_overwritten_file_keeps_its_private_mode(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "c.json")
            open(path, "w").close()
            os.chmod(path, 0o644)

            airplay_helper.Credentials(path).save("x", "i", "n")

            self.assertEqual(0o600, stat.S_IMODE(os.stat(path).st_mode))

    def test_no_file_is_no_credentials_and_a_broken_one_is_noted_not_fatal(self):
        with tempfile.TemporaryDirectory() as directory:
            out = io.StringIO()
            with mock.patch.object(sys, "stdout", out):
                self.assertIsNone(airplay_helper.Credentials(os.path.join(directory, "none.json")).load())
                broken = os.path.join(directory, "broken.json")
                with open(broken, "w") as handle:
                    handle.write("{not json")
                self.assertIsNone(airplay_helper.Credentials(broken).load())
                self.assertIsNone(airplay_helper.Credentials(None).load())

            self.assertIn("unreadable", out.getvalue())


try:
    import pyatv
except ImportError:
    pyatv = None

PYATV_MISSING = pyatv is None and not os.environ.get("CI")
PYATV_MISSING_REASON = "pyatv is not installed here; CI and the image build install the pinned set"

LG_FEATURES = "0x7F8AD0,0xB8BCF46"
LG_RECEIVER_ID = "AA:BB:CC:DD:EE:FF"
LG_CREDENTIALS = ":".join(["ab" * 32, "cd" * 32, "ef" * 16, "01" * 16])


def lg_config(features, credentials=None):
    from ipaddress import IPv4Address

    import pyatv.conf
    from pyatv.const import Protocol

    config = pyatv.conf.AppleTV(IPv4Address("192.168.0.219"), "Fake LG")
    properties = {"features": features, "deviceid": LG_RECEIVER_ID, "model": "OLED99Z94LA"}
    config.add_service(pyatv.conf.ManualService("fake-lg", Protocol.AirPlay, 7000, properties))
    if credentials:
        config.set_credentials(Protocol.AirPlay, credentials)
    return config


@unittest.skipIf(PYATV_MISSING, PYATV_MISSING_REASON)
class PairingAgainstPyatvsOwnServerTest(unittest.TestCase):
    def setUp(self):
        import pyatv.protocols.airplay.pairing as pairing
        import pyatv.protocols.airplay.server_auth as server_auth
        from pyatv.auth.server_auth import PIN_CODE
        from pyatv.support.http import HttpRequest

        self.pin = str(PIN_CODE)
        self.server = self.server_class(server_auth)("Fake LG")
        self.requests = []
        server, requests = self.server, self.requests

        class Connection:
            closed = False

            async def post(self, path, headers=None, body=None, allow_error=False):
                requests.append(path)
                wire = {key: str(value) for key, value in (headers or {}).items()}
                response = server.handle_request(HttpRequest("POST", path, "RTSP", "1.0", wire, body or b""))
                return response

            def close(self):
                self.closed = True

        async def connect(address, port):
            return Connection()

        config = lg_config("0x4A7FCA00,0x3C356BD0")

        async def scan(loop, hosts=None, timeout=5, **kwargs):
            return [config]

        for target in (
            mock.patch.object(pairing, "http_connect", connect),
            mock.patch.object(pyatv, "scan", scan),
            mock.patch.object(server_auth, "new_server_session", self.keyword_server_session(server_auth)),
        ):
            target.start()
            self.addCleanup(target.stop)

    @staticmethod
    def server_class(server_auth):
        class FakeReceiver(server_auth.BaseAirPlayServerAuth):
            def enable_encryption(self, output_key, input_key):
                pass

        return FakeReceiver

    @staticmethod
    def keyword_server_session(server_auth):
        import binascii
        import hashlib

        from srptools import SRPContext, SRPServerSession, constants

        def new_server_session(keys, pin):
            context = SRPContext(
                "Pair-Setup",
                str(pin),
                prime=constants.PRIME_3072,
                generator=constants.PRIME_3072_GEN,
                hash_func=hashlib.sha512,
                bits_salt=128,
                bits_random=512,
            )
            username, verifier, salt = context.get_user_data_triplet()
            context_server = SRPContext(
                username,
                prime=constants.PRIME_3072,
                generator=constants.PRIME_3072_GEN,
                hash_func=hashlib.sha512,
                bits_salt=128,
                bits_random=512,
            )
            session = SRPServerSession(
                context_server, password_verifier=verifier, private=binascii.hexlify(keys.auth).decode()
            )
            return session, salt

        return new_server_session

    def test_the_client_side_srp_session_can_be_built_from_a_pin(self):
        from pyatv.auth.hap_srp import SRPAuthHandler

        handler = SRPAuthHandler()
        handler.initialize()
        handler.step1(self.pin)

    def test_pairing_with_the_pin_the_receiver_shows_stores_credentials(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "airplay", "airplay-fake-lg.json")
            out = io.StringIO()

            with mock.patch.object(sys, "stdout", out):
                code = asyncio.run(airplay_helper.pair("192.168.0.219", path, self.pin, "Totum"))

            saved = airplay_helper.Credentials(path).load()
            self.assertEqual(0, code, out.getvalue())
            self.assertEqual(["/pair-pin-start", "/pair-setup", "/pair-setup", "/pair-setup"], self.requests)
            self.assertEqual(4, len(saved.split(":")), "a HAP credential is four hex parts")
            self.assertTrue(all(all(c in "0123456789abcdef" for c in part) and part for part in saved.split(":")))
            self.assertEqual(0o600, stat.S_IMODE(os.stat(path).st_mode))
            self.assertNotIn(saved, out.getvalue())


class FakeVideoV2Receiver:
    """An LG-style receiver: AirPlay video v2 only, so /play and /playback-info are 404 and PUT /setProperty is 501."""

    STREAM_ID = 6

    def __init__(self, auto_end=True):
        import plistlib

        self.plistlib = plistlib
        self.auto_end = auto_end
        self.requests = []
        self.commands = []
        self.remote_control_setup = None
        self.event_channel = None
        self.connection = FakeReceiverConnection(self)
        self.item_uuid = None
        self.position_ms = 0
        self.duration_ms = 600000
        self.rate = 0
        self.state = "loading"

    def answer(self, method, uri, headers, body):
        from pyatv.support.http import HttpResponse

        self.requests.append("%s %s" % (method, uri))
        wire = {"CSeq": str(headers.get("CSeq", "-1"))}
        path = uri.split("?")[0]
        if method == "SETUP":
            return self.setup(wire, self.plistlib.loads(body))
        if method == "RECORD" or (method, path) == ("POST", "/feedback"):
            return HttpResponse("RTSP", "1.0", 200, "OK", wire, b"")
        if (method, path) == ("POST", "/command") and str(headers.get("X-Apple-StreamID")) == str(self.STREAM_ID):
            return self.command(wire, body)
        if method == "PUT":
            return HttpResponse("RTSP", "1.0", 501, "Not Implemented", wire, b"")
        return HttpResponse("RTSP", "1.0", 404, "Not Found", wire, b"")

    def setup(self, wire, plist):
        from pyatv.support.http import HttpResponse

        streams = plist.get("streams")
        if streams:
            self.remote_control_setup = streams[0]
            reply = {"streams": [{"streamID": self.STREAM_ID, "type": streams[0]["type"]}]}
        else:
            reply = {"eventPort": 7001, "timingPort": 7002}
        return HttpResponse("RTSP", "1.0", 200, "OK", wire, self.plistlib.dumps(reply, fmt=self.plistlib.FMT_BINARY))

    @staticmethod
    def cmtime(ms):
        return {"value": int(ms), "timescale": 1000, "flags": 1, "epoch": 0}

    def info_payload(self):
        return {
            "rate": self.rate,
            "readyToPlay": self.state != "loading",
            "playbackLikelyToKeepUp": self.state != "loading",
            "position": self.cmtime(self.position_ms),
            "duration": self.cmtime(self.duration_ms),
            "playbackState": self.state,
            "item": {"uuid": self.item_uuid},
        }

    def command(self, wire, body):
        from pyatv.support.http import HttpResponse

        inner = self.plistlib.loads(self.plistlib.loads(body)["params"]["data"])
        self.commands.append(inner)
        kind = inner["type"]
        if kind == "insertPlayQueueItem":
            self.item_uuid = inner["item"]["uuid"]
            self.tell({"type": "notification", "name": "currentItemChanged", "itemCurrent": {"uuid": self.item_uuid}})
        elif kind == "setRate":
            self.rate = inner["rate"]
            if self.rate > 0:
                self.state = "playing"
                if self.auto_end:
                    asyncio.get_running_loop().call_later(0.05, self.play_to_the_end)
                else:
                    self.tell(
                        {
                            "type": "playbackState",
                            "name": "playing",
                            "item": {"uuid": self.item_uuid},
                            "params": self.info_payload(),
                        }
                    )
            else:
                self.state = "paused"
                self.tell({"type": "playbackState", "name": "paused"})
        elif kind == "playbackInfo" and inner.get("kind") == "request":
            self.tell(
                {
                    "type": "playbackInfo",
                    "kind": "response",
                    "messageID": inner.get("messageID"),
                    "info": self.info_payload(),
                }
            )
        elif kind == "seek" and inner.get("kind") == "request":
            item = inner.get("item") or {}
            time_val = inner.get("time")
            if item.get("uuid") == self.item_uuid and isinstance(time_val, dict) and time_val.get("timescale"):
                self.position_ms = int(round(time_val["value"] * 1000 / time_val["timescale"]))
                self.tell(
                    {
                        "type": "seek",
                        "kind": "response",
                        "messageID": inner.get("messageID"),
                        "position": self.cmtime(self.position_ms),
                    }
                )
        return HttpResponse("RTSP", "1.0", 200, "OK", wire, b"")

    def play_to_the_end(self):
        for event in (
            {"type": "playbackState", "name": "playing"},
            {"type": "notification", "name": "itemPlayedToEnd"},
        ):
            self.tell(event)

    def tell(self, event):
        from pyatv.support.http import HttpRequest

        handler = getattr(self.event_channel, "request_handler", None)
        if handler is None:
            return
        data = self.plistlib.dumps(event, fmt=self.plistlib.FMT_BINARY)
        body = self.plistlib.dumps({"params": {"data": data}}, fmt=self.plistlib.FMT_BINARY)
        handler(HttpRequest("POST", "/command", "RTSP", "1.0", {"CSeq": "1"}, body))


class FakeReceiverConnection:
    local_ip = "127.0.0.1"
    remote_ip = "192.168.0.219"

    def __init__(self, receiver):
        self.receiver = receiver
        self.transport = object()

    async def send_and_receive(
        self, method, uri, protocol="HTTP/1.1", user_agent=None, content_type=None,
        headers=None, body=None, allow_error=False, timeout=10,
    ):
        from pyatv import exceptions

        response = self.receiver.answer(method, uri, headers or {}, body)
        if response.code >= 400 and not allow_error:
            raise exceptions.HttpError(
                "%s method %s failed with code %s: %s" % (protocol, method, response.code, response.message),
                response.code,
            )
        return response

    async def get(self, path, allow_error=False):
        return await self.send_and_receive("GET", path, allow_error=allow_error)

    async def post(self, path, headers=None, body=None, allow_error=False):
        return await self.send_and_receive("POST", path, headers=headers, body=body, allow_error=allow_error)

    def close(self):
        self.transport = None


@unittest.skipIf(PYATV_MISSING, PYATV_MISSING_REASON)
class VideoV2OnlyReceiverTest(unittest.TestCase):
    URL = "http://192.168.0.5:8771/c/ab12/hls.m3u8"

    def setUp(self):
        import pyatv.protocols.airplay as airplay
        import pyatv.protocols.raop.protocols.airplayv2 as airplayv2
        from pyatv.protocols.airplay.channels import EventChannel

        self.receiver = FakeVideoV2Receiver()
        self.said = Said()
        receiver = self.receiver
        config = lg_config(LG_FEATURES, LG_CREDENTIALS)

        async def scan(loop, hosts=None, timeout=5, **kwargs):
            return [config]

        async def http_connect(address, port):
            return receiver.connection

        async def verify_connection(credentials, connection):
            return object()

        async def setup_channel(factory, verifier, address, port, salt, output_info, input_info):
            receiver.event_channel = EventChannel(bytes(32), bytes(32))
            return mock.Mock(), receiver.event_channel

        for target in (
            mock.patch.object(pyatv, "scan", scan),
            mock.patch.object(airplay, "http_connect", http_connect),
            mock.patch.object(airplayv2, "verify_connection", verify_connection),
            mock.patch.object(airplayv2, "setup_channel", setup_channel),
            mock.patch.object(sys, "stdout", self.said.out),
        ):
            target.start()
            self.addCleanup(target.stop)

    def with_open_device(self, steps):
        async def go():
            device = airplay_helper.PyatvDevice("192.168.0.219", LG_CREDENTIALS)
            await device.open()
            try:
                await steps(device)
            finally:
                await device.close()
            return device

        return asyncio.run(go())

    def play(self, url, start_seconds=0):
        async def steps(device):
            await asyncio.wait_for(device.start(url, start_seconds), 10)

        return self.with_open_device(steps)

    def test_the_pinned_pyatv_carries_the_video_v2_patch(self):
        import pyatv.protocols.airplay as airplay

        self.assertTrue(
            hasattr(airplay, "_video_v2_only"),
            "pyatv #2941 is not applied: run server/totum-cli/patches/apply.sh <python> (the image build and CI do)",
        )

    def test_the_pinned_pyatv_reads_a_lower_features_word_that_is_not_zero_padded(self):
        from pyatv.protocols.airplay.utils import AirPlayFlags, parse_features

        self.assertIn(AirPlayFlags.SupportsAirPlayVideoV2, parse_features("0x1,0x20000"))
        self.assertEqual(
            AirPlayFlags(0xB8BCF46 << 32 | 0x7F8AD0),
            parse_features(LG_FEATURES),
            "pyatv #2942 is not applied: a lower word that is not zero-padded is read wrongly",
        )

    def test_our_url_is_queued_on_a_remote_control_stream_instead_of_asking_the_tv_to_play_it(self):
        self.play(self.URL, start_seconds=12.5)

        self.assertEqual(
            ["insertPlayQueueItem", "setProperty", "setRate"], [command["type"] for command in self.receiver.commands]
        )
        item = self.receiver.commands[0]["item"]
        self.assertEqual(self.URL, item["Content-Location"])
        self.assertEqual("streaming", item["mediaType"])
        self.assertEqual(12000000000, item["Start-Position"]["value"], "pyatv truncates a start place to whole seconds")
        self.assertEqual(1.0, self.receiver.commands[2]["rate"])
        self.assertEqual(130, self.receiver.remote_control_setup["type"])
        self.assertEqual(LG_RECEIVER_ID + "-RCS-2", self.receiver.remote_control_setup["channelID"])
        self.assertNotIn("POST /play", self.receiver.requests)
        self.assertEqual([], [r for r in self.receiver.requests if r.startswith("PUT ")])

    def test_the_helper_reports_the_item_finished_once_the_receiver_says_it_played_to_the_end(self):
        async def steps(device):
            player = airplay_helper.Player(device, "192.168.0.219")
            with mock.patch.object(airplay_helper, "POLL_SECONDS", 0.01):
                await player.command({"cmd": "load", "url": self.URL, "type": "x", "title": "Talk", "startMs": 0})
                await asyncio.wait_for(player.watcher, 10)

        self.with_open_device(steps)

        self.assertEqual([], self.said.of("error"))
        last = self.said.of("status")[-1]
        self.assertEqual(("IDLE", "FINISHED", self.URL), (last["state"], last["idle"], last["contentId"]))

    def test_the_helper_says_which_route_pyatv_will_take_and_that_the_receiver_takes_pictures(self):
        async def steps(device):
            pass

        device = self.with_open_device(steps)

        notes = [n["message"] for n in self.said.of("note") if n["message"].startswith("dewidebug airplay route")]
        self.assertEqual(1, len(notes), self.said.out.getvalue())
        self.assertIn("route=video-v2", notes[0])
        self.assertIn("video_v1=False", notes[0])
        self.assertIn("video_v2=True", notes[0])
        self.assertIn("features=" + LG_FEATURES, notes[0])
        self.assertIn("video_v2_patch=True", notes[0])
        self.assertTrue(device.video)

    def test_video_v2_polling_pause_resume_and_seek_use_remote_control_commands(self):
        self.receiver.auto_end = False
        self.receiver.position_ms = 4083

        async def steps(device):
            player = airplay_helper.Player(device, "192.168.0.219")
            with mock.patch.object(airplay_helper, "POLL_SECONDS", 0.01):
                await player.command({"cmd": "load", "url": self.URL, "type": "x", "title": "Talk", "startMs": 0})
                await asyncio.sleep(0.06)
                await player.command({"cmd": "pause"})
                await asyncio.sleep(0.04)
                await player.command({"cmd": "resume"})
                await asyncio.sleep(0.04)
                await player.command({"cmd": "seek", "positionMs": 61000})
                await asyncio.sleep(0.05)
                await player.command({"cmd": "stop"})

        self.with_open_device(steps)

        self.assertEqual([], self.said.of("error"))
        self.assertFalse(any("/playback-info" in r or "/rate" in r or "/scrub" in r for r in self.receiver.requests))
        cmd_types = [c["type"] for c in self.receiver.commands]
        self.assertIn("playbackInfo", cmd_types)
        self.assertIn("seek", cmd_types)
        rates = [c["rate"] for c in self.receiver.commands if c["type"] == "setRate"]
        self.assertEqual([1.0, 0.0, 1.0], rates)
        seek_cmd = next(c for c in self.receiver.commands if c["type"] == "seek")
        self.assertEqual("request", seek_cmd["kind"])
        self.assertEqual({"uuid": self.receiver.item_uuid}, seek_cmd["item"])
        self.assertEqual(61000, seek_cmd["time"]["value"])
        self.assertEqual(1000, seek_cmd["time"]["timescale"])
        statuses = self.said.of("status")
        self.assertTrue(any(s["state"] == "PLAYING" and s["positionMs"] == 4083 and s["durationMs"] == 600000 for s in statuses))
        self.assertTrue(any(s["state"] == "PAUSED" for s in statuses))
        self.assertTrue(any(s["state"] == "PLAYING" and s["positionMs"] == 61000 for s in statuses))


class VideoV2ProtocolHelpersTest(unittest.TestCase):
    def test_cmtime_seconds_parses_valid_cmtime_and_ignores_invalid(self):
        self.assertAlmostEqual(4.083, airplay_helper.cmtime_seconds({"value": 4083, "timescale": 1000, "flags": 1, "epoch": 0}))
        self.assertAlmostEqual(120.0, airplay_helper.cmtime_seconds({"value": 120_000_000_000, "timescale": 1_000_000_000, "flags": 1, "epoch": 0}))
        self.assertIsNone(airplay_helper.cmtime_seconds({"value": 0, "timescale": 0, "flags": 0, "epoch": 0}))
        self.assertIsNone(airplay_helper.cmtime_seconds(None))
        self.assertAlmostEqual(12.5, airplay_helper.cmtime_seconds(12.5))

    def test_v2_info_from_command_tracks_loading_playing_paused_and_seek(self):
        state = {}
        uuid = "E3C14801-D8AB-426D-844E-B83324F81720"
        airplay_helper.apply_v2_command(
            {"type": "notification", "name": "currentItemChanged", "itemCurrent": {"uuid": uuid}}, state
        )
        self.assertEqual(uuid, state["item_uuid"])

        airplay_helper.apply_v2_command(
            {"type": "playbackInfo", "kind": "response", "info": {"rate": 1, "readyToPlay": False, "playbackState": "loading", "item": {"uuid": uuid}}},
            state,
        )
        self.assertIsNone(state.get("duration"))

        airplay_helper.apply_v2_command(
            {
                "type": "playbackInfo",
                "kind": "response",
                "info": {
                    "rate": 1,
                    "readyToPlay": True,
                    "playbackState": "playing",
                    "position": {"value": 4083, "timescale": 1000, "flags": 1, "epoch": 0},
                    "duration": {"value": 600000, "timescale": 1000, "flags": 1, "epoch": 0},
                    "item": {"uuid": uuid},
                },
            },
            state,
        )
        self.assertAlmostEqual(4.083, state["position"])
        self.assertAlmostEqual(600.0, state["duration"])
        self.assertEqual(1.0, state["rate"])

        airplay_helper.apply_v2_command({"type": "playbackState", "name": "paused"}, state)
        self.assertEqual(0.0, state["rate"])

        airplay_helper.apply_v2_command(
            {"type": "seek", "kind": "response", "messageID": 3, "position": {"value": 120000, "timescale": 1000, "flags": 1, "epoch": 0}},
            state,
        )
        self.assertAlmostEqual(120.0, state["position"])


class ReadyTest(unittest.TestCase):
    def ready_event(self, video):
        said = Said()
        device = FakeDevice()
        device.video = video
        with mock.patch.object(sys, "stdin", io.StringIO("")), mock.patch.object(sys, "stdout", said.out):
            asyncio.run(airplay_helper.run("192.168.0.219", None, device))
        return said.of("ready")[0]

    def test_the_ready_event_says_whether_the_receiver_takes_pictures(self):
        self.assertTrue(self.ready_event(True)["video"])
        self.assertFalse(self.ready_event(False)["video"])
        self.assertIsNone(self.ready_event(None)["video"])

    def test_the_video_feature_is_bit_zero_of_the_first_features_word(self):
        self.assertTrue(airplay_helper.takes_video("0x1F"))
        self.assertTrue(airplay_helper.takes_video("0x4A7FDFD5,0x3C155FDE"))
        self.assertFalse(airplay_helper.takes_video("0x4A7FDFD4,0x3C155FDE"))

    def test_a_receiver_with_only_video_v2_takes_pictures_and_its_route_is_named(self):
        self.assertTrue(airplay_helper.takes_video(LG_FEATURES))
        self.assertEqual("video-v2", airplay_helper.route_name(LG_FEATURES))
        self.assertEqual("video-v1", airplay_helper.route_name("0x4A7FDFD5,0x3C155FDE"))
        self.assertEqual("no-video", airplay_helper.route_name("0x4A7FDFD4,0x3C155FDE"))
        self.assertEqual("unknown", airplay_helper.route_name("not hex"))

    def test_the_video_v2_bit_is_read_from_the_second_word_without_padding_it(self):
        self.assertEqual((False, True), airplay_helper.video_support("0x0,0x20000"))
        self.assertEqual((True, True), airplay_helper.video_support("0x1,0x20000"))
        self.assertEqual((False, False), airplay_helper.video_support("0x7F8AD0"))

    def test_features_that_are_missing_or_unreadable_say_nothing_rather_than_no(self):
        self.assertIsNone(airplay_helper.takes_video(None))
        self.assertIsNone(airplay_helper.takes_video(""))
        self.assertIsNone(airplay_helper.takes_video("not hex"))


class WakeGraceRetryTest(unittest.TestCase):
    def _fake_pyatv_modules(self, scan_results):
        import types

        scan_calls = []
        connect_calls = []

        class FakeProtocol:
            AirPlay = "airplay"

        class FakeService:
            properties = {"features": LG_FEATURES}

        class FakeDeviceInfo:
            raw_model = "OLED99Z94LA"
            model = "OLED99Z94LA"

        class FakeConfig:
            name = "Fake LG"
            device_info = FakeDeviceInfo()

            def __init__(self, has_airplay=True):
                self._has_airplay = has_airplay
                self.saved_credentials = None

            def get_service(self, proto):
                return FakeService() if self._has_airplay and proto == FakeProtocol.AirPlay else None

            def set_credentials(self, proto, creds):
                self.saved_credentials = (proto, creds)

        async def fake_scan(loop, hosts=None, timeout=5):
            idx = len(scan_calls)
            scan_calls.append(hosts)
            raw = scan_results[idx] if idx < len(scan_results) else []
            return [FakeConfig() if item == "lg" else FakeConfig(has_airplay=False) for item in raw]

        async def fake_connect(config, loop):
            connect_calls.append(config.name)
            return mock.Mock(close=lambda: [])

        async def fake_http_connect(address, port):
            return mock.Mock()

        pyatv_mod = types.ModuleType("pyatv")
        pyatv_mod.scan = fake_scan
        pyatv_mod.connect = fake_connect
        const_mod = types.ModuleType("pyatv.const")
        const_mod.Protocol = FakeProtocol
        protocols_mod = types.ModuleType("pyatv.protocols")
        airplay_mod = types.ModuleType("pyatv.protocols.airplay")
        airplay_mod.http_connect = fake_http_connect
        airplay_mod._video_v2_only = True
        protocols_mod.airplay = airplay_mod
        pyatv_mod.const = const_mod
        pyatv_mod.protocols = protocols_mod

        modules = {
            "pyatv": pyatv_mod,
            "pyatv.const": const_mod,
            "pyatv.protocols": protocols_mod,
            "pyatv.protocols.airplay": airplay_mod,
        }
        return modules, scan_calls, connect_calls

    def test_transient_empty_first_scan_retries_once_and_succeeds(self):
        modules, scan_calls, connect_calls = self._fake_pyatv_modules([[], ["lg"]])
        said = Said()

        with (
            mock.patch.dict(sys.modules, modules),
            mock.patch.object(sys, "stdout", said.out),
            mock.patch.object(airplay_helper, "SCAN_RETRY_DELAY_SECONDS", 0.0, create=True),
            mock.patch("importlib.metadata.version", return_value="0.16.1"),
        ):
            device = airplay_helper.PyatvDevice("192.168.0.219", None)
            asyncio.run(device.open())

        self.assertEqual([["192.168.0.219"], ["192.168.0.219"]], scan_calls)
        self.assertEqual(["Fake LG"], connect_calls)
        self.assertEqual("Fake LG", device.name)

    def test_persistent_empty_scans_fail_after_all_attempts(self):
        modules, scan_calls, _ = self._fake_pyatv_modules([[], []])
        said = Said()

        with (
            mock.patch.dict(sys.modules, modules),
            mock.patch.object(sys, "stdout", said.out),
            mock.patch.object(airplay_helper, "SCAN_RETRY_DELAY_SECONDS", 0.0, create=True),
        ):
            device = airplay_helper.PyatvDevice("192.168.0.219", None)
            with self.assertRaisesRegex(RuntimeError, "no AirPlay receiver answered at 192.168.0.219"):
                asyncio.run(device.open())

        self.assertEqual(2, len(scan_calls))


if __name__ == "__main__":
    unittest.main()
