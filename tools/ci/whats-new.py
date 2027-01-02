#!/usr/bin/env python3
"""Makes the list of what is new in Totum, in plain words, for the release it is published with (ADR 356).

Every merged pull request ends with a comment that tells its change in plain words. This gathers them into
whats-new.json: the newest changes, each with the version it first came in, so an app that skipped versions
needs only the file of its own. The list goes on from the newest release that has one, and every release made
since then is a step of its own, so nothing is lost or misplaced after a run that made no list.

A pull request without such a comment is there by its title, and is looked at again for the next release.
One that touches nothing but Aerarium is left out. whats-new.md is the same for the text of the release:
all that is new since the last stable one.

Usage:
    whats-new.py --repo owner/name --head <sha> --version 0.1.123 --rules <folder of the shared rules> --out <folder>
It asks GitHub and git only, and changes nothing. Exit code 1, with a ::warning::, when it made no list.
"""
import argparse
import json
import os
import re
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path

HERE = Path(__file__).resolve().parent
LIST_NAME = "whats-new.json"
TEXT_NAME = "whats-new.md"
FORMAT = 1
FIRST_DAY = "2026-12-26T00:00:00Z"
MOST = 200
MOST_LOOKED_AT_AGAIN = 60
MOST_TEXT = 60_000
PAGES = 6
AT_ONCE = 4
A_DAY = 24 * 60 * 60
TAG = re.compile(r"^v(0\.1\.(\d+))$")
SUBJECT = re.compile(r"^(\w+)(?:\(([^)]*)\))?!?:\s*(.+)$")
SEEN_BY_PEOPLE = ("feat", "fix", "perf")
TOLD = ("title", "now", "before", "why", "steps", "tryThis", "noticeable")
OPTIONAL_TOLD = ("category", "impact")


class NoList(Exception):
    pass


def run(*command: str, given: str | None = None, env: dict | None = None) -> str:
    done = subprocess.run(command, input=given, capture_output=True, text=True, timeout=90, env=env, check=False)
    if done.returncode != 0:
        last = (done.stderr.strip().splitlines() or ["no reason given"])[-1]
        raise NoList(f"{' '.join(command[:4])} failed: {last}")
    return done.stdout


class GitHub:
    """What this asks of GitHub and of the shared rules. The tests put another one in its place."""

    def __init__(self, repo: str, rules: str):
        self.repo = repo
        self.rules = rules

    def _get(self, path: str, *more: str):
        return json.loads(run("gh", "api", *more, f"repos/{self.repo}/{path}"))

    def releases(self) -> list[dict]:
        return self._get("releases?per_page=60")

    def list_of(self, tag: str) -> str:
        return run("gh", "release", "download", tag, "--repo", self.repo, "--pattern", LIST_NAME, "--output", "-")

    def closed(self, page: int) -> list[dict]:
        return self._get(f"pulls?state=closed&base=main&sort=updated&direction=desc&per_page=100&page={page}")

    def plain_words(self, number: int) -> dict | None:
        pages = self._get(f"issues/{number}/comments?per_page=100", "--paginate", "--slurp")
        comments = json.dumps([comment for page in pages for comment in page])
        return json.loads(run("node", str(HERE / "plain-words-of.mjs"), self.rules, str(number), given=comments))

    def is_about_totum(self, number: int) -> bool:
        env = {**os.environ, "GITHUB_REPOSITORY": self.repo}
        return "totum=false" not in run("sh", str(HERE / "changed-areas.sh"), "--pr", str(number), env=env).splitlines()


def warn(message: str) -> None:
    print(f"::warning::{message}")


def number_of(version: str) -> int:
    return int(version.rsplit(".", 1)[-1])


def published(releases: list[dict], before: str) -> list[dict]:
    """The releases of the app before this version, the newest first."""
    ours = [(TAG.match(release["tag_name"]), release) for release in releases if not release.get("draft")]
    older = [
        {
            "version": tag.group(1),
            "tag": tag.group(0),
            "commit": release["target_commitish"],
            "stable": not release["prerelease"],
            "has_list": any(asset["name"] == LIST_NAME for asset in release["assets"]),
        }
        for tag, release in ours
        if tag and int(tag.group(2)) < number_of(before)
    ]
    return sorted(older, key=lambda release: number_of(release["version"]), reverse=True)


