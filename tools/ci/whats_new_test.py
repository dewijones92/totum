#!/usr/bin/env python3
"""Tests for whats-new.py: which changes a release tells, with which version and in which words (ADR 356).

Run: python3 tools/ci/whats_new_test.py
"""
import importlib.util
import io
import json
import os
import shutil
import subprocess
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

HERE = Path(__file__).resolve().parent
_spec = importlib.util.spec_from_file_location("whats_new", HERE / "whats-new.py")
news = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(news)

WORDS = {
    "title": "A clock you can read across a table",
    "what": "A clock.",
    "before": "There was no clock.",
    "now": "There is a big clock.",
    "why": "So that a child can see it.",
    "when": "With the next update.",
    "noticeable": True,
    "steps": ["Open the app.", "Tap \"Clock\"."],
    "tryThis": "Set one minute.",
    "commit": "c",
    "url": "u",
}


class FakeGitHub:
    def __init__(self):
        self.made = []
        self.lists = {}
        self.pulls = []
        self.words = {}
        self.others = set()
        self.asked = []

    def releases(self):
        return list(reversed(self.made))

    def list_of(self, tag):
        return self.lists[tag]

    def closed(self, page):
        return sorted(self.pulls, key=lambda pull: pull["updated_at"], reverse=True) if page == 1 else []

    def plain_words(self, number):
        self.asked.append(number)
        words = self.words.get(number)
        if isinstance(words, Exception):
            raise words
        return words

    def is_about_totum(self, number):
        return number not in self.others


