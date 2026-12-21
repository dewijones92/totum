#!/usr/bin/env python3
"""Tests for ai_review_gate.py, which sets the required `AI review` commit status (ADR 248).

A fake `gh` on PATH answers each API path from a table and records every call, so each rule is checked against
the status the gate would post, or its absence.

Run: python3 tools/ci/ai_review_gate_test.py
"""
import base64
import json
import os
import pathlib
import stat
import subprocess
import sys
import tempfile
import unittest
from datetime import datetime, timedelta, timezone

import yaml

SCRIPT = pathlib.Path(__file__).with_name("ai_review_gate.py")
REPO = "owner/repo"
HEAD = "a" * 40
OLDER = "b" * 40
BASE = "c" * 40
CODERABBIT = "coderabbitai[bot]"
CONTEXT = "AI review"
JUDGING = "Judging whether CodeRabbit has reviewed"

FAKE_GH = '''#!/usr/bin/env python3
import json, pathlib, sys
here = pathlib.Path(sys.argv[0]).resolve().parent
args = sys.argv[1:]
with open(here / "calls.jsonl", "a") as calls:
    calls.write(json.dumps(args) + "\\n")
method = args[args.index("-X") + 1] if "-X" in args else "GET"
path = next(a for a in args[1:] if not a.startswith("-") and a != method and "=" not in a.split("?")[0])
routes = json.loads((here / "routes.json").read_text())
asked = path
if path not in routes:
    path = path.split("?")[0]
def in_sequence(key, answer):
    counts_file = here / "counts.json"
    counts = json.loads(counts_file.read_text()) if counts_file.exists() else {}
    counts[key] = counts.get(key, 0) + 1
    counts_file.write_text(json.dumps(counts))
    return answer["__sequence__"][min(counts[key], len(answer["__sequence__"])) - 1]
if method == "POST":
    rule = routes.get("POST " + path)
    if isinstance(rule, dict) and "__sequence__" in rule:
        rule = in_sequence("POST " + path, rule)
    if rule == "fail":
        sys.stderr.write("HTTP 403: Resource not accessible by integration\\n")
        sys.exit(1)
    print("{}")
    sys.exit(0)
if path not in routes or routes[path] == "fail":
    sys.stderr.write("HTTP 404: Not Found (" + path + ")\\n")
    sys.exit(1)
answer = routes[path]
if isinstance(answer, dict) and "__pages__" in answer:
    query = dict(p.split("=", 1) for p in asked.split("?", 1)[1].split("&")) if "?" in asked else {}
    page = int(query.get("page", "1"))
    answer = answer["__pages__"][page - 1] if page <= len(answer["__pages__"]) else []
elif isinstance(answer, dict) and "__sequence__" in answer:
    answer = in_sequence(path, answer)
if answer == "fail":
    sys.stderr.write("HTTP 502: Bad Gateway (" + path + ")\\n")
    sys.exit(1)
print(json.dumps(answer))
'''


def pr(author="dewijones92", head=HEAD, head_repo=REPO, state="open", number=7, commits=None):
    pull = {
        "number": number,
        "state": state,
        "user": {"login": author},
        "head": {"sha": head, "repo": {"full_name": head_repo} if head_repo else None},
        "base": {"sha": BASE},
    }
    if commits is not None:
        pull["commits"] = commits
    return pull


def config_at(ref, *exclusions):
    text = "reviews:\n  profile: chill\n  path_filters:\n" + "".join(f'    - "!{e}"\n' for e in exclusions)
    content = base64.b64encode(text.encode()).decode()
    return {f"repos/{REPO}/contents/.coderabbit.yaml?ref={ref}": {"encoding": "base64", "content": content}}


def changed(*names):
    return {f"repos/{REPO}/pulls/7/files": [{"filename": n} for n in names]}


REAL_EXCLUSIONS = ("gradle/wrapper/**", "app/src/main/jniLibs/**", "**/pnpm-lock.yaml", "config/cpd/baseline.txt")


FULL_REVIEW = (
    "**Actionable comments posted: 1**\n\n<!-- actionable-findings-layout:v1 -->\n\n"
    "<details>\n<summary>🧹 Nitpick comments (1)</summary>\n</details>\n\n## Review comments\n\n..."
)
REPLY = "@dewijones92 Thanks, that resolves it. ✅\n\n<!-- This is an auto-generated reply by CodeRabbit -->"
COMPLETED = "Result: Success - Review completed"


def review(commit, login="coderabbitai[bot]", state="COMMENTED", body=FULL_REVIEW):
    return {"user": {"login": login}, "commit_id": commit, "state": state, "body": body}


def on_head(number, head=HEAD, state="open"):
    return {"number": number, "state": state, "head": {"sha": head}}


def commit(login, sha=HEAD):
    return {"sha": sha, "author": {"login": login} if login else None, "commit": {"message": "x"}}


def minutes_ago(minutes):
    when = datetime.now(timezone.utc) - timedelta(minutes=minutes)
    return when.strftime("%Y-%m-%dT%H:%M:%SZ")


def check(
    status="completed",
    conclusion="success",
    title="Finished",
    summary=COMPLETED,
    app="coderabbitai",
    id=1,
    started=1,
    created=None,
):
    return {
        "id": id,
        "name": "CodeRabbit",
        "status": status,
        "conclusion": conclusion,
        "app": {"slug": app},
        "output": {"title": title, "summary": summary},
        "started_at": minutes_ago(started) if started is not None else None,
        "created_at": minutes_ago(created) if created is not None else None,
    }


