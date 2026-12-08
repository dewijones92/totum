#!/usr/bin/env python3
import importlib
import json
import os
import pathlib
import shutil
import sys
import tempfile
import unittest
import zipfile
from unittest import mock

PYTHON_DIR = pathlib.Path(__file__).resolve().parents[2] / "main/python"
sys.path.insert(0, str(PYTHON_DIR))

try:
    import yt_dlp  # noqa: F401
    import yt_dlp_ejs
except ImportError:
    if os.environ.get("CI"):
        raise
    print("yt-dlp and yt-dlp-ejs are not both installed for this python; skipping the bootstrap tests", file=sys.stderr)
    sys.exit(0)

import totum_bootstrap

SHADOWED = ("yt_dlp", "yt_dlp_ejs", "totum_ytdlp")
REAL_EJS_DIR = pathlib.Path(yt_dlp_ejs.__file__).resolve().parent
REAL_EJS_VERSION = yt_dlp_ejs.version


def purge():
    for name in [n for n in sys.modules if n.split(".")[0] in SHADOWED]:
        del sys.modules[name]


def bridge():
    module = importlib.import_module("totum_ytdlp")
    importlib.import_module("yt_dlp.extractor.youtube.jsc._builtin.vendor")
    return module


def ejs():
    return importlib.import_module("yt_dlp_ejs")


def fake_solver_package(root, version):
    package = pathlib.Path(root) / "yt_dlp_ejs"
    (package / "yt" / "solver").mkdir(parents=True)
    (package / "__init__.py").write_text("version = {!r}\n".format(version))
    (package / "yt" / "__init__.py").write_text("")
    (package / "yt" / "solver" / "__init__.py").write_text("def lib():\n    return ''\n\n\ndef core():\n    return ''\n")
    return str(root)


class SolverSupportTest(unittest.TestCase):
    def setUp(self):
        purge()
        self.bridge = bridge()

    def tearDown(self):
        purge()

    def support(self):
        return self.bridge.solver_support(fresh=True)

    def test_the_installed_pair_is_supported(self):
        support = self.support()

        self.assertTrue(support["ok"], support)
        self.assertEqual(REAL_EJS_VERSION, support["solver"])
        self.assertEqual("", support["detail"])

    def test_a_solver_library_of_another_minor_version_is_refused_naming_both_versions(self):
        with mock.patch.object(ejs(), "version", "0.0.8"):
            support = self.support()

        self.assertFalse(support["ok"])
        self.assertEqual("0.0.8", support["solver"])
        self.assertIn("0.0.8", support["detail"])
        self.assertIn(support["required"], support["detail"])

    def test_a_patch_release_of_the_same_minor_is_accepted(self):
        major, minor = REAL_EJS_VERSION.split(".")[:2]
        with mock.patch.object(ejs(), "version", "{}.{}.99".format(major, minor)):
            self.assertTrue(self.support()["ok"])

    def test_a_tampered_library_script_is_refused_even_at_the_right_version(self):
        solver = importlib.import_module("yt_dlp_ejs.yt.solver")

        with mock.patch.object(solver, "lib", lambda: "not the real script"):
            support = self.support()

        self.assertFalse(support["ok"])
        self.assertIn("hash mismatch", support["detail"])

    def test_a_missing_solver_library_is_refused(self):
        with mock.patch.dict(sys.modules, {"yt_dlp_ejs": None}):
            support = self.support()

        self.assertFalse(support["ok"])
        self.assertIsNone(support["solver"])
        self.assertIn("cannot be imported", support["detail"])

    def test_the_verdict_is_cached_until_asked_afresh(self):
        self.assertTrue(self.support()["ok"])
        with mock.patch.object(ejs(), "version", "0.0.8"):
            self.assertTrue(self.bridge.solver_support()["ok"])
            self.assertFalse(self.bridge.solver_support(fresh=True)["ok"])

    def test_versions_and_the_warm_up_line_carry_the_verdict(self):
        reported = json.loads(self.bridge.versions())["solver"]

        self.assertTrue(reported["ok"])
        self.assertIn("yt-dlp-ejs {}".format(REAL_EJS_VERSION), self.bridge._solver_summary())
        self.assertIn("(ok)", self.bridge._solver_summary())


