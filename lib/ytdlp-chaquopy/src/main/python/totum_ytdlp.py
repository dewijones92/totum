"""Bridge between ChaquopyYtDlpEngine (Kotlin) and yt-dlp.

Contract: every function returns a JSON string; expected failures are values
({"ok": false, "kind": ...}), never exceptions. Keeping the boundary
string-typed avoids leaking PyObject lifetimes into Kotlin.
"""
import collections
import functools
import json
import os
import platform
import re
import sys
import tempfile
import threading
import time

import yt_dlp

_LOG_SINK = None
_TEMP_LOCK = threading.Lock()
_TEMP_FAILURES = 0
_TEMP_FAILURE_LOG_EVERY = 50


def configure_log_sink(sink):
    global _LOG_SINK
    _LOG_SINK = sink


def _say(line):
    sink = _LOG_SINK
    if sink is not None:
        try:
            sink.log(line)
            return
        except Exception:  # noqa: BLE001
            pass
    print(line, file=sys.stderr, flush=True)


def ensure_temp_dir():
    global _TEMP_FAILURES
    with _TEMP_LOCK:
        wanted = tempfile.tempdir or os.environ.get("TMPDIR")
        if not wanted or os.path.isdir(wanted):
            return
        try:
            os.makedirs(wanted, exist_ok=True)
        except OSError as error:
            _TEMP_FAILURES += 1
            if _TEMP_FAILURES == 1 or _TEMP_FAILURES % _TEMP_FAILURE_LOG_EVERY == 0:
                _say("dewidebug tempdir missing and could not be re-created {} (failure {}): {}: {}".format(
                    wanted, _TEMP_FAILURES, type(error).__name__, error))
            return
        _say("dewidebug tempdir missing, re-created {}".format(wanted))


def _entry(function):
    @functools.wraps(function)
    def with_temp_dir(*args, **kwargs):
        ensure_temp_dir()
        return function(*args, **kwargs)

    return with_temp_dir


_SOLVER_SCRIPTS = (("lib", "yt.solver.lib.min.js"), ("core", "yt.solver.core.min.js"))
_SOLVER_SUPPORT = None


def solver_support(fresh=False):
    global _SOLVER_SUPPORT
    if _SOLVER_SUPPORT is None or fresh:
        _SOLVER_SUPPORT = _check_solver_support()
    return dict(_SOLVER_SUPPORT)


def _check_solver_support():
    import hashlib

    report = {"ok": False, "yt_dlp": yt_dlp.version.__version__, "solver": None, "required": None, "detail": ""}
    try:
        from yt_dlp.extractor.youtube.jsc._builtin import vendor
        from yt_dlp.utils import version_tuple

        report["required"] = str(vendor.VERSION)
    except Exception as e:  # noqa: BLE001
        report["detail"] = "this yt-dlp does not declare which solver library it needs ({}: {})".format(
            type(e).__name__, e)
        return report
    try:
        import yt_dlp_ejs
        import yt_dlp_ejs.yt.solver as solver_package

        report["solver"] = str(yt_dlp_ejs.version)
    except Exception as e:  # noqa: BLE001
        report["detail"] = "the solver library yt-dlp-ejs cannot be imported ({}: {})".format(type(e).__name__, e)
        return report
    if version_tuple(report["solver"], lenient=True)[:2] != version_tuple(report["required"], lenient=True)[:2]:
        report["detail"] = "yt-dlp-ejs {} is not the {} this yt-dlp {} needs".format(
            report["solver"], report["required"], report["yt_dlp"])
        return report
    for name, filename in _SOLVER_SCRIPTS:
        expected = vendor.HASHES.get(filename)
        try:
            code = getattr(solver_package, name)()
        except Exception as e:  # noqa: BLE001
            report["detail"] = "the {} script of yt-dlp-ejs {} cannot be read ({}: {})".format(
                name, report["solver"], type(e).__name__, e)
            return report
        if expected and hashlib.sha3_512(code.encode()).hexdigest() != expected:
            report["detail"] = "the {} script of yt-dlp-ejs {} is not the one yt-dlp {} expects (hash mismatch)".format(
                name, report["solver"], report["yt_dlp"])
            return report
    report["ok"] = True
    return report


def _solver_summary():
    support = solver_support()
    verdict = "ok" if support["ok"] else "MISMATCH: {}".format(support["detail"])
    return "solver yt-dlp-ejs {} for yt-dlp {} needing {} ({})".format(
        support["solver"], support["yt_dlp"], support["required"], verdict)


def versions():
    return json.dumps({
        "yt_dlp": yt_dlp.version.__version__,
        "python": platform.python_version(),
        "solver": solver_support(),
    })


# Ask the ANDROID player client as well as yt-dlp's defaults.
#
# Made-for-kids videos — Ms Rowena and everything like her — serve NO playable streams to
# any default client. Measured against this exact yt-dlp (2026.07.04) on 2026-07-30: tv,
# tv_embedded, web, web_safari, mweb, ios, android_vr and web_embedded each returned zero
# audio/video formats (the web client returns only storyboards, and tv reports "DRM
# protected"), so the app said "This video is not available" for every one of them. The
# android client returns format 18 — 360p progressive H.264+AAC — which plays.
#
# APPENDED to the defaults rather than replacing them, verified both ways: a kids video
# resolves at 360p where it previously failed outright, and an ordinary video still offers
# its full ladder up to 1080p+.
#
# 360p is NOT the quality YouTube has for this content — it is the best yt-dlp can currently
# REACH. The higher formats are present in the player response but arrive with no URL:
# YouTube serves them SABR-only (yt-dlp issue #12482), and yt-dlp does not speak that
# protocol, so it drops them. Confirmed here: cookies from a signed-in browser do not
# restore the URLs, nor does `formats=missing_pot`, and the bundled yt-dlp is already the
# newest on PyPI. SmartTube plays the same videos at full quality because it implements
# YouTube's own streaming path rather than extracting plain URLs — which is a project, not
# a flag. Until then this is a real ceiling on kids content and nothing else.
# web_embedded added 2026-08-18, and it is the whole reason anything streams.
#
# YouTube began serving roughly the first megabyte of a stream and refusing the rest, so the app could
# play nothing it had not already downloaded. Measured from Dewi's own connection, on fresh URLs: the
# only client in `default` for this yt-dlp is `android_vr`, whose URLs carry no `n` and answer 403 at
# any offset past ~1MB. `web_embedded` returns `c=WEB_EMBEDDED_PLAYER` with a DECIPHERED `n`, and those
# served the middle of the file on 2 of the 3 videos tried.
#
# It costs nothing new: solving `n` needs a JavaScript runtime, and this app already runs QuickJS for
# extraction on purpose (see the note below). The durable URLs were available all along and simply
# never asked for.
#
# `MediaMetadata.isDurable` is what makes it count — requesting the client is not enough, because
# yt-dlp's own ranking still prefers `android_vr`'s audio on size and language, both of which it wins
# while being unfetchable.
#
# A PARTIAL fix. One of those three videos was refused even here; the full answer is a PO token. See
# docs/todos/youtube-requires-attestation.md.
PLAYER_CLIENTS = {"youtube": {"player_client": ["default", "android", "web_embedded"]}}


FAST_PLAYER_CLIENTS = ["web_embedded"]


