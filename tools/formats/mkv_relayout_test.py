#!/usr/bin/env python3
import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

import ebml  # noqa: E402
import mkv_relayout  # noqa: E402

TIMECODE_SCALE = 0x2AD7B1
CLUSTER_TIMECODE = 0xE7
SIMPLE_BLOCK = 0xA3
TRACK_ENTRY = 0xAE
TRACK_NUMBER = 0xD7
CUE_TRACK = 0xF7
SEEK_WIDTH = 2


def synthetic_mkv(clusters: int = 3, void_size: int = 60) -> bytes:
    """Segment: SeekHead, Void, Info, Tracks, Cluster x N, Cues, laid out as ffmpeg writes a file."""
    info = ebml.element(ebml.INFO, ebml.element(TIMECODE_SCALE, b"\x0f\x42\x40"))
    tracks = ebml.element(ebml.TRACKS, ebml.element(TRACK_ENTRY, ebml.element(TRACK_NUMBER, b"\x01")))
    body = [ebml.element(ebml.CLUSTER, ebml.element(CLUSTER_TIMECODE, bytes([i * 2]))
                         + ebml.element(SIMPLE_BLOCK, b"\x81\x00\x00\x80" + bytes([i]) * 300)) for i in range(clusters)]

    def seek_head(positions: dict) -> bytes:
        return ebml.element(ebml.SEEK_HEAD, b"".join(
            ebml.element(ebml.SEEK, ebml.element(ebml.SEEK_ID, ebml.encode_id(target))
                         + ebml.element(ebml.SEEK_POSITION, position.to_bytes(SEEK_WIDTH, "big")))
            for target, position in positions.items()))

    head_size = len(seek_head({ebml.INFO: 0, ebml.TRACKS: 0, ebml.CUES: 0}))
    void = ebml.void(void_size)
    start = head_size + len(void)
    offsets = {ebml.INFO: start, ebml.TRACKS: start + len(info)}
    cluster_at = []
    cursor = start + len(info) + len(tracks)
    for cluster in body:
        cluster_at.append(cursor)
        cursor += len(cluster)
    offsets[ebml.CUES] = cursor
    cues = ebml.element(ebml.CUES, b"".join(
        ebml.element(ebml.CUE_POINT, ebml.element(ebml.CUE_TIME, bytes([i * 2]))
                     + ebml.element(ebml.CUE_TRACK_POSITIONS, ebml.element(CUE_TRACK, b"\x01")
                                    + ebml.element(ebml.CUE_CLUSTER_POSITION, ebml.encode_uint(position))))
        for i, position in enumerate(cluster_at)))
    segment_body = seek_head(offsets) + void + info + tracks + b"".join(body) + cues
    header = ebml.element(ebml.EBML_HEADER, ebml.element(0x4282, b"matroska"))
    return header + ebml.element(ebml.SEGMENT, segment_body, 8)


def cue_positions(data: bytes) -> list:
    segment = ebml.segment_of(data)
    kids = ebml.children(data, segment.data_start, segment.data_end)
    cues = next(k for k in kids if k.id == ebml.CUES)
    found = []
    for point in ebml.children(data, cues.data_start, cues.data_end):
        for positions in ebml.children(data, point.data_start, point.data_end):
            if positions.id != ebml.CUE_TRACK_POSITIONS:
                continue
            for field in ebml.children(data, positions.data_start, positions.data_end):
                if field.id == ebml.CUE_CLUSTER_POSITION:
                    found.append(int.from_bytes(data[field.data_start:field.data_end], "big"))
    return found


def cluster_starts(data: bytes) -> list:
    segment = ebml.segment_of(data)
    return [k.start - segment.data_start for k in ebml.children(data, segment.data_start, segment.data_end)
            if k.id == ebml.CLUSTER]


def cluster_bytes(data: bytes) -> list:
    segment = ebml.segment_of(data)
    return [data[k.start:k.data_end] for k in ebml.children(data, segment.data_start, segment.data_end)
            if k.id == ebml.CLUSTER]