class WhatIsNewTest(unittest.TestCase):

    def setUp(self):
        self.repo = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.repo)
        self.git("init", "--quiet", "-b", "main")
        self.day = 0
        self.commit("base")
        self.github = FakeGitHub()

    def git(self, *args):
        at = f"2026-12-{26 + getattr(self, 'day', 0) // 24:02d}T{getattr(self, 'day', 0) % 24:02d}:00:00Z"
        env = {**os.environ, "TZ": "UTC", "GIT_AUTHOR_DATE": at, "GIT_COMMITTER_DATE": at}
        name = ("-c", "user.name=t", "-c", "user.email=t@example.test", "-c", "commit.gpgsign=false")
        return subprocess.run(["git", *name, *args], cwd=self.repo, env=env, capture_output=True, text=True, check=True).stdout.strip()

    def commit(self, message):
        self.git("commit", "--quiet", "--allow-empty", "-m", message)
        return self.git("rev-parse", "HEAD")

    def merge(self, number, title, words=None, login="someone", kind="User"):
        self.day += 1
        self.git("switch", "--quiet", "-c", f"work{number}")
        self.commit(f"work on {number}")
        self.git("switch", "--quiet", "main")
        self.git("merge", "--quiet", "--no-ff", "-m", title, f"work{number}")
        at = self.git("show", "-s", "--format=%cd", "--date=format-local:%Y-%m-%dT%H:%M:%SZ")
        self.github.pulls.append({
            "number": number,
            "title": title,
            "merged_at": at,
            "updated_at": at,
            "merge_commit_sha": self.git("rev-parse", "HEAD"),
            "user": {"login": login, "type": kind},
        })
        if words is not None:
            self.github.words[number] = {**WORDS, **words}

    def release(self, number, stable=True, listed=None):
        tag = f"v0.1.{number}"
        self.github.made.append({
            "tag_name": tag,
            "target_commitish": self.git("rev-parse", "HEAD"),
            "prerelease": not stable,
            "draft": False,
            "assets": [{"name": "totum.apk"}] + ([{"name": news.LIST_NAME}] if listed is not None else []),
        })
        if listed is not None:
            self.github.lists[tag] = listed

    def make(self, number):
        out = Path(self.repo, "out")
        shutil.rmtree(out, ignore_errors=True)
        said = io.StringIO()
        with redirect_stdout(said):
            code = news.main([
                "--repo", "o/r", "--head", self.git("rev-parse", "HEAD"), "--version", f"0.1.{number}",
                "--rules", "none", "--out", str(out), "--checkout", self.repo,
            ], self.github)
        self.said = said.getvalue()
        if code != 0:
            self.assertFalse(out.exists())
            return None, None
        return (out / news.LIST_NAME).read_text(encoding="utf-8"), (out / news.TEXT_NAME).read_text(encoding="utf-8")

    def changes(self, number):
        return json.loads(self.make(number)[0])["changes"]

    def test_the_first_list_has_every_change_with_the_version_that_brought_it(self):
        self.release(1)
        self.merge(11, "feat(clock): a clock", {})
        self.merge(12, "fix: a fault", {"title": "No more fault"})
        self.release(2, stable=False)
        self.merge(13, "feat: a third")
        changes = self.changes(3)
        self.assertEqual([(one["number"], one["in"]) for one in changes], [(13, "0.1.3"), (12, "0.1.2"), (11, "0.1.2")])
        self.assertEqual(changes[1]["title"], "No more fault")
        self.assertEqual(changes[2]["steps"], WORDS["steps"])
        self.assertNotIn("when", changes[2])
        self.assertNotIn("commit", changes[2])

    def test_category_impact_and_merged_at_pass_through_and_older_endings_still_work(self):
        self.merge(11, "feat: a clock", {"category": "feature", "impact": "major"})
        self.merge(12, "fix: a fault", {"title": "No more fault", "category": None, "impact": None})
        self.merge(13, "perf: faster list", {"title": "Faster list", "category": "improvement", "impact": "minor"})
        changes = self.changes(1)
        by_number = {one["number"]: one for one in changes}
        self.assertEqual(by_number[11]["category"], "feature")
        self.assertEqual(by_number[11]["impact"], "major")
        self.assertEqual(by_number[11]["mergedAt"], by_number[11]["merged"])
        self.assertNotIn("category", by_number[12])
        self.assertNotIn("impact", by_number[12])
        self.assertEqual(by_number[12]["mergedAt"], by_number[12]["merged"])
        self.assertEqual(by_number[13]["category"], "improvement")
        self.assertEqual(by_number[13]["impact"], "minor")
        self.assertEqual(sorted(self.github.asked), [11, 12, 13])

    def test_a_list_goes_on_from_the_newest_one_even_after_a_release_that_made_none(self):
        self.merge(11, "feat: one", {"title": "One"})
        self.release(1, listed=None)
        first = self.make(2)[0]
        self.release(2, listed=first)
        self.merge(12, "feat: two", {"title": "Two"})
        self.release(3, stable=False)
        self.merge(13, "feat: three", {"title": "Three"})
        self.github.asked.clear()
        self.assertEqual([(one["title"], one["in"]) for one in self.changes(4)], [("Three", "0.1.4"), ("Two", "0.1.3"), ("One", "0.1.1")])
        self.assertEqual(sorted(self.github.asked), [12, 13])

    def test_a_list_that_cannot_be_read_is_passed_over_for_an_older_one(self):
        self.merge(11, "feat: one", {"title": "One"})
        self.release(1, listed=self.make(1)[0])
        for broken in ("not json", "[]", "null", '{"format":2,"changes":[]}', '{"format":1,"changes":[{"title":"x"}]}'):
            with self.subTest(broken):
                self.release(2, listed=broken)
                self.assertEqual([one["title"] for one in self.changes(3)], ["One"])
                self.assertIn("::warning::the list of v0.1.2 cannot be read", self.said)
                self.github.made.pop()

    def test_without_plain_words_the_title_stands_and_the_words_come_later(self):
        self.merge(11, "feat(clock): a clock")
        self.merge(12, "docs: notes")
        first = self.make(1)[0]
        self.assertEqual([(one["title"], one["noticeable"]) for one in json.loads(first)["changes"]], [("docs: notes", False), ("feat(clock): a clock", True)])
        self.release(1, listed=first)
        self.github.words[11] = WORDS
        self.assertEqual(self.changes(2)[1]["title"], WORDS["title"])
        self.assertEqual(self.changes(2)[1]["in"], "0.1.1")

    def test_words_that_cannot_be_fetched_leave_the_title_and_a_warning(self):
        self.merge(11, "feat: one", {})
        self.github.words[11] = news.NoList("GitHub is gone")
        self.assertEqual(self.changes(1)[0]["title"], "feat: one")
        self.assertIn("::warning::the plain words of #11 could not be read", self.said)

    def test_a_bot_is_never_asked_for_words_and_nobody_notices_it(self):
        self.merge(11, "fix(deps): update a library", login="renovate[bot]", kind="Bot")
        first = self.make(1)[0]
        self.release(1, listed=first)
        self.assertFalse(self.changes(2)[0]["noticeable"])
        self.assertEqual(self.github.asked, [])

    def test_a_change_to_another_project_in_the_repository_is_left_out(self):
        self.merge(11, "feat: one")
        self.merge(12, "feat: money")
        self.github.others.add(12)
        self.assertEqual([one["number"] for one in self.changes(1)], [11])

    def test_only_what_is_merged_here_counts(self):
        self.merge(11, "feat: one")
        self.github.pulls.append({**self.github.pulls[0], "number": 12, "merged_at": None})
        self.github.pulls.append({**self.github.pulls[0], "number": 13, "merge_commit_sha": "f" * 40})
        self.assertEqual([one["number"] for one in self.changes(1)], [11])

    def test_the_list_keeps_the_newest(self):
        old = [{"number": n, "in": "0.1.1", "title": f"Old {n}", "merged": f"2026-11-01T00:{n:02d}:00Z", "noticeable": True, "now": "x"} for n in range(60)]
        self.release(1, listed=json.dumps({"format": 1, "changes": old}))
        self.merge(100, "feat: new")
        most, news.MOST = news.MOST, 50
        self.addCleanup(setattr, news, "MOST", most)
        changes = self.changes(2)
        self.assertEqual((len(changes), changes[0]["number"], changes[-1]["number"]), (50, 100, 11))

    def test_nothing_is_written_when_github_does_not_answer(self):
        self.merge(11, "feat: one")
        self.github.releases = lambda: (_ for _ in ()).throw(news.NoList("HTTP 502"))
        self.assertEqual(self.make(1), (None, None))
        self.assertIn("::warning::no list of what is new in plain words for 0.1.1", self.said)

    def test_the_text_tells_all_since_the_last_stable_release_and_an_older_app_can_read_its_first_part(self):
        self.merge(11, "feat: old", {"title": "Old"})
        self.release(1)
        self.merge(12, "feat: canary", {"title": "Only in a canary"})
        self.release(2, stable=False)
        self.merge(13, "chore: tidy")
        self.merge(14, "fix: asks @someone for <b>", {"title": "Tell @someone\n# about <b>"})
        text = self.make(3)[1]
        first, more = text.split("\n## Before, why, and where to find it\n")
        self.assertEqual(first.splitlines(), [
            "## What's new",
            "",
            "- Tell @\u200bsomeone # about &lt;b>. There is a big clock.",
            "- Only in a canary. There is a big clock.",
            "- 🔧 1 change you will not notice",
        ])
        self.assertIn("### Only in a canary\n\n⏮️ **Before:** There was no clock.", more)
        self.assertIn("1. Open the app.\n2. Tap \"Clock\".\n\n🧪 **Try this:** Set one minute.", more)


    def test_the_text_never_grows_too_long_for_a_release(self):
        long = {"in": "0.1.2", "title": "T" * 150, "now": "n" * 600, "before": "b" * 600, "why": "w" * 600, "steps": ["s" * 200] * 8, "tryThis": "t", "noticeable": True}
        for many in (30, 200):
            text = news.text_of([{**long, "number": n} for n in range(many)], "0.1.1")
            self.assertLess(len(text.encode()), 100_000)
        self.assertRegex(text, r"\n- … and \d+ more\n")


@unittest.skipUnless(shutil.which("node"), "node is not here")
class PlainWordsOfTest(unittest.TestCase):

    def test_the_shared_rules_read_the_comments(self):
        with tempfile.TemporaryDirectory() as rules:
            Path(rules, "lib").mkdir()
            Path(rules, "package.json").write_text('{"type": "module"}')
            Path(rules, "lib/judge.mjs").write_text(
                "export const plainWordsFrom = (comments, number) => (comments.length ? { title: comments[0].body, number } : null);"
            )
            ask = lambda given: subprocess.run(
                ["node", str(HERE / "plain-words-of.mjs"), rules, "7"], input=given, capture_output=True, text=True, check=True, timeout=60
            ).stdout
            self.assertEqual(json.loads(ask('[{"body": "é"}]')), {"title": "é", "number": 7})
            self.assertIsNone(json.loads(ask("[]")))


if __name__ == "__main__":
    unittest.main()