def _extractor_args(po_token=None, clients=None):
    """
    The youtube extractor args for one call, with an optional PO token.

    COPIED rather than mutated: PLAYER_CLIENTS is module-level and shared by every call, so adding a
    per-video token to it in place would leak that video's token into the next video's request.

    Shape is yt-dlp's own, verified against the bundled 2026.07.04:
    `CLIENT.CONTEXT+PO_TOKEN`, contexts `player`, `gvs`, `subs`. A token is what the attestation wall
    ends at (docs/todos/youtube-requires-attestation.md); the bridge only has to CARRY one, and does not
    need to know how it was minted. See PoTokenPassThroughTest.
    """
    args = {key: dict(value) for key, value in PLAYER_CLIENTS.items()}
    if clients:
        args["youtube"]["player_client"] = list(clients)
    if po_token:
        args["youtube"]["po_token"] = list(po_token)
    return args

# Path to the bundled QuickJS interpreter, set once from Kotlin (see configure_js_runtime).
#
# yt-dlp has deprecated YouTube extraction without a JavaScript runtime and silently drops
# formats without one — a 1080p made-for-kids video came back as a single 360p stream on
# Dewi's phone. Its default runtime is deno, which is not something you ship to a phone at
# ~100MB; quickjs is the smallest of the four it supports, at about a megabyte.
_JS_RUNTIME_PATH = None
_JS_RUNTIME_NAME = "quickjs"


def configure_js_runtime(qjs_path, name="quickjs"):
    """Point yt-dlp at the bundled `qjs`. Called once at engine construction."""
    global _JS_RUNTIME_PATH, _JS_RUNTIME_NAME
    _JS_RUNTIME_PATH = qjs_path
    _JS_RUNTIME_NAME = name


def _js_runtimes():
    """yt-dlp's `js_runtimes` param: {runtime: {config}}, or none enabled at all.

    An EMPTY dict rather than the default when we have no binary: leaving the default in
    place makes yt-dlp hunt for a `deno` that cannot exist on Android and warn about it on
    every single extraction.
    """
    if not _JS_RUNTIME_PATH:
        return {}
    return {_JS_RUNTIME_NAME: {"path": _JS_RUNTIME_PATH}}


# ON FOR EXTRACTION TOO, deliberately — and this comment used to say the opposite, which is
# why it is worth spelling out.
#
# It was once downloads-only, to save what QuickJS costs: a normal video's extraction goes from
# ~1.7s to ~6s with the runtime, and a challenged one to 25s, every time (yt-dlp does not cache
# the result across runs).
#
# That was wrong. WITHOUT the runtime yt-dlp hands back URLs that do not PLAY — the working
# laptop URL says it plainly, `c=WEB_EMBEDDED_PLAYER … &n=…`, a stream with a deciphered `n`.
# Turning the runtime off downgraded extraction to clients whose URLs 403, which is why a whole
# InnerTube fallback got built around what was really a missing JS runtime (commit 5ca1789).
#
# So the cost is paid on purpose, and the prefetcher is what pays it back: it resolves the next
# queue item 45 seconds ahead, so in normal listening the wait lands only on the first
# deliberate tap.
#
# DO NOT "optimise" this away without checking that videos PLAY, not merely resolve.
#
# And do not try to make a download reuse the extraction a play already did. Measured
# 2026-07-31 against this exact yt-dlp: passing an extracted info dict to
# `process_ie_result(info, download=True)` — the same entry point `--load-info-json` uses —
# fails with HTTP 403, both sanitized and raw, while a fresh `extract_info(download=True)` with
# identical options succeeds in 1.7s. YouTube's format URLs do not survive being handed to a
# second YoutubeDL, which is exactly why yt-dlp re-extracts inside a download. The duplicate
# extraction per queued play is therefore inherent; InteractiveFirstEngine orders the two so
# playback never waits behind one, and that is as far as it goes.


class _CollectingLogger:
    """Keeps yt-dlp's WARNINGS so the app can log them, instead of throwing them away.

    `no_warnings: True` silenced exactly the messages that explain a degraded extraction. yt-dlp says
    things like "No supported JavaScript runtime could be found" or names a client it gave up on, and
    with them suppressed a resolve that quietly lost every durable format looked identical to a healthy
    one. Measured 2026-08-18: the same video extracted 33 durable audio formats on one run and none at
    all on the next, and there was nothing anywhere to say why.

    WARNINGS AND ERRORS ONLY, and the first version got this exactly backwards. It kept anything from
    `debug()` that lacked a "[debug] " prefix, believing that prefix marked routine output. In yt-dlp
    2026.07.04 `YoutubeDL.to_screen` begins `if self.params.get('logger'): self.params['logger'].debug(...)
    ; return` -- so EVERY routine progress line ("Downloading webpage", "Downloading player abc-main")
    arrives here unprefixed, while `write_debug` returns early unless `verbose` is set, which extraction
    never sets. The filter therefore excluded nothing and kept precisely what its comment claimed to drop:
    a healthy extraction produced nine notes, of which two were real warnings, and the app logged a ~1KB
    WARN on every single resolve -- flooding a bounded report buffer and making a healthy extraction
    indistinguishable from a degraded one, on the one line meant to explain a degraded extraction.

    Bounded, because a report buffer is bounded -- and the drop is COUNTED, so a truncation can never be
    silent.
    """

    MAX_KEPT = 12
    MAX_STEPS = 24
    STEP_LABEL_CHARS = 64

    def __init__(self, clock=None):
        if clock is None:
            import time
            clock = time.monotonic
        self.messages = []
        self.dropped = 0
        self._clock = clock
        self._started = clock()
        self._steps = []
        self._steps_dropped = 0
        self.cache_before = "?"
        self.cache_after = "?"
        self.captions = "auto captions ?"

    def _step(self, message):
        if len(self._steps) >= self.MAX_STEPS:
            self._steps_dropped += 1
            return
        label = message.split(": ", 1)[1] if message.startswith("[youtube] ") and ": " in message else message
        label = label.replace("Downloading ", "").replace("[youtube] ", "")
        self._steps.append((self._clock(), label[: self.STEP_LABEL_CHARS]))

    def timeline(self):
        end = self._clock()
        marks = [(self._started, "start")] + self._steps
        parts = []
        for (at, label), (following, _) in zip(marks, marks[1:] + [(end, "")]):
            parts.append(f"{label} {round((following - at) * 1000)}ms")
        if self._steps_dropped:
            parts.append(f"and {self._steps_dropped} more steps")
        return f"total {round((end - self._started) * 1000)}ms: " + " | ".join(parts)

    def _keep(self, kind, message):
        if len(self.messages) < self.MAX_KEPT:
            self.messages.append(f"{kind}: {message}"[:300])
        else:
            self.dropped += 1

    def notes(self):
        """The kept messages, with a count of anything that did not fit."""
        if not self.dropped:
            return list(self.messages)
        return list(self.messages) + [f"warning: and {self.dropped} more not kept"]

    def debug(self, message):
        self._step(message)

    def info(self, message):
        pass

    def warning(self, message):
        self._keep("warning", message)

    def error(self, message):
        self._keep("error", message)


class _NothingPlayable(Exception):
    pass


_DEGRADED_HEIGHT = 360


def _best_height(info):
    return max(
        (f.get("height") or 0 for f in (info or {}).get("formats") or []
         if f.get("url") and f.get("vcodec") not in (None, "none")),
        default=0,
    )