class Gate:
    def __init__(self, test, pull=None, reviews=(), runs=(), extra_routes=None):
        self.dir = pathlib.Path(tempfile.mkdtemp(prefix="ai-review-"))
        gh = self.dir / "gh"
        gh.write_text(FAKE_GH.replace("#!/usr/bin/env python3", f"#!{sys.executable}", 1))
        gh.chmod(gh.stat().st_mode | stat.S_IXUSR)
        pull = pull or pr()
        routes = {
            f"repos/{REPO}/pulls/{pull['number']}": pull,
            f"repos/{REPO}/pulls/{pull['number']}/reviews": list(reviews),
            f"repos/{REPO}/commits/{pull['head']['sha']}/check-runs": {"check_runs": list(runs)},
            f"repos/{REPO}/pulls/{pull['number']}/commits": [commit("renovate[bot]")],
            f"repos/{REPO}/commits/{pull['head']['sha']}/pulls": [on_head(pull["number"], pull["head"]["sha"])],
            f"repos/{REPO}/pulls": [on_head(pull["number"], pull["head"]["sha"])],
            **config_at(BASE, *REAL_EXCLUSIONS),
            **changed("app/src/main/kotlin/Main.kt"),
        }
        routes.update(extra_routes or {})
        (self.dir / "routes.json").write_text(json.dumps(routes))

    def run(self, event_name="pull_request", event=None, **env):
        event = event if event is not None else {"action": "synchronize", "pull_request": {"number": 7}}
        event_file = self.dir / "event.json"
        event_file.write_text(json.dumps(event))
        environment = {
            **{k: v for k, v in os.environ.items() if not k.startswith("GITHUB_")},
            "PATH": f"{self.dir}{os.pathsep}{os.environ.get('PATH', '')}",
            "GITHUB_REPOSITORY": REPO,
            "GITHUB_EVENT_NAME": event_name,
            "GITHUB_EVENT_PATH": str(event_file),
            "GITHUB_RUN_ID": "99",
            "COMMIT_STATUS_CONTEXT": CONTEXT,
            **env,
        }
        done = subprocess.run(
            [sys.executable, str(SCRIPT)], env=environment, capture_output=True, text=True, timeout=60
        )
        calls_file = self.dir / "calls.jsonl"
        calls = [json.loads(line) for line in calls_file.read_text().splitlines()] if calls_file.exists() else []
        return done, calls

    @staticmethod
    def all_posts(calls):
        posts = [c for c in calls if "POST" in c]
        found = []
        for call in posts:
            fields = dict(call[i + 1].split("=", 1) for i, a in enumerate(call) if a == "-f")
            path = next(a for a in call if a.startswith("repos/"))
            found.append({"path": path, **fields})
        return found

    @staticmethod
    def posted(calls):
        return [p for p in Gate.all_posts(calls) if not p["description"].startswith(JUDGING)]

    @staticmethod
    def judging(calls):
        return [p for p in Gate.all_posts(calls) if p["description"].startswith(JUDGING)]