def readable_list(text: str) -> list[dict]:
    told = json.loads(text)
    changes = told["changes"] if told.get("format") == FORMAT else None
    if not isinstance(changes, list) or not all({"number", "in", "title", "merged"} <= change.keys() for change in changes):
        raise ValueError("it is not a list this can read")
    return changes


def list_before(github, releases: list[dict]) -> tuple[dict | None, list[dict]]:
    """The newest release with a list that can be read, and that list."""
    for release in releases:
        if not release["has_list"]:
            continue
        try:
            return release, readable_list(github.list_of(release["tag"]))
        except (NoList, ValueError, KeyError, TypeError, AttributeError) as error:
            warn(f"the list of {release['tag']} cannot be read, so an older one is asked: {error}")
    return None, []


def commits(repo: str, *what: str) -> list[str]:
    return run("git", "-C", repo, "rev-list", *what).split()


def came_in(repo: str, start: str | None, steps: list[tuple[str, str]]) -> dict[str, str]:
    """For every commit since `start`, the version that brought it. `steps` are (version, commit), the oldest first."""
    found: dict[str, str] = {}
    known = [f"^{start}"] if start else []
    for version, commit in steps:
        for sha in commits(repo, commit, *known):
            found.setdefault(sha, version)
        known = [*known, f"^{commit}"]
    return found


def merged_since(github, since: str) -> list[dict]:
    found = []
    for page in range(1, PAGES + 1):
        pulls = github.closed(page)
        found += [pull for pull in pulls if pull["merged_at"] and pull["merged_at"] >= since]
        if len(pulls) < 100 or pulls[-1]["updated_at"] < since:
            return found
    warn(f"more than {PAGES * 100} pull requests were touched since {since}, so some may be missing from the list")
    return found


def kind_of(title: str) -> str:
    subject = SUBJECT.match(title)
    return subject.group(1).lower() if subject else ""


def told_by(github, number: int) -> dict:
    """The fields of its ending that the app shows, or none."""
    try:
        words = github.plain_words(number)
    except (NoList, ValueError) as error:
        warn(f"the plain words of #{number} could not be read, so its title is used: {error}")
        return {}
    if not words:
        return {}
    told = {name: words[name] for name in TOLD}
    for name in OPTIONAL_TOLD:
        value = words.get(name)
        if isinstance(value, str) and value:
            told[name] = value
    return told


def change_of(github, pull: dict, version: str) -> dict | None:
    """None for one that is not about Totum."""
    if not github.is_about_totum(pull["number"]):
        return None
    kind = kind_of(pull["title"])
    by_bot = pull["user"]["type"] == "Bot"
    change = {
        "number": pull["number"],
        "in": version,
        "merged": pull["merged_at"],
        "mergedAt": pull["merged_at"],
        "kind": kind,
        "title": pull["title"],
        "noticeable": kind in SEEN_BY_PEOPLE and not by_bot,
    }
    return {**change, "byBot": True} if by_bot else {**change, **told_by(github, pull["number"])}


def at_once(work, things: list) -> list:
    with ThreadPoolExecutor(AT_ONCE) as pool:
        return list(pool.map(work, things))


def looked_at_again(github, changes: list[dict]) -> list[dict]:
    waiting = [change["number"] for change in changes if "now" not in change and not change.get("byBot")]
    again = set(waiting[:MOST_LOOKED_AT_AGAIN])
    return at_once(lambda change: {**change, **told_by(github, change["number"])} if change["number"] in again else change, changes)