def _sabr_degraded(logger, info):
    warned = any("formats have been skipped as they are missing a URL" in m for m in logger.messages)
    return warned and _best_height(info) <= _DEGRADED_HEIGHT


def _playable(info):
    return any(
        f.get("url") and (f.get("vcodec") not in (None, "none") or f.get("acodec") not in (None, "none"))
        for f in (info or {}).get("formats") or []
    )


def _extract_with(url, po_token, clients, logger):
    # No watch-progress tracking is captured here, deliberately. yt-dlp runs
    # unauthenticated, so the tracking URLs in its player response address an
    # anonymous session: pinging them returns 204 and credits nobody. Measured
    # 2026-07-31 — a full playback left the account's history byte-identical. The
    # app now fetches its own via an authenticated InnerTube call instead.
    options = {
        "quiet": True,
        # NOT no_warnings. The warnings are the only account of WHY an extraction came back degraded,
        # and a degraded extraction is the difference between a stream that plays and one that stops a
        # megabyte in. Collected rather than printed, so the app decides what to do with them.
        "logger": logger,
        "skip_download": True,
        "extractor_args": _extractor_args(po_token, clients),
        "js_runtimes": _js_runtimes(),
    }
    with yt_dlp.YoutubeDL(options) as ydl:
        _share_player_caches(ydl)
        lent = _lend_network(ydl)
        try:
            logger.cache_before = _solver_cache_files(ydl)
            info = ydl.sanitize_info(ydl.extract_info(url, download=False))
            _prune_solver_player_cache(ydl)
            logger.cache_after = _solver_cache_files(ydl)
            logger.captions = f"auto captions {len(info.get('automatic_captions') or {})} languages"
            return info
        finally:
            if lent:
                _return_network(ydl)


def _is_told_to_wait(error):
    """YouTube refuses this address or session, so asking with every other client only adds refusals."""
    text = str(error).lower()
    return "not a bot" in text or "has been rate-limited by youtube" in text


@_entry
def extract(url, po_token=None):
    logger = _CollectingLogger()
    _enable_solver_player_cache()
    route = "clients web_embedded"
    try:
        try:
            info = _extract_with(url, po_token, FAST_PLAYER_CLIENTS, logger)
            if not _playable(info):
                raise _NothingPlayable("no format with a URL")
            if _sabr_degraded(logger, info):
                raise _NothingPlayable(
                    f"its https formats were withheld (SABR-only), leaving nothing above {_best_height(info)}p")
        except (yt_dlp.utils.DownloadError, _NothingPlayable) as first:
            if _is_told_to_wait(first):
                route = f"clients web_embedded told to wait ({str(first)[:80]}); NOT retried with every client"
                raise
            route = f"clients web_embedded failed ({str(first)[:80]}), retried with every client"
            info = _extract_with(url, po_token, None, logger)
        info["loudness"] = _loudness_of(info.get("id"))
        steps = (route + "; " + _solver_cache_state() + f" {logger.cache_before} -> {logger.cache_after}; "
                 + _network_state() + "; " + logger.captions + "; " + logger.timeline())
        return json.dumps({"ok": True, "info": info, "notes": logger.notes(), "steps": steps})
    except yt_dlp.utils.DownloadError as e:
        # Notes on the failure path too. `detail` says what yt-dlp gave up with; the notes say what
        # it noticed on the way there, which is often the actual reason -- and a failed extraction is
        # exactly when that is worth having. See FailedExtractionNotesTest.
        return json.dumps({
            "ok": False,
            "kind": _classify(e),
            "detail": str(e),
            "notes": logger.notes(),
            "steps": (route + "; " + _solver_cache_state() + f" {logger.cache_before} -> {logger.cache_after}; "
                      + _network_state() + "; " + logger.captions + "; " + logger.timeline()),
        })


_CAPTION_LANGUAGES = frozenset()
_CAPTIONS_LIMITED = False


def configure_caption_languages(languages):
    global _CAPTION_LANGUAGES
    _CAPTION_LANGUAGES = frozenset(str(language) for language in languages)
    return _limit_caption_translations()


def _prune_translation_languages(player_responses, wanted):
    dropped = 0
    for response in player_responses or []:
        renderer = ((response or {}).get("captions") or {}).get("playerCaptionsTracklistRenderer")
        if not isinstance(renderer, dict) or not isinstance(renderer.get("translationLanguages"), list):
            continue
        spoken = {track.get("languageCode") for track in renderer.get("captionTracks") or [] if isinstance(track, dict)}
        kept = [
            language for language in renderer["translationLanguages"]
            if isinstance(language, dict) and (
                str(language.get("languageCode", "")).split("-")[0] in wanted
                or language.get("languageCode") in spoken)
        ]
        dropped += len(renderer["translationLanguages"]) - len(kept)
        renderer["translationLanguages"] = kept
    return dropped


_LOUDNESS = collections.OrderedDict()
_LOUDNESS_KEPT = 64


def _stated_loudness(said):
    stated = {"absolute": said.get("trackAbsoluteLoudnessLkfs"), "relative": said.get("loudnessDb")}
    return stated if any(isinstance(value, (int, float)) for value in stated.values()) else None


def _note_loudness(player_responses):
    for response in player_responses or []:
        video = ((response or {}).get("videoDetails") or {}).get("videoId")
        if not video:
            continue
        formats = (response.get("streamingData") or {}).get("adaptiveFormats") or []
        tracks = [_stated_loudness(f) for f in formats if str(f.get("mimeType", "")).startswith("audio/")]
        if not any(tracks):
            tracks = [_stated_loudness((response.get("playerConfig") or {}).get("audioConfig") or {})]
        known = _LOUDNESS.setdefault(video, [])
        for track in tracks:
            if track and track not in known:
                known.append(track)
    while len(_LOUDNESS) > _LOUDNESS_KEPT:
        _LOUDNESS.popitem(last=False)


def _loudness_of(video):
    return _LOUDNESS.pop(video, [])


def _limited(extract_player_responses):
    def limited_translations(self, *args, **kwargs):
        result = extract_player_responses(self, *args, **kwargs)
        if _CAPTION_LANGUAGES:
            try:
                _prune_translation_languages(result[0], _CAPTION_LANGUAGES)
            except Exception:  # noqa: BLE001
                pass
        try:
            _note_loudness(result[0])
        except Exception:  # noqa: BLE001
            pass
        return result

    return limited_translations


def _limit_caption_translations():
    global _CAPTIONS_LIMITED
    if _CAPTIONS_LIMITED:
        return f"caption translations limited to {sorted(_CAPTION_LANGUAGES)}"
    try:
        from yt_dlp.extractor.youtube._video import YoutubeIE

        YoutubeIE._extract_player_responses = _limited(YoutubeIE._extract_player_responses)
        _CAPTIONS_LIMITED = True
        return f"caption translations limited to {sorted(_CAPTION_LANGUAGES)}"
    except Exception as e:  # noqa: BLE001
        return f"caption translations not limited: {type(e).__name__}: {e}"


_NETWORK = None


def _shared_network():
    global _NETWORK
    if _NETWORK is None:
        _NETWORK = yt_dlp.YoutubeDL({"quiet": True, "no_warnings": True})
    return _NETWORK


_IN_FLIGHT = 0
_IN_FLIGHT_LOCK = threading.Lock()
_FRESH_COOKIES = 0


