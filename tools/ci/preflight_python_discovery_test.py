#!/usr/bin/env python3
import importlib.util
import pathlib
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)


def touch(root: pathlib.Path, relative: str) -> None:
    path = root / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("")


class PythonTestDiscoveryTest(unittest.TestCase):

    def discovered(self, *files: str) -> list:
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            for name in files:
                touch(root, name)
            return [str(path.relative_to(root)) for path in preflight.discover_python_tests(root)]

    def test_a_stale_worktree_copy_is_not_discovered(self):
        found = self.discovered(
            "lib/foo/src/test/python/real_test.py",
            ".claude/worktrees/x/foo/src/test/python/a_test.py",
            ".claude/worktrees/x/tools/ci/preflight_text_test.py",
        )
        self.assertEqual(["lib/foo/src/test/python/real_test.py"], found)

    def test_generated_output_is_not_discovered(self):
        found = self.discovered(
            "app/build/tmp/src/test/python/gen_test.py",
            "tools/ci/kept_test.py",
        )
        self.assertEqual(["tools/ci/kept_test.py"], found)

    def test_every_documented_location_is_still_discovered(self):
        wanted = [
            "server/api/handlers_test.py",
            "tools/ci/a_test.py",
            "tools/formats/b_test.py",
            "tools/handoff/sub/test_c.py",
            "tools/pi/d_test.py",
        ]
        self.assertEqual(sorted(wanted), self.discovered(*wanted))

    def test_the_shared_skip_rule_matches_the_kotlin_scan(self):
        skipped = preflight.skipped_in_scans
        self.assertTrue(skipped(pathlib.PurePath(".claude/worktrees/x/a.kt")))
        self.assertTrue(skipped(pathlib.PurePath("app/build/generated/a.kt")))
        self.assertFalse(skipped(pathlib.PurePath("app/src/main/a.kt")))


if __name__ == "__main__":
    unittest.main()
