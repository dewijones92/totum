#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)


class MeteredReadsGoThroughNetworkHealthTest(unittest.TestCase):

    def test_a_method_reference_to_the_status_is_caught(self):
        source = "val a = 1\nMobileDataMeter(metered = networkStatus::isMetered)\n"
        self.assertEqual([2], preflight.direct_metered_reads(source))

    def test_a_direct_call_is_caught(self):
        source = "val m = networkStatus.isMetered()\n"
        self.assertEqual([1], preflight.direct_metered_reads(source))

    def test_the_whole_look_is_not_a_way_round_it(self):
        source = "val m = networkStatus.look().metered\nval s = networkStatus.signal().metered\n"
        self.assertEqual([1, 2], preflight.direct_metered_reads(source))

    def test_the_health_seam_passes(self):
        source = "ReadyAhead({ networkHealth.now().metered }, x)\n"
        self.assertEqual([], preflight.direct_metered_reads(source))

    def test_the_status_may_still_feed_the_seam_itself(self):
        source = "JudgedNetworkHealth(NetworkConnectivity(networkStatus), networkStatus::look, scope = s)\n"
        self.assertEqual([], preflight.direct_metered_reads(source))

    def test_a_mention_in_a_comment_is_not_a_read(self):
        source = "// was networkStatus::isMetered before ADR 227\n"
        self.assertEqual([], preflight.direct_metered_reads(source))

    def test_the_real_container_has_none(self):
        self.assertEqual([], preflight.direct_metered_reads(preflight.APP_CONTAINER.read_text()))


if __name__ == "__main__":
    unittest.main()