def _lend_network(ydl):
    global _IN_FLIGHT, _FRESH_COOKIES
    try:
        network = _shared_network()
        with _IN_FLIGHT_LOCK:
            if _IN_FLIGHT == 0:
                network.cookiejar.clear()
                _FRESH_COOKIES += 1
            _IN_FLIGHT += 1
        ydl.__dict__["cookiejar"] = network.cookiejar
        ydl.__dict__["_request_director"] = network._request_director
        return True
    except Exception:  # noqa: BLE001
        return False


def _return_network(ydl):
    global _IN_FLIGHT
    ydl.__dict__.pop("_request_director", None)
    with _IN_FLIGHT_LOCK:
        _IN_FLIGHT = max(0, _IN_FLIGHT - 1)


def _network_state():
    try:
        if _NETWORK is None or "_request_director" not in _NETWORK.__dict__:
            return "http not shared yet"
        handlers = ",".join(h.RH_KEY for h in _NETWORK._request_director.handlers.values())
        return f"http shared [{handlers}], cookies fresh {_FRESH_COOKIES} time(s)"
    except Exception as e:  # noqa: BLE001
        return f"http unknown ({type(e).__name__})"


_WARM = False


@_entry
def warm_up():
    import time

    global _WARM
    started = time.monotonic()
    cache = _enable_solver_player_cache()
    with yt_dlp.YoutubeDL({"quiet": True, "logger": _CollectingLogger(), "js_runtimes": _js_runtimes()}) as ydl:
        _share_player_caches(ydl)
        _shared_network()._request_director
        solver = _n_solver()
        known = len(_cached_player_urls(solver, _PLAYER_BUILDS_KEPT))
        ready = f"yt-dlp {yt_dlp.version.__version__} ready in {round((time.monotonic() - started) * 1000)}ms"
        ready += f", solver player cache {'on' if cache else 'off'}, {known} preprocessed player(s) on disk"
        ready += f", {_network_state()}, {_solver_summary()}"
        _WARM = True
        return f"{ready}; {_preload_v8(ydl)}"


_WARM_CHALLENGE = "totum-warm-challenge-0123456789"


@_entry
def prepare_player(player_url):
    import time

    started = time.monotonic()
    before = dict(_COUNTS)
    try:
        if not _enable_solver_player_cache():
            return json.dumps({"ok": False, "detail": "the solver's player cache is not available"})
        solver = _n_solver()
        if _has_preprocessed(solver, player_url):
            return json.dumps({"ok": True, "already": True, "ms": round((time.monotonic() - started) * 1000)})
        _solve_challenges("n", [_WARM_CHALLENGE], player_url)
        done = _has_preprocessed(solver, player_url)
        return json.dumps({
            "ok": done,
            "already": False,
            "ms": round((time.monotonic() - started) * 1000),
            "fetches": _COUNTS["player_fetches"] - before["player_fetches"],
            "parses": _COUNTS["player_parses"] - before["player_parses"],
            **({} if done else {"detail": "the solve ran but no preprocessed player was stored"}),
        })
    except Exception as e:  # noqa: BLE001
        return json.dumps({"ok": False, "detail": "{}: {}".format(type(e).__name__, e)})


def _has_preprocessed(extractor, player_url):
    try:
        return os.path.exists(extractor.cache._get_cache_fn("challenge-solver", f"player:{player_url}", "json"))
    except Exception:  # noqa: BLE001
        return False


def engine_state():
    try:
        from yt_dlp.extractor.youtube.jsc._builtin import ejs

        cache_on = bool(ejs.EJSBaseJCP._ENABLE_PREPROCESSED_PLAYER_CACHE)
    except Exception:  # noqa: BLE001
        cache_on = False
    players = []
    shared = False
    if _N_SOLVER is not None:
        try:
            players = _cached_player_urls(_N_SOLVER, _SOLVER_PLAYERS_KEPT)
        except Exception:  # noqa: BLE001
            players = []
        shared = _N_SOLVER._code_cache is _SHARED_PLAYER_CODE and _N_SOLVER._player_cache is _SHARED_PLAYER_DATA
    with _COUNTS_LOCK:
        counts = dict(_COUNTS)
    return json.dumps({
        "ok": True,
        "warm": _WARM,
        "solver_ready": _N_SOLVER is not None,
        "solver_player_cache": cache_on,
        "shared_player_caches": shared,
        "network_shared": _NETWORK is not None and "_request_director" in _NETWORK.__dict__,
        "player_fetches": counts["player_fetches"],
        "player_parses": counts["player_parses"],
        "solves": counts["solves"],
        "preprocessed_players": players,
    })


# The solver, built ONCE. Rebuilding it per call threw away yt-dlp's own cache of the
# preprocessed player, so every solve re-parsed a 2.9MB script: measured 16.6s on an emulator
# for a single parameter, paid again on the next video. Held here so the second solve of a
# session is nearly free.
_N_SOLVER = None


def _enable_solver_player_cache():
    """Turn on yt-dlp's preprocessed-player cache for the JS challenge solver.

    Each solve otherwise hands QuickJS the whole 2.9MB player script to parse: measured 16050ms
    and 14793ms for the SAME video's two resolves on the emulator (2026-09-07). With the cache the
    solver stores the player it preprocessed and reuses it for every later challenge of that build.
    yt-dlp ships the flag off ("files are large and we do not support rotation"); this app has an
    app-private cache dir and prunes old builds itself in `_prune_solver_player_cache`, so both of
    those reasons are answered here. Reaches into a private attribute, hence the guard: a wheel that
    renames it must degrade to "solves stay slow", never to a crash.
    """
    try:
        from yt_dlp.extractor.youtube.jsc._builtin import ejs

        ejs.EJSBaseJCP._ENABLE_PREPROCESSED_PLAYER_CACHE = True
        _instrument_solver()
        return True
    except Exception:  # noqa: BLE001 - see docstring
        return False


_COUNTS = {"player_fetches": 0, "player_parses": 0, "solves": 0}
_COUNTS_LOCK = threading.Lock()
_SOLVER_INSTRUMENTED = False
_ATTEMPT_ERROR_CHARS = 160
_ATTEMPTS = threading.local()


def _begin_solve_attempt(provider, requests):
    attempt = {"provider": provider, "requests": requests, "solved": 0, "error": None, "started": time.monotonic()}
    log = getattr(_ATTEMPTS, "log", None)
    if log is not None:
        log.append(attempt)
    return attempt


def _finished_attempts(log):
    return [{key: value for key, value in attempt.items() if key != "started"} for attempt in log]


def _count(name):
    with _COUNTS_LOCK:
        _COUNTS[name] += 1


