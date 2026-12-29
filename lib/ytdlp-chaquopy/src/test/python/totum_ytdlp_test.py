#!/usr/bin/env python3
"""Tests for the yt-dlp bridge's note collector.

Run: python3 lib/ytdlp-chaquopy/src/test/python/totum_ytdlp_test.py

The collector exists to explain a DEGRADED extraction, and its first version did the opposite: it kept
everything yt-dlp routes through `debug()` without a "[debug] " prefix, on the belief that the prefix
marks routine output. It does not. In yt-dlp 2026.07.04 `YoutubeDL.to_screen` starts

    if self.params.get('logger'): self.params['logger'].debug(message); return

so every routine progress line arrives here unprefixed, while `write_debug` returns early unless
`verbose` is set — which extraction never sets. So the filter excluded nothing, a healthy extraction
produced nine notes, and the app logged a ~1KB WARN on EVERY resolve. That floods a bounded report buffer
and makes a healthy extraction indistinguishable from a degraded one, on the one line meant to tell them
apart.

These tests are the guard, and they need no Android, no Chaquopy and no network — the collector is plain
Python. The transcripts below are the real messages observed from yt-dlp 2026.07.04 against
`jNQXAC9IVRw`.
"""
import importlib.util
import json
import pathlib
import sys
import threading
import time
import unittest

BRIDGE = pathlib.Path(__file__).resolve().parents[2] / "main/python/totum_ytdlp.py"


def _collector_class():
    """Loads just the collector, so importing does not require Chaquopy's `java` module."""
    source = BRIDGE.read_text()
    start = source.index("class _CollectingLogger")
    end = source.index("\ndef ", start)
    namespace: dict = {}
    exec(compile(source[start:end], str(BRIDGE), "exec"), namespace)  # noqa: S102
    return namespace["_CollectingLogger"]


CollectingLogger = _collector_class()

HEALTHY_TRANSCRIPT = [
    "[youtube] Extracting URL: https://www.youtube.com/watch?v=jNQXAC9IVRw",
    "[youtube] jNQXAC9IVRw: Downloading webpage",
    "[youtube] jNQXAC9IVRw: Downloading android vr player API JSON",
    "[youtube] jNQXAC9IVRw: Downloading android player API JSON",
    "[youtube] jNQXAC9IVRw: Downloading web embedded client config",
    "[youtube] jNQXAC9IVRw: Downloading player c74cbcd6-main",
    "[youtube] jNQXAC9IVRw: Downloading web embedded player API JSON",
    "[youtube] [jsc:quickjs] Solving JS challenges using quickjs",
]

REAL_WARNING = (
    "[youtube] jNQXAC9IVRw: Some android client https formats have been skipped as they are missing "
    "a URL. YouTube may have enabled the SABR-only streaming experiment for the current session."
)


class NoteCollectionTest(unittest.TestCase):
    """What reaches a diagnostics report, and what must not."""

    def test_a_healthy_extraction_produces_no_notes(self):
        """THE case. Every one of these arrives via debug(), unprefixed, on a perfectly good resolve."""
        log = CollectingLogger()
        for line in HEALTHY_TRANSCRIPT:
            log.debug(line)

        self.assertEqual([], log.notes())

    def test_a_real_warning_survives_the_chatter_around_it(self):
        log = CollectingLogger()
        log.debug(HEALTHY_TRANSCRIPT[1])
        log.warning(REAL_WARNING)
        log.debug(HEALTHY_TRANSCRIPT[5])

        notes = log.notes()
        self.assertEqual(1, len(notes), f"only the warning should survive: {notes}")
        self.assertIn("SABR-only", notes[0])
        self.assertTrue(notes[0].startswith("warning:"))

    def test_errors_are_kept(self):
        log = CollectingLogger()
        log.error("Unable to extract yt initial data")

        self.assertEqual(1, len(log.notes()))
        self.assertTrue(log.notes()[0].startswith("error:"))

    def test_a_truncated_note_list_says_how_many_were_dropped(self):
        """A silent truncation reads as "that was everything", which is the worse failure."""
        log = CollectingLogger()
        for n in range(CollectingLogger.MAX_KEPT + 8):
            log.warning(f"warning number {n}")

        notes = log.notes()
        self.assertEqual(CollectingLogger.MAX_KEPT + 1, len(notes))
        self.assertIn("8 more not kept", notes[-1])

    def test_an_untruncated_list_has_no_trailer(self):
        log = CollectingLogger()
        log.warning(REAL_WARNING)

        self.assertNotIn("not kept", " ".join(log.notes()))

    def test_a_long_message_is_capped_rather_than_dropped(self):
        log = CollectingLogger()
        log.warning("x" * 5000)

        self.assertEqual(1, len(log.notes()))
        self.assertLess(len(log.notes()[0]), 400)


class FakeClock:
    def __init__(self):
        self.now = 100.0

    def __call__(self):
        return self.now


class StepTimelineTest(unittest.TestCase):

    def test_each_step_runs_until_the_next_one_starts(self):
        clock = FakeClock()
        log = CollectingLogger(clock=clock)
        clock.now += 0.05
        log.debug(HEALTHY_TRANSCRIPT[1])
        clock.now += 0.4
        log.debug(HEALTHY_TRANSCRIPT[7])
        clock.now += 8.1

        self.assertEqual(
            "total 8550ms: start 50ms | webpage 400ms | [jsc:quickjs] Solving JS challenges using quickjs 8100ms",
            log.timeline(),
        )

    def test_routine_steps_still_make_no_notes(self):
        log = CollectingLogger(clock=FakeClock())
        for line in HEALTHY_TRANSCRIPT:
            log.debug(line)

        self.assertEqual([], log.notes())
        self.assertIn("android vr player API JSON", log.timeline())

    def test_a_long_run_of_steps_is_bounded_and_says_so(self):
        log = CollectingLogger(clock=FakeClock())
        for n in range(CollectingLogger.MAX_STEPS + 5):
            log.debug(f"[youtube] x: step {n}")

        self.assertIn("and 5 more steps", log.timeline())
        self.assertNotIn(f"step {CollectingLogger.MAX_STEPS} ", log.timeline())