class ActivateTest(unittest.TestCase):
    def setUp(self):
        purge()
        self.root = tempfile.mkdtemp(prefix="totum-bootstrap-")
        self.path_before = list(sys.path)

    def tearDown(self):
        sys.path[:] = self.path_before
        purge()
        shutil.rmtree(self.root, ignore_errors=True)

    def activate(self, wheel, solver=None):
        return json.loads(totum_bootstrap.activate(wheel, solver))

    def test_nothing_cached_means_no_update(self):
        result = self.activate(None)

        self.assertFalse(result["active"])
        self.assertEqual(self.path_before, sys.path)

    def test_an_update_whose_solver_library_is_the_wrong_one_is_rolled_back_at_once(self):
        wheel = tempfile.mkdtemp(dir=self.root)
        solver = fake_solver_package(tempfile.mkdtemp(dir=self.root), "0.0.8")

        result = self.activate(wheel, solver)

        self.assertFalse(result["active"])
        self.assertEqual("0.0.8", result["solver"])
        self.assertIn("0.0.8", result["detail"])
        self.assertEqual(self.path_before, sys.path)
        self.assertEqual(REAL_EJS_VERSION, importlib.import_module("yt_dlp_ejs").version)

    def test_an_update_with_no_solver_wheel_is_rolled_back_when_the_bundled_solver_does_not_fit(self):
        wheel = tempfile.mkdtemp(dir=self.root)
        bundled = fake_solver_package(tempfile.mkdtemp(dir=self.root), "0.0.8")
        sys.path.insert(0, bundled)

        result = self.activate(wheel)

        self.assertFalse(result["active"])
        self.assertIn("0.0.8", result["detail"])
        self.assertNotIn(wheel, sys.path)

    def test_an_update_with_the_right_solver_directory_is_kept(self):
        wheel = tempfile.mkdtemp(dir=self.root)
        solver = tempfile.mkdtemp(dir=self.root)
        shutil.copytree(REAL_EJS_DIR, pathlib.Path(solver) / "yt_dlp_ejs")

        result = self.activate(wheel, solver)

        self.assertTrue(result["active"], result)
        self.assertEqual(REAL_EJS_VERSION, result["solver"])
        self.assertTrue(str(pathlib.Path(sys.modules["yt_dlp_ejs"].__file__)).startswith(solver))
        self.assertIn(wheel, sys.path)

    def test_an_update_with_the_right_solver_zip_is_kept_and_its_scripts_load_from_the_zip(self):
        wheel = tempfile.mkdtemp(dir=self.root)
        archive = os.path.join(self.root, "yt_dlp_ejs-test-py3-none-any.whl")
        with zipfile.ZipFile(archive, "w") as zipped:
            for file in REAL_EJS_DIR.rglob("*"):
                if file.is_file() and "__pycache__" not in file.parts:
                    zipped.write(file, "yt_dlp_ejs/" + file.relative_to(REAL_EJS_DIR).as_posix())

        result = self.activate(wheel, archive)

        self.assertTrue(result["active"], result)
        self.assertIn(archive, sys.modules["yt_dlp_ejs"].__file__)

    def test_an_update_that_does_not_import_is_rolled_back(self):
        wheel = tempfile.mkdtemp(dir=self.root)
        package = pathlib.Path(wheel) / "yt_dlp"
        package.mkdir()
        (package / "__init__.py").write_text("raise RuntimeError('boom')\n")

        result = self.activate(wheel)

        self.assertFalse(result["active"])
        self.assertIn("does not import", result["detail"])
        self.assertIn("boom", result["detail"])
        self.assertEqual(self.path_before, sys.path)
        self.assertNotIn("yt_dlp", sys.modules)


if __name__ == "__main__":
    unittest.main()