def _instrument_solver():
    global _SOLVER_INSTRUMENTED
    if _SOLVER_INSTRUMENTED:
        return True
    try:
        from yt_dlp.extractor.youtube.jsc._builtin import ejs
        from yt_dlp.extractor.youtube.jsc.provider import JsChallengeProvider

        get_player = JsChallengeProvider._get_player
        construct = ejs.EJSBaseJCP._construct_stdin

        def counted_get_player(self, video_id, player_url):
            _count("player_fetches")
            return get_player(self, video_id, player_url)

        def counted_construct(self, player, preprocessed, requests):
            if not preprocessed:
                _count("player_parses")
            return construct(self, player, preprocessed, requests)

        bulk_solve = JsChallengeProvider.bulk_solve

        def timed_bulk_solve(self, requests):
            attempt = _begin_solve_attempt(self.PROVIDER_NAME, len(requests))
            try:
                for response in bulk_solve(self, requests):
                    if response.error is not None:
                        attempt["error"] = attempt["error"] or str(response.error)[:_ATTEMPT_ERROR_CHARS]
                    else:
                        attempt["solved"] += 1
                    yield response
            except Exception as e:  # noqa: BLE001 - recorded, then handed on to the director unchanged
                attempt["error"] = f"{type(e).__name__}: {e}"[:_ATTEMPT_ERROR_CHARS]
                raise
            finally:
                attempt["ms"] = round((time.monotonic() - attempt.pop("started")) * 1000)

        JsChallengeProvider._get_player = counted_get_player
        ejs.EJSBaseJCP._construct_stdin = counted_construct
        JsChallengeProvider.bulk_solve = timed_bulk_solve
        _SOLVER_INSTRUMENTED = True
        return True
    except Exception:  # noqa: BLE001 - a wheel that moves these must degrade to "uncounted", never a crash
        return False


_SOLVER_PLAYERS_KEPT = 3
_SHARED_PLAYER_CODE = {}
_SHARED_PLAYER_DATA = {}
_PLAYER_BUILDS_KEPT = 2
_PLAYER_DATA_KEPT = 2000


def _share_player_caches(ydl):
    try:
        extractor = ydl.get_info_extractor("Youtube") if hasattr(ydl, "get_info_extractor") else ydl
        while len(_SHARED_PLAYER_CODE) > _PLAYER_BUILDS_KEPT:
            _SHARED_PLAYER_CODE.pop(next(iter(_SHARED_PLAYER_CODE)))
        if len(_SHARED_PLAYER_DATA) > _PLAYER_DATA_KEPT:
            _SHARED_PLAYER_DATA.clear()
        extractor._code_cache = _SHARED_PLAYER_CODE
        extractor._player_cache = _SHARED_PLAYER_DATA
        return True
    except Exception:  # noqa: BLE001
        return False


def _solver_cache_files(ydl):
    try:
        section = os.path.join(ydl.cache._get_root_dir(), "challenge-solver")
        names = sorted(n for n in os.listdir(section) if n.startswith("player"))
        build = re.compile(r"player,2F([0-9a-fA-F]+),2F([^,]+)")
        held = []
        for name in names:
            found = build.search(name)
            label = f"{found.group(1)}/{found.group(2)}" if found else name[:40]
            held.append(f"{label} {os.path.getsize(os.path.join(section, name)) // 1024}KB")
        return "[" + ", ".join(held) + "]" if held else "[none]"
    except FileNotFoundError:
        return "[no cache dir]"
    except Exception as e:  # noqa: BLE001
        return f"[unreadable: {type(e).__name__}]"


def _solver_cache_state():
    try:
        from yt_dlp.extractor.youtube.jsc._builtin import ejs

        cache = "on" if ejs.EJSBaseJCP._ENABLE_PREPROCESSED_PLAYER_CACHE else "off"
        return f"solver player cache {cache}, v8 {'on' if _V8_PROVIDER is not None and _v8_available() else 'off'}"
    except Exception:  # noqa: BLE001
        return "solver player cache unknown"


def _prune_solver_player_cache(extractor, keep=_SOLVER_PLAYERS_KEPT):
    """Keep the most recently written preprocessed players: YouTube serves more than one build at once."""
    try:
        section = os.path.join(extractor.cache._get_root_dir(), "challenge-solver")
        players = sorted(
            (os.path.join(section, name) for name in os.listdir(section) if name.startswith("player")),
            key=os.path.getmtime,
            reverse=True,
        )
        for stale in players[keep:]:
            os.remove(stale)
        return max(0, len(players) - keep)
    except Exception:  # noqa: BLE001 - a full cache is a nuisance, not a playback failure
        return 0

_V8_RUNTIME = None
_V8_PROVIDER = None
_V8_PREFERENCE = 900
_V8_PLAYERS_PRELOADED = 2


def configure_v8_solver(runtime):
    global _V8_RUNTIME
    _V8_RUNTIME = runtime
    return _register_v8_provider()


def _v8_available():
    try:
        return _V8_RUNTIME is not None and bool(_V8_RUNTIME.available())
    except Exception:  # noqa: BLE001
        return False


def _register_v8_provider():
    global _V8_PROVIDER
    if _V8_PROVIDER is None:
        try:
            _V8_PROVIDER = _define_v8_provider()
        except Exception as e:  # noqa: BLE001
            return f"v8 solver not registered: {type(e).__name__}: {e}"
    return "v8 solver registered"


def _v8_library(lib, core):
    import hashlib

    key = hashlib.sha256((lib.hash + core.hash).encode()).hexdigest()[:16]
    return key, v8_library_code(lib.code, core.code)


def v8_library_code(lib_code, core_code):
    return (
        f"{lib_code}\nObject.assign(globalThis, lib);\n"
        "function require(name) {\n"
        "  const found = (lib?.lib ?? lib)[name];\n"
        "  if (!found) { throw `Missing library: ${name}`; }\n"
        "  return found;\n"
        "}\n"
        'if (typeof structuredClone !== "function") {\n'
        "  globalThis.structuredClone = (value) => JSON.parse(JSON.stringify(value));\n"
        "}\n"
        f"{core_code}\n"
        "if (typeof jsc !== 'function') { globalThis.jsc = jsc.default; }\n"
    )


def _define_v8_provider():
    import time

    from yt_dlp.extractor.youtube.jsc._builtin.ejs import EJSBaseJCP
    from yt_dlp.extractor.youtube.jsc.provider import (
        JsChallengeProviderError,
        JsChallengeProviderResponse,
        JsChallengeResponse,
        JsChallengeType,
        NChallengeOutput,
        SigChallengeOutput,
        register_preference,
        register_provider,
    )

    class AndroidV8JCP(EJSBaseJCP):
        JS_RUNTIME_NAME = "v8"
        PROVIDER_VERSION = "1"
        BUG_REPORT_LOCATION = "https://github.com/dewijones92/totum"

        @property
        def runtime_info(self):
            return None

        def is_available(self):
            return _v8_available() and self._available

        def load_library(self):
            key, code = _v8_library(self._lib_script, self._core_script)
            if _V8_RUNTIME.hasLibrary(key):
                return False
            self.logger.info("Loading the challenge solver library into v8")
            _V8_RUNTIME.loadLibrary(key, code)
            return True

        def _solve(self, player_url, group):
            wanted = json.dumps([{"type": r.type.value, "challenges": r.input.challenges} for r in group])
            self.logger.info(f"Solving JS challenges using {self.JS_RUNTIME_NAME}")
            started = time.monotonic()
            try:
                stdout = _V8_RUNTIME.solveKept(player_url, wanted)
                mode = "kept"
                if stdout is None:
                    self.load_library()
                    player = None
                    if self._ENABLE_PREPROCESSED_PLAYER_CACHE:
                        player = self.ie.cache.load(self._CACHE_SECTION, f"player:{player_url}")
                    mode = "preprocessed" if player else "raw"
                    if not player:
                        player = self._get_player(next((r.video_id for r in group), None), player_url)
                        _count("player_parses")
                    stdout = _V8_RUNTIME.solveWithPlayer(player_url, json.dumps(player), mode == "preprocessed", wanted)
            except JsChallengeProviderError:
                raise
            except Exception as e:  # noqa: BLE001
                raise JsChallengeProviderError(f"v8 failed: {type(e).__name__}: {e}", expected=True) from e
            output = json.loads(str(stdout))
            self.logger.info(f"v8 {mode} solve took {round((time.monotonic() - started) * 1000)}ms")
            if output.get("type") == "error":
                raise JsChallengeProviderError(f"v8 ({mode}): {output.get('error')}", expected=True)
            if mode == "raw" and self._ENABLE_PREPROCESSED_PLAYER_CACHE and output.get("preprocessed_player"):
                self.ie.cache.store(self._CACHE_SECTION, f"player:{player_url}", output["preprocessed_player"])
            return output

        def _real_bulk_solve(self, requests):
            grouped = {}
            for request in requests:
                grouped.setdefault(request.input.player_url, []).append(request)
            for player_url, group in grouped.items():
                output = self._solve(player_url, group)
                for request, data in zip(group, output["responses"], strict=True):
                    if data["type"] == "error":
                        yield JsChallengeProviderResponse(request, None, data["error"])
                    else:
                        yield JsChallengeProviderResponse(request, JsChallengeResponse(request.type, (
                            NChallengeOutput(data["data"]) if request.type is JsChallengeType.N
                            else SigChallengeOutput(data["data"]))))

    register_provider(AndroidV8JCP)
    register_preference(AndroidV8JCP)(lambda provider, requests: _V8_PREFERENCE)
    return AndroidV8JCP


