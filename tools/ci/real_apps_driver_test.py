#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("driver", ROOT / "tools/ci/real-apps/driver.py")
driver = importlib.util.module_from_spec(spec)
spec.loader.exec_module(driver)

HEAD = "12-28 10:00:00.000  6857  7197 I dewidebug: [cast] "
CHOICE = HEAD + "dewidebug address choice for port 8765: http://10.0.2.15:8765 because there is no relay to use\n"


def gave(item, address="10.0.2.16"):
    return f"{HEAD}dewidebug {item} -> http://{address}:8765/c/0a1b/original.m4a: the original, audio/mp4, 9 bytes\n"


def asked(item, how="GET #1"):
    return f"{HEAD}dewidebug {item}: 10.0.2.16 {how} of the original, range=null\n"


class WhereTheReceiverReachedThePhoneTest(unittest.TestCase):
    ONE, TWO = "phone:audio:1.L21hZGUvdXA", "phone:audio:2.L21hZGUvdXA"

    def test_one_short_request_is_enough(self):
        self.assertEqual("10.0.2.16", driver.asked_for_at(CHOICE + gave(self.ONE) + asked(self.ONE)))
        self.assertEqual("10.0.2.16", driver.asked_for_at(gave(self.ONE) + asked(self.ONE, "HEAD #12")))

    def test_a_receiver_that_never_asks_is_told_of(self):
        self.assertIsNone(driver.asked_for_at(CHOICE + gave(self.ONE)))
        self.assertIsNone(driver.asked_for_at(""))

    def test_only_what_was_given_last_counts(self):
        first = gave(self.ONE) + asked(self.ONE)
        self.assertIsNone(driver.asked_for_at(first + gave(self.TWO)))
        self.assertIsNone(driver.asked_for_at(first + gave(self.TWO) + asked(self.ONE, "GET #2")))
        self.assertIsNone(driver.asked_for_at(first + gave(self.ONE)))

    def test_the_address_is_the_one_that_was_given(self):
        self.assertEqual("10.0.2.15", driver.asked_for_at(gave(self.ONE, "10.0.2.15") + asked(self.ONE)))

    def test_a_refused_original_and_then_a_converted_stream(self):
        fetching = f"{HEAD}{self.ONE}: the TV (10.0.2.16) is fetching from the phone\n"
        refused = gave(self.ONE) + fetching + asked(self.ONE)
        stream = (f"{HEAD}{self.ONE} -> http://10.0.2.16:8765/c/2c3d/hls.m3u8 (video=none, picture because it has none, "
                  "audio=processed from disk, listening=true, silences kept)\n")
        self.assertIsNone(driver.asked_for_at(refused + stream))
        self.assertEqual("10.0.2.16", driver.asked_for_at(
            refused + stream + fetching + f"{HEAD}10.0.2.16 GET hls.m3u8 in 12ms\n"))


class WhatARedJourneySaysOfTheDecoderTest(unittest.TestCase):
    MARK = "round 1 of a film plays begins"
    BEGAN = f"12-28 10:00:00.000  6000  6000 I totum-bench: {MARK}\n"
    CRASH = '12-28 10:00:07.000  5005  5100 E CCodec  : Codec2 component "c2.goldfish.h264.decoder" died.\n'

    def test_a_crash_during_the_journey_is_named(self):
        self.assertIn("decoder crashed during", driver.crash_in(self.BEGAN + self.CRASH, self.MARK))

    def test_a_crash_before_the_journey_is_not(self):
        self.assertEqual("", driver.crash_in(self.CRASH + self.BEGAN, self.MARK))

    def test_a_log_without_the_beginning_says_unknown(self):
        self.assertIn("unknown", driver.crash_in(self.CRASH, self.MARK))
        self.assertIn("unknown", driver.crash_in("", self.MARK))


if __name__ == "__main__":
    unittest.main()