def _bridge_with_stubbed_ytdlp():
    """
    Imports the real bridge against a stub yt-dlp, so the JSON envelope itself can be tested.

    Possible because the module imports only `json`, `platform` and `yt_dlp` at the top level --
    no Chaquopy `java` -- so the whole thing loads on a plain interpreter. Returns the module and
    the stub, and the stub's error class is the one the module will catch: raising an instance of
    any OTHER class with the same name sails straight through the `except`.
    """
    import types

    class DownloadError(Exception):
        def __init__(self, message, exc_info=None):
            super().__init__(message)
            self.exc_info = exc_info

    class UnsupportedError(DownloadError):
        pass

    stub = types.ModuleType("yt_dlp")

    class YoutubeDL:
        def __init__(self, options):
            self.options = options

        def __enter__(self):
            return self

        def __exit__(self, *_):
            return False

        def extract_info(self, url, download=False):
            # The warnings yt-dlp emits BEFORE it gives up are the ones worth keeping. Tolerant of a
            # caller with no logger, so a missing one shows up as the bridge's own failure rather than
            # this stub's.
            logger = self.options.get("logger")
            if logger is not None:
                logger.warning(REAL_WARNING)
            raise stub.failWith

        def sanitize_info(self, info):
            return info

    class DownloadCancelled(Exception):
        pass

    stub.version = types.SimpleNamespace(__version__="stub")
    stub.YoutubeDL = YoutubeDL
    stub.utils = types.SimpleNamespace(
        DownloadError=DownloadError,
        UnsupportedError=UnsupportedError,
        DownloadCancelled=DownloadCancelled,
        network_exceptions=(OSError,),
    )
    stub.failWith = DownloadError("nothing playable")
    sys.modules["yt_dlp"] = stub
    spec = importlib.util.spec_from_file_location("totum_ytdlp_under_test", BRIDGE)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module, stub


class FailedExtractionNotesTest(unittest.TestCase):
    """
    A FAILED extraction is when yt-dlp's own warnings matter most -- and they were thrown away.

    The success envelope carried `notes`; the `except DownloadError` branch returned only `kind` and
    `detail`, so the sentence explaining WHY it failed ("...formats have been skipped as they are
    missing a URL. YouTube may have enabled the SABR-only streaming experiment...") was collected and
    then dropped. A report of a video that would not play could say what went wrong but not what
    yt-dlp had noticed on the way there.
    """

    def test_a_failed_extraction_still_reports_what_yt_dlp_noticed(self):
        module, _ = _bridge_with_stubbed_ytdlp()

        result = json.loads(module.extract("https://www.youtube.com/watch?v=jNQXAC9IVRw"))

        self.assertFalse(result["ok"])
        self.assertIn("notes", result, f"a failure must carry the warnings that preceded it: {result}")
        self.assertTrue(
            any("SABR-only" in note for note in result["notes"]),
            f"the warning yt-dlp emitted before giving up has to survive: {result}",
        )

    def test_a_successful_extraction_is_unchanged(self):
        module, stub = _bridge_with_stubbed_ytdlp()
        stub.YoutubeDL.extract_info = lambda self, url, download=False: {"id": "jNQXAC9IVRw"}

        result = json.loads(module.extract("https://www.youtube.com/watch?v=jNQXAC9IVRw"))

        self.assertTrue(result["ok"])
        self.assertEqual("jNQXAC9IVRw", result["info"]["id"])
        self.assertIn("; total ", result["steps"])
        self.assertIn("; solver player cache ", result["steps"])

    def test_a_failed_extraction_says_where_its_time_went(self):
        module, _ = _bridge_with_stubbed_ytdlp()

        result = json.loads(module.extract("https://www.youtube.com/watch?v=jNQXAC9IVRw"))

        self.assertFalse(result["ok"])
        self.assertIn("; total ", result["steps"])
        self.assertIn("; solver player cache ", result["steps"])

class SharedPlayerCacheTest(unittest.TestCase):

    class _FakeYdl:
        def __init__(self):
            self.extractor = type("Ie", (), {"_code_cache": {}, "_player_cache": {}})()

        def get_info_extractor(self, key):
            return self.extractor

    def test_two_extractions_share_one_player_cache(self):
        module, _ = _bridge_with_stubbed_ytdlp()
        first, second = self._FakeYdl(), self._FakeYdl()

        module._share_player_caches(first)
        first.extractor._code_cache["build-a"] = "player js"
        module._share_player_caches(second)

        self.assertEqual("player js", second.extractor._code_cache.get("build-a"))

    def test_only_the_newest_player_builds_are_kept(self):
        module, _ = _bridge_with_stubbed_ytdlp()
        for build in ("a", "b", "c", "d"):
            ydl = self._FakeYdl()
            module._share_player_caches(ydl)
            ydl.extractor._code_cache[build] = "js"
        module._share_player_caches(self._FakeYdl())

        self.assertEqual(["c", "d"], list(module._SHARED_PLAYER_CODE))

    def test_a_missing_extractor_degrades_rather_than_failing(self):
        module, _ = _bridge_with_stubbed_ytdlp()

        class Broken:
            def get_info_extractor(self, key):
                raise KeyError(key)

        self.assertFalse(module._share_player_caches(Broken()))