def _cached_player_urls(ydl, newest):
    from urllib.parse import unquote

    section = os.path.join(ydl.cache._get_root_dir(), "challenge-solver")
    if not os.path.isdir(section):
        return []
    names = sorted(
        (n for n in os.listdir(section) if n.startswith("player")),
        key=lambda n: os.path.getmtime(os.path.join(section, n)),
        reverse=True,
    )
    urls = []
    for name in names[:newest]:
        key = unquote(name[: -len(".json")].replace(",", "%"))
        if key.startswith("player:"):
            urls.append(key[len("player:"):])
    return urls


def _preload_v8(ydl):
    import time

    if _V8_PROVIDER is None or not _v8_available():
        return "v8 not in use"
    started = time.monotonic()
    try:
        from yt_dlp.extractor.youtube.pot._director import YoutubeIEContentProviderLogger

        ie = ydl.get_info_extractor("Youtube")
        provider = _V8_PROVIDER(ie, YoutubeIEContentProviderLogger(ie, "jsc:AndroidV8"), {})
        loaded = provider.load_library()
        kept = 0
        for url in _cached_player_urls(ydl, _V8_PLAYERS_PRELOADED):
            player = ie.cache.load(provider._CACHE_SECTION, f"player:{url}")
            if player and _V8_RUNTIME.keepPlayer(url, json.dumps(player)):
                kept += 1
        library = "library loaded" if loaded else "library already loaded"
        return f"v8 {library}, {kept} cached players kept, in {round((time.monotonic() - started) * 1000)}ms"
    except Exception as e:  # noqa: BLE001
        return f"v8 preload failed after {round((time.monotonic() - started) * 1000)}ms: {type(e).__name__}: {e}"


def _n_solver():
    global _N_SOLVER
    if _N_SOLVER is None:
        from yt_dlp.extractor.youtube import YoutubeIE

        _enable_solver_player_cache()
        ydl = yt_dlp.YoutubeDL(
            {"quiet": True, "no_warnings": True, "js_runtimes": _js_runtimes()}
        )
        extractor = YoutubeIE()
        extractor.set_downloader(ydl)
        extractor.initialize()
        _share_player_caches(extractor)
        _N_SOLVER = extractor
    return _N_SOLVER


@_entry
def solve_sig(challenges, player_url):
    """As solve_n, for the `s` of a signatureCipher (ADR 49); the same V8/QuickJS providers answer both."""
    return _solve_challenges("sig", challenges, player_url)


@_entry
def solve_n(challenges, player_url):
    """Deobfuscate YouTube `n` throttling parameters using the bundled QuickJS.

    Exists so the app can play AGE-RESTRICTED videos, which yt-dlp cannot reach at all: it
    has no credentials and its own advice is "use --cookies". The app does have an account,
    and a signed-in InnerTube call as the downgraded TV client returns those videos with
    plain URLs (see docs/todos/age-restricted-videos.md). Those URLs carry a raw `n` and 403
    until it is transformed, and transforming it needs a JavaScript engine — which this
    module already configures for yt-dlp's own use.

    So this borrows the engine rather than adding one. yt-dlp's solver parses the player and
    regenerates code rather than pattern-matching it, which is why it still works where
    NewPipe's regexes have stopped (measured 2026-08-01: NewPipe returns the parameter
    unchanged and the URL 403s).

    Returns a JSON map of obfuscated -> deobfuscated. Unsolved parameters are simply absent,
    so the caller can leave those formats alone rather than play a URL that will 403.

    This reaches into yt-dlp's `jsc` internals, which are not a public API, and yt-dlp
    self-updates on every launch. Hence the broad except and the explicit `ok` flag: a wheel
    that moves this machinery must degrade to "age-restricted videos stopped working" and
    say so, never to a crash on the playback path.
    """
    return _solve_challenges("n", challenges, player_url)


def _solve_challenges(kind, challenges, player_url):
    if not _JS_RUNTIME_PATH:
        return json.dumps({"ok": False, "detail": "no JavaScript runtime bundled"})
    _ATTEMPTS.log = []
    try:
        from yt_dlp.extractor.youtube.jsc.provider import (
            JsChallengeRequest,
            JsChallengeType,
            NChallengeInput,
            SigChallengeInput,
        )

        extractor = _n_solver()
        if kind == "sig":
            request = JsChallengeRequest(
                type=JsChallengeType.SIG,
                input=SigChallengeInput(challenges=list(challenges), player_url=player_url),
            )
        else:
            request = JsChallengeRequest(
                type=JsChallengeType.N,
                input=NChallengeInput(challenges=list(challenges), player_url=player_url),
            )
        _count("solves")
        solved = {}
        for _request, response in extractor._jsc_director.bulk_solve([request]):
            solved.update(response.output.results)
        pruned = _prune_solver_player_cache(extractor)
        return json.dumps({
            "ok": True, "solved": solved, "pruned_players": pruned, "solvers": _finished_attempts(_ATTEMPTS.log),
        })
    except Exception as e:  # noqa: BLE001 - see docstring: never crash playback
        return json.dumps({
            "ok": False,
            "detail": "{}: {}".format(type(e).__name__, e),
            "solvers": _finished_attempts(getattr(_ATTEMPTS, "log", None) or []),
        })
    finally:
        _ATTEMPTS.log = None


@_entry
def search(query, max_results):
    logger = _CollectingLogger()
    options = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "extract_flat": "in_playlist",
        "logger": logger,
    }
    try:
        with yt_dlp.YoutubeDL(options) as ydl:
            info = ydl.sanitize_info(
                ydl.extract_info(f"ytsearch{int(max_results)}:{query}", download=False)
            )
            entries = [
                {
                    "id": entry.get("id"),
                    "title": entry.get("title"),
                    "uploader": entry.get("uploader") or entry.get("channel"),
                    "duration": entry.get("duration"),
                    "view_count": entry.get("view_count"),
                    "members_only": _members_only(entry),
                    "url": entry.get("url") or entry.get("webpage_url"),
                    "thumbnail": _first_thumbnail(entry),
                }
                for entry in (info.get("entries") or [])
            ]
            return json.dumps({"ok": True, "entries": entries})
    except yt_dlp.utils.DownloadError as e:
        # Notes on the failure path too. `detail` says what yt-dlp gave up with; the notes say what
        # it noticed on the way there, which is often the actual reason -- and a failed extraction is
        # exactly when that is worth having. See FailedExtractionNotesTest.
        return json.dumps({
            "ok": False,
            "kind": _classify(e),
            "detail": str(e),
            "notes": logger.notes(),
        })


