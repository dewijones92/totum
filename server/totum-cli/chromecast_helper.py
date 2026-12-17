#!/usr/bin/env python3
import json
import os
import sys
import threading
import time

import pychromecast

MS = 1000


def say(**event):
    sys.stdout.write(json.dumps(event) + "\n")
    sys.stdout.flush()


IDLE_APPS = (None, "E8C28D3C")
DEFAULT_MEDIA_RECEIVER = "CC1AD845"


def note(message):
    say(event="note", message=message)


class Handback:
    def __init__(self, path=None):
        self.path = path
        self.ours = self.remembered()

    def remembered(self):
        if not self.path:
            return None
        try:
            with open(self.path) as saved:
                ours = bool(json.load(saved).get("ours"))
        except FileNotFoundError:
            return None
        except (OSError, ValueError) as problem:
            note("the remembered hand-back in %s was unreadable (%s); ignored" % (self.path, problem))
            return None
        note("remembered from before a restart: the receiver app %s" % (
            "is Totum's to quit on stop" if ours else "was not Totum's"
        ))
        return ours or None

    def remember(self):
        if not self.path:
            return
        try:
            if self.ours:
                with open(self.path, "w") as saved:
                    json.dump({"ours": True}, saved)
            elif os.path.exists(self.path):
                os.remove(self.path)
        except OSError as problem:
            note("could not remember the hand-back in %s: %s" % (self.path, problem))

    def loading(self, cast):
        app = cast.app_id
        if app == DEFAULT_MEDIA_RECEIVER:
            if self.ours is None:
                self.ours = False
                note("the Default Media Receiver was already open before Totum's first load; not Totum's to quit")
            return
        self.ours = app in IDLE_APPS
        self.remember()
        note("before this load the TV ran %s, so the receiver app %s" % (
            app or "nothing",
            "is Totum's to quit on stop" if self.ours else "stays when Totum stops",
        ))

    def release(self, cast):
        ours, self.ours = self.ours, None
        self.remember()
        app = cast.app_id
        if not ours:
            why = "Totum did not launch the app on the TV (%s); left it open" % (app or "nothing running")
            note(why)
            return {"quit": False, "why": why}
        if app != DEFAULT_MEDIA_RECEIVER:
            why = "the TV now shows %s, not Totum's receiver; left it open" % (app or "nothing")
            note(why)
            return {"quit": False, "why": why}
        try:
            cast.quit_app()
        except Exception as problem:
            why = "quitting the receiver app failed: %s" % problem
            note(why)
            return {"quit": False, "why": why}
        why = "quit the receiver app Totum launched"
        note(why)
        return {"quit": True, "why": why}


def now_of(status):
    adjusted = getattr(status, "adjusted_current_time", None)
    return adjusted if adjusted is not None else status.current_time


def text_tracks(status):
    offered = getattr(status, "subtitle_tracks", None)
    if not isinstance(offered, (list, tuple)):
        return []
    return [
        {"id": track.get("trackId"), "language": track.get("language"), "name": track.get("name")}
        for track in offered
        if isinstance(track, dict) and track.get("type") == "TEXT" and track.get("trackId") is not None
    ]


class TrackReporter:
    def __init__(self):
        self.last = None

    def report(self, status):
        now = (
            status.content_id,
            tuple((t["id"], t["language"]) for t in text_tracks(status)),
            tuple(getattr(status, "current_subtitle_tracks", None) or ()),
        )
        if now == self.last:
            return
        first = self.last is None
        self.last = now
        if first and not now[1]:
            return
        say(
            event="tracks",
            contentId=status.content_id,
            tracks=text_tracks(status),
            active=list(now[2]),
        )


TRACKS = TrackReporter()


def in_background(work):
    threading.Thread(target=work, daemon=True).start()


SEND_ANYWAY_AFTER_S = 15.0


