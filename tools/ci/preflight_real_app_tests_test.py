#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

RULE = "@get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)\nval leavesTheAppAsItFound = LeavesTheAppAsItFound()\n"


class RealAppTestsLeaveTheAppAsFoundTest(unittest.TestCase):

    def test_a_test_on_the_real_container_without_the_rule_is_caught(self):
        source = "private val app = context.applicationContext as TotumApplication\n@Test fun a() {}\n"
        self.assertTrue(preflight.reaches_the_real_app_without_the_rule(source))

    def test_a_test_that_launches_the_main_activity_without_the_rule_is_caught(self):
        source = "val activity = ActivityScenarioRule(MainActivity::class.java)\n@Test fun a() {}\n"
        self.assertTrue(preflight.reaches_the_real_app_without_the_rule(source))

    def test_the_rule_makes_it_pass(self):
        source = RULE + "private val app = context.applicationContext as TotumApplication\n@Test fun a() {}\n"
        self.assertFalse(preflight.reaches_the_real_app_without_the_rule(source))

    def test_a_test_on_a_fake_container_is_not_asked_for_it(self):
        source = "val container = FakeAppContainer()\n@Test fun a() {}\n"
        self.assertFalse(preflight.reaches_the_real_app_without_the_rule(source))

    def test_a_helper_with_no_test_is_not_asked_for_it(self):
        source = "TotumApplication.warmEngineAfterLaunch = false\n"
        self.assertFalse(preflight.reaches_the_real_app_without_the_rule(source))

    def test_a_mention_in_a_comment_is_not_a_reach(self):
        source = "// Not createAndroidComposeRule<MainActivity>: it sets its own content\n@Test fun a() {}\n"
        self.assertFalse(preflight.reaches_the_real_app_without_the_rule(source))

    def test_every_exemption_names_a_file_that_exists_and_gives_a_reason(self):
        for path, reason in preflight.REAL_APP_TEST_EXEMPT.items():
            self.assertTrue((ROOT / path).exists(), path)
            self.assertTrue(reason.strip(), path)

    def test_the_tree_has_no_unprotected_test_today(self):
        unprotected = [
            str(path.relative_to(ROOT))
            for path in (ROOT / preflight.APP_ANDROID_TESTS).rglob("*.kt")
            if str(path.relative_to(ROOT)) not in preflight.REAL_APP_TEST_EXEMPT
            and preflight.reaches_the_real_app_without_the_rule(path.read_text())
        ]
        self.assertEqual([], unprotected)


if __name__ == "__main__":
    unittest.main()