def _members_only(entry):
    """Behind a channel membership. yt-dlp says so in availability, and — for a flat
    extraction, which does not fetch the player — sometimes only in the availability
    string. Either way the caller wants to know BEFORE trying to play it."""
    return entry.get("availability") in ("subscriber_only", "premium_only")


def _first_thumbnail(entry):
    thumbnails = entry.get("thumbnails") or []
    return thumbnails[-1].get("url") if thumbnails else entry.get("thumbnail")


def _uploads_tab_url(url):
    # A bare channel URL resolves to its tab list (Videos/Shorts/Live); target the
    # uploads tab directly so we get individual videos, not one entry per tab.
    trimmed = url.rstrip("/")
    if trimmed.endswith(("/videos", "/streams", "/shorts", "/featured")):
        return trimmed
    return trimmed + "/videos"


@_entry
def channel(url, max_videos):
    options = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "extract_flat": "in_playlist",
        "playlist_items": f"1:{int(max_videos)}",
    }
    try:
        with yt_dlp.YoutubeDL(options) as ydl:
            info = ydl.sanitize_info(ydl.extract_info(_uploads_tab_url(url), download=False))
            if not info.get("entries"):
                return json.dumps({"ok": False, "kind": "not_channel", "detail": "No uploads found"})
            videos = [
                {
                    "id": entry.get("id"),
                    "title": entry.get("title"),
                    "uploader": entry.get("uploader") or info.get("channel") or info.get("uploader"),
                    "duration": entry.get("duration"),
                    "view_count": entry.get("view_count"),
                    "members_only": _members_only(entry),
                    "url": entry.get("url") or entry.get("webpage_url"),
                    "thumbnail": _first_thumbnail(entry),
                }
                for entry in info["entries"]
            ]
            return json.dumps({
                "ok": True,
                "channel_id": info.get("channel_id") or info.get("id"),
                "title": info.get("channel") or info.get("title") or "Channel",
                "videos": videos,
            })
    except yt_dlp.utils.DownloadError as e:
        kind = "network" if isinstance(
            (e.exc_info[1] if e.exc_info else e), (OSError, yt_dlp.utils.network_exceptions),
        ) else "not_channel"
        return json.dumps({"ok": False, "kind": kind, "detail": str(e)})


_RETRIES_WITHOUT_A_NEW_BYTE = 3
_FRAGMENT_RETRIES = 3
_EXTRACTOR_RETRIES = 5
_FILE_ACCESS_RETRIES = 3
_DOWNLOAD_SOCKET_TIMEOUT_SECONDS = 45
_DOWNLOAD_CHUNK_BYTES = 2 * 1024 * 1024
_RETRY_SLEEP_CAP_SECONDS = 30
_STOP_LOOK_SECONDS = 0.5


def _retry_sleep(n):
    return min(2 ** n, _RETRY_SLEEP_CAP_SECONDS)


class _StoppableLogger(_CollectingLogger):
    def __init__(self, listener):
        super().__init__()
        self._listener = listener
        self.last_error = "unknown"

    def debug(self, message):
        self.stop_if_told()
        if "Got error: " in message:
            self.last_error = message.split("Got error: ", 1)[1].split(". Retrying", 1)[0]
        super().debug(message)

    def stop_if_told(self):
        if self._listener.stopped():
            raise yt_dlp.utils.DownloadCancelled("the app stopped this download")


class _RetriesWithoutANewByte:
    def __init__(self):
        self._furthest = {}
        self._in_a_row = 0

    def saw(self, name, place):
        if place > self._furthest.get(name, 0):
            self._furthest[name] = place
            self._in_a_row = 0

    def one_more(self, last_error):
        self._in_a_row += 1
        if self._in_a_row > _RETRIES_WITHOUT_A_NEW_BYTE:
            cause = ConnectionError("connection broken: {} tries in a row brought no new byte (last: {})".format(
                self._in_a_row, last_error,
            ))
            raise yt_dlp.utils.DownloadError(str(cause), (type(cause), cause, None))
        return self._in_a_row


def _bad_link_options(logger, retries):
    stop_if_told = logger.stop_if_told

    def wait(n):
        until = time.monotonic() + _retry_sleep(n)
        while True:
            stop_if_told()
            left = until - time.monotonic()
            if left <= 0:
                return 0
            time.sleep(min(left, _STOP_LOOK_SECONDS))

    def wait_unless_nothing_moves(n):
        stop_if_told()
        return wait(retries.one_more(logger.last_error) - 1)

    return {
        "retries": float("inf"),
        "fragment_retries": _FRAGMENT_RETRIES,
        "skip_unavailable_fragments": False,
        "extractor_retries": _EXTRACTOR_RETRIES,
        "file_access_retries": _FILE_ACCESS_RETRIES,
        "socket_timeout": _DOWNLOAD_SOCKET_TIMEOUT_SECONDS,
        "continuedl": True,
        "http_chunk_size": _DOWNLOAD_CHUNK_BYTES,
        "retry_sleep_functions": {"http": wait_unless_nothing_moves, "fragment": wait, "extractor": wait},
    }


def _carries(f):
    """What is in a format. A codec yt-dlp does not know counts as there, as its own `b` counts it."""
    has_picture, has_sound = f.get("vcodec") != "none", f.get("acodec") != "none"
    if has_picture and has_sound:
        return "film"
    return "picture" if has_picture else "sound" if has_sound else None


def _whole(value):
    return int(round(value)) if value else None


class _WhatCame:
    """Tells the app which format is fetched, and what there was to choose from (ADR 345)."""

    def __init__(self, listener):
        self._listener = listener
        self._told = None
        self._offered = None
        self.none_fitted = None

    def watch(self, ydl):
        choose = getattr(ydl, "format_selector", None)
        if not callable(choose):
            return

        def choosing(ctx):
            kinds = [_carries(f) for f in ctx["formats"]]
            self._offered = {kind: kinds.count(kind) for kind in ("sound", "film", "picture")}
            chosen = list(choose(ctx))
            self.none_fitted = None if chosen else self._offered
            return chosen

        ydl.format_selector = choosing

    def fetching(self, info):
        if not info or info.get("format_id") in (None, self._told):
            return
        self._told = info["format_id"]
        self._listener.onChosen(json.dumps({
            "id": str(info["format_id"]),
            "carries": _carries(info),
            "ext": info.get("ext"),
            "vcodec": info.get("vcodec"),
            "acodec": info.get("acodec"),
            "kbps": _whole(info.get("tbr") or info.get("abr")),
            "height": _whole(info.get("height")),
            "bytes": _whole(info.get("filesize") or info.get("filesize_approx")),
            "language": info.get("language"),
            "seconds": _whole(info.get("duration")),
            "offered": self._offered,
        }))