class SolverCacheFilesTest(unittest.TestCase):

    def _ydl(self, root):
        cache = type("Cache", (), {"_get_root_dir": lambda self: root})()
        return type("Ydl", (), {"cache": cache})()

    def test_names_each_cached_player_by_build_and_variant(self):
        import tempfile
        module, _ = _bridge_with_stubbed_ytdlp()
        with tempfile.TemporaryDirectory() as root:
            section = pathlib.Path(root) / "challenge-solver"
            section.mkdir()
            name = "player,3Ahttps,3A,2F,2Fwww.youtube.com,2Fs,2Fplayer,2F1b3be681,2Fplayer_ias.vflset,2Fen_US,2Fbase.js.json"
            (section / name).write_bytes(b"x" * 4096)

            self.assertEqual("[1b3be681/player_ias.vflset 4KB]", module._solver_cache_files(self._ydl(root)))

    def test_an_absent_cache_says_so(self):
        import tempfile
        module, _ = _bridge_with_stubbed_ytdlp()
        with tempfile.TemporaryDirectory() as root:
            self.assertEqual("[no cache dir]", module._solver_cache_files(self._ydl(root)))


class FailedSearchTest(unittest.TestCase):
    """A failed search must come back as a failure, not crash the caller with a NameError (field report
    2026-09-28, 0.1.548: `NameError: name 'logger' is not defined` at totum_ytdlp.search)."""

    def test_a_failed_search_returns_a_failure_with_notes(self):
        module, _ = _bridge_with_stubbed_ytdlp()

        result = json.loads(module.search("jazz live stream", 5))

        self.assertFalse(result["ok"])
        self.assertTrue(any("SABR-only" in note for note in result["notes"]), result)


class FailedDownloadNotesTest(unittest.TestCase):
    """
    A failed DOWNLOAD reports what yt-dlp noticed too -- and this is the test that was missing.

    Adding notes to the failure envelope was done with a blanket string replace, and the same
    `except yt_dlp.utils.DownloadError` block appears in `download()` as well as `extract()` -- where
    there is no collecting logger in scope. So every failed download raised
    `NameError: name 'logger' is not defined` instead of returning a value, which broke the contract's
    one rule (expected failures are values, never exceptions).

    The extract-path test passed throughout, because it only ever exercised extract. The live
    instrumented suite caught it (SeekDeepIntoALongVideoTest, 2026-08-19) -- a JVM-and-python-only
    gate could not have. This test is the cheap guard that belongs underneath it.
    """

    class Listener:
        def onProgress(self, done, total, eta):
            pass

        def stopped(self):
            return False

    def test_a_failed_download_returns_a_value_rather_than_raising(self):
        module, _ = _bridge_with_stubbed_ytdlp()

        result = json.loads(module.download(
            "https://www.youtube.com/watch?v=jNQXAC9IVRw",
            "/tmp",
            None,
            self.Listener(),
            None,
            "",
        ))

        self.assertFalse(result["ok"])
        self.assertEqual("extractor", result["kind"])

    def test_a_failed_download_reports_what_yt_dlp_noticed(self):
        module, _ = _bridge_with_stubbed_ytdlp()

        result = json.loads(module.download(
            "https://www.youtube.com/watch?v=jNQXAC9IVRw",
            "/tmp",
            None,
            self.Listener(),
            None,
            "",
        ))

        self.assertIn("notes", result, f"a failed download must say what preceded it: {result}")
        self.assertTrue(
            any("SABR-only" in note for note in result["notes"]),
            f"the warning yt-dlp emitted before giving up has to survive: {result}",
        )

class PoTokenPassThroughTest(unittest.TestCase):
    """
    A PO token reaches yt-dlp's extractor args, in the shape it documents.

    The attestation wall (docs/todos/youtube-requires-attestation.md) ends at one missing thing: a PO
    token. The bundled yt-dlp 2026.07.04 already accepts one -- `CLIENT.CONTEXT+PO_TOKEN`, contexts
    `player`, `gvs`, `subs` -- so the bridge does not need to know how a token is MINTED to be able to
    carry one. This is that seam, and it is the half that is needed whichever way minting is solved.

    Asserted against the options actually handed to YoutubeDL, because "we set an option" and "yt-dlp
    received it under the key it reads" are different claims, and only the second one plays a video.
    """

    def _options_seen(self, **kwargs):
        module, stub = _bridge_with_stubbed_ytdlp()
        seen = {}

        class Recording(stub.YoutubeDL):
            def __init__(self, options):
                seen.update(options)
                super().__init__(options)

            def extract_info(self, url, download=False):
                return {"id": "jNQXAC9IVRw"}

        stub.YoutubeDL = Recording
        module.extract("https://www.youtube.com/watch?v=jNQXAC9IVRw", **kwargs)
        return seen

    def test_no_token_leaves_the_extractor_args_alone(self):
        args = self._options_seen()["extractor_args"]

        self.assertNotIn("po_token", args["youtube"], f"nothing to pass must add nothing: {args}")
        self.assertIn("player_client", args["youtube"], "the client list must survive: %s" % args)

    def test_a_token_arrives_under_the_key_yt_dlp_reads(self):
        args = self._options_seen(po_token=["web.gvs+TOKENVALUE"])["extractor_args"]

        self.assertEqual(["web.gvs+TOKENVALUE"], args["youtube"]["po_token"])
        self.assertIn("player_client", args["youtube"], "adding a token must not drop the client list")

    def test_a_download_carries_the_token_too(self):
        module, stub = _bridge_with_stubbed_ytdlp()
        seen = {}

        class Recording(stub.YoutubeDL):
            def __init__(self, options):
                seen.update(options)
                super().__init__(options)

            def extract_info(self, url, download=False):
                return {"id": "x", "requested_downloads": [{"filepath": "/tmp/x.webm"}]}

        stub.YoutubeDL = Recording

        class Listener:
            def onProgress(self, done, total, eta):
                pass

            def stopped(self):
                return False

        module.download(
            "https://www.youtube.com/watch?v=jNQXAC9IVRw", "/tmp", None, Listener(), None, "",
            po_token=["web.gvs+TOKENVALUE"],
        )

        self.assertEqual(
            ["web.gvs+TOKENVALUE"],
            seen["extractor_args"]["youtube"]["po_token"],
            "a download is refused by the same wall as a play, so it needs the same token",
        )

    def test_the_shared_client_list_is_not_mutated(self):
        self._options_seen(po_token=["web.gvs+TOKENVALUE"])
        module, _ = _bridge_with_stubbed_ytdlp()

        self.assertNotIn(
            "po_token",
            module.PLAYER_CLIENTS["youtube"],
            "a per-call token must not stick to the module-level dict every other call shares",
        )


