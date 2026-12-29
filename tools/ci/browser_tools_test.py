#!/usr/bin/env python3
import datetime
import importlib.util
import io
import json
import pathlib
import tempfile
import unittest
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), ROOT / f"tools/browser/{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


engine, ublock = load("engine"), load("get-ublock")
OURS, NEWER, NEWEST = "162.0.20261218144139", "162.0.20270104000000", "163.0.20270112000000"


class HowFarBehindTest(unittest.TestCase):

    def test_the_newest_engine_is_never_behind(self):
        self.assertEqual(0, engine.days_behind(NEWEST, [OURS, NEWER, NEWEST], datetime.date(2027, 6, 1)))

    def test_the_first_newer_engine_counts_and_not_the_last(self):
        self.assertEqual(10, engine.days_behind(OURS, [OURS, NEWER, NEWEST], datetime.date(2027, 1, 14)))

    def test_ublock_is_behind_from_the_day_its_successor_came(self):
        def release(version, day, test=False):
            return {"tag_name": version, "published_at": f"2027-01-{day}T10:00:00Z", "draft": False, "prerelease": test}

        out = [release("1.78.4", "12"), release("1.78.3", "04"), release("1.78.3b1", "02", test=True),
               release("1.78.2", "01")]
        self.assertEqual(10, engine.ublock_days_behind("1.78.2", out, datetime.date(2027, 1, 14)))
        self.assertEqual(2, engine.ublock_days_behind("1.78.3", out, datetime.date(2027, 1, 14)))
        self.assertEqual(0, engine.ublock_days_behind("1.78.4", out, datetime.date(2027, 1, 14)))

    def test_the_repo_pins_the_versions_it_uses(self):
        versions = engine.pinned()
        pins = (ROOT / "browser/engine.sha256").read_text()
        for chip in engine.CHIPS:
            self.assertIn(f"  geckoview-{chip}-{versions['geckoview']}.aar\n", pins)
        self.assertIsNotNone(ublock.pinned_hash(f"uBlock0_{versions['ublockOrigin']}.firefox.signed.xpi"))


class UBlockIsLaidOutTest(unittest.TestCase):

    def packed(self, background, places=ublock.LAST_ADDRESS):
        data = io.BytesIO()
        with zipfile.ZipFile(data, "w") as xpi:
            xpi.writestr("manifest.json", json.dumps({"permissions": ["storage"]}))
            xpi.writestr("background.html", background)
            xpi.writestr("js/start.js", "")
            for file in ublock.LAST_ADDRESS:
                xpi.writestr(file, places.get(file, "const SOMETHING_ELSE = 1;"))
            xpi.writestr("META-INF/mozilla.rsa", "")
            xpi.writestr("_locales/en/messages.json", "{}")
        return data.getvalue()

    def test_it_is_unpacked_with_the_one_file_of_totum(self):
        with tempfile.TemporaryDirectory() as made:
            folder = pathlib.Path(made) / "ubo"
            ublock.built_in(self.packed(ublock.START), folder, "the bridge")
            self.assertEqual("the bridge", (folder / "js/totum-bridge.js").read_text())
            self.assertIn(ublock.BRIDGE, (folder / "background.html").read_text())
            self.assertIn("nativeMessaging", json.loads((folder / "manifest.json").read_text())["permissions"])
            self.assertFalse((folder / "META-INF").exists())
            self.assertTrue((folder / "_locales/en/messages.json").exists())

    def test_a_changed_ublock_or_a_wrong_hash_stops_the_build(self):
        with tempfile.TemporaryDirectory() as made, self.assertRaises(SystemExit):
            ublock.built_in(self.packed("something else"), pathlib.Path(made) / "ubo", "")
        with tempfile.TemporaryDirectory() as made, self.assertRaises(SystemExit):
            ublock.built_in(self.packed(ublock.START, places={}), pathlib.Path(made) / "ubo", "")
        with self.assertRaises(SystemExit):
            ublock.checked(b"something", "uBlock", "0" * 64)


if __name__ == "__main__":
    unittest.main()
