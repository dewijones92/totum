#!/usr/bin/env python3
import os
import sys
import tempfile
import unittest
import urllib.error
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import media  # noqa: E402
import player_soak  # noqa: E402


def event(at_s, message, tag="playback"):
    return f"12-24 10:{int(at_s // 60):02d}:{at_s % 60:06.3f}", tag, message


class HealthTest(unittest.TestCase):
    def test_the_wait_before_the_first_sound_and_a_seeks_own_wait_are_not_stalls(self):
        events = [event(1, "buffering at 0ms"), event(2, "ready after 1000ms at 0ms"), event(2, "playing at 0ms"),
                  event(9, "seek 7000ms -> 60000ms"), event(9.1, "buffering at 60000ms"),
                  event(9.6, "ready after 500ms at 60000ms")]
        self.assertEqual({"stalls": 0, "stallMs": 0, "underruns": 0, "droppedFrames": 0}, player_soak.health_of(events))

    def test_buffering_in_the_middle_is_a_stall_and_its_length_is_kept(self):
        events = [event(1, "playing at 0ms"), event(20, "buffering at 19000ms"), event(23, "ready after 3000ms at 19000ms"),
                  event(30, "audio underrun #4 at 1ms: the output ran dry"), event(31, "audio underrun #5 at 1ms: x"),
                  event(40, "video frames in the last 10s: rendered=290 droppedLate=3 droppedToKeyframe=2 skipped=0")]
        self.assertEqual({"stalls": 1, "stallMs": 3000, "underruns": 2, "droppedFrames": 5}, player_soak.health_of(events))

    def test_a_stall_that_never_ends_counts_up_to_the_end_of_the_stretch(self):
        events = [event(1, "playing at 0ms"), event(3, "buffering at 2000ms"), event(13, "mark=x", tag="soak")]
        self.assertEqual((1, 10_000), tuple(player_soak.health_of(events)[k] for k in ("stalls", "stallMs")))

    def test_a_stretch_over_midnight_is_measured_like_any_other(self):
        late, early = "12-24 23:59:59.500", "12-25 00:00:02.500"
        self.assertEqual(3000, player_soak.ms_between((late,), (early,)))
        self.assertEqual(-5, player_soak.ms_between(("12-24 10:00:00.005",), ("12-24 10:00:00.000",)))
        events = [(late, "playback", "playing at 0ms"), (late, "playback", "seek 1ms -> 9ms"),
                  (early, "playback", "buffering at 3000ms"), ("12-25 00:00:04.500", "playback", "ready after 2000ms at 3000ms")]
        self.assertEqual((1, 2000), tuple(player_soak.health_of(events)[k] for k in ("stalls", "stallMs")))


class ScriptedTrail:
    def __init__(self, events):
        self.events = events

    def since(self, start):
        return self.events[start:]


class ScriptedPhone(player_soak.Phone):
    """Answers the player's state from a list, the last one for ever."""

    def __init__(self, states, events=()):
        super().__init__(ScriptedTrail(list(events)), None, "test")
        self.states = list(states)

    def set(self, **extras):
        at, playing = self.states.pop(0) if len(self.states) > 1 else self.states[0]
        return {"event": None, "item": "x", "at": at, "playing": playing, "ended": False}

    def play(self, *args):
        return "x-test", 0

    def started(self, start, timeout_s=30):
        return self.trail.events[0], self.trail.events[1]


class StoppedTest(unittest.TestCase):
    def test_an_item_that_moves_on_has_not_stopped(self):
        self.assertEqual(0, ScriptedPhone([(2000, True), (2600, True)]).stopped(patience_s=0))

    def test_a_moment_of_buffering_is_given_time(self):
        self.assertEqual(0, ScriptedPhone([(2000, False), (2000, False), (2600, True)]).stopped(patience_s=5))

    def test_a_frozen_item_and_a_player_that_gave_up_have_stopped(self):
        self.assertEqual(1, ScriptedPhone([(2000, True)]).stopped(patience_s=0))
        self.assertEqual(1, ScriptedPhone([(2000, False)]).stopped(patience_s=0))

    def test_a_build_that_dies_after_its_first_sound_is_worse(self):
        begun = [event(1, "play x-test", tag="soak"), event(2, "playing at 0ms")]
        dead = ScriptedPhone([(2000, False)], begun)
        dead.stopped = lambda: player_soak.Phone.stopped(dead, patience_s=0)
        result, _ = player_soak.start_of(dead, "vp9", "picture.webm", hold_s=0)
        self.assertEqual((0, 1), (result["failed"], result["stoppedPlaying"]))
        self.assertEqual("worse", player_soak.judge("stoppedPlaying", [0] * 4, [result["stoppedPlaying"]] * 4))