def whats_new(github, repo: str, head: str, version: str) -> tuple[list[dict], str | None]:
    """The changes, the newest first, and the last stable version before this one."""
    releases = published(github.releases(), version)
    last, before = list_before(github, releases)
    newer = [release for release in releases if not last or number_of(release["version"]) > number_of(last["version"])]
    steps = [(release["version"], release["commit"]) for release in reversed(newer)] + [(version, head)]
    if last:
        start = last["commit"]
        made = int(run("git", "-C", repo, "show", "-s", "--format=%ct", start))
        since = datetime.fromtimestamp(made - A_DAY, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    else:
        start, since = None, FIRST_DAY
    versions = came_in(repo, start, steps)
    known = {change["number"] for change in before}
    fresh = [pull for pull in merged_since(github, since) if pull["merge_commit_sha"] in versions and pull["number"] not in known]
    print(f"goes on from {last['tag'] if last else 'no list'}: {len(before)} known, {len(fresh)} merged since")
    changes = [change for change in at_once(lambda pull: change_of(github, pull, versions[pull["merge_commit_sha"]]), fresh) if change]
    changes += looked_at_again(github, before)
    changes.sort(key=lambda change: change["merged"], reverse=True)
    stable = next((release["version"] for release in releases if release["stable"]), None)
    return changes[:MOST], stable


def for_a_page(text: str) -> str:
    return re.sub(r"\s+", " ", text).strip().replace("<", "&lt;").replace("@", "@\u200b")


def told_in_a_line(change: dict) -> str:
    return f"{change['title'].rstrip('.')}. {change['now']}" if "now" in change else change["title"]


def text_of(changes: list[dict], stable: str | None) -> str:
    """The end of the release's text. An app from before the list reads its first part, one line for each change."""
    new = [change for change in changes if not stable or number_of(change["in"]) > number_of(stable)]
    seen = [change for change in new if change["noticeable"]]
    rest = len(new) - len(seen)
    lines = ["## What's new", ""]
    for place, change in enumerate(seen):
        lines.append(f"- {for_a_page(told_in_a_line(change))}")
        if sum(map(len, lines)) > MOST_TEXT:
            lines.append(f"- … and {len(seen) - place - 1} more")
            break
    if rest:
        lines.append(f"- 🔧 {rest} {'change' if rest == 1 else 'changes'} you will not notice")
    told = [change for change in seen if "now" in change]
    if told:
        lines += ["", "## Before, why, and where to find it"]
    for change in told:
        if sum(map(len, lines)) > MOST_TEXT:
            break
        lines += ["", f"### {for_a_page(change['title'])}", "", f"⏮️ **Before:** {for_a_page(change['before'])}", ""]
        lines += [f"💡 **Why:** {for_a_page(change['why'])}", ""]
        lines += [f"{place}. {for_a_page(step)}" for place, step in enumerate(change["steps"], 1)]
        if change["tryThis"].strip():
            lines += ["", f"🧪 **Try this:** {for_a_page(change['tryThis'])}"]
    return "\n".join(lines) + "\n"


def main(argv: list[str], github=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--head", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--rules", required=True)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--checkout", default=".", help="a clone with the whole history, without the files if you like")
    args = parser.parse_args(argv)
    try:
        changes, stable = whats_new(github or GitHub(args.repo, args.rules), args.checkout, args.head, args.version)
        if not changes:
            raise NoList("there is no change to tell")
        text = text_of(changes, stable)
    except (NoList, ValueError, KeyError, TypeError, OSError, subprocess.SubprocessError) as error:
        warn(f"no list of what is new in plain words for {args.version}: {type(error).__name__}: {error}")
        return 1
    args.out.mkdir(parents=True, exist_ok=True)
    listed = json.dumps({"format": FORMAT, "version": args.version, "changes": changes}, ensure_ascii=False, separators=(",", ":"))
    (args.out / LIST_NAME).write_text(listed, encoding="utf-8")
    (args.out / TEXT_NAME).write_text(text, encoding="utf-8")
    plain = sum("now" in change for change in changes)
    print(f"{len(changes)} changes, {plain} of them in plain words, {len(listed.encode())} bytes; the text tells what is new since {stable or 'the start'}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
