#!/usr/bin/env python3
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("preflight", ROOT / "tools/ci/preflight.py")
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)

RULE = "@get:Rule\nval compose = createComposeRule()\n"


class ComposeTestsOnWorkerThreadsTest(unittest.TestCase):

    def test_a_compose_test_with_a_default_dispatcher_scope_is_caught(self):
        source = RULE + "private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)\n"
        self.assertEqual(["Dispatchers.Default"], preflight.worker_dispatchers_in_compose_test(source))

    def test_an_io_dispatcher_is_caught_too(self):
        source = RULE + "val scope = CoroutineScope(Dispatchers.IO)\n"
        self.assertEqual(["Dispatchers.IO"], preflight.worker_dispatchers_in_compose_test(source))

    def test_a_main_dispatcher_scope_passes(self):
        source = RULE + "private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)\n"
        self.assertEqual([], preflight.worker_dispatchers_in_compose_test(source))

    def test_an_android_compose_rule_counts_as_a_compose_test(self):
        source = "val rule = createAndroidComposeRule<ComponentActivity>()\nval s = CoroutineScope(Dispatchers.Default)\n"
        self.assertEqual(["Dispatchers.Default"], preflight.worker_dispatchers_in_compose_test(source))

    def test_a_test_with_no_compose_rule_may_use_a_worker_scope(self):
        source = "private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)\n"
        self.assertEqual([], preflight.worker_dispatchers_in_compose_test(source))

    def test_a_mention_in_a_comment_is_not_code(self):
        source = RULE + "// not Dispatchers.Default: that resumes Compose on a worker\n"
        self.assertEqual([], preflight.worker_dispatchers_in_compose_test(source))

    def test_a_class_left_to_its_own_io_default_is_caught_even_on_a_main_scope(self):
        source = RULE + "val fill = LengthBackfill(\n    ask = { known(1) },\n    scope = mainThreadScope(),\n)\nval io = 1\n"
        self.assertEqual(["LengthBackfill"], preflight.io_left_to_default_in_compose_test(source))

    def test_a_class_given_its_io_passes(self):
        source = RULE + "val fill = LengthBackfill(ask = { known(1) }, scope = scope, io = Dispatchers.Main)\n"
        self.assertEqual([], preflight.io_left_to_default_in_compose_test(source))

    def test_one_call_that_names_io_does_not_excuse_another(self):
        source = RULE + "val a = SharedMetadataRepair(q, io = Dispatchers.Main)\nval b = SharedMetadataRepair(q)\n"
        self.assertEqual(["SharedMetadataRepair"], preflight.io_left_to_default_in_compose_test(source))

    def test_a_type_or_a_test_with_no_compose_rule_is_left_alone(self):
        self.assertEqual([], preflight.io_left_to_default_in_compose_test(RULE + "fun f(fill: LengthBackfill?) = fill\n"))
        self.assertEqual([], preflight.io_left_to_default_in_compose_test("val fill = LengthBackfill(scope = scope)\n"))


if __name__ == "__main__":
    unittest.main()
