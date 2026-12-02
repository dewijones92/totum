#!/usr/bin/env python3
import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

import phone_route_report as report  # noqa: E402
import render_results  # noqa: E402


def media(verdict="✅ plays", video=True):
    return {"verdict": verdict, "expected": {"video": {"codec": "h264"} if video else None}}


def found(tab, route="VideoFile"):
    return {"tab": tab, "route": route, "handle": "LocalVideo"}


class RouteVerdictTest(unittest.TestCase):
    def test_a_file_media_store_never_lists_is_invisible_whatever_the_player_does(self):
        self.assertIn("not listed", report.route_verdict(media(), None))

    def test_a_video_listed_as_audio_is_played_as_sound_only(self):
        verdict = report.route_verdict(media(), found("audio", "AudioFile"))
        self.assertIn("sound only", verdict)
        self.assertIn("✅ plays", verdict)

    def test_a_listed_video_takes_the_direct_players_verdict_and_names_the_route(self):
        verdict = report.route_verdict(media("❌ fails"), found("video"))
        self.assertTrue(verdict.startswith("❌ fails"))
        self.assertIn("VideoFile", verdict)

    def test_a_file_with_no_picture_listed_as_video_is_flagged(self):
        self.assertIn("no picture", report.route_verdict(media(video=False), found("video")))


def expect(**over):
    base = {"format": "jpeg", "width": 1600, "height": 1200, "shown_width": 1200, "shown_height": 1600, "orientation": 6,
            "frames": 1, "alpha": False, "motion_video": False}
    base.update(over)
    return base


def photo_row(viewer="1200x1600", platform="1200x1600", screen="1200x1600 jpeg, 9 bytes"):
    return {"photo": {"viewer": viewer, "platform": platform, "screen": screen, "special": 0}}


class PhotoVerdictTest(unittest.TestCase):
    def test_an_exif_rotated_photo_shown_the_right_way_up_is_fine(self):
        self.assertEqual("✅ shown", report.photo_verdict(expect(), photo_row()))

    def test_a_viewer_that_ignores_the_orientation_is_caught(self):
        verdict = report.photo_verdict(expect(), photo_row(viewer="1600x1200"))
        self.assertIn("viewer 1600x1200, expected the shape of 1200x1600", verdict)

    def test_a_viewer_that_scales_the_photo_down_is_still_right_way_up(self):
        self.assertEqual("✅ shown", report.photo_verdict(expect(), photo_row(viewer="1080x1440")))

    def test_a_viewer_with_nothing_to_show_is_caught(self):
        self.assertIn("viewer shows nothing", report.photo_verdict(expect(), photo_row(viewer="NOTHING: IOException x")))

    def test_an_animation_is_shown_as_one_frame_and_says_so(self):
        verdict = report.photo_verdict(expect(frames=12, orientation=1, shown_width=1600, shown_height=1200, width=480),
                                       photo_row(viewer="1600x1200 BitmapImage", platform="480x320 animated"))
        self.assertIn("Coil gave a BitmapImage, not an animation", verdict)
        self.assertNotIn("the platform decodes it still too", verdict)

    def test_an_animation_the_platform_decodes_still_is_caught_too(self):
        verdict = report.photo_verdict(expect(frames=12, orientation=1, shown_width=1600, shown_height=1200, width=480),
                                       photo_row(viewer="1600x1200", platform="480x320"))
        self.assertIn("the platform decodes it still too", verdict)

    def test_a_motion_photo_is_a_still_without_its_video(self):
        verdict = report.photo_verdict(expect(motion_video=True, orientation=1, shown_width=1600, shown_height=1200),
                                       photo_row(viewer="1600x1200"))
        self.assertIn("the embedded video is not offered", verdict)

    def test_nothing_for_a_screen_is_caught(self):
        self.assertIn("nothing for a screen", report.photo_verdict(expect(), photo_row(screen="NO picture for a screen")))

    def test_an_unlisted_photo_is_invisible(self):
        self.assertIn("not listed", report.photo_verdict(expect(), None))


class ReplaceBlockTest(unittest.TestCase):
    def test_only_the_named_block_is_rewritten(self):
        text = "a\n<!-- BEGIN one -->\nold\n<!-- END one -->\nb\n<!-- BEGIN two -->\nkeep\n<!-- END two -->\n"
        out = render_results.replace_block(text, "one", ["new 1", "new 2"])
        self.assertIn("new 1\nnew 2\n<!-- END one -->", out)
        self.assertIn("keep", out)
        self.assertNotIn("old", out)

    def test_a_missing_block_stops_the_run(self):
        with self.assertRaises(SystemExit):
            render_results.replace_block("nothing here", "one", [])


def brain_row(file_id, screen, outcome="picture", route="at an address", detail=""):
    return {"id": file_id, "route": route, "screen": screen, "outcome": outcome, "detail": detail}


class BrainBlockTest(unittest.TestCase):
    corpus = {"files": [{"id": "v1", "expect": {"video": {"codec": "h264", "width": 1, "height": 1}, "audio": [], "subtitles": []}}]}
    screens = list(render_results.SHORT)

    def test_a_result_from_before_the_hls_columns_still_renders_its_five_columns(self):
        rows = [brain_row("v1", s, "sound only") for s in self.screens[:5]]
        text = "\n".join(render_results.brain_block(self.corpus, rows))
        self.assertIn("| LG | Ultra | generic | Kodi | PC |", text)
        self.assertNotIn("LG/HLS", text)
        self.assertIn("all five", text)

    def test_the_nearby_tv_columns_appear_when_the_result_has_them(self):
        rows = [brain_row("v1", s, "sound only") for s in self.screens]
        rows[5] = brain_row("v1", self.screens[5])
        text = "\n".join(render_results.brain_block(self.corpus, rows))
        self.assertIn("| LG | Ultra | generic | Kodi | PC | LG/HLS | TV/HLS |", text)
        self.assertIn("| `v1` |", text)
        self.assertNotIn("all seven", text)

    def test_a_file_every_screen_refuses_the_same_way_is_one_cell(self):
        rows = [brain_row("v1", s, "sound only (refused)", detail="x") for s in self.screens]
        self.assertIn("all seven", "\n".join(render_results.brain_block(self.corpus, rows)))


if __name__ == "__main__":
    unittest.main()
