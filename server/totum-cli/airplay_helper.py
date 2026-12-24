#!/usr/bin/env python3
import argparse
import asyncio
import json
import os
import sys

MS = 1000
POLL_SECONDS = 1.0
V2_INFO_TIMEOUT_SECONDS = 0.5
V2_INFO_KEYS = ("position", "duration", "rate", "playbackBufferEmpty")
STOP_WAIT_SECONDS = 5
SCAN_ATTEMPTS = 2
SCAN_RETRY_DELAY_SECONDS = 2.0
NEEDS_PAIRING = "AirPlay needs pairing first: run  totum airplay-pair %s"


VIDEO_V1_BIT = 1 << 0
VIDEO_V2_BIT = 1 << 49


def cmtime_seconds(value):
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, (int, float)):
        return float(value)
    if isinstance(value, dict):
        raw = value.get("value")
        timescale = value.get("timescale")
        flags = value.get("flags", 1)
        if (
            isinstance(raw, (int, float))
            and not isinstance(raw, bool)
            and isinstance(timescale, (int, float))
            and not isinstance(timescale, bool)
            and timescale > 0
            and (flags & 1)
        ):
            return float(raw) / float(timescale)
    return None


def to_ms(seconds):
    return int(round(seconds * MS))


def cmtime_ms(seconds):
    return {"flags": 1, "value": to_ms(seconds), "epoch": 0, "timescale": MS}


def _merge_v2_info(payload, state):
    item = payload.get("item")
    if isinstance(item, dict) and item.get("uuid"):
        state["item_uuid"] = item["uuid"]
    playback_state = payload.get("playbackState")
    ready = payload.get("readyToPlay")
    pos = cmtime_seconds(payload.get("position"))
    if pos is not None:
        state["position"] = pos
    dur = cmtime_seconds(payload.get("duration"))
    if ready is False or playback_state == "loading":
        state["duration"] = None
    elif dur is not None:
        state["duration"] = dur
    if isinstance(payload.get("playbackBufferEmpty"), bool):
        state["playbackBufferEmpty"] = payload["playbackBufferEmpty"]
    rate = payload.get("rate")
    if playback_state == "paused":
        state["rate"] = 0.0
    elif isinstance(rate, (int, float)) and not isinstance(rate, bool):
        state["rate"] = float(rate)


def filling(info):
    return info.get("readyToPlay") is False or info.get("playbackBufferEmpty") is True


def apply_v2_command(command, state):
    if not isinstance(command, dict):
        return False
    for key in ("itemCurrent", "item"):
        holder = command.get(key)
        if isinstance(holder, dict) and holder.get("uuid"):
            state["item_uuid"] = holder["uuid"]
    kind = command.get("type")
    if kind == "playbackInfo" and isinstance(command.get("info"), dict):
        _merge_v2_info(command["info"], state)
        return True
    if kind == "playbackState":
        if isinstance(command.get("params"), dict):
            _merge_v2_info(command["params"], state)
        name = command.get("name")
        if name == "paused":
            state["rate"] = 0.0
        elif name == "playing" and not state.get("rate"):
            state["rate"] = 1.0
        elif name == "loading":
            state["duration"] = None
    elif kind == "seek" and command.get("kind") == "response":
        pos = cmtime_seconds(command.get("position"))
        if pos is not None:
            state["position"] = pos
    return False


def feature_bits(features):
    if not features:
        return None
    try:
        words = [int(part, 16) for part in str(features).split(",")]
    except ValueError:
        return None
    return words[0] | (words[1] << 32 if len(words) > 1 else 0)


def video_support(features):
    bits = feature_bits(features)
    if bits is None:
        return None
    return bool(bits & VIDEO_V1_BIT), bool(bits & VIDEO_V2_BIT)


def takes_video(features):
    support = video_support(features)
    return None if support is None else any(support)


