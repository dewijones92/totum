#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)


class ASessionIsAskedOnTheMainThreadTest(unittest.TestCase):

    def test_a_getter_is_found_with_its_function(self):
        source = "class A {\n    fun tell(session: MediaSession) {\n        session.connectedControllers.size\n    }\n}\n"
        self.assertEqual([(3, "tell")], preflight.session_getters(source))

    def test_a_getter_inside_a_block_belongs_to_the_function_around_it(self):
        source = (
            "class A {\n    fun first() = 1\n\n    private fun ask() {\n"
            "        val l = object : L {\n            override fun on() {\n                go()\n            }\n        }\n"
            "        hook = { url ->\n            mediaSession?.player?.currentMediaItem\n        }\n    }\n}\n"
        )
        self.assertEqual([(11, "ask")], preflight.session_getters(source))

    def test_a_getter_in_a_string_template_is_found(self):
        source = 'fun say(session: MediaSession) {\n    log("at ${session.player.currentPosition}ms")\n}\n'
        self.assertEqual([(2, "say")], preflight.session_getters(source))

    def test_the_java_spelling_is_found(self):
        source = "fun say() {\n    mediaSession.getSessionExtras()\n    other.getConnectedControllers()\n}\n"
        self.assertEqual([(2, "say"), (3, "say")], preflight.session_getters(source))

    def test_a_getter_outside_a_braced_function_is_not_given_a_name(self):
        source = "class A {\n    val now get() = session.player\n}\n"
        self.assertEqual([(2, preflight.NO_FUNCTION)], preflight.session_getters(source))

    def test_comments_controllers_and_our_own_sessions_are_not_asked(self):
        source = (
            "fun a() {\n    // session.player\n    /* session.connectedControllers */\n    connected.sessionExtras\n"
            "    nearbySession.player\n    session.phone\n    session.id\n}\n"
        )
        self.assertEqual([], preflight.session_getters(source))

    def test_a_place_not_on_the_list_and_a_listed_one_that_is_gone_both_fail(self):
        problems = preflight.session_getter_problems({"A.kt:a": ["x/A.kt:3"], "B.kt:b": ["x/B.kt:9"]}, {"A.kt:a", "C.kt:c"})
        self.assertEqual(2, len(problems))
        self.assertIn("x/B.kt:9", problems[0])
        self.assertIn("C.kt:c", problems[1])

    def test_the_app_and_the_list_agree(self):
        found = preflight.session_getters_in_the_app()
        self.assertEqual([], preflight.session_getter_problems(found, preflight.SESSION_GETTERS_ON_THE_MAIN_THREAD))


if __name__ == "__main__":
    unittest.main()