class BadLinkDownloadOptionsTest(unittest.TestCase):
    """
    A download is tuned for a link that keeps dropping (Dewi, 3 Dec 2026, a day on a train).

    Report 0.1.1026 shows yt-dlp dying on `HTTPSConnectionPool(...): Read timed out` and
    `BrokenPipeError` with every retry option at yt-dlp's default. Asserted against the options handed
    to YoutubeDL, because the policy lives here in the bridge and is shared by the phone and the Pi
    (ADR 189).
    """

    class Clock:
        def __init__(self):
            self.now = 100.0

        def monotonic(self):
            return self.now

        def sleep(self, seconds):
            self.now += seconds

    def _download_options(self, clock=None):
        module, stub = _bridge_with_stubbed_ytdlp()
        if clock is not None:
            module.time = clock
        seen = {}

        class Recording(stub.YoutubeDL):
            def __init__(self, options):
                seen.update(options)
                super().__init__(options)

            def extract_info(self, url, download=False):
                return {"id": "x", "requested_downloads": [{"filepath": "/tmp/x.webm"}]}

        stub.YoutubeDL = Recording

        class Listener:
            def onProgress(self, done, total, eta):
                pass

            def stopped(self):
                return False

        module.download("https://www.youtube.com/watch?v=jNQXAC9IVRw", "/tmp", None, Listener(), None, "")
        return seen

    def test_a_dropped_connection_is_retried_inside_yt_dlp_before_the_app_hears_of_it(self):
        options = self._download_options()

        self.assertEqual(float("inf"), options["retries"], "the bridge counts these, not yt-dlp")
        self.assertEqual(3, options["fragment_retries"])
        self.assertEqual(5, options["extractor_retries"])
        self.assertEqual(3, options["file_access_retries"])

    def test_a_fragment_that_cannot_be_had_is_never_left_out_of_the_file(self):
        self.assertIs(False, self._download_options()["skip_unavailable_fragments"])

    def test_a_slow_read_is_given_longer_than_yt_dlps_own_twenty_seconds(self):
        self.assertEqual(45, self._download_options()["socket_timeout"])

    def test_a_part_file_is_continued_and_a_drop_loses_one_chunk_not_the_file(self):
        options = self._download_options()

        self.assertIs(True, options["continuedl"])
        self.assertEqual(2 * 1024 * 1024, options["http_chunk_size"])

    def test_the_wait_between_retries_grows_and_is_capped(self):
        clock = self.Clock()
        sleeps = self._download_options(clock)["retry_sleep_functions"]

        def waited(kind, n):
            before = clock.now
            left_for_yt_dlp = sleeps[kind](n=n)
            return clock.now - before + left_for_yt_dlp

        for kind in ("fragment", "extractor"):
            waits = [waited(kind, n) for n in range(0, 8)]
            self.assertEqual(sorted(waits), waits, f"{kind} back-off must not shrink: {waits}")
            self.assertEqual(30, max(waits), f"{kind} back-off is capped at 30 s: {waits}")
            self.assertLess(waits[0], 5, f"{kind} first retry is quick: {waits}")


class WhatCameTest(unittest.TestCase):
    """The app is told which format is fetched, and what there was when nothing fitted (ADR 345)."""

    FILMS = [
        {"format_id": "18", "vcodec": "avc1", "acodec": "mp4a", "height": 360},
        {"format_id": "37", "vcodec": "avc1", "acodec": "mp4a", "height": 1080},
        {"format_id": "247", "vcodec": "vp9", "acodec": "none", "height": 720},
    ]
    SOUND = {
        "format_id": "251", "ext": "webm", "vcodec": "none", "acodec": "opus", "tbr": 127.6,
        "filesize_approx": 41000000.4, "language": "en", "duration": 2580,
    }

    def _download(self, formats, picks):
        module, stub = _bridge_with_stubbed_ytdlp()

        class Listener:
            def __init__(self):
                self.chosen, self.order = [], []

            def onChosen(self, facts):
                self.chosen.append(json.loads(facts))
                self.order.append("chosen")

            def onProgress(self, *_):
                self.order.append("progress")

            def stopped(self):
                return False

        def extract_info(ydl, url, download=False):
            picked = list(ydl.format_selector({"formats": formats}))
            if not picked:
                raise stub.utils.DownloadError("Requested format is not available")
            for info in picked:
                for status in ("downloading", "downloading", "finished"):
                    for hook in ydl.options["progress_hooks"]:
                        hook({"status": status, "downloaded_bytes": 1, "total_bytes": 2, "info_dict": info})
            return {"id": "x", "requested_downloads": [{"filepath": "/tmp/x.webm"}]}

        def selector(ctx):
            yield from (f for f in ctx["formats"] if f["format_id"] in picks)

        stub.YoutubeDL.format_selector = staticmethod(selector)
        stub.YoutubeDL.extract_info = extract_info
        listener = Listener()
        result = json.loads(module.download("https://x.test/v", "/tmp", "ba", listener, None, ""))
        return result, listener

    def test_the_format_is_told_once_and_before_its_first_byte(self):
        result, listener = self._download([*self.FILMS, self.SOUND], {"251"})

        self.assertTrue(result["ok"], result)
        self.assertEqual("chosen", listener.order[0])
        self.assertEqual([{
            "id": "251", "carries": "sound", "ext": "webm", "vcodec": "none", "acodec": "opus", "kbps": 128,
            "height": None, "bytes": 41000000, "language": "en", "seconds": 2580,
            "offered": {"sound": 1, "film": 2, "picture": 1},
        }], listener.chosen)

    def test_a_film_of_two_files_is_told_once_for_each(self):
        _, listener = self._download([*self.FILMS, self.SOUND], {"247", "251"})

        self.assertEqual(["picture", "sound"], [told["carries"] for told in listener.chosen])

    def test_nothing_that_fits_is_a_failure_that_says_what_there_was(self):
        result, listener = self._download(self.FILMS, set())

        self.assertFalse(result["ok"])
        self.assertEqual({"sound": 0, "film": 2, "picture": 1}, result["none_fitted"])
        self.assertEqual([], listener.chosen)

    def test_a_codec_nobody_knows_counts_as_there(self):
        _, listener = self._download([{"format_id": "0"}], {"0"})

        self.assertEqual("film", listener.chosen[0]["carries"])


