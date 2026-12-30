#!/usr/bin/env python3
import importlib.util
import itertools
import pathlib
import tempfile
import unittest
from unittest import mock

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


class SentAgainForAChoiceTest(unittest.TestCase):
    def test_only_what_a_choice_sent_again_is_counted(self):
        sent = f"{HEAD}dewidebug an-item: sent again, because the boost is AUTO [WhatChanged(boost=true)]\n"
        waits = f"{HEAD}dewidebug an-item: the new choice is not sent now: nothing to do [left=9000ms]\n"
        self.assertEqual(0, driver.times_sent_again(gave("an-item") + waits))
        self.assertEqual(2, driver.times_sent_again(sent + waits + sent))


class GivenAgainTest(unittest.TestCase):
    def test_a_film_counts_once_it_was_sent_and_not_when_it_was_refused(self):
        sent = "12-30 08:32:09.855  1  2 I dewidebug: [cast-target] A TV: DLNA load sent as video/mp4 object.item.videoItem\n"
        refused = "12-30 08:32:09.855  1  2 I dewidebug: [cast-target] A TV: load of \"Film\" was refused: no answer\n"
        self.assertEqual(0, driver.times_given(refused))
        self.assertEqual(2, driver.times_given(sent + refused + sent))


class ABoostThatIsHeardSoonTest(unittest.TestCase):
    """The whole journey, on a receiver that gets louder after 7 s of the film: soon enough, whatever the reason is."""
    SENT = f"{HEAD}dewidebug a-film: sent again, because the boost is AUTO [WhatChanged(boost=true)]\n"

    def boosted(self, before, after):
        with tempfile.TemporaryDirectory() as out, mock.patch.object(driver, "shell", return_value=""):
            bench = mock.MagicMock(out=pathlib.Path(out))
            bench.receiver.name = "the receiver"
            bench.loudness.side_effect = itertools.chain([-86.5], itertools.repeat(-56.7))
            bench.film_second.side_effect = [21, 28]
            bench.film_runs.return_value = 28
            bench.totum_wrote.side_effect = [before, after]
            driver.Bench.a_boost_is_heard_in_the_same_film(bench)

    def test_it_is_right_when_totum_sent_the_film_again(self):
        self.boosted("", self.SENT)
        self.boosted(self.SENT, self.SENT * 2)

    def test_it_is_red_when_totum_did_not(self):
        for before, after in (("", gave("a-film")), (self.SENT, self.SENT), (self.SENT * 2, self.SENT)):
            with self.subTest(before=before, after=after):
                with self.assertRaisesRegex(driver.Red, "but Totum did not send it again"):
                    self.boosted(before, after)


class HowLoudItIsTest(unittest.TestCase):
    OLD = "  Signal power history:\n 12-29 10:00:01.000: [  -12.0  -11.5  sum(-11.7)]\n  Standby: no\n"
    NOW = ("  Signal power history:\n 12-29 10:00:05.000: [  -44.1  -43.9\n                       -44.0  sum(-44.0)]\n"
           "  Local log:\n 12-29 10:00:09.000 a line with -1.0 in it\n")

    def test_the_newest_of_several_is_taken_without_times_and_sums(self):
        self.assertEqual(-44.0, driver.loudness_in(self.OLD + self.NOW))
        self.assertEqual(-44.0, driver.loudness_in(self.NOW + self.OLD))

    def test_only_the_last_ones_count(self):
        many = " ".join(["-10.0"] + ["-50.0"] * driver.LOOKS_BACK)
        self.assertEqual(-50.0, driver.loudness_in(f"Signal power history:\n 12-29 10:00:05.000: [ {many} ]\n"))

    def test_the_click_of_a_tap_is_not_the_film(self):
        after_a_tap = " ".join(["-86.5"] * 12 + ["-50.3", "-50.3", "-83.7"] + ["-86.5"] * 5)
        self.assertEqual(-86.5, driver.loudness_in(f"Signal power history:\n 12-29 10:00:05.000: [ {after_a_tap} ]\n"))

    def test_nothing_noted_is_nothing_known(self):
        self.assertIsNone(driver.loudness_in("Output thread 0x7f, name AudioOut_D\n"))
        self.assertIsNone(driver.loudness_in("Signal power history:\n  Standby: no -3.0 dB of it\n"))


class ThePhone:
    """A phone whose second screen lets the first `lost` swipes through. Time passes only when somebody waits."""

    def __init__(self, lost, start=(0, 0, 640, 360)):
        self.lost, self.window, self.now = lost, start, 100.0
        self.swipes, self.shut = [], 0

    def monotonic(self):
        return self.now

    def sleep(self, seconds):
        self.now += seconds

    def shell(self, command):
        if command == "dumpsys window windows":
            left, top, right, bottom = self.window
            return f"Window{{1a2b u0 Overlay #1: 1280x720}}:\n    Frames: frame=[{left},{top}][{right},{bottom}] last"
        if command == "cmd statusbar collapse":
            self.shut += 1
            return ""
        x, y, to_x, to_y, took = map(int, command.removeprefix("input -d 0 swipe ").split())
        self.swipes.append((self.now, x, y))
        self.now += took / 1000
        if len(self.swipes) > self.lost:
            left, top, right, bottom = self.window
            self.window = (left + to_x - x, top + to_y - y, right + to_x - x, bottom + to_y - y)
        return ""


class TheSecondScreenLeavesTheHeaderTest(unittest.TestCase):
    def moved_on(self, phone):
        bench = driver.Bench.__new__(driver.Bench)
        bench.notes = []
        with mock.patch.object(driver, "shell", phone.shell), \
                mock.patch.object(driver.time, "monotonic", phone.monotonic), \
                mock.patch.object(driver.time, "sleep", phone.sleep):
            bench.out_of_the_header()
        return bench.notes[-1]

    def test_one_swipe_is_enough_when_it_is_taken(self):
        phone = ThePhone(lost=0)
        self.assertIn("(0, 0, 640, 360) to (200, 700, 840, 1060); swipes: 1", self.moved_on(phone))
        self.assertEqual((1, 0), (len(phone.swipes), phone.shut))

    def test_a_lost_swipe_is_made_again_after_a_pause_and_what_it_opened_is_shut(self):
        phone = ThePhone(lost=2)
        self.assertIn("swipes: 3", self.moved_on(phone))
        times = [when for when, _, _ in phone.swipes]
        self.assertTrue(all(later - sooner >= driver.SWIPE_AGAIN_S for sooner, later in zip(times, times[1:])), times)
        self.assertEqual(1, phone.shut)

    def test_a_swipe_starts_where_the_window_lies_by_then(self):
        phone = ThePhone(lost=1)
        taken = phone.shell

        def shifts(command):
            answer = taken(command)
            if command.startswith("input") and len(phone.swipes) == 1:
                phone.window = (100, 200, 740, 560)
            return answer
        phone.shell = shifts
        self.moved_on(phone)
        self.assertEqual([(320, 180), (420, 380)], [(x, y) for _, x, y in phone.swipes])

    def test_a_window_that_never_moves_is_told_of_in_the_same_time_as_before(self):
        phone = ThePhone(lost=1000)
        with self.assertRaisesRegex(driver.Red, r"at \(0, 0, 640, 360\), after \d+ swipes \(waited 20 s\)"):
            self.moved_on(phone)
        self.assertLess(phone.now - 100, 22)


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