class RelayoutTest(unittest.TestCase):
    def setUp(self):
        self.source = synthetic_mkv()

    def test_the_control_has_its_tracks_first(self):
        report = mkv_relayout.layout_report(self.source)
        self.assertEqual(["SeekHead", "Void", "Info", "Tracks", "Cluster", "Cluster", "Cluster", "Cues"], report["order"])
        self.assertTrue(report["tracks_before_first_cluster"])
        self.assertTrue(report["seek_head_points_at_the_right_elements"])

    def test_tracks_end_puts_the_tracks_after_the_last_cluster_and_before_the_cues(self):
        moved = mkv_relayout.relayout(self.source, "tracks-end")
        report = mkv_relayout.layout_report(moved)
        self.assertEqual(["SeekHead", "Void", "Info", "Void", "Cluster", "Cluster", "Cluster", "Tracks", "Cues"],
                         report["order"])
        self.assertTrue(report["tracks_after_last_cluster"])
        self.assertTrue(report["seek_head_names_tracks"])
        self.assertTrue(report["seek_head_points_at_the_right_elements"])

    def test_tracks_after_cluster1_puts_the_tracks_between_the_first_and_second_cluster(self):
        moved = mkv_relayout.relayout(self.source, "tracks-after-cluster1")
        report = mkv_relayout.layout_report(moved)
        self.assertEqual(["SeekHead", "Void", "Info", "Void", "Cluster", "Tracks", "Cluster", "Cluster", "Cues"],
                         report["order"])
        self.assertTrue(report["tracks_after_first_cluster"])
        self.assertFalse(report["tracks_after_last_cluster"])
        self.assertTrue(report["seek_head_points_at_the_right_elements"])

    def test_every_cue_still_points_at_a_cluster_after_the_clusters_shift(self):
        for mode in mkv_relayout.MODES:
            moved = mkv_relayout.relayout(self.source, mode)
            self.assertEqual(cluster_starts(moved), cue_positions(moved), mode)

    def test_the_clusters_themselves_are_untouched(self):
        for mode in mkv_relayout.MODES:
            self.assertEqual(cluster_bytes(self.source), cluster_bytes(mkv_relayout.relayout(self.source, mode)), mode)

    def test_the_segment_size_covers_exactly_what_follows_it(self):
        for mode in mkv_relayout.MODES:
            moved = mkv_relayout.relayout(self.source, mode)
            segment = ebml.segment_of(moved)
            self.assertEqual(len(moved), segment.data_end, mode)

    def test_the_seek_head_and_void_keep_their_combined_size_so_the_info_does_not_move(self):
        moved = mkv_relayout.relayout(self.source, "tracks-end")
        old_segment = ebml.segment_of(self.source)
        new_segment = ebml.segment_of(moved)
        old_info = next(k for k in ebml.children(self.source, old_segment.data_start, old_segment.data_end)
                        if k.id == ebml.INFO)
        new_info = next(k for k in ebml.children(moved, new_segment.data_start, new_segment.data_end)
                        if k.id == ebml.INFO)
        self.assertEqual(old_info.start - old_segment.data_start, new_info.start - new_segment.data_start)

    def test_a_wider_seek_head_that_does_not_fit_its_void_is_refused(self):
        with self.assertRaises(ValueError):
            mkv_relayout.relayout(synthetic_mkv(void_size=10), "tracks-end")

    def test_an_unknown_mode_is_refused(self):
        with self.assertRaises(ValueError):
            mkv_relayout.relayout(self.source, "tracks-nowhere")

    def test_a_file_without_tracks_is_refused(self):
        with self.assertRaises(ValueError):
            mkv_relayout.relayout(ebml.element(ebml.EBML_HEADER, b"") + ebml.element(ebml.SEGMENT, ebml.void(10)), "tracks-end")


class EbmlTest(unittest.TestCase):
    def test_sizes_round_trip_and_keep_a_requested_width(self):
        for size in (0, 1, 126, 127, 16382, 16383, 2_000_000):
            for width in (0, 4, 8):
                encoded = ebml.encode_size(size, width)
                value, after, got_width = ebml.read_size(encoded, 0)
                self.assertEqual((size, len(encoded)), (value, after))
                self.assertGreaterEqual(got_width, width)

    def test_a_void_is_exactly_the_requested_size(self):
        for total in (2, 3, 9, 128, 129, 16385):
            made = ebml.void(total)
            self.assertEqual(total, len(made))
            self.assertEqual(ebml.VOID, ebml.element_at(made, 0).id)

    def test_all_ones_is_an_unknown_size(self):
        self.assertIsNone(ebml.read_size(b"\x01\xff\xff\xff\xff\xff\xff\xff", 0)[0])


if __name__ == "__main__":
    unittest.main()