class OnlyTriesWithoutANewByteAreCountedTest(unittest.TestCase):
    def _download(self, steps):
        module, stub = _bridge_with_stubbed_ytdlp()
        module.time = clock = BadLinkDownloadOptionsTest.Clock()
        started = clock.now

        class Listener:
            def onProgress(self, done, total, eta):
                pass

            def stopped(self):
                return False

        def extract_info(ydl, url, download=False):
            def fails(kind="http", error="Read timed out"):
                ydl.options["logger"].debug(f"[download] Got error: {error}. Retrying (1/inf)...")
                ydl.options["retry_sleep_functions"][kind](n=0)
                return clock.now - started

            def arrives(name, place):
                ydl.options["progress_hooks"][0](
                    {"status": "downloading", "filename": name, "downloaded_bytes": place},
                )

            steps(fails, arrives)
            return {"id": "x", "requested_downloads": [{"filepath": "/tmp/x.webm"}]}

        stub.YoutubeDL.extract_info = extract_info
        return json.loads(module.download(
            "https://www.youtube.com/watch?v=jNQXAC9IVRw", "/tmp", None, Listener(), None, "",
        ))

    def test_a_dead_link_ends_as_a_network_failure_after_three_waits_of_seven_seconds_in_all(self):
        waited = []

        def steps(fails, arrives):
            arrives("film", 1000)
            while len(waited) < 50:
                waited.append(fails())

        result = self._download(steps)

        self.assertEqual([1, 3, 7], waited)
        self.assertEqual("network", result["kind"], result)
        self.assertIn("connection broken: 4 tries in a row brought no new byte (last: Read timed out)", result["detail"])

    def test_a_link_that_still_moves_is_never_ended(self):
        def steps(fails, arrives):
            for place in range(1, 200):
                arrives("film", place)
                fails()
                fails()
                fails()

        self.assertTrue(self._download(steps)["ok"])

    def test_bytes_that_were_here_before_are_not_new(self):
        fetches = []

        def steps(fails, arrives):
            while len(fetches) < 50:
                fetches.append("from the start")
                for place in (1000, 2000, 3000):
                    arrives("film", place)
                fails()

        result = self._download(steps)

        self.assertEqual("network", result["kind"], result)
        self.assertEqual(4, len(fetches))

    def test_the_look_up_and_the_bytes_do_not_use_up_each_others_tries(self):
        def steps(fails, arrives):
            for _ in range(3):
                fails("extractor")
                fails("http")
                fails("fragment")
            arrives("film", 1)

        self.assertTrue(self._download(steps)["ok"])

    def test_the_sound_does_not_inherit_the_tries_or_the_place_of_the_picture(self):
        def steps(fails, arrives):
            for name in ("picture", "sound"):
                for place in (1000, 2000):
                    for _ in range(3):
                        fails()
                    arrives(name, place)

        self.assertTrue(self._download(steps)["ok"])


class AWholeFileIsReportedWholeTest(unittest.TestCase):
    def _reported(self, *steps):
        module, stub = _bridge_with_stubbed_ytdlp()
        reported = []

        class Listener:
            def onProgress(self, done, total, eta):
                reported.append((done, total, eta))

            def stopped(self):
                return False

        def extract_info(ydl, url, download=False):
            for step in steps:
                ydl.options["progress_hooks"][0](step)
            return {"id": "x", "requested_downloads": [{"filepath": "/tmp/x.webm"}]}

        stub.YoutubeDL.extract_info = extract_info
        module.download("https://www.youtube.com/watch?v=jNQXAC9IVRw", "/tmp", None, Listener(), None, "")
        return reported

    def test_a_file_that_was_here_already_is_reported_whole(self):
        self.assertEqual(
            [(900, 900, 0)],
            self._reported({"status": "finished", "filename": "film", "total_bytes": 900}),
        )

    def test_a_stream_whose_size_was_only_guessed_ends_with_its_real_size(self):
        self.assertEqual(
            [(300, 400, 0), (300, 300, 0)],
            self._reported(
                {"status": "downloading", "downloaded_bytes": 300, "total_bytes_estimate": 400.0},
                {"status": "finished", "downloaded_bytes": 300, "total_bytes": 300},
            ),
        )

    def test_an_end_without_a_size_reports_nothing(self):
        self.assertEqual([], self._reported({"status": "finished", "filename": "film"}))