class JudgeTest(unittest.TestCase):
    def test_a_slow_runner_is_not_a_regression(self):
        self.assertEqual("", player_soak.judge("startMs", [900, 1000, 1100], [1000, 1150, 1200]))

    def test_the_middle_alone_being_slower_asks_for_a_look(self):
        self.assertEqual("look", player_soak.judge("startMs", [900, 1000, 2600], [2000, 2500, 2700]))

    def test_every_pass_slower_is_worse(self):
        self.assertEqual("worse", player_soak.judge("wallMs", [21000, 21100, 21200], [29000, 29100, 29200]))

    def test_a_number_that_never_came_is_worse(self):
        self.assertEqual("worse", player_soak.judge("recoverMs", [1000, 1200, 1100], [None, None, None]))

    def test_one_failure_asks_for_a_look_and_two_of_three_are_worse(self):
        self.assertEqual("look", player_soak.judge("failed", [0, 0, 0], [0, 1, 0]))
        self.assertEqual("worse", player_soak.judge("failed", [0, 0, 0], [1, 1, 0]))

    def test_one_more_crash_is_worse(self):
        self.assertEqual("worse", player_soak.judge("crashes", [0, 0, 0, 0], [0, 1, 0, 0]))

    def test_moving_while_paused_and_losing_one_seek_are_worse(self):
        for metric in ("movedWhilePaused", "seeksLost"):
            self.assertEqual("worse", player_soak.judge(metric, [0, 0, 0, 0], [1, 1, 1, 1]), metric)

    def test_too_few_passes_never_say_worse(self):
        self.assertEqual("look", player_soak.judge("pictureMs", [480], [1300]))

    def test_better_is_never_marked(self):
        self.assertEqual("", player_soak.judge("stalls", [4, 5, 6], [0, 0, 0]))


class NetworkTest(unittest.TestCase):
    def dump(self, default):
        return (f"Active default network: {default}\n"
                "  NetworkAgentInfo{network{100}  handle{1} nc{[ Transports: CELLULAR Capabilities: INTERNET ]}}\n"
                "  NetworkAgentInfo{network{101}  handle{2} nc{[ Transports: WIFI Capabilities: NOT_METERED&INTERNET ]}}\n")

    def test_only_an_unmetered_wifi_that_android_uses_will_do(self):
        self.assertTrue(player_soak.on_wifi(self.dump(101)))
        self.assertFalse(player_soak.on_wifi(self.dump(100)))
        self.assertFalse(player_soak.on_wifi(self.dump("none")))


class InternetTest(unittest.TestCase):
    def test_only_a_name_with_no_address_counts_as_out_of_reach(self):
        self.assertTrue(player_soak.has_no_address("ping: unknown host www.youtube.com"))
        self.assertFalse(player_soak.has_no_address("PING www.youtube.com (192.0.2.7) 56(84) bytes of data.\n1 packets transmitted, 0 received"))
        self.assertFalse(player_soak.has_no_address(""))


class QueuedIdTest(unittest.TestCase):
    def test_the_id_matches_kotlins_hash(self):
        self.assertEqual(99162322, player_soak.java_hash("hello"))
        self.assertEqual(-2147483648, player_soak.java_hash("polygenelubricants"))


class ServerTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.body = bytes(range(256)) * 400
        with open(os.path.join(folder.name, "a.mp3"), "wb") as out:
            out.write(self.body)
        self.server = media.Server(folder.name)
        self.addCleanup(self.server.shutdown)

    def get(self, name="a.mp3", span=None):
        address = self.server.url(name).replace("10.0.2.2", "127.0.0.1")
        return urllib.request.urlopen(urllib.request.Request(address, headers={"Range": span} if span else {}), timeout=10)

    def test_a_range_gives_those_bytes_and_says_the_whole_length(self):
        with self.get(span="bytes=100-199") as reply:
            self.assertEqual((206, self.body[100:200]), (reply.status, reply.read()))
            self.assertEqual(f"bytes 100-199/{len(self.body)}", reply.headers["Content-Range"])

    def test_a_range_past_the_end_is_refused(self):
        with self.assertRaises(urllib.error.HTTPError) as refused:
            self.get(span=f"bytes={len(self.body)}-")
        self.assertEqual(416, refused.exception.code)

    def test_a_link_that_is_down_answers_nothing(self):
        self.server.link.up = False
        with self.assertRaises(OSError):
            self.get()

    def test_a_slow_link_takes_the_time_the_bytes_need(self):
        now, waits = [0.0], []

        def sleep(seconds):
            waits.append(seconds)
            now[0] += seconds

        link = media.Link(clock=lambda: now[0], sleep=sleep)
        link.rate(80)
        for _ in range(5):
            self.assertTrue(link.carry(10_000))
        self.assertAlmostEqual(5.0, sum(waits))


if __name__ == "__main__":
    unittest.main()