class HeldSeek:
    def __init__(self, run=in_background, clock=time.monotonic):
        self.run = run
        self.clock = clock
        self.lock = threading.Lock()
        self.url = None
        self.media = None
        self.position_ms = None
        self.held_at = None

    def has_session(self, status):
        if status is None or getattr(status, "media_session_id", None) is None:
            return False
        content = getattr(status, "content_id", None)
        return self.url is None or content is None or content == self.url

    def held_too_long_for_another_address(self, status):
        if status is None or getattr(status, "media_session_id", None) is None or self.held_at is None:
            return False
        return self.clock() - self.held_at >= SEND_ANYWAY_AFTER_S

    def loading(self, url):
        self.clear("a new item is being loaded")
        self.url = url

    def clear(self, why):
        with self.lock:
            dropped, self.position_ms = self.position_ms, None
            self.held_at = None
        if dropped is not None:
            note("dewidebug held seek to %dms cleared: %s" % (dropped, why))

    def ask(self, media, position_ms):
        status = media.status
        if self.has_session(status):
            self.send(media, position_ms, "the receiver has a media session")
            return
        with self.lock:
            replaced, self.position_ms = self.position_ms, position_ms
            self.media = media
            self.held_at = self.clock()
        note(
            "dewidebug seek to %dms held: the receiver has no media session for %s yet [session=%s content=%s]%s"
            % (
                position_ms,
                self.url or "anything",
                getattr(status, "media_session_id", None) if status is not None else None,
                getattr(status, "content_id", None) if status is not None else None,
                "; it replaces the held seek to %dms" % replaced if replaced is not None else "",
            )
        )

    def status(self, status):
        if self.position_ms is None:
            return
        anyway = not self.has_session(status) and self.held_too_long_for_another_address(status)
        if not anyway and not self.has_session(status):
            return
        with self.lock:
            position_ms, self.position_ms = self.position_ms, None
            media = self.media
            held_for = self.clock() - self.held_at if self.held_at is not None else 0.0
            self.held_at = None
        if position_ms is None or media is None:
            return
        if anyway:
            note(
                "dewidebug held seek to %dms sent anyway after %.1fs: the receiver has media session %s for %s, "
                "not the address loaded (%s); holding it longer would leave every seek unanswered"
                % (position_ms, held_for, status.media_session_id, status.content_id, self.url)
            )
        else:
            note(
                "dewidebug held seek to %dms applied: the receiver now has media session %s [state=%s at %dms]"
                % (position_ms, status.media_session_id, status.player_state, int((now_of(status) or 0) * MS))
            )
        why = "sent anyway after being held %.1fs" % held_for if anyway else "held until the receiver had a media session"
        self.run(lambda: self.send(media, position_ms, why))

    def send(self, media, position_ms, why):
        try:
            media.seek(position_ms / MS)
        except Exception as problem:
            say(event="seekRefused", positionMs=position_ms, message="%s (%s)" % (problem, why))


SEEKS = HeldSeek()


class Listener:
    def __init__(self, cast):
        self.cast = cast

    def new_media_status(self, status):
        say(
            event="status",
            state=status.player_state,
            idle=status.idle_reason,
            positionMs=int((now_of(status) or 0) * MS),
            durationMs=int(status.duration * MS) if status.duration else None,
            contentId=status.content_id,
        )
        TRACKS.report(status)
        SEEKS.status(status)


def choose_captions(media, track_id):
    if track_id is None:
        media.disable_subtitle()
        note("captions switched off on the receiver")
    else:
        media.enable_subtitle(int(track_id))
        note("captions track %s switched on on the receiver" % track_id)


class Connection:
    def new_connection_status(self, status):
        say(event="connection", state=str(getattr(status, "status", status)))


class DeviceVolume:
    def new_cast_status(self, status):
        level = getattr(status, "volume_level", None)
        if level is not None:
            say(event="volume", percent=round(level * 100))


def connect(host):
    casts, browser = pychromecast.get_chromecasts(known_hosts=[host], timeout=15)
    if not casts:
        say(event="error", message="no Chromecast answered at " + host)
        sys.exit(2)
    cast = casts[0]
    cast.wait(timeout=20)
    cast.media_controller.register_status_listener(Listener(cast))
    cast.register_status_listener(DeviceVolume())
    cast.register_connection_listener(Connection())
    return cast, browser


def keep_reporting(cast):
    def later():
        timer = threading.Timer(5, tick)
        timer.daemon = True
        timer.start()

    def tick():
        status = cast.media_controller.status
        if status is not None and status.player_state == "PLAYING":
            Listener(cast).new_media_status(status)
        later()

    later()


def load(media, command):
    media.play_media(
        command["url"],
        command["type"],
        title=command.get("title"),
        current_time=command.get("startMs", 0) / MS,
        stream_type=command.get("streamType", "BUFFERED"),
        autoplay=True,
    )


def main():
    host = sys.argv[1]
    cast, browser = connect(host)
    media = cast.media_controller
    handback = Handback(sys.argv[2] if len(sys.argv) > 2 else None)
    say(event="ready", name=cast.name, model=cast.model_name)
    if cast.status is not None:
        DeviceVolume().new_cast_status(cast.status)
    keep_reporting(cast)
    for line in sys.stdin:
        try:
            command = json.loads(line)
            name = command["cmd"]
            if name == "load":
                handback.loading(cast)
                TRACKS.last = None
                SEEKS.loading(command["url"])
                load(media, command)
            elif name == "pause":
                media.pause()
            elif name == "resume":
                media.play()
            elif name == "seek":
                SEEKS.ask(media, command["positionMs"])
            elif name == "volume":
                cast.set_volume(command["percent"] / 100)
            elif name == "captions":
                choose_captions(media, command.get("trackId"))
            elif name == "stop":
                SEEKS.clear("the item was stopped")
                if media.status is not None and media.status.media_session_id is not None:
                    media.stop()
            elif name == "release":
                say(event="handback", **handback.release(cast))
            elif name == "quit":
                break
        except Exception as problem:
            say(event="error", message=str(problem))
    browser.stop_discovery()
    cast.disconnect()


if __name__ == "__main__":
    main()