class AStoppedDownloadTest(unittest.TestCase):
    class Listener:
        def __init__(self):
            self.wanted = True
            self.blocks = 0

        def onProgress(self, done, total, eta):
            self.blocks += 1

        def stopped(self):
            return not self.wanted

    def _download(self, steps):
        module, stub = _bridge_with_stubbed_ytdlp()
        listener = self.Listener()
        requests = []

        def extract_info(ydl, url, download=False):
            steps(ydl.options, listener, requests)
            return {"id": "x", "requested_downloads": [{"filepath": "/tmp/x.webm"}]}

        stub.YoutubeDL.extract_info = extract_info
        result = json.loads(module.download(
            "https://www.youtube.com/watch?v=jNQXAC9IVRw", "/tmp", None, listener, None, "",
        ))
        return result, listener, requests

    def test_a_stop_in_the_middle_of_the_bytes_ends_the_fetch_and_answers_with_a_value(self):
        def steps(options, listener, requests):
            for block in range(5):
                requests.append(block)
                if block == 2:
                    listener.wanted = False
                options["progress_hooks"][0]({"status": "downloading", "downloaded_bytes": block})

        result, listener, requests = self._download(steps)

        self.assertEqual("stopped", result["kind"], result)
        self.assertEqual([0, 1, 2], requests)
        self.assertEqual(2, listener.blocks)

    def test_a_stop_while_the_video_is_looked_up_sends_no_further_request(self):
        def steps(options, listener, requests):
            for page in ("webpage", "player", "manifest"):
                options["logger"].debug(f"[youtube] x: Downloading {page}")
                requests.append(page)
                listener.wanted = False

        result, _, requests = self._download(steps)

        self.assertEqual("stopped", result["kind"], result)
        self.assertEqual(["webpage"], requests)

    def test_a_stop_during_the_wait_for_a_retry_is_heard_before_the_next_request(self):
        def steps(options, listener, requests):
            threading.Timer(0.2, lambda: setattr(listener, "wanted", False)).start()
            options["retry_sleep_functions"]["fragment"](n=4)
            requests.append("the retry")

        started = time.monotonic()
        result, _, requests = self._download(steps)

        self.assertEqual("stopped", result["kind"], result)
        self.assertEqual([], requests)
        self.assertLess(time.monotonic() - started, 8, "the wait of 16 seconds was slept to its end")

    def test_a_stopped_download_is_not_tried_again_nor_put_together(self):
        for name, late_step in {
            "http retry": lambda options: options["retry_sleep_functions"]["http"](n=0),
            "fragment retry": lambda options: options["retry_sleep_functions"]["fragment"](n=0),
            "extractor retry": lambda options: options["retry_sleep_functions"]["extractor"](n=0),
            "merge": lambda options: options["postprocessor_hooks"][0]({"status": "started"}),
        }.items():
            with self.subTest(name):
                def steps(options, listener, requests):
                    listener.wanted = False
                    late_step(options)
                    requests.append(name)

                result, _, requests = self._download(steps)

                self.assertEqual("stopped", result["kind"], result)
                self.assertEqual([], requests)


PLAYABLE = {"id": "v", "formats": [{"url": "https://rr.test/videoplayback?n=x", "vcodec": "avc1", "acodec": "mp4a"}]}


class ClientFallbackTest(unittest.TestCase):

    def _run(self, answer_for, po_token=None):
        module, stub = _bridge_with_stubbed_ytdlp()
        seen = []

        class Scripted(stub.YoutubeDL):
            def extract_info(self, url, download=False):
                stub.current_logger = self.options["logger"]
                clients = self.options["extractor_args"]["youtube"]["player_client"]
                seen.append((list(clients), self.options["extractor_args"]["youtube"].get("po_token")))
                return answer_for(clients, stub)

        stub.YoutubeDL = Scripted
        result = json.loads(module.extract("https://www.youtube.com/watch?v=jNQXAC9IVRw", po_token=po_token))
        return result, seen, module

    def test_web_embedded_alone_is_asked_first_and_is_enough_when_it_plays(self):
        result, seen, _ = self._run(lambda clients, stub: PLAYABLE)

        self.assertTrue(result["ok"])
        self.assertEqual([["web_embedded"]], [clients for clients, _ in seen])
        self.assertTrue(result["steps"].startswith("clients web_embedded;"), result["steps"])

    def test_a_failure_retries_with_every_client(self):
        def answer(clients, stub):
            if clients == ["web_embedded"]:
                raise stub.utils.DownloadError("This video is not available")
            return PLAYABLE

        result, seen, module = self._run(answer)

        self.assertTrue(result["ok"])
        self.assertEqual(module.PLAYER_CLIENTS["youtube"]["player_client"], seen[-1][0])
        self.assertIn("retried with every client", result["steps"])

    def test_nothing_playable_retries_with_every_client(self):
        def answer(clients, stub):
            return {"id": "v", "formats": [{"url": None, "vcodec": "avc1"}]} if clients == ["web_embedded"] else PLAYABLE

        result, seen, _ = self._run(answer)

        self.assertEqual(2, len(seen))
        self.assertEqual(PLAYABLE["formats"][0]["url"], result["info"]["formats"][0]["url"])

    SABR_WARNING = ("[youtube] -mv1Tf26Vms: Some web_embedded client https formats have been skipped as they are "
                    "missing a URL. YouTube may have enabled the SABR-only streaming experiment")
    ONLY_360 = {"id": "v", "formats": [{"url": "https://rr.test/18", "vcodec": "avc1", "acodec": "mp4a", "height": 360}]}
    UP_TO_1080 = {"id": "v", "formats": [
        {"url": "https://rr.test/18", "vcodec": "avc1", "acodec": "mp4a", "height": 360},
        {"url": "https://rr.test/137", "vcodec": "avc1", "acodec": "none", "height": 1080},
    ]}

    def test_a_sabr_degraded_ladder_retries_with_every_client(self):
        def answer(clients, stub):
            if clients == ["web_embedded"]:
                stub.current_logger.warning(self.SABR_WARNING)
                return self.ONLY_360
            return self.UP_TO_1080

        result, seen, module = self._run(answer)

        self.assertEqual([["web_embedded"], module.PLAYER_CLIENTS["youtube"]["player_client"]], [c for c, _ in seen])
        self.assertIn("SABR-only", result["steps"])

    def test_a_sabr_warning_with_a_full_ladder_is_not_retried(self):
        def answer(clients, stub):
            stub.current_logger.warning(self.SABR_WARNING)
            return self.UP_TO_1080

        result, seen, _ = self._run(answer)

        self.assertEqual([["web_embedded"]], [c for c, _ in seen])

    def test_being_told_to_wait_is_not_answered_with_every_other_client(self):
        for said in (
            "Sign in to confirm you\u2019re not a bot. Use --cookies-from-browser",
            "Video unavailable. This content isn't available, try again later. The current session has been "
            "rate-limited by YouTube for up to an hour. It is recommended to use `-t sleep`",
        ):
            with self.subTest(said):
                def answer(clients, stub):
                    raise stub.utils.DownloadError(said)

                result, seen, _ = self._run(answer)

                self.assertFalse(result["ok"])
                self.assertIn(said, result["detail"])
                self.assertEqual([["web_embedded"]], [clients for clients, _ in seen])
                self.assertIn("told to wait", result["steps"])

    def test_a_video_that_is_unavailable_is_asked_for_with_every_client(self):
        def answer(clients, stub):
            raise stub.utils.DownloadError("Video unavailable. This video is no longer available")

        _, seen, _ = self._run(answer)

        self.assertEqual(2, len(seen))

    def test_when_both_fail_the_failure_says_both_were_tried(self):
        def answer(clients, stub):
            raise stub.utils.DownloadError("Private video")

        result, seen, _ = self._run(answer)

        self.assertFalse(result["ok"])
        self.assertEqual(2, len(seen))
        self.assertIn("retried with every client", result["steps"])

    def test_a_po_token_reaches_both_attempts(self):
        def answer(clients, stub):
            if clients == ["web_embedded"]:
                raise stub.utils.DownloadError("nope")
            return PLAYABLE

        _, seen, _ = self._run(answer, po_token=["web.gvs+TOKEN"])

        self.assertEqual([["web.gvs+TOKEN"], ["web.gvs+TOKEN"]], [token for _, token in seen])