class GateRulesTest(unittest.TestCase):

    def judged(self, **gate):
        done, calls = Gate(self, **gate).run()
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        posts = Gate.posted(calls)
        self.assertEqual(1, len(posts), done.stdout)
        everything = Gate.all_posts(calls)
        self.assertEqual(2, len(everything), done.stdout)
        self.assertEqual(("pending", f"{JUDGING} aaaaaaa"), (everything[0]["state"], everything[0]["description"]))
        self.assertEqual(f"repos/{REPO}/statuses/{HEAD}", everything[0]["path"])
        self.assertEqual(posts[0], everything[1])
        self.assertEqual(f"repos/{REPO}/statuses/{HEAD}", posts[0]["path"])
        self.assertEqual(CONTEXT, posts[0]["context"])
        self.assertLessEqual(len(posts[0]["description"]), 140)
        self.assertEqual(f"https://github.com/{REPO}/actions/runs/99", posts[0]["target_url"])
        return posts[0], done.stdout

    def test_renovate_is_exempt_when_it_wrote_every_commit(self):
        renovate = {f"repos/{REPO}/pulls/7/commits": [commit("renovate[bot]"), commit("renovate[bot]")]}

        post, out = self.judged(pull=pr(author="renovate[bot]", commits=2), extra_routes=renovate)

        self.assertEqual("success", post["state"])
        self.assertIn("Renovate", post["description"])
        self.assertIn("author=renovate[bot] and all 2 commit(s) by renovate[bot]", out)

    def test_a_renovate_pr_with_more_commits_than_were_read_needs_a_review(self):
        renovate = {f"repos/{REPO}/pulls/7/commits": [commit("renovate[bot]"), commit("renovate[bot]")]}
        for total in (251, 3, None):
            with self.subTest(total=total):
                post, out = self.judged(pull=pr(author="renovate[bot]", commits=total), extra_routes=renovate)

                self.assertEqual("failure", post["state"])
                self.assertIn(
                    f"author=renovate[bot] but 2 commit(s) were read and the PR says it has {total!r} "
                    "(GitHub lists at most 250), so the unread ones cannot be checked: review needed",
                    out,
                )

    def test_a_renovate_pr_carrying_someone_elses_commit_needs_a_review(self):
        for logins in (["renovate[bot]", "dewijones92"], ["renovate[bot]", None], []):
            with self.subTest(logins=logins):
                commits = {f"repos/{REPO}/pulls/7/commits": [commit(login) for login in logins]}

                post, out = self.judged(pull=pr(author="renovate[bot]", commits=len(logins)), extra_routes=commits)

                self.assertEqual("failure", post["state"])
                self.assertIn("comment @coderabbitai review", post["description"])
                self.assertIn("author=renovate[bot] but", out)

    def test_a_renovate_pr_sharing_its_head_with_another_open_pr_needs_a_review(self):
        routes = {
            f"repos/{REPO}/pulls/7/commits": [commit("renovate[bot]")],
            f"repos/{REPO}/pulls": [on_head(7), on_head(12)],
        }

        post, out = self.judged(pull=pr(author="renovate[bot]", commits=1), extra_routes=routes)

        self.assertEqual("failure", post["state"])
        self.assertIn("comment @coderabbitai review", post["description"])
        self.assertIn("all 1 commit(s) by renovate[bot], but open PR(s) [12] share this head commit", out)

    def test_a_renovate_pr_sharing_its_head_still_passes_with_a_real_review(self):
        routes = {
            f"repos/{REPO}/pulls/7/commits": [commit("renovate[bot]")],
            f"repos/{REPO}/pulls": [on_head(7), on_head(12)],
        }

        post, _ = self.judged(
            pull=pr(author="renovate[bot]", commits=1), reviews=[review(HEAD)], extra_routes=routes
        )

        self.assertEqual("success", post["state"])
        self.assertIn("CodeRabbit reviewed aaaaaaa", post["description"])

    def test_a_full_review_after_more_than_a_thousand_others_is_found(self):
        old = [review(OLDER, body=REPLY) for _ in range(100)]
        pages = {f"repos/{REPO}/pulls/7/reviews": {"__pages__": [old] * 11 + [[review(HEAD)]]}}

        done, calls = Gate(self, extra_routes=pages).run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["success"], [p["state"] for p in Gate.posted(calls)])
        self.assertIn("coderabbit-reviews=1101", done.stdout)
        self.assertEqual(12, sum(1 for c in calls if any("pulls/7/reviews" in a for a in c)))

    def test_renovate_commits_that_do_not_end_at_the_head_are_not_exempt(self):
        routes = {f"repos/{REPO}/pulls/7/commits": [commit("renovate[bot]"), commit("renovate[bot]", OLDER)]}

        post, out = self.judged(pull=pr(author="renovate[bot]", commits=2), extra_routes=routes)

        self.assertEqual("failure", post["state"])
        self.assertIn("the commits read end at bbbbbbb, not the head aaaaaaa", out)

    def test_another_bot_is_not_exempt(self):
        commits = {f"repos/{REPO}/pulls/7/commits": [commit("dependabot[bot]")]}

        post, out = self.judged(pull=pr(author="dependabot[bot]", commits=1), extra_routes=commits)

        self.assertEqual("failure", post["state"])
        self.assertIn("author=dependabot[bot];", out)

    def test_only_renovate_s_prs_have_their_commits_read(self):
        done, calls = Gate(self, reviews=[review(HEAD)]).run()

        self.assertFalse(any("pulls/7/commits" in a for c in calls for a in c), calls)

    def test_a_full_coderabbit_review_on_the_head_passes(self):
        post, out = self.judged(reviews=[review(HEAD)])
        self.assertEqual("success", post["state"])
        self.assertIn("CodeRabbit reviewed aaaaaaa", post["description"])
        self.assertIn("1 full CodeRabbit review(s) on the head", out)

    def test_a_coderabbit_reply_stamped_with_the_head_does_not_count(self):
        for body in (REPLY, "", None, "## Review comments only", "<!-- actionable-findings-layout:v1 --> only"):
            with self.subTest(body=body):
                post, out = self.judged(
                    reviews=[review(HEAD, body=body)],
                    runs=[check(conclusion="skipped", title="Review skipped", summary="Review skipped")],
                )
                self.assertEqual("failure", post["state"])
                self.assertIn("1 CodeRabbit review(s) on the head lack its full-review markers", out)

    def test_a_review_on_an_older_commit_only_fails(self):
        skipped = check(conclusion="skipped", title="Review skipped", summary="Review skipped")
        post, out = self.judged(reviews=[review(OLDER)], runs=[skipped])
        self.assertEqual("failure", post["state"])
        self.assertIn("comment @coderabbitai review", post["description"])
        self.assertIn("coderabbit-reviews=1 (on commits ['bbbbbbb'])", out)

    def test_a_review_on_the_head_by_someone_else_does_not_count(self):
        for login in ("dewijones92", "coderabbitai-x[bot]", "coderabbitai", "not-coderabbitai[bot]"):
            with self.subTest(login=login):
                post, out = self.judged(reviews=[review(HEAD, login=login)])
                self.assertEqual("failure", post["state"])
                self.assertIn("coderabbit-reviews=0", out)

    def test_a_successful_check_saying_review_completed_passes(self):
        post, _ = self.judged(runs=[check(title="CodeRabbit", summary="## Review completed\nNo actionable comments")])
        self.assertEqual("success", post["state"])
        self.assertIn("CodeRabbit finished reviewing aaaaaaa", post["description"])

    def test_the_live_shape_of_a_good_run_passes(self):
        post, out = self.judged(runs=[check(title="Finished", summary=COMPLETED)])
        self.assertEqual("success", post["state"])
        self.assertIn("(Finished)", post["description"])
        self.assertIn("concluded success with 'Review completed'", out)

    def test_a_successful_check_titled_finished_without_review_completed_does_not_count(self):
        for summary in ("", "Result: Success", "Finished"):
            with self.subTest(summary=summary):
                post, _ = self.judged(runs=[check(title="Finished", summary=summary)])
                self.assertEqual("failure", post["state"])

    def test_a_skipped_check_fails_even_when_it_says_review_completed(self):
        post, out = self.judged(runs=[check(conclusion="skipped", title="Review skipped", summary=COMPLETED)])
        self.assertEqual("failure", post["state"])
        self.assertIn("conclusion=skipped", out)

    def test_a_rate_limited_check_fails_even_when_it_says_review_completed(self):
        for conclusion in ("neutral", "failure", "cancelled", "timed_out", "action_required", "stale"):
            with self.subTest(conclusion=conclusion):
                runs = [check(conclusion=conclusion, title="Review rate limited", summary=f"{COMPLETED} earlier")]
                post, out = self.judged(runs=runs)
                self.assertEqual("failure", post["state"])
                self.assertIn(f"conclusion={conclusion}", out)

    def test_a_successful_check_that_says_nothing_of_a_review_does_not_count(self):
        post, _ = self.judged(runs=[check(title="Review skipped", summary="Auto reviews are disabled")])
        self.assertEqual("failure", post["state"])

    def test_a_check_from_another_app_named_coderabbit_does_not_count(self):
        post, _ = self.judged(runs=[check(app="someone-else", title="Finished")])
        self.assertEqual("failure", post["state"])

    def test_a_check_in_progress_is_pending(self):
        post, out = self.judged(runs=[check(status="in_progress", conclusion=None, title="Reviewing")])
        self.assertEqual("pending", post["state"])
        self.assertIn("CodeRabbit is reviewing aaaaaaa", post["description"])

    def test_an_unfinished_check_is_pending_only_for_its_first_30_minutes(self):
        cases = (
            ("in_progress", 29, None, "pending"),
            ("in_progress", 31, None, "failure"),
            ("queued", None, 29, "pending"),
            ("queued", None, 31, "failure"),
            ("queued", None, None, "failure"),
        )
        for status, started, created, expected in cases:
            with self.subTest(status=status, started=started, created=created):
                run = check(status=status, conclusion=None, title="Reviewing", started=started, created=created)
                limited = "Review rate limited"
                rate_limited = check(conclusion="neutral", title=limited, summary=limited, id=2)

                post, out = self.judged(runs=[run, rate_limited])

                self.assertEqual(expected, post["state"])
                if expected == "failure":
                    self.assertIn("ignored 1 unfinished CodeRabbit run(s) going for more than 30 min", out)
                    self.assertIn("comment @coderabbitai review", post["description"])
                else:
                    self.assertNotIn("ignored", out)

    def test_how_long_an_unfinished_check_is_waited_for_can_be_set(self):
        run = check(status="in_progress", conclusion=None, title="Reviewing", started=45)

        done, calls = Gate(self, runs=[run]).run(AI_REVIEW_PENDING_MINUTES="60")
        self.assertEqual(["pending"], [p["state"] for p in Gate.posted(calls)])
        self.assertIn("pending-for-at-most=60min", done.stdout)

        done, calls = Gate(self, runs=[run]).run()
        self.assertEqual(["failure"], [p["state"] for p in Gate.posted(calls)])
        self.assertIn("pending-for-at-most=30min", done.stdout)

    def test_a_pending_limit_that_is_not_a_whole_number_stops_the_job(self):
        for value in ("half an hour", "-5", "1.5"):
            with self.subTest(value=value):
                done, calls = Gate(self).run(AI_REVIEW_PENDING_MINUTES=value)

                self.assertEqual(2, done.returncode, done.stdout + done.stderr)
                self.assertIn("AI_REVIEW_PENDING_MINUTES", done.stdout)
                self.assertEqual([], calls)

    def test_a_finished_check_wins_over_one_still_running(self):
        post, _ = self.judged(runs=[check(status="queued", conclusion=None, id=2), check(title="Finished")])
        self.assertEqual("success", post["state"])

    def test_nothing_at_all_fails_and_says_what_to_do(self):
        post, out = self.judged()
        self.assertEqual("failure", post["state"])
        self.assertEqual(
            "CodeRabbit has not reviewed aaaaaaa: comment @coderabbitai review on the PR", post["description"]
        )
        self.assertIn("no CodeRabbit check run", out)
        self.assertIn("-> AI review=failure", out)


