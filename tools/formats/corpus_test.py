#!/usr/bin/env python3
import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

import corpus  # noqa: E402
import make_pgs  # noqa: E402

WEBM_VIDEO = {"vp8", "vp9", "av1"}
WEBM_AUDIO = {"opus", "vorbis"}


class TableTest(unittest.TestCase):
    def setUp(self):
        self.specs = corpus.specs()

    def test_ids_and_file_names_are_unique(self):
        self.assertEqual(len(self.specs), len({s.id for s in self.specs}))
        self.assertEqual(len(self.specs), len({s.file for s in self.specs}))

    def test_the_committed_manifest_is_what_the_table_says(self):
        committed = json.loads(corpus.MANIFEST.read_text())
        self.assertEqual(corpus.manifest(), committed, "run tools/formats/make-corpus.sh --manifest-only")

    def test_every_recipe_names_things_that_exist(self):
        for spec in self.specs:
            self.assertIn(spec.container, corpus.CONTAINERS, spec.id)
            if spec.video:
                self.assertIn(spec.video, corpus.VIDEOS, spec.id)
            for entry in spec.audio:
                self.assertIn(entry["key"], corpus.AUDIOS, spec.id)
            kind = "mp4" if corpus.CONTAINERS[spec.container]["kind"] == "mp4" else "mkv"
            for entry in spec.subs:
                self.assertIn(kind, corpus.SUBTITLES[entry["kind"]]["codec_for"], "%s: %s in %s" % (spec.id, entry["kind"], kind))

    def test_webm_files_hold_only_what_webm_can(self):
        for spec in self.specs:
            if spec.container != "webm":
                continue
            self.assertIn(corpus.VIDEOS[spec.video]["codec"], WEBM_VIDEO, spec.id)
            for entry in spec.audio:
                self.assertIn(corpus.AUDIOS[entry["key"]]["codec"], WEBM_AUDIO, spec.id)

    def test_every_recipe_builds_a_command_with_no_blank_arguments(self):
        with tempfile.TemporaryDirectory() as folder:
            work = pathlib.Path(folder)
            for spec in self.specs:
                command = corpus.command_for(spec, work, work / spec.file)
                self.assertTrue(all(isinstance(a, str) and a for a in command), spec.id)
                self.assertEqual("ffmpeg", command[0])

    def test_the_awkward_cases_the_brief_names_are_in_the_table(self):
        ids = {s.id for s in self.specs}
        for wanted in ("odd-mkv-tracks-after-cluster1", "odd-mkv-tracks-end", "odd-mkv-no-cues", "odd-mp4-moov-end",
                       "r-23976", "r-50", "r-60", "r-vfr", "s-pgs-mkv", "a-truehd-51-mkv", "a-dts-51-mkv",
                       "a-eac3-51-mkv", "a-ac3-51-mkv", "v-hevc-main10-4k-mkv", "v-vp9-p2-1080-webm",
                       "v-vp9-p0-1080-webm", "v-av1-1080-mp4", "v-mpeg4asp-720-mkv", "v-hevc-main10-1080-mkv",
                       "m-aac-eng-cym"):
            self.assertIn(wanted, ids)

    def test_every_container_the_brief_names_is_covered(self):
        containers = {s.container for s in self.specs}
        self.assertTrue({"mkv", "mp4", "webm", "avi", "ts", "mov"} <= containers)

    def test_every_audio_codec_the_brief_names_is_covered(self):
        codecs = {corpus.AUDIOS[e["key"]]["codec"] for s in self.specs for e in s.audio}
        self.assertTrue({"aac", "ac3", "eac3", "dts", "truehd", "opus", "vorbis", "mp3", "flac", "pcm_s16le"} <= codecs)

    def test_the_default_pi_run_is_a_manageable_size(self):
        core = [s for s in self.specs if "core" in s.tags]
        self.assertTrue(15 <= len(core) <= 40, len(core))

    def test_the_awkward_layouts_say_what_they_must_be(self):
        by_id = {s.id: s for s in self.specs}
        self.assertTrue(by_id["odd-mkv-tracks-after-cluster1"].layout["tracks_after_first_cluster"])
        self.assertTrue(by_id["odd-mkv-tracks-end"].layout["tracks_after_last_cluster"])
        self.assertFalse(by_id["odd-mkv-no-cues"].layout["has_cues"])

    def test_the_sound_has_a_beep_and_a_pitch_per_language(self):
        english, welsh = corpus.tone("eng", 1.0), corpus.tone("cym", 1.0)
        self.assertNotEqual(english, welsh)
        self.assertIn("mod(t,1)", english)


class PgsTest(unittest.TestCase):
    def segments(self, data):
        out, at = [], 0
        while at < len(data):
            self.assertEqual(b"PG", data[at:at + 2])
            size = int.from_bytes(data[at + 11:at + 13], "big")
            out.append((data[at + 10], size, int.from_bytes(data[at + 2:at + 6], "big")))
            at += 13 + size
        self.assertEqual(len(data), at)
        return out

    def test_the_stream_is_made_of_whole_display_sets_each_ending_in_an_end_segment(self):
        kinds = [k for k, _, _ in self.segments(make_pgs.sup())]
        self.assertEqual(make_pgs.END, kinds[-1])
        self.assertEqual(1 + 2 * len(make_pgs.CUES), kinds.count(make_pgs.END))
        self.assertEqual(len(make_pgs.CUES), kinds.count(make_pgs.ODS))

    def test_the_first_display_set_is_at_time_zero_so_a_muxer_does_not_shift_the_cues(self):
        self.assertEqual(0, self.segments(make_pgs.sup())[0][2])

    def test_cues_are_at_their_times_in_90khz_ticks(self):
        times = {t for k, _, t in self.segments(make_pgs.sup()) if k == make_pgs.ODS}
        self.assertEqual({int(start * 90_000) for start, _ in make_pgs.CUES}, times)


if __name__ == "__main__":
    unittest.main()
