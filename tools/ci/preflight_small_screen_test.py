#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

SAFE = (
    "trap cleanup EXIT\n"
    "adb shell wm size reset\n"
    "adb shell wm density reset\n"
    'AVD=totum-api35\n'
)


class SmallScreenScriptTest(unittest.TestCase):

    def test_a_script_that_only_instruments_and_resets_passes(self):
        self.assertEqual([], preflight.small_screen_script_problems(SAFE + "adb shell am instrument -w x\n"))

    def test_an_install_is_caught(self):
        self.assertEqual(["mentions `install`"], preflight.small_screen_script_problems(SAFE + "adb install -r app.apk\n"))

    def test_an_uninstall_is_caught(self):
        self.assertEqual(["mentions `uninstall`"], preflight.small_screen_script_problems(SAFE + "adb uninstall com.x\n"))

    def test_clearing_app_data_is_caught(self):
        self.assertEqual(["mentions `pm clear`"], preflight.small_screen_script_problems(SAFE + "adb shell pm clear com.x\n"))

    def test_running_gradle_is_caught(self):
        self.assertEqual(["mentions `gradlew`"], preflight.small_screen_script_problems(SAFE + "./gradlew connectedAndroidTest\n"))

    def test_a_comment_may_name_them(self):
        self.assertEqual([], preflight.small_screen_script_problems(SAFE + "# never install or pm clear\n"))

    def test_the_words_installed_and_installs_in_a_message_are_fine(self):
        self.assertEqual([], preflight.small_screen_script_problems(SAFE + 'say "not installed; the orchestrator installs it"\n'))

    def test_losing_the_exit_trap_is_caught(self):
        source = SAFE.replace("trap cleanup EXIT\n", "")
        self.assertEqual(["no longer contains `trap cleanup EXIT`"], preflight.small_screen_script_problems(source))

    def test_losing_either_reset_is_caught(self):
        self.assertEqual(
            ["no longer contains `wm size reset`"],
            preflight.small_screen_script_problems(SAFE.replace("wm size reset", "wm size")),
        )
        self.assertEqual(
            ["no longer contains `wm density reset`"],
            preflight.small_screen_script_problems(SAFE.replace("wm density reset", "wm density")),
        )

    def test_losing_the_avd_check_is_caught(self):
        self.assertEqual(
            ["no longer contains `totum-api35`"],
            preflight.small_screen_script_problems(SAFE.replace("totum-api35", "")),
        )

    def test_the_real_script_passes(self):
        self.assertEqual([], preflight.small_screen_script_problems(preflight.SMALL_SCREEN_SCRIPT.read_text()))


if __name__ == "__main__":
    unittest.main()