class PathFiltersTest(unittest.TestCase):

    judged = GateRulesTest.judged

    def test_a_pr_whose_every_file_is_filtered_out_passes(self):
        files = changed(
            "gradle/wrapper/gradle-wrapper.jar",
            "pnpm-lock.yaml",
            "aerarium/web/pnpm-lock.yaml",
            "config/cpd/baseline.txt",
            "app/src/main/jniLibs/arm64-v8a/libffmpeg.so",
        )

        post, out = self.judged(runs=[check(conclusion="skipped", title="Review skipped")], extra_routes=files)

        self.assertEqual("success", post["state"])
        self.assertEqual(
            "Nothing for CodeRabbit to review in aaaaaaa: every changed file is filtered out", post["description"]
        )
        self.assertIn("nothing-to-review=True", out)
        self.assertIn("pnpm-lock.yaml by **/pnpm-lock.yaml", out)
        self.assertIn(".coderabbit.yaml at base ccccccc: 4 exclusion(s)", out)

    def test_one_reviewable_file_among_filtered_ones_still_needs_a_review(self):
        files = changed(
            "gradle/wrapper/gradle-wrapper.properties",
            "pnpm-lock.yaml",
            "gradle/libs.versions.toml",
        )

        post, out = self.judged(extra_routes=files)

        self.assertEqual("failure", post["state"])
        self.assertIn("comment @coderabbitai review", post["description"])
        self.assertIn("1 of 3 changed path(s) left to review, first 'gradle/libs.versions.toml'", out)

    def test_a_file_moved_from_a_reviewed_path_to_an_excluded_one_still_needs_a_review(self):
        moved = {
            f"repos/{REPO}/pulls/7/files": [
                {
                    "filename": "app/src/main/jniLibs/arm64-v8a/PlaybackQueue.kt",
                    "previous_filename": "core/data/src/main/kotlin/PlaybackQueue.kt",
                    "status": "renamed",
                }
            ]
        }

        post, out = self.judged(extra_routes=moved)

        self.assertEqual("failure", post["state"])
        self.assertIn(
            "1 of 2 changed path(s) left to review, first "
            "'core/data/src/main/kotlin/PlaybackQueue.kt' (1 rename(s)",
            out,
        )

    def test_a_rename_between_excluded_paths_is_still_filtered_out(self):
        moved = {
            f"repos/{REPO}/pulls/7/files": [
                {
                    "filename": "app/src/main/jniLibs/x86_64/libffmpeg.so",
                    "previous_filename": "app/src/main/jniLibs/arm64-v8a/libffmpeg.so",
                    "status": "renamed",
                }
            ]
        }

        post, out = self.judged(extra_routes=moved)

        self.assertEqual("success", post["state"])
        self.assertIn("nothing-to-review=True", out)

    def test_a_filtered_out_pr_sharing_its_head_with_another_open_pr_needs_a_review(self):
        routes = {
            **changed("app/src/main/jniLibs/arm64-v8a/libffmpeg.so"),
            f"repos/{REPO}/pulls": [
                on_head(7),
                on_head(9),
                on_head(3, state="closed"),
                on_head(5, OLDER),
            ],
        }

        post, out = self.judged(extra_routes=routes)

        self.assertEqual("failure", post["state"])
        self.assertIn("comment @coderabbitai review", post["description"])
        self.assertIn("every changed file is filtered out, but open PR(s) [9] share this head commit", out)

    def test_a_filtered_out_pr_sharing_its_head_only_with_closed_or_other_head_prs_passes(self):
        routes = {
            **changed("app/src/main/jniLibs/arm64-v8a/libffmpeg.so"),
            f"repos/{REPO}/pulls": [on_head(7), on_head(3, state="closed"), on_head(5, OLDER)],
        }

        post, _ = self.judged(extra_routes=routes)

        self.assertEqual("success", post["state"])

    def test_a_pr_cannot_filter_out_its_own_files_by_editing_the_config(self):
        routes = {
            **changed(".coderabbit.yaml", "notes/big.lock"),
            **config_at(HEAD, ".coderabbit.yaml", "notes/**"),
        }

        post, out = self.judged(extra_routes=routes)

        self.assertEqual("failure", post["state"])
        self.assertIn("2 of 2 changed path(s) left to review", out)

    def test_no_config_at_the_base_filters_nothing(self):
        routes = {
            **changed("gradle/wrapper/gradle-wrapper.jar"),
            f"repos/{REPO}/contents/.coderabbit.yaml?ref={BASE}": "fail",
        }

        post, out = self.judged(extra_routes=routes)

        self.assertEqual("failure", post["state"])
        self.assertIn("no .coderabbit.yaml at base ccccccc", out)

    def test_a_pr_listing_as_many_files_as_the_script_reads_is_never_taken_as_filtered(self):
        page = changed(*(f"gradle/wrapper/part{i}.jar" for i in range(100)))

        post, out = self.judged(extra_routes=page)

        self.assertEqual("failure", post["state"])
        self.assertIn("1000 changed files, as many as this script reads, so the list may be partial", out)

    def test_a_pr_listing_no_files_is_not_taken_as_filtered(self):
        post, out = self.judged(extra_routes=changed())

        self.assertEqual("failure", post["state"])
        self.assertIn("lists no changed files", out)

    def test_globs_match_the_way_minimatch_does(self):
        sys.path.insert(0, str(SCRIPT.parent))
        import ai_review_gate as gate

        cases = [
            ("**/pnpm-lock.yaml", "pnpm-lock.yaml", True),
            ("**/pnpm-lock.yaml", "a/b/pnpm-lock.yaml", True),
            ("**/pnpm-lock.yaml", "a/pnpm-lock.yaml.bak", False),
            ("gradle/wrapper/**", "gradle/wrapper/a/b.jar", True),
            ("gradle/wrapper/**", "gradle/wrapperx/b.jar", False),
            ("docs/*.md", "docs/a.md", True),
            ("docs/*.md", "docs/a/b.md", False),
            ("config/cpd/baseline.txt", "config/cpd/baseline.txt", True),
            ("config/cpd/baseline.txt", "config/cpd/baseline_txt", False),
        ]
        for pattern, path, expected in cases:
            with self.subTest(pattern=pattern, path=path):
                self.assertEqual(expected, gate.excluded_by(path, [pattern]) is not None)


