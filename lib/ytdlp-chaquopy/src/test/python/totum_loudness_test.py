#!/usr/bin/env python3
import importlib.util
import os
import pathlib
import sys
import unittest

BRIDGE = pathlib.Path(__file__).resolve().parents[2] / "main/python/totum_ytdlp.py"

try:
    import yt_dlp  # noqa: F401
except ImportError:
    if os.environ.get("CI"):
        raise
    print("yt-dlp is not installed for this python; skipping the loudness tests", file=sys.stderr)
    sys.exit(0)


def _bridge():
    spec = importlib.util.spec_from_file_location("totum_ytdlp", BRIDGE)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


BRIDGE_MODULE = _bridge()


def _response(video, *tracks, config=None):
    return {
        "videoDetails": {"videoId": video},
        "streamingData": {"adaptiveFormats": [{"mimeType": "video/mp4", "loudnessDb": 3.0}, *(
            {"mimeType": "audio/mp4", **track} for track in tracks)]},
        "playerConfig": {"audioConfig": config or {}},
    }


def _seen(*responses):
    return BRIDGE_MODULE._limited(lambda extractor: (list(responses), "player"))(None)


class LoudnessTest(unittest.TestCase):

    def test_every_sound_track_of_every_client_is_kept_once(self):
        first = {"loudnessDb": -4.5, "trackAbsoluteLoudnessLkfs": -18.5}
        _seen(_response("a", first, first), _response("a", first, {"loudnessDb": -9.0}))

        self.assertEqual(
            [{"absolute": -18.5, "relative": -4.5}, {"absolute": None, "relative": -9.0}],
            BRIDGE_MODULE._loudness_of("a"))
        self.assertEqual([], BRIDGE_MODULE._loudness_of("a"))

    def test_the_number_of_the_whole_video_counts_when_no_track_has_one(self):
        _seen(_response("b", {}, config={"loudnessDb": -8.2}), _response("c", {}))

        self.assertEqual([{"absolute": None, "relative": -8.2}], BRIDGE_MODULE._loudness_of("b"))
        self.assertEqual([], BRIDGE_MODULE._loudness_of("c"))

    def test_an_answer_of_another_shape_never_breaks_the_extraction(self):
        for odd in ("as is", None, ([None, {"videoDetails": "x"}], "player")):
            self.assertIs(odd, BRIDGE_MODULE._limited(lambda extractor, odd=odd: odd)(None))

    def test_only_so_many_are_kept(self):
        _seen(*(_response(f"v{n}", {"loudnessDb": -1.0}) for n in range(200)))

        self.assertLessEqual(len(BRIDGE_MODULE._LOUDNESS), BRIDGE_MODULE._LOUDNESS_KEPT)
        self.assertEqual(1, len(BRIDGE_MODULE._loudness_of("v199")))


if __name__ == "__main__":
    unittest.main(verbosity=2)
