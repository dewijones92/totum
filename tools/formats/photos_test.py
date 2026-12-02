#!/usr/bin/env python3
import pathlib
import struct
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

import make_heif  # noqa: E402
import photos  # noqa: E402

VPS_UNIT = bytes([32 << 1, 1]) + b"vps"
SPS_RBSP = bytes([0x01, 0x01, 0x60, 0x00, 0x00, 0x00, 0x90, 0x00, 0x00, 0x00, 0x00, 0x00, 0x5A, 0xA0])
SPS_UNIT = bytes([33 << 1, 1]) + SPS_RBSP
PPS_UNIT = bytes([34 << 1, 1]) + b"pps"
IDR_UNIT = bytes([19 << 1, 1]) + b"slice-bytes"


def annex_b(*units):
    return b"".join(b"\x00\x00\x00\x01" + unit for unit in units)


def boxes(data, start=0, end=None):
    end = len(data) if end is None else end
    at = start
    while at < end:
        size, kind = struct.unpack(">I4s", data[at:at + 8])
        yield kind.decode(), at, size
        at += size


class TableTest(unittest.TestCase):
    def setUp(self):
        self.table = photos.photos()

    def test_ids_and_files_are_unique(self):
        self.assertEqual(len(self.table), len({p.id for p in self.table}))
        self.assertEqual(len(self.table), len({p.file for p in self.table}))

    def test_every_format_the_request_names_is_in_the_table(self):
        kinds = {(p.kind, p.frames > 1) for p in self.table}
        for wanted in (("jpeg", False), ("png", False), ("webp", False), ("webp", True), ("gif", True), ("avif", False),
                       ("heic", False), ("motion", False)):
            self.assertIn(wanted, kinds)

    def test_exif_orientations_that_turn_a_picture_swap_its_shown_size(self):
        by_id = {p.id: p for p in self.table}
        self.assertEqual((1200, 1600), by_id["p-jpeg-exif6"].shown)
        self.assertEqual((1200, 1600), by_id["p-jpeg-exif8"].shown)
        self.assertEqual((1600, 1200), by_id["p-jpeg-exif3"].shown)
        self.assertEqual((1600, 1200), by_id["p-jpeg"].shown)

    def test_the_manifest_carries_what_each_photo_must_be(self):
        entry = {e["id"]: e for e in photos.manifest()}["p-jpeg-exif6"]
        self.assertEqual(6, entry["expect"]["orientation"])
        self.assertEqual(1200, entry["expect"]["shown_width"])
        self.assertTrue({e["id"]: e for e in photos.manifest()}["p-motion"]["expect"]["motion_video"])


class HeifTest(unittest.TestCase):
    def setUp(self):
        self.data = make_heif.heif(annex_b(VPS_UNIT, SPS_UNIT, PPS_UNIT, IDR_UNIT), 1600, 1200)

    def test_the_file_starts_with_a_heic_brand_and_ends_with_the_slices(self):
        self.assertEqual(b"ftyp", self.data[4:8])
        self.assertEqual(b"heic", self.data[8:12])
        kinds = [kind for kind, _, _ in boxes(self.data)]
        self.assertEqual(["ftyp", "meta", "mdat"], kinds)

    def test_the_item_location_points_at_the_first_slice(self):
        top = {kind: (at, size) for kind, at, size in boxes(self.data)}
        meta_at, meta_size = top["meta"]
        inner = {kind: (at, size) for kind, at, size in boxes(self.data, meta_at + 12, meta_at + meta_size)}
        iloc_at, _ = inner["iloc"]
        offset, length = struct.unpack(">II", self.data[iloc_at + 22:iloc_at + 30])
        mdat_at, mdat_size = top["mdat"]
        self.assertEqual(mdat_at + 8, offset)
        self.assertEqual(mdat_size - 8, length)
        self.assertEqual(len(IDR_UNIT), struct.unpack(">I", self.data[offset:offset + 4])[0])
        self.assertEqual(IDR_UNIT, self.data[offset + 4:offset + 4 + len(IDR_UNIT)])

    def test_the_size_property_and_the_decoder_configuration_are_there(self):
        self.assertIn(b"ispe" + struct.pack(">I", 0) + struct.pack(">II", 1600, 1200), self.data)
        config = self.data[self.data.index(b"hvcC") + 4:]
        self.assertEqual(1, config[0])
        self.assertEqual(0x01, config[1])
        self.assertEqual(bytes([0x60, 0, 0, 0]), config[2:6])
        self.assertEqual(bytes([0x90, 0, 0, 0, 0, 0]), config[6:12])
        self.assertEqual(0x5A, config[12])

    def test_emulation_prevention_bytes_are_removed_before_the_profile_is_read(self):
        self.assertEqual(b"\x00\x00\x01", make_heif.unescape(b"\x00\x00\x03\x01"))
        self.assertEqual(b"\x00\x00\x00", make_heif.unescape(b"\x00\x00\x03\x00"))
        self.assertEqual(b"\x03\x00\x00", make_heif.unescape(b"\x03\x00\x00"))

    def test_a_stream_with_no_slices_is_refused(self):
        with self.assertRaises(ValueError):
            make_heif.heif(annex_b(VPS_UNIT, SPS_UNIT, PPS_UNIT), 16, 16)


class MotionTest(unittest.TestCase):
    def test_the_xmp_names_the_video_length_and_the_motion_photo_flag(self):
        segment = photos.xmp(123456)
        self.assertTrue(segment.startswith(b"http://ns.adobe.com/xap/1.0/\x00"))
        self.assertIn(b'GCamera:MotionPhoto="1"', segment)
        self.assertIn(b'Item:Length="123456"', segment)
        self.assertIn(b'Item:Mime="video/mp4"', segment)


if __name__ == "__main__":
    unittest.main()