class GateEventsTest(unittest.TestCase):

    judged = GateRulesTest.judged

    def test_a_check_run_from_another_app_is_ignored(self):
        event = {
            "action": "completed",
            "check_run": {
                "name": "Quality gates + build",
                "app": {"slug": "github-actions"},
                "head_sha": HEAD,
                "pull_requests": [{"number": 7}],
            },
        }

        done, calls = Gate(self).run("check_run", event)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], calls)
        self.assertIn("from app 'github-actions', not 'coderabbitai'; ignored", done.stdout)

    def test_coderabbit_s_check_run_judges_the_prs_it_names(self):
        event = {"action": "completed", "check_run": {"name": "CodeRabbit", "app": {"slug": "coderabbitai"},
                                                     "head_sha": HEAD, "pull_requests": [{"number": 7}],
                                                     "status": "completed", "conclusion": "success"}}

        done, calls = Gate(self, runs=[check(title="Finished")]).run("check_run", event)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["success"], [p["state"] for p in Gate.posted(calls)])

    def test_coderabbit_s_check_run_being_created_gives_a_real_pending(self):
        event = {"action": "created", "check_run": {"name": "CodeRabbit", "app": {"slug": "coderabbitai"},
                                                   "head_sha": HEAD, "pull_requests": [{"number": 7}],
                                                   "status": "in_progress", "conclusion": None}}
        running = check(status="in_progress", conclusion=None, title="Reviewing", summary="")

        done, calls = Gate(self, runs=[running]).run("check_run", event)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["pending"], [p["state"] for p in Gate.posted(calls)])

    def test_coderabbit_s_check_run_naming_no_pr_finds_them_by_head_commit(self):
        event = {"action": "completed", "check_run": {"name": "CodeRabbit", "app": {"slug": "coderabbitai"},
                                                     "head_sha": HEAD, "pull_requests": []}}
        prs = [{"number": 7, "state": "open"}, {"number": 3, "state": "closed"}]
        routes = {f"repos/{REPO}/commits/{HEAD}/pulls": prs}

        done, calls = Gate(self, reviews=[review(HEAD)], extra_routes=routes).run("check_run", event)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("open PRs [7]", done.stdout)
        self.assertEqual(["success"], [p["state"] for p in Gate.posted(calls)])

    def test_a_review_event_judges_its_pr(self):
        event = {"action": "submitted", "pull_request": {"number": 7}, "review": {"user": {"login": CODERABBIT}}}

        done, calls = Gate(self, reviews=[review(HEAD)]).run("pull_request_review", event)

        self.assertEqual(["success"], [p["state"] for p in Gate.posted(calls)])

    def test_a_dispatch_judges_the_pr_it_is_given(self):
        done, calls = Gate(self).run("workflow_dispatch", {"inputs": {"pr": "7"}}, PR_NUMBER="7")

        self.assertEqual(["failure"], [p["state"] for p in Gate.posted(calls)])

    def test_a_dispatch_number_not_written_plainly_stops_before_anything_is_read_or_posted(self):
        for number in ("007", "+7", " 7", "7 ", "-7", "7.0", "seven", "７", "²"):
            with self.subTest(number=number):
                done, calls = Gate(self).run("workflow_dispatch", {"inputs": {"pr": number}}, PR_NUMBER=number)

                self.assertEqual(2, done.returncode, done.stdout + done.stderr)
                self.assertEqual([], calls)
                self.assertIn(f"workflow_dispatch PR number {number!r} is not written plainly", done.stdout)
                self.assertIn(f"ai-review-{number} would not queue behind the PR's own runs", done.stdout)

    def test_a_dispatch_without_a_number_does_nothing_and_says_so(self):
        done, calls = Gate(self).run("workflow_dispatch", {"inputs": {}}, PR_NUMBER="")

        self.assertEqual(0, done.returncode)
        self.assertEqual([], calls)
        self.assertIn("without a PR number", done.stdout)

    def test_a_fork_gets_no_status_and_the_log_says_why(self):
        done, calls = Gate(self, pull=pr(head_repo="someone/fork"), reviews=[review(HEAD)]).run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], Gate.posted(calls))
        self.assertIn("comes from a fork (someone/fork)", done.stdout)
        self.assertIn("cannot pass until Dewi relaxes the ruleset", done.stdout)
        self.assertIn("-> AI review=success", done.stdout)

    def test_a_pr_that_moves_while_it_is_judged_is_judged_again_at_where_it_moved_to(self):
        files = changed("app/src/main/jniLibs/arm64-v8a/libffmpeg.so")
        older = {
            f"repos/{REPO}/commits/{OLDER}/check-runs": {"check_runs": []},
            f"repos/{REPO}/pulls": [on_head(7, OLDER)],
        }
        moved_base = pr()
        moved_base["base"] = {"sha": "e" * 40}
        cases = (
            (pr(head=OLDER), "head aaaaaaa -> bbbbbbb, base ccccccc -> ccccccc", OLDER),
            (moved_base, "head aaaaaaa -> aaaaaaa, base ccccccc -> eeeeeee", HEAD),
        )
        for later, what, judged_head in cases:
            with self.subTest(what=what):
                routes = {**files, **older, f"repos/{REPO}/pulls/7": {"__sequence__": [pr(), later]}}

                done, calls = Gate(self, extra_routes=routes).run()

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                self.assertIn(f"PR #7 moved while it was judged ({what}", done.stdout)
                self.assertIn("AI review=success is not posted and aaaaaaa keeps its pending", done.stdout)
                self.assertIn("PR #7: judging again, attempt 2 of 3", done.stdout)
                verdicts = Gate.posted(calls)
                self.assertEqual([f"repos/{REPO}/statuses/{judged_head}"], [p["path"] for p in verdicts])

    def test_a_pr_that_keeps_moving_is_left_pending_and_says_how_to_re_judge(self):
        moved_base = pr()
        moved_base["base"] = {"sha": "e" * 40}
        routes = {f"repos/{REPO}/pulls/7": {"__sequence__": [pr(), moved_base] * 3}}

        done, calls = Gate(self, extra_routes=routes).run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], Gate.posted(calls))
        self.assertEqual({"pending"}, {p["state"] for p in Gate.judging(calls)})
        self.assertIn("PR #7 kept moving for 3 attempts, so its head stays pending", done.stdout)
        self.assertIn("gh workflow run ai-review.yml -f pr=7", done.stdout)

    def test_an_exemption_is_withdrawn_when_a_peer_reaches_the_head_while_it_is_judged(self):
        routes = {
            **changed("app/src/main/jniLibs/arm64-v8a/libffmpeg.so"),
            f"repos/{REPO}/pulls": {"__sequence__": [[on_head(7)], [on_head(7), on_head(9)]]},
        }

        post, out = self.judged(extra_routes=routes)

        self.assertEqual("failure", post["state"])
        self.assertIn("comment @coderabbitai review", post["description"])
        self.assertIn("open PR(s) [9] reached head aaaaaaa while it was judged, so the exemption is withdrawn", out)

    def test_a_renovate_exemption_is_withdrawn_when_a_peer_reaches_the_head(self):
        routes = {
            f"repos/{REPO}/pulls/7/commits": [commit("renovate[bot]")],
            f"repos/{REPO}/pulls": {"__sequence__": [[on_head(7)], [on_head(7), on_head(9)]]},
        }

        post, out = self.judged(pull=pr(author="renovate[bot]", commits=1), extra_routes=routes)

        self.assertEqual("failure", post["state"])
        self.assertIn("so the exemption is withdrawn", out)

    def test_an_exemption_is_posted_over_when_a_peer_reaches_the_head_as_it_is_posted(self):
        late_peer = {"__sequence__": [[on_head(7)], [on_head(7)], [on_head(7), on_head(9)]]}
        cases = (
            ("path filters", pr(), changed("app/src/main/jniLibs/arm64-v8a/libffmpeg.so")),
            ("renovate", pr(author="renovate[bot]", commits=1), {}),
        )
        for name, pull, files in cases:
            with self.subTest(exemption=name):
                routes = {**files, f"repos/{REPO}/pulls": late_peer}

                done, calls = Gate(self, pull=pull, extra_routes=routes).run()

                self.assertEqual(0, done.returncode, done.stdout + done.stderr)
                verdicts = Gate.posted(calls)
                self.assertEqual([f"repos/{REPO}/statuses/{HEAD}"] * 2, [p["path"] for p in verdicts])
                self.assertEqual(["success", "failure"], [p["state"] for p in verdicts])
                self.assertIn("open PR(s) [9] reached head aaaaaaa as its exemption was posted", done.stdout)

    def test_an_exemption_left_up_by_a_failed_withdrawal_fails_the_job_and_says_so(self):
        cases = (
            (
                "the withdrawal",
                {"__sequence__": [[on_head(7)], [on_head(7)], [on_head(7), on_head(9)]]},
                {"__sequence__": ["ok", "ok", "fail"]},
                "withdrawing it for open PR(s) [9] failed",
            ),
            (
                "the lookup after posting",
                {"__sequence__": [[on_head(7)], [on_head(7)], "fail"]},
                "ok",
                "listing the open PRs on that head afterwards failed",
            ),
        )
        for name, peers, posts, said in cases:
            with self.subTest(failed=name):
                routes = {
                    **changed("app/src/main/jniLibs/arm64-v8a/libffmpeg.so"),
                    f"repos/{REPO}/pulls": peers,
                    f"POST repos/{REPO}/statuses/{HEAD}": posts,
                }

                done, calls = Gate(self, extra_routes=routes).run()

                self.assertEqual(1, done.returncode, done.stdout + done.stderr)
                self.assertIn("PR #7's exemption put AI review=success on aaaaaaa, and " + said, done.stdout)
                self.assertIn("::error::PR #7's exemption put AI review=success", done.stdout)
                self.assertNotIn("the status is left pending", done.stdout)

    def test_an_open_peer_on_a_head_already_on_the_default_branch_still_counts(self):
        routes = {
            **changed("app/src/main/jniLibs/arm64-v8a/libffmpeg.so"),
            f"repos/{REPO}/commits/{HEAD}/pulls": [on_head(3, state="closed")],
            f"repos/{REPO}/pulls": [on_head(7), on_head(12)],
        }

        post, out = self.judged(extra_routes=routes)

        self.assertEqual("failure", post["state"])
        self.assertIn("open PR(s) [12] share this head commit", out)

    def test_a_peer_listed_after_a_thousand_other_open_prs_still_counts(self):
        others = [[on_head(100 + 100 * page + i, OLDER) for i in range(100)] for page in range(10)]
        routes = {
            **changed("app/src/main/jniLibs/arm64-v8a/libffmpeg.so"),
            f"repos/{REPO}/pulls": {"__pages__": others + [[on_head(7), on_head(12)]]},
        }

        post, out = self.judged(extra_routes=routes)

        self.assertEqual("failure", post["state"])
        self.assertIn("open PR(s) [12] share this head commit", out)

    def test_peers_on_the_event_s_head_are_judged_when_only_the_last_reread_sees_the_pr_leave(self):
        event = {
            "action": "synchronize",
            "pull_request": {"number": 7, "state": "open", "head": {"sha": HEAD, "repo": {"full_name": REPO}}},
        }
        moved_base = pr()
        moved_base["base"] = {"sha": "e" * 40}
        routes = {
            f"repos/{REPO}/pulls/7": {"__sequence__": [pr(), moved_base, pr(), moved_base, pr(), pr(head=OLDER)]},
            f"repos/{REPO}/pulls": [on_head(7, OLDER), on_head(12, HEAD)],
            f"repos/{REPO}/pulls/12": pr(number=12),
            f"repos/{REPO}/pulls/12/reviews": [review(HEAD)],
        }

        done, calls = Gate(self, extra_routes=routes).run("pull_request", event)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("PR #7 left aaaaaaa by its final read (head bbbbbbb, open)", done.stdout)
        self.assertIn("open PR(s) [12] on aaaaaaa are judged again", done.stdout)
        verdicts = {p["path"]: p["state"] for p in Gate.posted(calls)}
        self.assertEqual({f"repos/{REPO}/statuses/{HEAD}": "success"}, verdicts)
        self.assertIn(f"repos/{REPO}/statuses/{OLDER}", [p["path"] for p in Gate.judging(calls)])

    def test_a_pr_that_moves_to_a_new_head_on_its_last_attempt_leaves_that_head_pending(self):
        heads = [HEAD, OLDER, "d" * 40, "e" * 40]
        reads = [pr(head=heads[0])]
        for head in heads[1:-1]:
            reads += [pr(head=head), pr(head=head)]
        reads.append(pr(head=heads[-1]))
        routes = {
            f"repos/{REPO}/pulls/7": {"__sequence__": reads},
            **{f"repos/{REPO}/commits/{h}/check-runs": {"check_runs": []} for h in heads},
        }

        done, calls = Gate(self, extra_routes=routes).run()

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], Gate.posted(calls))
        self.assertIn(f"repos/{REPO}/statuses/{heads[-1]}", [p["path"] for p in Gate.judging(calls)])
        self.assertIn("PR #7 kept moving for 3 attempts", done.stdout)

    def test_a_pr_that_leaves_the_event_s_head_on_a_later_attempt_still_has_its_peers_judged(self):
        event = {
            "action": "synchronize",
            "pull_request": {"number": 7, "state": "open", "head": {"sha": HEAD, "repo": {"full_name": REPO}}},
        }
        routes = {
            f"repos/{REPO}/pulls/7": {"__sequence__": [pr(), pr(head=OLDER)]},
            f"repos/{REPO}/commits/{OLDER}/check-runs": {"check_runs": []},
            f"repos/{REPO}/pulls": [on_head(7, OLDER), on_head(12, HEAD)],
            f"repos/{REPO}/pulls/12": pr(number=12),
            f"repos/{REPO}/pulls/12/reviews": [review(HEAD)],
        }

        done, calls = Gate(self, reviews=[review(OLDER)], extra_routes=routes).run("pull_request", event)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("PR #7: judging again, attempt 2 of 3", done.stdout)
        self.assertIn("open PR(s) [12] on aaaaaaa are judged again", done.stdout)
        verdicts = {p["path"]: p["state"] for p in Gate.posted(calls)}
        self.assertEqual(
            {f"repos/{REPO}/statuses/{OLDER}": "success", f"repos/{REPO}/statuses/{HEAD}": "success"}, verdicts
        )

    def test_a_check_run_naming_the_pr_puts_pending_up_before_any_read(self):
        listed = {"number": 7, "head": {"sha": HEAD, "repo": {"url": f"https://api.github.com/repos/{REPO}"}}}
        event = {"action": "completed", "check_run": {"name": "CodeRabbit", "app": {"slug": "coderabbitai"},
                                                     "head_sha": HEAD, "pull_requests": [listed]}}

        done, calls = Gate(self, extra_routes={f"repos/{REPO}/pulls/7": "fail"}).run("check_run", event)

        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["POST", "GET"], [c[c.index("-X") + 1] for c in calls])
        self.assertEqual(["pending"], [p["state"] for p in Gate.judging(calls)])

    def test_a_check_run_from_a_fork_puts_no_pending_up(self):
        listed = {"number": 7, "head": {"sha": HEAD, "repo": {"url": "https://api.github.com/repos/someone/fork"}}}
        event = {"action": "completed", "check_run": {"name": "CodeRabbit", "app": {"slug": "coderabbitai"},
                                                     "head_sha": HEAD, "pull_requests": [listed]}}

        done, calls = Gate(self, pull=pr(head_repo="someone/fork")).run("check_run", event)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], Gate.all_posts(calls))

    def test_a_stale_event_re_judges_the_open_pr_it_marked_pending(self):
        event = {
            "action": "synchronize",
            "pull_request": {"number": 7, "state": "open", "head": {"sha": OLDER, "repo": {"full_name": REPO}}},
        }
        routes = {
            f"repos/{REPO}/pulls": [on_head(7, HEAD), on_head(12, OLDER)],
            f"repos/{REPO}/pulls/12": pr(number=12, head=OLDER),
            f"repos/{REPO}/pulls/12/reviews": [review(OLDER)],
            f"repos/{REPO}/commits/{OLDER}/check-runs": {"check_runs": []},
        }

        done, calls = Gate(self, reviews=[review(HEAD)], extra_routes=routes).run("pull_request", event)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("PR #7 is no longer open at bbbbbbb", done.stdout)
        self.assertIn("open PR(s) [12] on bbbbbbb are judged again", done.stdout)
        verdicts = {p["path"]: p["state"] for p in Gate.posted(calls)}
        self.assertEqual(
            {f"repos/{REPO}/statuses/{HEAD}": "success", f"repos/{REPO}/statuses/{OLDER}": "success"}, verdicts
        )

    def test_a_stale_event_puts_pending_on_the_current_head_before_it_looks_for_peers(self):
        event = {
            "action": "synchronize",
            "pull_request": {"number": 7, "state": "open", "head": {"sha": OLDER, "repo": {"full_name": REPO}}},
        }
        routes = {f"repos/{REPO}/pulls": "fail"}

        done, calls = Gate(self, reviews=[review(HEAD)], extra_routes=routes).run("pull_request", event)

        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], Gate.posted(calls))
        self.assertEqual(
            [f"repos/{REPO}/statuses/{OLDER}", f"repos/{REPO}/statuses/{HEAD}"],
            [p["path"] for p in Gate.judging(calls)],
        )

    def test_a_peer_judged_on_another_prs_run_is_never_posted_an_exemption(self):
        event = {
            "action": "synchronize",
            "pull_request": {"number": 7, "state": "open", "head": {"sha": OLDER, "repo": {"full_name": REPO}}},
        }
        routes = {
            f"repos/{REPO}/pulls": [on_head(7, HEAD), on_head(12, OLDER)],
            f"repos/{REPO}/pulls/12": pr(number=12, head=OLDER),
            f"repos/{REPO}/pulls/12/reviews": [],
            f"repos/{REPO}/pulls/12/files": [{"filename": "app/src/main/jniLibs/arm64-v8a/libffmpeg.so"}],
            f"repos/{REPO}/commits/{OLDER}/check-runs": {"check_runs": []},
        }

        done, calls = Gate(self, reviews=[review(HEAD)], extra_routes=routes).run("pull_request", event)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        verdicts = {p["path"]: p["state"] for p in Gate.posted(calls)}
        self.assertEqual(
            {f"repos/{REPO}/statuses/{HEAD}": "success", f"repos/{REPO}/statuses/{OLDER}": "failure"}, verdicts
        )
        self.assertIn("PR #12 is judged on another PR's run, so its exemption is not posted", done.stdout)
        self.assertIn("gh workflow run ai-review.yml -f pr=12", done.stdout)

    def test_an_edit_judges_the_pr_against_its_current_base(self):
        event = {"action": "edited", "pull_request": {"number": 7}, "changes": {"base": {"ref": {"from": "feat/x"}}}}

        done, calls = Gate(self).run("pull_request", event)

        self.assertEqual(["failure"], [p["state"] for p in Gate.posted(calls)])
        self.assertIn(f"repos/{REPO}/contents/.coderabbit.yaml?ref={BASE}", [a for c in calls for a in c])

    def test_a_closed_pr_gets_no_status(self):
        done, calls = Gate(self, pull=pr(state="closed")).run()

        self.assertEqual([], Gate.posted(calls))
        self.assertIn("is closed; no status set", done.stdout)

    def test_a_failed_api_call_fails_the_job_and_leaves_pending(self):
        done, calls = Gate(self, extra_routes={f"repos/{REPO}/pulls/7/reviews": "fail"}).run()

        self.assertEqual(1, done.returncode)
        self.assertEqual([], Gate.posted(calls))
        self.assertEqual(["pending"], [p["state"] for p in Gate.judging(calls)])
        self.assertIn("an API call failed, so the status is left pending", done.stdout)

    def test_an_api_error_mid_run_leaves_pending_where_an_exemption_was_green(self):
        shared_later = {
            **changed("app/src/main/jniLibs/arm64-v8a/libffmpeg.so"),
            f"repos/{REPO}/pulls": "fail",
        }
        event = {
            "action": "opened",
            "pull_request": {"number": 7, "state": "open", "head": {"sha": HEAD, "repo": {"full_name": REPO}}},
        }

        done, calls = Gate(self, extra_routes=shared_later).run("pull_request", event)

        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        posts = Gate.all_posts(calls)
        self.assertEqual([("pending", f"{JUDGING} aaaaaaa")], [(p["state"], p["description"]) for p in posts])
        self.assertEqual("POST", calls[0][calls[0].index("-X") + 1])
        self.assertEqual(f"repos/{REPO}/statuses/{HEAD}", posts[0]["path"])

    def test_pending_goes_up_before_any_read_when_the_event_names_the_head(self):
        event = {
            "action": "synchronize",
            "pull_request": {"number": 7, "state": "open", "head": {"sha": HEAD, "repo": {"full_name": REPO}}},
        }

        done, calls = Gate(self, extra_routes={f"repos/{REPO}/pulls/7": "fail"}).run("pull_request", event)

        self.assertEqual(1, done.returncode, done.stdout + done.stderr)
        self.assertEqual(["pending"], [p["state"] for p in Gate.judging(calls)])
        self.assertEqual(["POST", "GET"], [c[c.index("-X") + 1] for c in calls])

    def test_a_fork_event_gets_no_pending_either(self):
        event = {
            "action": "synchronize",
            "pull_request": {
                "number": 7,
                "state": "open",
                "head": {"sha": HEAD, "repo": {"full_name": "someone/fork"}},
            },
        }

        done, calls = Gate(self, pull=pr(head_repo="someone/fork"), reviews=[review(HEAD)]).run("pull_request", event)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual([], Gate.all_posts(calls))

    def test_a_refused_status_post_fails_the_job(self):
        routes = {f"POST repos/{REPO}/statuses/{HEAD}": "fail"}

        done, calls = Gate(self, extra_routes=routes).run()

        self.assertEqual(1, done.returncode)
        self.assertIn("Resource not accessible by integration", done.stdout)

    def test_it_says_what_it_needs_when_run_without_the_context(self):
        done, _ = Gate(self).run(COMMIT_STATUS_CONTEXT="")

        self.assertEqual(2, done.returncode)
        self.assertIn("needs GITHUB_REPOSITORY, COMMIT_STATUS_CONTEXT", done.stdout)