class SolverPlayerCacheTest(unittest.TestCase):
    """The JS challenge solver keeps its preprocessed player between solves, and prunes old builds.

    Measured 2026-09-07 on the emulator: the same video's two resolves each spent ~15s in the solver,
    because yt-dlp ships the preprocessed-player cache OFF and hands QuickJS the 2.9MB player every time.
    """

    def test_the_preprocessed_player_cache_is_switched_on(self):
        import types

        ejs = types.ModuleType("yt_dlp.extractor.youtube.jsc._builtin.ejs")

        class EJSBaseJCP:
            _ENABLE_PREPROCESSED_PLAYER_CACHE = False

        ejs.EJSBaseJCP = EJSBaseJCP
        module, stub = _bridge_with_stubbed_ytdlp()
        saved = {k: sys.modules.get(k) for k in (
            "yt_dlp.extractor", "yt_dlp.extractor.youtube", "yt_dlp.extractor.youtube.jsc",
            "yt_dlp.extractor.youtube.jsc._builtin", "yt_dlp.extractor.youtube.jsc._builtin.ejs")}
        try:
            for k in saved:
                sys.modules[k] = ejs if k.endswith(".ejs") else types.ModuleType(k)
            self.assertTrue(module._enable_solver_player_cache())
            self.assertTrue(EJSBaseJCP._ENABLE_PREPROCESSED_PLAYER_CACHE)
        finally:
            for k, v in saved.items():
                if v is None:
                    sys.modules.pop(k, None)
                else:
                    sys.modules[k] = v

    def test_a_wheel_without_the_flag_degrades_to_slow_solves_not_a_crash(self):
        module, stub = _bridge_with_stubbed_ytdlp()
        sys.modules.pop("yt_dlp.extractor.youtube.jsc._builtin.ejs", None)
        self.assertIn(module._enable_solver_player_cache(), (True, False))

    def _section_with(self, root, builds):
        import os

        section = pathlib.Path(root) / "challenge-solver"
        section.mkdir()
        (section / "lib.json").write_text("{}")
        for age, build in enumerate(builds):
            path = section / f"player,3Ahttps,3A,2F,2Fwww.youtube.com,2Fs,2Fplayer,2F{build},2Fbase.js.json"
            path.write_text("{}")
            os.utime(path, (1_000_000 - age * 100, 1_000_000 - age * 100))
        return section

    def _extractor(self, root):
        cache = type("Cache", (), {"_get_root_dir": lambda self: root})()
        return type("Extractor", (), {"cache": cache})()

    def test_two_builds_in_use_at_once_are_both_kept(self):
        import tempfile

        module, _ = _bridge_with_stubbed_ytdlp()
        with tempfile.TemporaryDirectory() as root:
            section = self._section_with(root, ["1b3be681", "1f293754"])

            self.assertEqual(0, module._prune_solver_player_cache(self._extractor(root)))
            self.assertEqual(3, len(list(section.iterdir())))

    def test_only_the_oldest_players_beyond_three_are_dropped(self):
        import tempfile

        module, _ = _bridge_with_stubbed_ytdlp()
        with tempfile.TemporaryDirectory() as root:
            section = self._section_with(root, ["newest", "second", "third", "oldest"])

            self.assertEqual(1, module._prune_solver_player_cache(self._extractor(root)))
            names = {p.name for p in section.iterdir()}
            self.assertIn("lib.json", names)
            self.assertFalse(any("oldest" in n for n in names), names)
            self.assertTrue(all(any(b in n for n in names) for b in ("newest", "second", "third")), names)

