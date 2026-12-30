#!/usr/bin/env python3
"""What the TV app is made of: the line changes with its own files only, and names every module it is built from."""
import pathlib
import re
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools/ci/tv-app-made-of.sh"
FILES = [
    "tv/src/main/A.kt", "tv/build.gradle.kts", "core/android/build.gradle.kts",
    "core/cast/src/main/A.kt", "core/cast/build.gradle.kts", "core/domain/src/main/A.kt", "core/domain/build.gradle.kts",
    "lib/common/src/main/A.kt", "lib/common/build.gradle.kts",
    "lib/extractors/src/main/A.kt", "lib/extractors/build.gradle.kts",
    "lib/media3-ffmpeg/build.gradle.kts", "tools/ffmpeg/build.sh",
    "gradle/libs.versions.toml", "gradle.properties", "build.gradle.kts", "settings.gradle.kts",
]


class MadeOfTest(unittest.TestCase):

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = pathlib.Path(folder.name)
        self.git("init", "-q")
        for name in [*FILES, "app/A.kt", "core/cast/src/test/A.kt"]:
            self.write(name, "one")
        self.commit()

    def git(self, *arguments):
        subprocess.run(
            ["git", "-c", "user.name=a", "-c", "user.email=a@example.invalid", *arguments],
            cwd=self.root, check=True, capture_output=True,
        )

    def write(self, name, text):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)

    def commit(self):
        self.git("add", "-A")
        self.git("commit", "-qm", "x")

    def asked(self):
        return subprocess.run(["sh", str(SCRIPT)], cwd=self.root, capture_output=True, text=True)

    def after(self, name):
        self.write(name, "two")
        self.commit()
        return self.asked().stdout

    def test_only_its_own_files_change_the_line(self):
        before = self.asked().stdout
        self.assertRegex(before, r"^[0-9a-f]{64}\n$")
        self.assertEqual(before, self.after("app/A.kt"))
        self.assertEqual(before, self.after("core/cast/src/test/A.kt"))
        for name in FILES:
            after = self.after(name)
            self.assertNotEqual(before, after, name)
            before = after

    def test_a_file_that_is_gone_gives_no_line(self):
        self.git("rm", "-q", "gradle.properties")
        self.git("commit", "-qm", "x")
        done = self.asked()
        self.assertEqual((1, ""), (done.returncode, done.stdout))

    def test_every_module_it_is_built_from_is_asked_about(self):
        waiting, seen = ["tv"], set()
        while waiting:
            module = waiting.pop()
            if module in seen:
                continue
            seen.add(module)
            build = (ROOT / module / "build.gradle.kts").read_text()
            waiting += [name.strip(":").replace(":", "/") for name in
                        re.findall(r'^\s*(?:api|implementation)\(project\("([^"]+)"\)\)', build, re.MULTILINE)]
        script = SCRIPT.read_text()
        self.assertEqual([], [module for module in sorted(seen) if f"{module}" not in script])


if __name__ == "__main__":
    unittest.main()
