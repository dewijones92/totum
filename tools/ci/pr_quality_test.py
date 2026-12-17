#!/usr/bin/env python3
"""Tests for pr_quality.py, the checks behind the pr-quality required check (ADR 248).

Run: python3 tools/ci/pr_quality_test.py
"""
import importlib.util
import unittest
from pathlib import Path

_spec = importlib.util.spec_from_file_location("pr_quality", Path(__file__).with_name("pr_quality.py"))
pr_quality = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(pr_quality)

MB = 1024 * 1024
TEMPLATE = """## What and why

<!-- What this changes and why. -->

## How it was checked

## Checklist

- [ ] Docs and ADRs updated in the same change
- [ ] Nothing secret or personal
"""


class TitleTest(unittest.TestCase):

    def test_conventional_titles_pass(self):
        for title in (
            "fix(player): every seek says which control asked",
            "feat: a seek bar that logs",
            "chore(deps): update gradle dependencies",
            "refactor(cast)!: one control per protocol",
            "ci: pull requests and required checks",
        ):
            with self.subTest(title=title):
                self.assertEqual([], pr_quality.title_problems(title))

    def test_github_s_own_revert_title_passes_as_it_comes(self):
        for title in (
            'Revert "fix(player): every seek says which control asked"',
            'Revert "Merge F7: automatic downloads"',
            'Revert "Revert "feat: a seek bar that logs""',
        ):
            with self.subTest(title=title):
                self.assertEqual([], pr_quality.title_problems(title))

    def test_a_revert_title_needs_the_quoted_title(self):
        for title in ('Revert ""', 'Revert " "', "Revert fix: something", 'revert "fix: something"'):
            with self.subTest(title=title):
                self.assertEqual(1, len(pr_quality.title_problems(title)))

    def test_an_emoji_in_the_title_is_welcome(self):
        self.assertEqual([], pr_quality.title_problems("fix(targets): ✅ a switch-off tick shows at once"))

    def test_titles_that_are_not_conventional_are_refused(self):
        for title in (
            "Fix the seek bar",
            "Fix(player): capital type",
            "fix(player):no space",
            "fix(Player): capital scope",
            "feature: not a type",
            "fix: ab",
            "Merge F7: automatic downloads",
            "",
        ):
            with self.subTest(title=title):
                problems = pr_quality.title_problems(title)
                self.assertEqual(1, len(problems))
                self.assertIn("not a Conventional Commit", problems[0])


class DescriptionTest(unittest.TestCase):

    def test_the_untouched_template_is_not_a_description(self):
        problems = pr_quality.description_problems(TEMPLATE, TEMPLATE)
        self.assertEqual(1, len(problems))
        self.assertIn("0 characters of its own", problems[0])

    def test_ticking_the_template_checklist_is_not_a_description(self):
        ticked = TEMPLATE.replace("- [ ]", "- [x]")
        self.assertEqual(0, len(pr_quality.written_text(ticked, TEMPLATE)))

    def test_an_empty_body_is_refused(self):
        self.assertEqual(1, len(pr_quality.description_problems("", TEMPLATE)))
        self.assertEqual(1, len(pr_quality.description_problems(None, TEMPLATE)))

    def test_comments_headings_and_empty_bullets_count_for_nothing(self):
        body = "# Heading\n<!-- a long comment that\nspans lines and says a great deal -->\n- [ ]\n-\n"
        self.assertEqual("", pr_quality.written_text(body, ""))

    def test_a_real_sentence_in_the_template_passes(self):
        body = TEMPLATE.replace(
            "<!-- What this changes and why. -->",
            "The seek bar now logs which control asked for a seek, so a report can say why it jumped.",
        )
        self.assertEqual([], pr_quality.description_problems(body, TEMPLATE))

    def test_a_short_note_is_refused_and_counted(self):
        problems = pr_quality.description_problems("Fixes it.", TEMPLATE)
        self.assertIn("9 characters of its own", problems[0])

    def test_the_real_template_with_its_checklist_ticked_is_not_a_description(self):
        template = pr_quality.TEMPLATE.read_text(encoding="utf-8")
        ticked = template.replace("- [ ]", "- [x]")
        self.assertEqual(1, len(pr_quality.description_problems(ticked, template)))


