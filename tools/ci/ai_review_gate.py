#!/usr/bin/env python3
"""Sets the `AI review` commit status on a pull request's head: has CodeRabbit reviewed this commit? (ADR 248)

Run by .github/workflows/ai-review.yml on pull_request (edited too, so a retarget is judged against the new base),
pull_request_review, check_run (created and completed) and workflow_dispatch. It reads the event from
GITHUB_EVENT_NAME and GITHUB_EVENT_PATH (PR_NUMBER for workflow_dispatch), asks the API through `gh`, and posts
the status named by COMMIT_STATUS_CONTEXT. It exits 0 whatever the status says; 1 when an API call fails, 2 when it is
run without what it needs. A failure after an exemption's success is posted, while checking for or withdrawing it from
a PR that shares the head, leaves that success up, so it is logged as such and as an `::error::`, never as pending.

The primary signal is CodeRabbit's own check run on the head (app `coderabbitai`): conclusion `success` and a summary
containing "Review completed" ("Result: Success - Review completed"). A skipped run ("Review skipped") or a rate-limited
one (`neutral`, "Review rate limited") does not count, whatever its text. A `coderabbitai[bot]` review whose commit is
the head counts only when its body carries both of CodeRabbit's full-review markers (FULL_REVIEW_MARKERS), so a chat
reply stamped with the head never passes. Renovate's PR is exempt only when renovate[bot] wrote every commit on it.
Neither exemption (Renovate, or path filters below) is granted while another open PR has the same head commit, since
the status is per commit and would speak for that PR's diff too, and an exemption is withdrawn if such a PR appears
before the verdict is posted, or posted over if one appears as it is posted. The PRs on a head are found by listing
every open PR, to the last page, and matching the head SHA: commits/<sha>/pulls leaves open PRs out once the commit is
on the default branch. Renovate's commits must end at the head. Reviews are read to the last page. Every run posts
pending on the head before judging: before any read when the event names the head (pull_request, pull_request_review,
or a CodeRabbit check_run listing the PR), otherwise just after reading the PR, so a run that fails after that leaves
pending, never an earlier success; a current head the event did not name gets pending straight after the PR read. If
the PR has left the head the event named, on any attempt and also when only the final reread sees it go, the open PRs
still on that head are judged again, but never posted an exemption, which only their own runs post. The PR is read
again just before the verdict is posted; when its head or base moved meanwhile it is judged again, up to JUDGE_ATTEMPTS
times, the head it moved to is marked pending, and a PR still moving after that is left pending.
An unfinished run (queued or in_progress) makes the status pending only while its started_at (created_at when it has
not started) is at most 30 minutes old (AI_REVIEW_PENDING_MINUTES); an older one, or one of unknown age, is taken as
abandoned, ignored and logged, so it cannot hold the status at pending for ever.

A PR whose every changed file matches a `!` entry of `reviews.path_filters` in .coderabbit.yaml passes too, because
CodeRabbit answers "No files to review" and posts nothing; a renamed file must be excluded under both its new and its
previous name. The filters are read at the PR's BASE commit, so a PR that
only edits the config cannot widen its own exclusions; a process guard, not a security boundary, since on pull_request
the PR's own copy of this script runs. Globs follow minimatch for `*` (within one directory), `**` (across them, and
a leading `**/` also at the top level) and `?`; there are no braces, character classes, negation inside a pattern or
dotfile rules, and a pattern matches the whole path, never a base name alone. CodeRabbit's own matcher was not
read, so a pattern using those may be judged differently: keep the `!` entries to the plain forms. A PR listing 1000
files or more (the most this script reads) is never taken as filtered.

Run the tests: python3 tools/ci/ai_review_gate_test.py
"""
import base64
import json
import os
import re
import subprocess
import sys
from datetime import datetime, timezone

import yaml