def route_name(features):
    support = video_support(features)
    if support is None:
        return "unknown"
    v1, v2 = support
    if v1:
        return "video-v1"
    return "video-v2" if v2 else "no-video"


def say(**event):
    sys.stdout.write(json.dumps(event) + "\n")
    sys.stdout.flush()


def note(message):
    say(event="note", message=message)


class Credentials:
    def __init__(self, path):
        self.path = path

    def load(self):
        if not self.path:
            return None
        try:
            with open(self.path) as saved:
                return json.load(saved).get("credentials")
        except FileNotFoundError:
            return None
        except (OSError, ValueError) as problem:
            note("the AirPlay credentials in %s were unreadable (%s); playing without them" % (self.path, problem))
            return None

    def save(self, credentials, identifier, name):
        directory = os.path.dirname(self.path)
        if directory:
            os.makedirs(directory, exist_ok=True)
        descriptor = os.open(self.path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(descriptor, "w") as saved:
            json.dump({"credentials": credentials, "identifier": identifier, "name": name}, saved)
        os.chmod(self.path, 0o600)


class PyatvDevice:
    def __init__(self, host, credentials):
        self.host = host
        self.credentials = credentials
        self.name = None
        self.model = None
        self.video = None
        self.route = None
        self.connection = None
        self.play_task = None
        self.atv = None
        self.config = None
        self._airplay_mod = None
        self._orig_http_connect = None
        self._http_spy = None
        self._orig_v2_player = None
        self._v2_wrapper = None
        self.v2_player = None
        self.v2_state = {}
        self.v2_info_ready = None
        self._v2_msg_id = 0

    async def open(self):
        import pyatv
        from pyatv.const import Protocol
        import pyatv.protocols.airplay as airplay

        loop = asyncio.get_running_loop()
        config = None
        for attempt in range(1, SCAN_ATTEMPTS + 1):
            found = await pyatv.scan(loop, hosts=[self.host], timeout=5)
            config = next((c for c in found if c.get_service(Protocol.AirPlay)), None)
            if config is not None:
                break
            if attempt < SCAN_ATTEMPTS:
                note(
                    "dewidebug airplay scan attempt %d/%d found no AirPlay service at %s; retrying in %.1fs"
                    % (attempt, SCAN_ATTEMPTS, self.host, SCAN_RETRY_DELAY_SECONDS)
                )
                if SCAN_RETRY_DELAY_SECONDS > 0:
                    await asyncio.sleep(SCAN_RETRY_DELAY_SECONDS)
        if config is None:
            raise RuntimeError("no AirPlay receiver answered at " + self.host)
        if self.credentials:
            config.set_credentials(Protocol.AirPlay, self.credentials)
        self.config = config
        self.name = config.name
        raw = getattr(config.device_info, "raw_model", None)
        self.model = raw or str(config.device_info.model)
        features = config.get_service(Protocol.AirPlay).properties.get("features")
        self.video = takes_video(features)
        self.route = route_name(features)
        self.say_route(airplay, features)
        self.atv = await pyatv.connect(config, loop)
        self._airplay_mod = airplay
        original = airplay.http_connect
        self._orig_http_connect = original

        async def spy(address, port):
            self.connection = await original(address, port)
            return self.connection

        self._http_spy = spy
        airplay.http_connect = spy

        if self.route == "video-v2" and hasattr(airplay, "AirPlayVideoV2Player"):
            device = self
            original_v2 = airplay.AirPlayVideoV2Player
            self._orig_v2_player = original_v2

            class V2PlayerSpy(original_v2):
                def __init__(spy_self, rtsp, stream_protocol, receiver_id):
                    super().__init__(rtsp, stream_protocol, receiver_id)
                    device.v2_player = spy_self

                def _handle_command(spy_self, command):
                    device._on_v2_command(command)
                    return super()._handle_command(command)

            self._v2_wrapper = V2PlayerSpy
            airplay.AirPlayVideoV2Player = V2PlayerSpy

    def _on_v2_command(self, command):
        if apply_v2_command(command, self.v2_state) and self.v2_info_ready is not None:
            self.v2_info_ready.set()

    def _v2_ready(self):
        player = self.v2_player
        if self.route != "video-v2" or player is None:
            return None
        if getattr(player.stream_protocol, "_video_stream_id", None) is None:
            return None
        if getattr(player.rtsp.connection, "transport", None) is None:
            return None
        return player

    def _next_v2_id(self):
        self._v2_msg_id += 1
        return self._v2_msg_id

    def say_route(self, airplay, features):
        from importlib.metadata import version

        v1, v2 = video_support(features) or (None, None)
        patched = hasattr(airplay, "_video_v2_only")
        note(
            "dewidebug airplay route=%s features=%s video_v1=%s video_v2=%s video_v2_patch=%s pyatv=%s model=%s"
            % (self.route, features, v1, v2, patched, version("pyatv"), self.model)
        )
        if self.route == "video-v2" and not patched:
            note("dewidebug airplay this receiver speaks video v2 only and this pyatv lacks the #2941 patch: play_url will fail with 501")

    def start(self, url, start_seconds):
        self.connection = None
        self.v2_player = None
        self.v2_state = {}
        self.v2_info_ready = None
        self._v2_msg_id = 0
        self.play_task = asyncio.ensure_future(self.atv.stream.play_url(url, position=start_seconds))
        return self.play_task

    async def info(self):
        if self.route == "video-v2":
            player = self._v2_ready()
            if player is None:
                return None
            ready = asyncio.Event()
            self.v2_info_ready = ready
            await player.stream_protocol.send_video_command(
                {"type": "playbackInfo", "kind": "request", "messageID": self._next_v2_id()}
            )
            try:
                await asyncio.wait_for(ready.wait(), timeout=V2_INFO_TIMEOUT_SECONDS)
            except asyncio.TimeoutError:
                pass
            return {k: self.v2_state[k] for k in V2_INFO_KEYS if k in self.v2_state}

        import plistlib

        connection = self.connection
        if connection is None:
            return None
        response = await connection.get("/playback-info", allow_error=True)
        if not response.body:
            return {}
        return plistlib.loads(response.body if isinstance(response.body, bytes) else response.body.encode())

    async def rate(self, value):
        if self.route == "video-v2":
            player = self._v2_ready()
            if player is not None:
                await player.stream_protocol.send_video_command({"type": "setRate", "rate": float(value)})
            return
        if self.connection is not None:
            await self.connection.post("/rate?value=%f" % value, allow_error=True)

    async def scrub(self, seconds):
        if self.route == "video-v2":
            player = self._v2_ready()
            item_uuid = self.v2_state.get("item_uuid")
            if player is not None and item_uuid:
                await player.stream_protocol.send_video_command(
                    {
                        "type": "seek",
                        "kind": "request",
                        "messageID": self._next_v2_id(),
                        "item": {"uuid": item_uuid},
                        "time": cmtime_ms(seconds),
                    }
                )
                return True
            note(
                "dewidebug airplay v2 seek %.1fs not sent yet: %s"
                % (seconds, "item uuid not received yet" if player is not None else "the video v2 player is not ready")
            )
            return False
        if self.connection is not None:
            await self.connection.post("/scrub?position=%f" % seconds, allow_error=True)
            return True
        note("dewidebug airplay seek %.1fs not sent yet: no playback connection to the receiver yet" % seconds)
        return False

    async def halt(self):
        if self.atv is not None:
            await self.atv.remote_control.stop()

    async def close(self):
        try:
            if self.atv is not None:
                await self.halt()
                tasks = self.atv.close()
                if tasks:
                    await asyncio.wait(tasks, timeout=2)
        finally:
            if self._airplay_mod is not None:
                if getattr(self._airplay_mod, "http_connect", None) is self._http_spy:
                    self._airplay_mod.http_connect = self._orig_http_connect
                if self._v2_wrapper is not None and getattr(self._airplay_mod, "AirPlayVideoV2Player", None) is self._v2_wrapper:
                    self._airplay_mod.AirPlayVideoV2Player = self._orig_v2_player


class Player:
    def __init__(self, device, host):
        self.device = device
        self.host = host
        self.url = None
        self.stopping = False
        self.watcher = None
        self.last = {"position": 0.0, "duration": None, "rate": 0.0}
        self.held_seek = None

    def clear_held_seek(self, why):
        dropped, self.held_seek = self.held_seek, None
        if dropped is not None:
            note("dewidebug held seek to %dms cleared: %s" % (to_ms(dropped), why))

    async def seek(self, seconds):
        sent = await self.device.scrub(seconds)
        if sent is not False:
            self.clear_held_seek("a newer seek reached the receiver")
            return
        replaced, self.held_seek = self.held_seek, seconds
        note(
            "dewidebug seek to %dms held until the receiver can take it [route=%s]%s"
            % (
                to_ms(seconds),
                getattr(self.device, "route", None),
                "; it replaces the held seek to %dms" % to_ms(replaced) if replaced is not None else "",
            )
        )

    async def apply_held_seek(self):
        seconds = self.held_seek
        if seconds is None:
            return
        try:
            sent = await self.device.scrub(seconds)
        except Exception as problem:
            self.held_seek = None
            say(event="seekRefused", positionMs=to_ms(seconds), message=self.explain(problem))
            return
        if sent is False:
            return
        self.held_seek = None
        note("dewidebug held seek to %dms applied: the receiver is playing the item now" % to_ms(seconds))

    def status(self, state, idle=None):
        say(
            event="status",
            state=state,
            idle=idle,
            positionMs=int((self.last["position"] or 0) * MS),
            durationMs=int(self.last["duration"] * MS) if self.last["duration"] else None,
            contentId=self.url,
        )

    async def load(self, command):
        await self.halt("a new item is being loaded")
        self.clear_held_seek("a new item is being loaded")
        self.url = command["url"]
        self.stopping = False
        self.last = {"position": 0.0, "duration": None, "rate": 0.0}
        started = self.device.start(self.url, command.get("startMs", 0) / MS)
        note(
            "load of %s started at %.1fs [route=%s]"
            % (command.get("title"), command.get("startMs", 0) / MS, getattr(self.device, "route", None))
        )
        self.status("BUFFERING")
        self.watcher = asyncio.ensure_future(self.watch(started, self.url))

    async def watch(self, started, url):
        poller = asyncio.ensure_future(self.poll(url))
        try:
            await started
            outcome = ("IDLE", "FINISHED")
        except asyncio.CancelledError:
            outcome = None
        except Exception as problem:
            say(event="error", message=self.explain(problem))
            outcome = ("IDLE", "ERROR")
        poller.cancel()
        if outcome and not self.stopping and url == self.url:
            self.status(*outcome)

    def explain(self, problem):
        text = "%s: %s" % (type(problem).__name__, problem)
        if type(problem).__name__ == "AuthenticationError":
            return NEEDS_PAIRING % self.host + " (" + text + ")"
        return text

    async def poll(self, url):
        while url == self.url and not self.stopping:
            await asyncio.sleep(POLL_SECONDS)
            try:
                info = await self.device.info()
            except Exception as problem:
                note("playback-info failed: %s" % problem)
                continue
            if not info:
                continue
            duration = info.get("duration")
            rate = info.get("rate", 0.0)
            self.last = {"position": info.get("position", self.last["position"]), "duration": duration, "rate": rate}
            if duration is None or (not rate and filling(info)):
                self.status("BUFFERING")
            else:
                self.status("PLAYING" if rate and rate > 0 else "PAUSED")
                await self.apply_held_seek()

    async def halt(self, why):
        task = self.device.play_task
        if task is None or task.done():
            return
        self.stopping = True
        note("stopping the current item: " + why)
        await self.device.halt()
        try:
            await asyncio.wait_for(asyncio.shield(task), STOP_WAIT_SECONDS)
        except Exception:
            task.cancel()

    async def command(self, command):
        name = command["cmd"]
        if name == "load":
            await self.load(command)
        elif name == "pause":
            await self.device.rate(0.0)
            self.last["rate"] = 0.0
        elif name == "resume":
            await self.device.rate(1.0)
        elif name == "seek":
            await self.seek(command["positionMs"] / MS)
            self.last["position"] = command["positionMs"] / MS
        elif name == "volume":
            note(
                "volume %s%% not sent: AirPlay URL playback has no volume of its own, the TV's volume is the TV's"
                % command.get("percent")
            )
        elif name == "stop":
            self.clear_held_seek("the item was stopped")
            await self.halt("stop")
        elif name == "release":
            await self.halt("release")
            say(event="handback", quit=False, why="AirPlay playback ended; nothing of Totum's is left open")


async def run(host, credentials_path, device=None):
    credentials = Credentials(credentials_path)
    device = device or PyatvDevice(host, credentials.load())
    try:
        await device.open()
    except Exception as problem:
        say(event="error", message="%s: %s" % (type(problem).__name__, problem))
        return 2
    if not credentials.load():
        note("no AirPlay credentials stored for %s; a receiver that requires pairing will refuse" % host)
    say(event="ready", name=device.name, model=device.model, video=getattr(device, "video", None))
    player = Player(device, host)
    loop = asyncio.get_running_loop()
    while True:
        line = await loop.run_in_executor(None, sys.stdin.readline)
        if not line:
            break
        try:
            command = json.loads(line)
            if command["cmd"] == "quit":
                break
            await player.command(command)
        except Exception as problem:
            say(event="error", message="%s: %s" % (type(problem).__name__, problem))
    await device.close()
    return 0


async def pair(host, credentials_path, pin, name):
    import pyatv
    from pyatv.const import Protocol

    loop = asyncio.get_running_loop()
    found = await pyatv.scan(loop, hosts=[host], timeout=5)
    config = next((c for c in found if c.get_service(Protocol.AirPlay)), None)
    if config is None:
        print("No AirPlay receiver answered at %s." % host, file=sys.stderr)
        return 2
    print("Pairing with %s (%s) over AirPlay." % (config.name, host))
    pairing = await pyatv.pair(config, Protocol.AirPlay, loop, name=name)
    try:
        await pairing.begin()
        if pairing.device_provides_pin:
            code = pin or input("Enter the PIN shown on the screen: ").strip()
            pairing.pin(code)
        else:
            print("The receiver shows no PIN; pairing without one.")
        await pairing.finish()
        if not pairing.has_paired:
            print("Pairing did not complete.", file=sys.stderr)
            return 1
        Credentials(credentials_path).save(pairing.service.credentials, config.identifier, config.name)
        print("Paired. The credentials were stored in %s (mode 600); they are never logged." % credentials_path)
        return 0
    finally:
        await pairing.close()


def main(argv=None):
    parser = argparse.ArgumentParser(prog="airplay_helper")
    sub = parser.add_subparsers(dest="mode")
    serve = sub.add_parser("run")
    serve.add_argument("host")
    serve.add_argument("credentials", nargs="?")
    pairing = sub.add_parser("pair")
    pairing.add_argument("host")
    pairing.add_argument("--credentials", required=True)
    pairing.add_argument("--pin")
    pairing.add_argument("--name", default="Totum")
    args = parser.parse_args(argv)
    if args.mode == "pair":
        return asyncio.run(pair(args.host, args.credentials, args.pin, args.name))
    return asyncio.run(run(args.host, args.credentials))


if __name__ == "__main__":
    args = sys.argv[1:]
    if args and args[0] not in ("run", "pair", "-h", "--help"):
        args = ["run"] + args
    sys.exit(main(args))