@_entry
def download(url, target_dir, format_id, listener, ffmpeg_location, sponsorblock_categories, po_token=None):
    logger = _StoppableLogger(listener)
    retries = _RetriesWithoutANewByte()
    came = _WhatCame(listener)

    def hook(d):
        logger.stop_if_told()
        came.fetching(d.get("info_dict"))
        if d.get("status") == "downloading":
            retries.saw(d.get("filename"), int(d.get("downloaded_bytes") or 0))
            listener.onProgress(
                int(d.get("downloaded_bytes") or 0),
                int(d.get("total_bytes") or d.get("total_bytes_estimate") or 0),
                int(d.get("eta") or 0),
            )
        elif d.get("status") == "finished" and d.get("total_bytes"):
            whole = int(d["total_bytes"])
            listener.onProgress(whole, whole, 0)

    options = {
        "quiet": True,
        # NOT no_warnings, for the same reason extract() does not suppress them: when a download
        # fails, yt-dlp's own warnings are usually the only account of WHY, and they were being
        # thrown away on the one path a person actually complains about. Collected rather than
        # printed. See FailedDownloadNotesTest.
        "logger": logger,
        "outtmpl": target_dir + "/%(id)s.%(ext)s",
        "progress_hooks": [hook],
        "postprocessor_hooks": [lambda _: logger.stop_if_told()],
        # Fetch everything in Python, never through ffmpeg.
        #
        # Our bundled ffmpeg is built --disable-network, so it has NO http/https protocol.
        # Proven on-device: an https input gives "Protocol not found", and its protocol list
        # holds only file/pipe/hls/concat. yt-dlp reaches for its ffmpeg *downloader* for
        # m3u8 and live formats, which then fails with the singularly unhelpful "ffmpeg
        # exited with code 8" — the unexplained download failure in a real report (Norvale
        # Media, 0.1.201). "native" tells yt-dlp to use no external downloader at all, which
        # covers non-live HLS and live DASH; ffmpeg is then only ever asked to merge local
        # files, which is exactly what a remux-only build is for.
        #
        # LIVE HLS is still impossible: get_suitable_downloader returns FFmpegFD for a live
        # m3u8 before it ever looks at this setting. Recording a live stream is not something
        # this build can do, and the failure is classified permanent so it stops retrying.
        "external_downloader": "native",
        "extractor_args": _extractor_args(po_token),
        "js_runtimes": _js_runtimes(),
        **_bad_link_options(logger, retries),
    }
    if format_id:
        options["format"] = format_id
    # A directory holding an executable named `ffmpeg`; lets yt-dlp merge
    # separate video+audio streams and cut SponsorBlock segments.
    if ffmpeg_location:
        options["ffmpeg_location"] = ffmpeg_location
    # `sponsorblock_categories` arrives as a comma-separated string from Kotlin
    # (Chaquopy marshals primitives, not sets).
    categories = [c for c in (sponsorblock_categories or "").split(",") if c]
    if categories:
        options["sponsorblock_remove"] = set(categories)
        options["postprocessors"] = [
            {"key": "SponsorBlock", "categories": set(categories), "when": "after_filter"},
            {"key": "ModifyChapters", "remove_sponsor_segments": set(categories)},
        ]
    try:
        with yt_dlp.YoutubeDL(options) as ydl:
            came.watch(ydl)
            info = ydl.sanitize_info(ydl.extract_info(url, download=True))
            requested = info.get("requested_downloads") or [{}]
            path = requested[0].get("filepath")
            return json.dumps({
                "ok": True,
                "filepath": path,
                "notes": logger.notes(),
                "loudness": _loudness_of(info.get("id")),
            })
    except yt_dlp.utils.DownloadCancelled as e:
        return json.dumps({"ok": False, "kind": "stopped", "detail": str(e), "notes": logger.notes()})
    except yt_dlp.utils.DownloadError as e:
        # Notes on the failure path too. `detail` says what yt-dlp gave up with; the notes say what
        # it noticed on the way there, which is often the actual reason -- and a failed extraction is
        # exactly when that is worth having. See FailedExtractionNotesTest.
        return json.dumps({
            "ok": False,
            "kind": _classify(e),
            "detail": str(e),
            "notes": logger.notes(),
            "none_fitted": came.none_fitted,
        })


def _classify(error):
    cause = error.exc_info[1] if error.exc_info else error
    if isinstance(cause, yt_dlp.utils.UnsupportedError):
        return "unsupported"
    if isinstance(cause, (OSError, yt_dlp.utils.network_exceptions)):
        return "network"
    return "extractor"


# --- command line -------------------------------------------------------------------------
#
# The SAME functions, reachable as a subprocess, so the desktop engine (:lib:ytdlp-process)
# extracts exactly what the phone does — the android-client fallback, the JS-runtime handling
# and the format shaping included. A second implementation of any of that would drift within
# a week; this one cannot, because there is only one.
#
# Chaquopy imports this file as a module and never runs it, so the block is inert on Android.

def _main(argv):
    if not argv:
        return json.dumps({"ok": False, "kind": "extractor", "detail": "no command given"})
    command, args = argv[0], argv[1:]
    if command == "versions":
        return versions()
    if command == "extract":
        return extract(args[0])
    if command == "search":
        return search(args[0], int(args[1]))
    if command == "channel":
        return channel(args[0], int(args[1]))
    if command == "solve_n":
        return solve_n(json.loads(args[0]), args[1])
    if command == "solve_sig":
        return solve_sig(json.loads(args[0]), args[1])
    if command == "warm":
        return json.dumps({"ok": True, "detail": warm_up()})
    if command == "prepare_player":
        return prepare_player(args[0])
    if command == "state":
        return engine_state()
    if command == "download":
        return download(args[0], args[1], args[2] or None, _ProgressLines(), args[3] or None, args[4])
    return json.dumps({"ok": False, "kind": "extractor", "detail": "unknown command " + command})


class _ProgressLines:
    def onChosen(self, facts):
        print("CHOSEN " + facts, flush=True)

    def onProgress(self, downloaded, total, eta):
        print("PROGRESS " + json.dumps([downloaded, total, eta]), flush=True)

    def stopped(self):
        return False


def _configure_from_env():
    runtime = os.environ.get("TOTUM_JS_RUNTIME", "")
    if ":" in runtime:
        name, path = runtime.split(":", 1)
        configure_js_runtime(path, name)


def _serve():
    import sys

    reply = os.fdopen(os.dup(sys.stdout.fileno()), "w", encoding="utf-8")
    sys.stdout = sys.stderr
    for line in sys.stdin:
        if not line.strip():
            continue
        try:
            request = json.loads(line)
            request_id, args = request["id"], request["args"]
        except Exception as e:  # noqa: BLE001
            reply.write(json.dumps({"id": None, "error": "unreadable request: {}".format(e)}) + "\n")
            reply.flush()
            continue
        try:
            output = _main(args)
        except BaseException as e:  # noqa: BLE001 - a command must never take the worker down
            output = json.dumps({"ok": False, "kind": "extractor", "detail": "worker: {}: {}".format(type(e).__name__, e)})
        reply.write(json.dumps({"id": request_id, "output": output}) + "\n")
        reply.flush()
    return 0


if __name__ == "__main__":
    import sys

    _configure_from_env()
    if sys.argv[1:2] == ["serve"]:
        sys.exit(_serve())
    sys.stdout.write(_main(sys.argv[1:]))