class SizeTest(unittest.TestCase):

    def test_the_bundled_ffmpeg_binaries_are_allowed_under_their_ceiling(self):
        sizes = {
            "app/src/main/jniLibs/arm64-v8a/libffmpeg.so": int(6.85 * MB),
            "app/src/main/jniLibs/x86_64/libffprobe.so": int(7.39 * MB),
        }
        self.assertEqual([], pr_quality.size_problems(sizes))

    def test_a_bundled_binary_past_its_ceiling_is_caught_with_its_reason(self):
        problems = pr_quality.size_problems({"app/src/main/jniLibs/arm64-v8a/libffmpeg.so": 11 * MB})
        self.assertEqual(1, len(problems))
        self.assertIn("own 10 MB ceiling", problems[0])
        self.assertIn("ffmpeg is bundled", problems[0])

    def test_any_other_file_over_5_mb_is_caught(self):
        problems = pr_quality.size_problems({"docs/screenshot.png": 6 * MB, "app/src/main/jniLibs/x86_64/libother.so": 6 * MB})
        self.assertEqual(2, len(problems))
        self.assertTrue(all("over the 5 MB limit" in p for p in problems))

    def test_exactly_5_mb_passes(self):
        self.assertEqual([], pr_quality.size_problems({"big.bin": 5 * MB}))


class ForbiddenTest(unittest.TestCase):

    def test_secret_and_local_config_names_are_caught_anywhere(self):
        paths = [
            "local.properties",
            "app/release.jks",
            "aerarium/.env",
            "aerarium/.env.production",
            "tools/emulator/youtube_account.xml",
            "keys/server.pem",
        ]
        problems = pr_quality.forbidden_problems(paths)
        self.assertEqual(len(paths), len(problems))

    def test_ordinary_files_and_the_env_example_pass(self):
        paths = [".env.example", "aerarium/.env.example", "cli/src/main/kotlin/FileTokenStore.kt", "gradle.properties"]
        self.assertEqual([], pr_quality.forbidden_problems(paths))


class YamlTest(unittest.TestCase):

    def test_valid_and_multi_document_yaml_passes(self):
        files = {"a.yml": "on:\n  push:\n", "b.yaml": "a: 1\n---\nb: 2\n"}
        self.assertEqual([], pr_quality.yaml_problems(list(files), files.get))

    def test_broken_yaml_is_caught(self):
        files = {"bad.yml": "jobs:\n  build:\n    steps: [\n"}
        problems = pr_quality.yaml_problems(list(files), files.get)
        self.assertEqual(1, len(problems))
        self.assertIn("bad.yml is not valid YAML", problems[0])


class LinkTest(unittest.TestCase):

    EXISTING = {"docs/adr/0001-a.md", "docs/how-to/emulator.md", "README.md", "docs/adr"}

    def problems(self, text, md="docs/how-to/x.md"):
        return pr_quality.link_problems(md, text, lambda path: path in self.EXISTING)

    def test_a_link_that_resolves_passes(self):
        self.assertEqual([], self.problems("See [ADR 1](../adr/0001-a.md) and [the emulator](emulator.md#boot)."))

    def test_a_broken_relative_link_is_caught_with_where_it_resolved(self):
        problems = self.problems("See [ADR 75](../adr/0075-old-name.md).")
        self.assertEqual(1, len(problems))
        self.assertIn("docs/adr/0075-old-name.md", problems[0])

    def test_external_links_and_anchors_are_not_checked(self):
        text = "[a](https://example.com/x) [b](http://x) [c](mailto:a@b) [d](#section)"
        self.assertEqual([], self.problems(text))

    def test_links_in_code_are_not_checked(self):
        text = "```\nf[0](integrityToken)\n```\n~~~\n[x](nope.md)\n~~~\nand `[y](nope.md)` inline"
        self.assertEqual([], self.problems(text))

    def test_a_root_relative_link_resolves_from_the_repo_root(self):
        self.assertEqual([], self.problems("[readme](/README.md)"))

    def test_angle_brackets_and_titles_are_handled(self):
        self.assertEqual([], self.problems('[a](<../adr/0001-a.md>) [b](../adr/0001-a.md "title")'))

    def test_an_image_link_is_checked_too(self):
        self.assertEqual(1, len(self.problems("![shot](../img/missing.png)")))


if __name__ == "__main__":
    unittest.main()