class WorkflowTest(unittest.TestCase):

    def test_the_workflow_posts_the_context_the_ruleset_requires_and_its_job_has_another_name(self):
        root = SCRIPT.resolve().parents[2]
        workflow = (root / ".github/workflows/ai-review.yml").read_text()
        ruleset = json.loads((root / ".github/rulesets/main.json").read_text())
        required = [
            c["context"]
            for rule in ruleset["rules"] if rule["type"] == "required_status_checks"
            for c in rule["parameters"]["required_status_checks"]
        ]
        config = yaml.safe_load((root / ".coderabbit.yaml").read_text())
        exclusions = [f[1:] for f in config["reviews"]["path_filters"] if f.startswith("!")]

        self.assertIn(f"COMMIT_STATUS_CONTEXT: {CONTEXT}", workflow)
        self.assertIn(CONTEXT, required)
        self.assertIn("    name: Set the AI review status\n", workflow)
        self.assertNotIn(f"    name: {CONTEXT}\n", workflow)
        self.assertIn("statuses: write", workflow)
        self.assertIn("types: [opened, edited, synchronize, reopened, ready_for_review]", workflow)
        self.assertEqual(sorted(REAL_EXCLUSIONS), sorted(exclusions))
        self.assertIn("types: [created, completed]", workflow)
        self.assertIn("github.event.check_run.app.slug == 'coderabbitai'", workflow)
        self.assertIn("python3 tools/ci/ai_review_gate.py", workflow)


if __name__ == "__main__":
    unittest.main()
