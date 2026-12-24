#!/usr/bin/env python3
import json
import os
import sys
import threading
import time

import pychromecast

MS = 1000
CAST_PORT = 8009
ASK_SECONDS = 6
STRAIGHT_SECONDS = 8
SOCKET_SECONDS = 15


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

NO_SESSION = "no session"
STALE_SESSION = "stale session"
ANOTHER_ADDRESS = "another address"


def session_of(status):
    return getattr(status, "media_session_id", None) if status is not None else None


def content_of(status):
    return getattr(status, "content_id", None) if status is not None else None


class HeldSeek:
    def __init__(self, run=in_background, clock=time.monotonic):
        self.run = run
        self.clock = clock
        self.lock = threading.Lock()
        self.sending = threading.Lock()
        self.url = None
        self.stale_session = None
        self.media = None
        self.position_ms = None
        self.held_at = None
        self.turn = 0

    def waiting_on(self, status):
        session = session_of(status)
        if session is None:
            return NO_SESSION
        if session == self.stale_session:
            return STALE_SESSION
        content = content_of(status)
        if self.url is not None and content is not None and content != self.url:
            return ANOTHER_ADDRESS
        return None

    def has_session(self, status):
        return self.waiting_on(status) is None

    def describe(self, status):
        waiting = self.waiting_on(status)
        if waiting == NO_SESSION:
            return "no media session for %s yet" % (self.url or "anything")
        if waiting == STALE_SESSION:
            return "only media session %s, the stale one from before this load of %s" % (session_of(status), self.url)
        if waiting == ANOTHER_ADDRESS:
            return "media session %s for %s, not the address loaded (%s)" % (
                session_of(status),
                content_of(status),
                self.url,
            )
        return "media session %s" % session_of(status)

    def held_too_long(self, status):
        if self.waiting_on(status) in (None, NO_SESSION) or self.held_at is None:
            return False
        return self.clock() - self.held_at >= SEND_ANYWAY_AFTER_S

    def loading(self, url, status):
        self.clear("a new item is being loaded")
        self.url = url
        self.stale_session = session_of(status)
        if self.stale_session is not None:
            note(
                "dewidebug loading %s: a seek waits for a media session other than %s, the receiver's session "
                "before this load [its address=%s]" % (url, self.stale_session, content_of(status))
            )

    def trust_stale_session(self):
        stale, self.stale_session = self.stale_session, None
        note(
            "dewidebug media session %s is trusted for %s from now on: it outlived the %ds wait, so this receiver "
            "keeps its session id across a load, and later seeks go straight to it"
            % (stale, self.url, SEND_ANYWAY_AFTER_S)
        )

    def clear(self, why):
        with self.lock:
            dropped, self.position_ms = self.position_ms, None
            self.held_at = None
            self.turn += 1
        if dropped is not None:
            note("dewidebug held seek to %dms cleared: %s" % (dropped, why))

    def ask(self, media, position_ms):
        status = media.status
        if self.has_session(status):
            with self.lock:
                superseded, self.position_ms = self.position_ms, None
                self.held_at = None
                self.turn += 1
                turn = self.turn
            if superseded is not None:
                note(
                    "dewidebug held seek to %dms dropped: the newer seek to %dms goes straight to the receiver"
                    % (superseded, position_ms)
                )
            self.send(media, position_ms, turn, "the receiver has a media session")
            return
        with self.lock:
            replaced, self.position_ms = self.position_ms, position_ms
            self.media = media
            self.held_at = self.clock()
            self.turn += 1
        note(
            "dewidebug seek to %dms held: the receiver has %s [session=%s stale=%s content=%s]%s"
            % (
                position_ms,
                self.describe(status),
                session_of(status),
                self.stale_session,
                content_of(status),
                "; it replaces the held seek to %dms" % replaced if replaced is not None else "",
            )
        )

    def status(self, status):
        if self.position_ms is None:
            return
        waiting = self.waiting_on(status)
        anyway = waiting is not None and self.held_too_long(status)
        if waiting is not None and not anyway:
            return
        with self.lock:
            position_ms, self.position_ms = self.position_ms, None
            media = self.media
            held_for = self.clock() - self.held_at if self.held_at is not None else 0.0
            self.held_at = None
            turn = self.turn
        if position_ms is None or media is None:
            return
        if anyway:
            note(
                "dewidebug held seek to %dms sent anyway after %.1fs: the receiver has %s; holding it longer "
                "would leave every seek unanswered" % (position_ms, held_for, self.describe(status))
            )
            if waiting == STALE_SESSION:
                self.trust_stale_session()
        else:
            note(
                "dewidebug held seek to %dms applied: the receiver now has media session %s [state=%s at %dms]"
                % (position_ms, status.media_session_id, status.player_state, int((now_of(status) or 0) * MS))
            )
        why = "sent anyway after being held %.1fs" % held_for if anyway else "held until the receiver had a media session"
        self.run(lambda: self.send(media, position_ms, turn, why))

    def send(self, media, position_ms, turn, why):
        with self.sending:
            with self.lock:
                overtaken = turn != self.turn
            if overtaken:
                note(
                    "dewidebug seek to %dms not sent (%s): a newer seek, load or stop came after it"
                    % (position_ms, why)
                )
                return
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


def straight_to(host):
    began = time.monotonic()
    info = pychromecast.dial.get_device_info(host, timeout=ASK_SECONDS)
    if info is None:
        note("dewidebug %s did not say what it is within %ds, so discovery looks for it" % (host, ASK_SECONDS))
        return None
    cast = pychromecast.get_chromecast_from_cast_info(
        pychromecast.CastInfo(
            {pychromecast.HostServiceInfo(host, CAST_PORT)},
            info.uuid,
            info.model_name,
            info.friendly_name,
            host,
            CAST_PORT,
            info.cast_type,
            info.manufacturer,
        ),
        None,
        timeout=SOCKET_SECONDS,
    )
    try:
        cast.wait(timeout=STRAIGHT_SECONDS)
    except Exception as problem:
        note("dewidebug %s answered but did not connect (%s), so discovery looks for it" % (host, problem))
        let_go(cast)
        return None
    note("dewidebug connected straight to %s in %.1fs, with no discovery" % (host, time.monotonic() - began))
    return cast


def let_go(cast):
    try:
        cast.disconnect(timeout=0)
    except Exception:
        pass


def discovered(host):
    began = time.monotonic()
    casts, browser = pychromecast.get_chromecasts(known_hosts=[host], timeout=SOCKET_SECONDS)
    if not casts:
        say(event="error", message="no Chromecast answered at " + host)
        sys.exit(2)
    cast = next((found for found in casts if found.cast_info.host == host), casts[0])
    cast.wait(timeout=20)
    note("dewidebug connected to %s through discovery in %.1fs" % (host, time.monotonic() - began))
    return cast, browser


def connect(host):
    cast, browser = straight_to(host), None
    if cast is None:
        cast, browser = discovered(host)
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
                SEEKS.loading(command["url"], media.status)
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
    if browser is not None:
        browser.stop_discovery()
    cast.disconnect()


if __name__ == "__main__":
    main()