CONFIG = ".coderabbit.yaml"
CODERABBIT_LOGIN = "coderabbitai[bot]"
CODERABBIT_APP = "coderabbitai"
CODERABBIT_CHECK = "CodeRabbit"
RENOVATE_LOGIN = "renovate[bot]"
REVIEWED_SUMMARY = "Review completed"
FULL_REVIEW_MARKERS = ("<!-- actionable-findings-layout:v1 -->", "## Review comments")
PAGE = 100
MAX_PAGES = 10
MAX_DESCRIPTION = 140
JUDGING = "Judging whether CodeRabbit has reviewed"
JUDGE_ATTEMPTS = 3
PENDING_MINUTES_ENV = "AI_REVIEW_PENDING_MINUTES"
PENDING_MINUTES = 30
MAX_LISTED_COMMITS = 250


class ApiFailed(Exception):
    pass


class BadInput(Exception):
    pass


class ExemptionNotWithdrawn(Exception):
    pass


def canonical_number(number: str) -> bool:
    return number.isascii() and number.isdigit() and number == str(int(number))


def log(message: str) -> None:
    print(f"dewidebug ai-review: {message}", flush=True)


def gh_api(path: str, *fields: str, method: str = "GET", missing_ok: bool = False):
    args = ["gh", "api", "-X", method, path]
    for field in fields:
        args += ["-f", field]
    result = subprocess.run(args, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        if missing_ok and "404" in result.stderr:
            return None
        raise ApiFailed(f"gh api -X {method} {path} exited {result.returncode}: {result.stderr.strip()[:300]}")
    try:
        return json.loads(result.stdout or "null")
    except json.JSONDecodeError as error:
        raise ApiFailed(f"gh api -X {method} {path} answered something that is not JSON ({error})") from error


def gh_pages(path: str, max_pages: int | None = MAX_PAGES) -> list:
    items = []
    page = 1
    while max_pages is None or page <= max_pages:
        joiner = "&" if "?" in path else "?"
        batch = gh_api(f"{path}{joiner}per_page={PAGE}&page={page}") or []
        items += batch
        if len(batch) < PAGE:
            break
        page += 1
    return items


def short(sha: str) -> str:
    return (sha or "")[:7]


def glob_regex(pattern: str) -> re.Pattern:
    out, i = "", 0
    while i < len(pattern):
        if pattern.startswith("**/", i):
            out, i = out + "(?:.*/)?", i + 3
        elif pattern.startswith("**", i):
            out, i = out + ".*", i + 2
        elif pattern[i] == "*":
            out, i = out + "[^/]*", i + 1
        elif pattern[i] == "?":
            out, i = out + "[^/]", i + 1
        else:
            out, i = out + re.escape(pattern[i]), i + 1
    return re.compile(out)


def excluded_by(path: str, exclusions: list[str]) -> str | None:
    return next((p for p in exclusions if glob_regex(p).fullmatch(path)), None)


def base_exclusions(repo: str, base: str) -> tuple[list[str], str]:
    """The `!` entries of reviews.path_filters in .coderabbit.yaml at the PR's base commit, and where they came from."""
    found = gh_api(f"repos/{repo}/contents/{CONFIG}?ref={base}", missing_ok=True)
    if not found:
        return [], f"no {CONFIG} at base {short(base)}"
    try:
        config = yaml.safe_load(base64.b64decode(found.get("content") or "").decode("utf-8")) or {}
    except (yaml.YAMLError, ValueError) as error:
        return [], f"{CONFIG} at base {short(base)} could not be read ({type(error).__name__}: {error})"
    filters = ((config.get("reviews") or {}).get("path_filters") or []) if isinstance(config, dict) else []
    exclusions = [f[1:] for f in filters if isinstance(f, str) and f.startswith("!")]
    return exclusions, f"{CONFIG} at base {short(base)}: {len(exclusions)} exclusion(s) {exclusions}"


def nothing_to_review(repo: str, pr: dict) -> tuple[bool, str]:
    """True when every file the PR changes is one CodeRabbit is told to skip, so it says "No files to review"."""
    exclusions, source = base_exclusions(repo, pr["base"]["sha"])
    entries = gh_pages(f"repos/{repo}/pulls/{pr['number']}/files")
    files = [f.get("filename") or "" for f in entries]
    if not files:
        return False, f"the PR lists no changed files, so nothing is known to be filtered ({source})"
    if len(files) >= PAGE * MAX_PAGES:
        return False, f"{len(files)} changed files, as many as this script reads, so the list may be partial ({source})"
    paths = [p for f in entries for p in (f.get("filename") or "", f.get("previous_filename")) if p is not None]
    left = [p for p in paths if not excluded_by(p, exclusions)]
    if left:
        renamed = sum(1 for f in entries if f.get("previous_filename"))
        return False, (
            f"{len(left)} of {len(paths)} changed path(s) left to review, first {left[0]!r} "
            f"({renamed} rename(s), both of whose paths count; {source})"
        )
    shown = ", ".join(f"{f} by {excluded_by(f, exclusions)}" for f in files[:5])
    return True, f"all {len(files)} changed file(s) are excluded from review ({shown}; {source})"


def counted_as_reviewed(run: dict) -> bool:
    summary = (run.get("output") or {}).get("summary") or ""
    return run.get("conclusion") == "success" and REVIEWED_SUMMARY in summary


def full_review(review: dict) -> bool:
    body = review.get("body") or ""
    return all(marker in body for marker in FULL_REVIEW_MARKERS)


def described(run: dict) -> str:
    title = ((run.get("output") or {}).get("title") or "").replace("\n", " ")[:60]
    return f"id={run.get('id')} status={run.get('status')} conclusion={run.get('conclusion')} title={title!r}"


def minutes_unfinished(run: dict, now: datetime) -> float | None:
    """How long an unfinished run has been going, from `started_at`, or `created_at` when it has not started."""
    stamp = run.get("started_at") or run.get("created_at") or ""
    try:
        since = datetime.fromisoformat(stamp.replace("Z", "+00:00"))
    except (TypeError, ValueError):
        return None
    if since.tzinfo is None:
        return None
    return (now - since).total_seconds() / 60


def still_going(runs: list, now: datetime, pending_minutes: int) -> tuple[list, list]:
    """Unfinished runs, split into those young enough to wait for and those abandoned (too old, or of unknown age)."""
    live, abandoned = [], []
    for run in runs:
        if run.get("status") == "completed":
            continue
        age = minutes_unfinished(run, now)
        (live if age is not None and age <= pending_minutes else abandoned).append(run)
    return live, abandoned


def by_coderabbit(reviews: list) -> list:
    return [r for r in reviews if (r.get("user") or {}).get("login") == CODERABBIT_LOGIN]


def renovate_only(pr: dict, commits: list) -> tuple[bool, str]:
    """True when Renovate opened the PR and wrote every commit on it, so nobody else's code rides on its exemption."""
    author = (pr.get("user") or {}).get("login") or ""
    if author != RENOVATE_LOGIN:
        return False, f"author={author}"
    logins = {(c.get("author") or {}).get("login") or "(no GitHub account)" for c in commits}
    others = sorted(logins - {RENOVATE_LOGIN})
    if not commits:
        return False, "author=renovate[bot] but the PR lists no commits, so it is not exempt"
    if others:
        return False, f"author=renovate[bot] but its {len(commits)} commit(s) include ones by {others}: review needed"
    total = pr.get("commits")
    if total != len(commits):
        return False, (
            f"author=renovate[bot] but {len(commits)} commit(s) were read and the PR says it has {total!r} "
            f"(GitHub lists at most {MAX_LISTED_COMMITS}), so the unread ones cannot be checked: review needed"
        )
    last = commits[-1].get("sha") or ""
    if last != pr["head"]["sha"]:
        return False, (
            f"author=renovate[bot] but the commits read end at {short(last)}, not the head "
            f"{short(pr['head']['sha'])}, so they may belong to another revision: review needed"
        )
    return True, f"author=renovate[bot] and all {len(commits)} commit(s) by renovate[bot]"


def others_on_head(repo: str, number: int, head: str) -> list[int]:
    found = gh_pages(f"repos/{repo}/pulls?state=open", max_pages=None)
    return sorted(
        p["number"]
        for p in found
        if p.get("state") == "open" and p.get("number") != number and ((p.get("head") or {}).get("sha")) == head
    )


def not_exempt_because_shared(shared_with: list) -> str:
    return (
        f"open PR(s) {list(shared_with)} share this head commit and the status is per commit, so an exemption "
        "judged on this PR's diff would certify theirs too: a CodeRabbit review is needed"
    )


def decide(
    pr: dict,
    reviews: list,
    runs: list,
    commits: list = (),
    now: datetime | None = None,
    pending_minutes: int = PENDING_MINUTES,
    shared_with: list = (),
) -> tuple[str, str, str]:
    """(state, description, reason) for the PR's current head."""
    head = pr["head"]["sha"]
    now = now or datetime.now(timezone.utc)
    exempt, who = renovate_only(pr, list(commits))
    if exempt and shared_with:
        who = f"{who}, but {not_exempt_because_shared(shared_with)}"
    elif exempt:
        return "success", "Renovate's PR: exempt, it merges on green checks (ADR 41)", who
    finished = [r for r in runs if counted_as_reviewed(r)]
    if finished:
        title = ((finished[0].get("output") or {}).get("title") or "").replace("\n", " ")[:40]
        return (
            "success",
            f"CodeRabbit finished reviewing {short(head)} ({title})",
            f"{who}; CodeRabbit check run on the head concluded success with '{REVIEWED_SUMMARY}': "
            f"{described(finished[0])}",
        )
    on_head = [r for r in by_coderabbit(reviews) if r.get("commit_id") == head]
    full = [r for r in on_head if full_review(r)]
    if full:
        return (
            "success",
            f"CodeRabbit reviewed {short(head)}",
            f"{who}; {len(full)} full CodeRabbit review(s) on the head, with its review markers "
            f"(states {sorted({r.get('state') for r in full})})",
        )
    if on_head:
        who = f"{who}; {len(on_head)} CodeRabbit review(s) on the head lack its full-review markers (chat replies?)"
    running, abandoned = still_going(runs, now, pending_minutes)
    if abandoned:
        stamps = ", ".join(
            f"{described(r)} started_at={r.get('started_at')} created_at={r.get('created_at')}" for r in abandoned
        )
        who = (
            f"{who}; ignored {len(abandoned)} unfinished CodeRabbit run(s) going for more than {pending_minutes} min "
            f"or of unknown age, taken as abandoned ({stamps})"
        )
    if running:
        return (
            "pending",
            f"CodeRabbit is reviewing {short(head)}",
            f"{who}; CodeRabbit check run still going: {described(running[0])}",
        )
    seen = "; ".join(described(r) for r in runs) or "no CodeRabbit check run"
    return (
        "failure",
        f"CodeRabbit has not reviewed {short(head)}: comment @coderabbitai review on the PR",
        f"{who}; no full CodeRabbit review on the head and no CodeRabbit check that concluded success "
        f"with '{REVIEWED_SUMMARY}' ({seen})",
    )


def pr_numbers(event_name: str, event: dict, repo: str) -> list[int]:
    if event_name in ("pull_request", "pull_request_target", "pull_request_review"):
        return [event["pull_request"]["number"]]
    if event_name == "workflow_dispatch":
        number = os.environ.get("PR_NUMBER", "")
        if not number:
            log(f"workflow_dispatch without a PR number (PR_NUMBER={number!r}); nothing to do")
            return []
        if not canonical_number(number):
            raise BadInput(
                f"workflow_dispatch PR number {number!r} is not written plainly (digits only, no sign, space or "
                f"leading zero): its concurrency group ai-review-{number} would not queue behind the PR's own runs, "
                "so nothing was judged or posted; dispatch again with the bare number"
            )
        return [int(number)]
    if event_name == "check_run":
        run = event.get("check_run") or {}
        app = (run.get("app") or {}).get("slug")
        if app != CODERABBIT_APP:
            log(f"check_run {run.get('name')!r} from app {app!r}, not {CODERABBIT_APP!r}; ignored")
            return []
        listed = [p["number"] for p in run.get("pull_requests") or []]
        if listed:
            log(f"CodeRabbit check run {described(run)} on {short(run.get('head_sha'))}: PRs {listed} from the event")
            return listed
        found = [
            p["number"]
            for p in gh_api(f"repos/{repo}/commits/{run.get('head_sha')}/pulls") or []
            if p.get("state") == "open"
        ]
        log(f"CodeRabbit check run on {short(run.get('head_sha'))} names no PR; by its head commit: open PRs {found}")
        return found
    log(f"event {event_name!r} is not one this gate reads; nothing to do")
    return []


def post_status(repo: str, head: str, state: str, context: str, description: str, target_url: str) -> None:
    gh_api(
        f"repos/{repo}/statuses/{head}",
        f"state={state}",
        f"context={context}",
        f"description={description[:MAX_DESCRIPTION]}",
        f"target_url={target_url}",
        method="POST",
    )
    log(f"posted {context}={state} on {short(head)}: {description[:MAX_DESCRIPTION]}")


def post_judging(repo: str, head: str, context: str, target_url: str) -> None:
    post_status(repo, head, "pending", context, f"{JUDGING} {short(head)}", target_url)


def event_head(event_name: str, event: dict, repo: str, number: int) -> str | None:
    if event_name == "check_run":
        for listed in (event.get("check_run") or {}).get("pull_requests") or []:
            head = listed.get("head") or {}
            url = (head.get("repo") or {}).get("url") or ""
            if listed.get("number") == number and url.endswith(f"/repos/{repo}") and head.get("sha"):
                return head["sha"]
        return None
    if event_name not in ("pull_request", "pull_request_target", "pull_request_review"):
        return None
    pull = event.get("pull_request") or {}
    head = pull.get("head") or {}
    if pull.get("number") != number or pull.get("state", "open") != "open":
        return None
    if ((head.get("repo") or {}).get("full_name")) != repo or not head.get("sha"):
        return None
    return head["sha"]


def judge(
    repo: str,
    number: int,
    context: str,
    target_url: str,
    pending_minutes: int = PENDING_MINUTES,
    hinted_head: str | None = None,
    recovering: bool = False,
) -> tuple[bool, list[int]]:
    if hinted_head:
        post_judging(repo, hinted_head, context, target_url)
    pr = gh_api(f"repos/{repo}/pulls/{number}")
    head = pr["head"]["sha"]
    head_repo = ((pr["head"].get("repo") or {}).get("full_name")) or "(deleted)"
    author = (pr.get("user") or {}).get("login") or ""
    if pr.get("state") == "open" and head != hinted_head and head_repo == repo:
        post_judging(repo, head, context, target_url)
    stranded = []
    if hinted_head and (head != hinted_head or pr.get("state") != "open"):
        stranded = others_on_head(repo, number, hinted_head)
        log(
            f"PR #{number} is no longer open at {short(hinted_head)} (head {short(head)}, {pr.get('state')}), which "
            f"this run marked pending; open PR(s) {stranded} on {short(hinted_head)} are judged again"
        )
    if pr.get("state") != "open":
        log(f"PR #{number} is {pr.get('state')}; no status set")
        return True, stranded
    base = pr["base"]["sha"]
    reviews = gh_pages(f"repos/{repo}/pulls/{number}/reviews", max_pages=None)
    checks = gh_api(f"repos/{repo}/commits/{head}/check-runs?check_name={CODERABBIT_CHECK}&per_page={PAGE}")
    checks = checks or {}
    runs = [r for r in checks.get("check_runs") or [] if (r.get("app") or {}).get("slug") == CODERABBIT_APP]
    commits, shared = [], None
    if author == RENOVATE_LOGIN:
        commits = gh_pages(f"repos/{repo}/pulls/{number}/commits")
        shared = others_on_head(repo, number, head)
    state, description, reason = decide(
        pr, reviews, runs, commits, pending_minutes=pending_minutes, shared_with=shared or []
    )
    unexempted = decide(pr, reviews, runs, (), pending_minutes=pending_minutes)
    exempted = state == "success" and unexempted[0] != "success"
    if state == "failure":
        skipped, why = nothing_to_review(repo, pr)
        log(f"PR #{number} files against CodeRabbit's path filters: nothing-to-review={skipped} ({why})")
        if skipped:
            shared = others_on_head(repo, number, head) if shared is None else shared
            if shared:
                reason = f"{reason}; every changed file is filtered out, but {not_exempt_because_shared(shared)}"
            else:
                state, reason = "success", f"{why}; CodeRabbit says 'No files to review' for such a PR"
                description = f"Nothing for CodeRabbit to review in {short(head)}: every changed file is filtered out"
                exempted = True
    description = description[:MAX_DESCRIPTION]
    theirs = by_coderabbit(reviews)
    log(
        f"PR #{number} head={head} author={author} head-repo={head_repo} "
        f"coderabbit-reviews={len(theirs)} (on commits {sorted({short(r.get('commit_id')) for r in theirs})}) "
        f"coderabbit-check-runs={len(runs)} -> {context}={state} ({reason})"
    )
    if head_repo != repo:
        log(
            f"PR #{number} comes from a fork ({head_repo}): this run's token cannot post statuses, so {context} "
            f"is not set and the PR cannot pass until Dewi relaxes the ruleset (ADR 248)"
        )
        return True, stranded
    again = gh_api(f"repos/{repo}/pulls/{number}")
    head_now, base_now = again["head"]["sha"], again["base"]["sha"]
    if (head_now, base_now) != (head, base):
        log(
            f"PR #{number} moved while it was judged (head {short(head)} -> {short(head_now)}, base {short(base)} -> "
            f"{short(base_now)}), so what was read may mix revisions: {context}={state} is not posted and "
            f"{short(head)} keeps its pending"
        )
        head_repo_now = ((again["head"].get("repo") or {}).get("full_name")) or "(deleted)"
        if again.get("state") == "open" and head_now != head and head_repo_now == repo:
            post_judging(repo, head_now, context, target_url)
        if hinted_head and head == hinted_head and (head_now != hinted_head or again.get("state") != "open"):
            stranded = others_on_head(repo, number, hinted_head)
            log(
                f"PR #{number} left {short(hinted_head)} by its final read (head {short(head_now)}, "
                f"{again.get('state')}), which this run marked pending; open PR(s) {stranded} on "
                f"{short(hinted_head)} are judged again"
            )
        return False, stranded
    if exempted and recovering:
        state, description, reason = unexempted
        description = description[:MAX_DESCRIPTION]
        log(
            f"PR #{number} is judged on another PR's run, so its exemption is not posted: {context}={state} "
            f"instead ({reason}); its own runs post the exemption, or gh workflow run ai-review.yml -f pr={number}"
        )
    elif exempted:
        peers = others_on_head(repo, number, head)
        if peers:
            state, description, reason = unexempted
            description = description[:MAX_DESCRIPTION]
            log(
                f"PR #{number}: open PR(s) {peers} reached head {short(head)} while it was judged, so the exemption "
                f"is withdrawn and {context}={state} is posted instead ({reason})"
            )
    post_status(repo, head, state, context, description, target_url)
    if exempted and not recovering and state == "success":
        late = None
        try:
            late = others_on_head(repo, number, head)
            if late:
                state, description, reason = unexempted
                log(
                    f"PR #{number}: open PR(s) {late} reached head {short(head)} as its exemption was posted, so "
                    f"{context}={state} is posted over it ({reason})"
                )
                post_status(repo, head, state, context, description, target_url)
        except ApiFailed as error:
            step = f"withdrawing it for open PR(s) {late}" if late else "listing the open PRs on that head afterwards"
            raise ExemptionNotWithdrawn(
                f"PR #{number}'s exemption put {context}=success on {short(head)}, and {step} failed, so a PR "
                f"sharing that head may show success without a review; re-judge each such PR with "
                f"gh workflow run ai-review.yml -f pr=<n> ({error})"
            ) from error
    return True, stranded


def judge_until_settled(
    repo: str,
    number: int,
    context: str,
    target_url: str,
    pending_minutes: int,
    hinted_head: str | None = None,
    recovering: bool = False,
) -> list[int]:
    stranded = []
    for attempt in range(1, JUDGE_ATTEMPTS + 1):
        settled, found = judge(repo, number, context, target_url, pending_minutes, hinted_head, recovering)
        stranded += [n for n in found if n not in stranded]
        if settled:
            return stranded
        if attempt < JUDGE_ATTEMPTS:
            log(f"PR #{number}: judging again, attempt {attempt + 1} of {JUDGE_ATTEMPTS}")
    log(
        f"PR #{number} kept moving for {JUDGE_ATTEMPTS} attempts, so its head stays pending: re-judge it with "
        f"gh workflow run ai-review.yml -f pr={number}"
    )
    return stranded


def main() -> int:
    repo = os.environ.get("GITHUB_REPOSITORY", "")
    context = os.environ.get("COMMIT_STATUS_CONTEXT", "")
    event_name = os.environ.get("GITHUB_EVENT_NAME", "")
    event_path = os.environ.get("GITHUB_EVENT_PATH", "")
    if not (repo and context and event_name and event_path):
        log("needs GITHUB_REPOSITORY, COMMIT_STATUS_CONTEXT, GITHUB_EVENT_NAME and GITHUB_EVENT_PATH")
        return 2
    pending_text = os.environ.get(PENDING_MINUTES_ENV, "").strip() or str(PENDING_MINUTES)
    if not re.fullmatch(r"[0-9]{1,6}", pending_text):
        log(f"{PENDING_MINUTES_ENV} is {pending_text!r}, not a whole number of minutes")
        return 2
    pending_minutes = int(pending_text)
    with open(event_path, encoding="utf-8") as handle:
        event = json.load(handle)
    server = os.environ.get("GITHUB_SERVER_URL", "https://github.com")
    target_url = f"{server}/{repo}/actions/runs/{os.environ.get('GITHUB_RUN_ID', '')}"
    log(
        f"event={event_name} action={event.get('action')} repo={repo} context={context!r} "
        f"pending-for-at-most={pending_minutes}min"
    )
    try:
        numbers = pr_numbers(event_name, event, repo)
        judged = set()
        for number in numbers:
            judged.add(number)
            hint = event_head(event_name, event, repo, number)
            stranded = judge_until_settled(repo, number, context, target_url, pending_minutes, hint)
            for other in stranded:
                if other not in judged:
                    judged.add(other)
                    judge_until_settled(repo, other, context, target_url, pending_minutes, recovering=True)
    except BadInput as error:
        log(str(error))
        return 2
    except ExemptionNotWithdrawn as error:
        log(str(error))
        print(f"::error::{error}", flush=True)
        return 1
    except ApiFailed as error:
        log(f"an API call failed, so the status is left pending (or missing, if posting pending failed): {error}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