class TempDirTest(unittest.TestCase):
    """
    Android may empty an app's cache directory at any time, and Chaquopy's TMPDIR lives in it.

    Report 20261203T212037-3f4ae8cd (0.1.10xx, a phone busy downloading): `tempfile.NamedTemporaryFile`
    inside yt-dlp's `_check_formats` raised "No usable temporary directory found" because
    `cache/chaquopy/tmp` was gone, `PyException` escaped `download`, and the app died. On Android nothing
    else (/tmp, /var/tmp, the working directory) is usable, so a missing TMPDIR is fatal to any call that
    touches tempfile. These tests simulate exactly that: the directory removed, and no fallback.
    """

    URL = "https://www.youtube.com/watch?v=jNQXAC9IVRw"

    def setUp(self):
        import os
        import shutil
        import tempfile
        from unittest import mock

        root = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, root, True)
        self.missing = os.path.join(root, "cache", "chaquopy", "tmp")
        saved_dir, saved_env = tempfile.tempdir, os.environ.get("TMPDIR")

        def restore():
            tempfile.tempdir = saved_dir
            if saved_env is None:
                os.environ.pop("TMPDIR", None)
            else:
                os.environ["TMPDIR"] = saved_env

        self.addCleanup(restore)
        os.environ["TMPDIR"] = self.missing
        tempfile.tempdir = None
        patcher = mock.patch.object(tempfile, "_candidate_tempdir_list", lambda: [os.environ["TMPDIR"]])
        patcher.start()
        self.addCleanup(patcher.stop)
        self.os, self.tempfile = os, tempfile

    def _uses_a_temp_file(self, stub):
        tempfile = self.tempfile

        def extract_info(ydl, url, download=False):
            with tempfile.NamedTemporaryFile():
                pass
            return {"id": "jNQXAC9IVRw", "requested_downloads": [{"filepath": "/data/x.webm"}]}

        stub.YoutubeDL.extract_info = extract_info

    class _Listener:
        def onProgress(self, done, total, eta):
            pass

        def stopped(self):
            return False

    def test_a_download_survives_the_temp_directory_having_been_removed(self):
        module, stub = _bridge_with_stubbed_ytdlp()
        self._uses_a_temp_file(stub)

        result = json.loads(module.download(self.URL, "/data", None, self._Listener(), None, ""))

        self.assertTrue(result["ok"], f"a missing temp directory must not fail the download: {result}")
        self.assertTrue(self.os.path.isdir(self.missing), "the directory has to be back for the next caller too")

    def test_an_extraction_survives_the_temp_directory_having_been_removed(self):
        module, stub = _bridge_with_stubbed_ytdlp()
        self._uses_a_temp_file(stub)

        result = json.loads(module.extract(self.URL))

        self.assertTrue(result["ok"], result)

    def test_a_directory_removed_after_tempfile_cached_it_is_recreated_too(self):
        module, stub = _bridge_with_stubbed_ytdlp()
        self._uses_a_temp_file(stub)
        self.os.makedirs(self.missing)
        self.assertEqual(self.missing, self.tempfile.gettempdir())
        self.os.rmdir(self.missing)

        result = json.loads(module.download(self.URL, "/data", None, self._Listener(), None, ""))

        self.assertTrue(result["ok"], result)

    def test_every_entry_point_puts_the_directory_back_before_it_does_anything_else(self):
        module, _ = _bridge_with_stubbed_ytdlp()
        unreachable = "http://127.0.0.1:9/s/player/abcd1234/player_ias.vflset/en_US/base.js"
        calls = {
            "extract": (self.URL,),
            "search": ("jazz", 3),
            "channel": ("https://www.youtube.com/@someone", 3),
            "download": (self.URL, "/data", None, self._Listener(), None, ""),
            "solve_n": (["challenge"], unreachable),
            "solve_sig": (["challenge"], unreachable),
            "prepare_player": (unreachable,),
            "warm_up": (),
        }
        for name, args in calls.items():
            with self.subTest(entry_point=name):
                self.tempfile.tempdir = None
                if self.os.path.isdir(self.missing):
                    self.os.rmdir(self.missing)
                try:
                    getattr(module, name)(*args)
                except Exception:  # noqa: BLE001 - what the stub does next is not the point
                    pass
                self.assertTrue(
                    self.os.path.isdir(self.missing),
                    f"{name} ran with no temp directory; Android clears it at any time",
                )

    def test_each_recreation_is_logged_once_with_the_path(self):
        module, _ = _bridge_with_stubbed_ytdlp()
        lines = []
        module.configure_log_sink(type("Sink", (), {"log": lambda self, line: lines.append(line)})())

        module.ensure_temp_dir()
        module.ensure_temp_dir()
        self.os.rmdir(self.missing)
        module.ensure_temp_dir()

        expected = f"dewidebug tempdir missing, re-created {self.missing}"
        self.assertEqual([expected, expected], lines, "once per occurrence, and silent when nothing was missing")

    def test_a_directory_that_is_already_there_is_left_alone_and_unlogged(self):
        module, _ = _bridge_with_stubbed_ytdlp()
        self.os.makedirs(self.missing)
        lines = []
        module.configure_log_sink(type("Sink", (), {"log": lambda self, line: lines.append(line)})())

        module.ensure_temp_dir()

        self.assertEqual([], lines)

    def test_without_a_sink_the_line_goes_to_stderr_for_the_pi_and_the_cli(self):
        import contextlib
        import io

        module, _ = _bridge_with_stubbed_ytdlp()
        captured = io.StringIO()
        with contextlib.redirect_stderr(captured):
            module.ensure_temp_dir()

        self.assertIn(f"dewidebug tempdir missing, re-created {self.missing}", captured.getvalue())

    def test_a_directory_that_cannot_be_recreated_is_reported_and_never_raised(self):
        module, _ = _bridge_with_stubbed_ytdlp()
        blocker = self.missing + "-file"
        self.os.makedirs(self.os.path.dirname(blocker), exist_ok=True)
        with open(blocker, "w") as handle:
            handle.write("a file where a directory is wanted")
        self.os.environ["TMPDIR"] = self.os.path.join(blocker, "tmp")
        lines = []
        module.configure_log_sink(type("Sink", (), {"log": lambda self, line: lines.append(line)})())

        module.ensure_temp_dir()

        self.assertEqual(1, len(lines), lines)
        self.assertIn("dewidebug tempdir missing and could not be re-created", lines[0])

    def test_a_broken_sink_does_not_stop_the_call(self):
        module, _ = _bridge_with_stubbed_ytdlp()

        def explode(self, line):
            raise RuntimeError("the Kotlin side is gone")

        module.configure_log_sink(type("Sink", (), {"log": explode})())

        module.ensure_temp_dir()

        self.assertTrue(self.os.path.isdir(self.missing))


if __name__ == "__main__":
    unittest.main(verbosity=2)
