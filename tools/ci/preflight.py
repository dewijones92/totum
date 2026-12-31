#!/usr/bin/env python3
"""Runs the parts of CI that the local gate cannot see, BEFORE a push.

Dewi, 2026-08-18: *"shift left to catch stuff faster"*. Two red builds in a row that day were both
invisible to `./gradlew detekt lint test koverVerify` — because neither was about Kotlin. One was a live
test missing from a CI list; the other was a shell variable that does not survive
android-emulator-runner, which runs EACH LINE of its `script:` in a separate shell. Each cost an
eleven-minute round trip to discover something a local check answers in under a second.

Checks, cheapest first:

1. `ci.yml` parses as YAML at all.
2. Every live instrumented test is registered (delegates to check-live-tests-registered.py).
3. The live-test list parses non-empty **through the same one-line POSIX sh expansion CI uses** — an
   empty filter excludes nothing and reports success having tested nothing.
4. No line of an `android-emulator-runner` `script:` depends on a shell variable assigned by an EARLIER
   line. This is the bug class, not just the instance: the pattern is correct in an ordinary `run:` block
   and silently wrong here.
5. Every `script:`/`run:` block is valid POSIX shell (`sh -n`).
6. The plain-Python test suites pass — no Gradle task knows they exist. Up to four run at once; the ones in
   `TIMED_PYTHON_TESTS` never run beside each other. With `--evidence <folder>` the tests of the ones in
   `EVIDENCE_OF_PYTHON_TESTS` are named there one by one, for the reviewer of a pull request.
7. No UI text truncates: `TextOverflow.Ellipsis` is banned outright and a `maxLines` cap has to be
   declared with its reason. A Compose test cannot see this — a truncated `Text` still reports its
   whole string to the semantics tree — so a grep is the only thing that can.
8. No instrumented test name holds a character dex cannot represent. A comma or an apostrophe in a
   backtick name is legal Kotlin and fine on the JVM, and fails the WHOLE androidTest dex build.
9. No Compose test builds a coroutine scope on `Dispatchers.Default` or `IO`. The test rule resumes
   Compose's collectors on whichever thread emits, so a worker-thread scope puts composition on that
   worker; the race is rare locally and fatal in CI. Nor does one build a `LengthBackfill` or a
   `SharedMetadataRepair` without naming `io`: their own `Dispatchers.IO` default overrides the scope's.
10. No tracked text file holds a leftover merge-conflict marker (`<<<<<<< `, `=======` inside a conflict,
    `>>>>>>> `). One slipped into docs/adr/_index.md on 2026-11-27 and nothing in the Gradle gate reads
    markdown. The Python suites of check 6 are discovered, including `server/**/*_test.py`,
    `tools/handoff/**/test_*.py` and `tools/pi/*_test.py`, so a nested suite is not skipped.
11. Releases follow the two channels of ADR 202: every `gh release create` is `--prerelease --latest=false`,
    anything that changes Latest sets prerelease and make_latest explicitly and only on the promote decision,
    and the promote job needs every other job, never uses `always()`, and is limited to a push to main. A job that
    needs the promote job, directly or through another job (the Pi kick, ADR 250), runs after it, so it cannot gate
    it and is not counted; it is held to a push to main too, so no pull_request run reaches its environment or
    secrets. Both conditions are read as parts joined by `&&` (any `||`, or a group spanning an `&&`, fails), and
    `github.event_name == 'push'` and `github.ref == 'refs/heads/main'` must each be a part. Every job in the
    workflow, whatever it is called, that can reach the Pi's kick key (it names `environment: totum-pi`, has an
    environment that is an expression, mentions `TOTUM_PI_KICK_SSH_KEY` in any case, uses `toJSON(secrets)` or a bare
    `${{ secrets }}`, passes `secrets: inherit`, calls a workflow with `uses:`, or mentions `totum-pi` as a word, in
    any case, so `totum-pixel` and `xtotum-pi` are not mentions)
    must run after promote, and it and any other job after promote that names an environment must also and in
    `vars.TOTUM_PI_KICK_ENABLED == 'true'` (and `needs.<promote>.outputs.version != ''` when it needs promote
    directly), set `permissions: {}` and run in `environment: totum-pi`. This is a tripwire, not the control (the
    `totum-pi` environment's main-only branch policy is): it follows no expression, matrix, computed secret name,
    called workflow or other workflow file.
    The job that makes the list of what is new (`NEWS_SCRIPT`, ADR 356) may end without one and never holds back a release:
    each of its steps has `continue-on-error: true` and a time limit, so the job is green all the same. Its token only reads.
12. `AppContainer` reads metered only through the `NetworkHealth` seam (ADR 227). Four consumers had kept
    `networkStatus::isMetered`, which is the same answer today and a second path tomorrow.
13. `tools/emulator/small-screen-itest.sh` runs on the signed-in emulator, so it never installs, uninstalls,
    clears data or runs gradle (hard stop 1) and always resets the screen size and density on exit.
14. A docs index row's test status (`docs/todos/_index.md`, `docs/features/_index.md`, and Aerarium's) agrees with the
    `status:` line of the one file it links to: "tests owed" against "tests written" is a stale claim in one of them.
    Sixteen rows had drifted that way by 2026-12-12.
15. `docs/architecture.md` names every module `settings.gradle.kts` includes (`:lib:sabr` and `:lib:ytdlp-process` had not
    been listed).
16. An instrumented test in `:app` that reaches the real app (`TotumApplication` or `MainActivity`) declares the
    `LeavesTheAppAsItFound` rule, so it puts the queue, settings, history and the rest back as it found them
    (`DiagnosticsContentTest` emptied the emulator's queue on every run), or is listed with a reason.
17. No tracked file has the name of a secret, a sign-in or a local settings file, or is over 5 MB without a line in
    `.github/pr-quality.json`. A later commit cannot take either back out of a public history, so they must fail before
    the push. The shared `pr-quality` check (ADR 248) makes the same checks on the PR, and those that can wait for it
    (YAML, markdown links). It does not know `youtube_account.xml`, the emulator's sign-in: only this check does.
18. Every required check in `.github/rulesets/main.json` comes from a job that runs on every pull request: no
    `paths`/`paths-ignore` filter and no missing event type, because a check that never reports leaves a PR waiting
    forever (ADR 248). A job that calls a shared workflow (`uses:`) reports as `<its name> / <the called job>`, and must
    have no `if:`, because a skipped one reports under its own name alone. `AI review` is a commit status that the
    shared workflow posts, so the job that calls it must grant what the posting needs. What happens inside a shared
    workflow, the called job's name included, cannot be seen from here.
19. A third-party action in any workflow, or in an action of our own (`.github/actions`), is named by its commit, with its version in a comment for Renovate to move
    with it (ADR 41); `actions/*` and our own repositories may use a tag or a branch. Every job in `ci.yml` that may
    write to the repo's contents is limited to a push to main, and the way home (`WG_*`) is given only to a run started
    by hand or by the clock, whose live phase uses it.
20. Every place the app asks a `MediaSession` something Media3 1.11 answers only on its player's thread is on a list that
    says why it is on that thread (`SESSION_GETTERS_ON_THE_MAIN_THREAD`). Asked elsewhere, it throws. This finds a new
    place, not a listed one that has moved to another thread, nor a session reached through `it` or `with`.
21. The release's signing key (`SIGNING_*`) is mentioned in one job of all workflows, on a push to main only (ADR 202).
    That job removes the unpacked key whatever happened, and asks the finished APK who signed it
    (`release-signature.py`) before it hands anything on. A job that creates a release needs that job and the gate, and
    says that each must have succeeded, because `!cancelled()` alone also runs it after one that failed. Like check 11 it
    reads names: a secret whose name is computed, or handed on whole, is not seen.
22. A red gate in the "Quality gates + build" job does not hide the next one: each of `GATE_TASKS` runs with
    `!cancelled()`, so one round shows everything that is red. None of them may hide its own red with
    `continue-on-error:`, and the steps that build and keep the APK have no `if:`, so they never run after a red gate.
    `style.yml` gives the early answer on a pull request, and only the gate's own: the same tools (`TOOLS_ACTION`), the
    preflight and the gate's detekt command, so the two cannot come to say different things.
23. A toast is made in one place, `tell/Teller.kt` (ADR 291): Android cuts one after two lines, so a page shows its
    messages on its own bar, and the teller decides. A file that must make one itself is in `MAKES_A_TOAST` with its
    reason, and is red once it makes none.
24. An example written like the name of a download (a title, a year or a season, 1080p, a source or a codec) has a title
    from `EXAMPLE_TITLES`: made up, or in the public domain. This repo is public, and its examples name no real film or
    show. It reads such names only: a real title on its own is for the writer and the reviewer to see.
"""
import argparse
import fnmatch
import json
import pathlib
import re
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[2]
MANUAL_MARKER = "MANUAL ONLY"
WORKFLOW = ROOT / ".github/workflows/ci.yml"
LIVE_LIST = ROOT / "tools/ci/live-instrumented-tests.txt"
LIVE_RUNNER = ROOT / "tools/ci/live-test-via-home.sh"
SHARD_RUNNER = ROOT / "tools/ci/instrumented-shard.sh"
EMULATOR_ACTION = "reactivecircus/android-emulator-runner"

# A bare `NAME=` assignment at the start of a line, which is what does not survive the runner.
ASSIGNMENT = re.compile(r"^\s*([A-Za-z_][A-Za-z0-9_]*)=")


def fail(message: str) -> int:
    print(f"FAIL: {message}")
    return 1


def steps(workflow: dict):
    for job in (workflow.get("jobs") or {}).values():
        for step in job.get("steps") or []:
            yield step


def check_yaml() -> tuple[int, dict]:
    try:
        return 0, yaml.safe_load(WORKFLOW.read_text())
    except yaml.YAMLError as error:
        return fail(f"{WORKFLOW.name} does not parse: {error}"), {}


def check_live_list_expands() -> int:
    """
    Runs the REAL expansions, lifted out of instrumented-shard.sh and live-test-via-home.sh rather than copied.

    A copy drifts, and this one did within the hour: the `manual:` prefix landed on 2026-08-19 and this
    check went on exercising the previous command, so it would have passed while CI excluded a class
    literally named `manual:com.dewijones92...` — which matches nothing, meaning the very tests it meant
    to exclude would have run in the ordinary job anyway. A guard that quietly stops guarding the thing
    it is named after is worse than no guard.
    """
    ci = re.search(r"^L=\$\((grep -vE [^\n]*?)\)\n", SHARD_RUNNER.read_text(), re.MULTILINE)
    runner = re.search(r"LIVE=\$\((grep -vE [^\n]*?)\)\n", LIVE_RUNNER.read_text())
    if not ci or not runner:
        return fail("could not find the live-list expansion in instrumented-shard.sh or live-test-via-home.sh")

    here = str(LIVE_LIST)
    excluded = run_sh(re.sub(r'"?\$\(dirname "\$0"\)/live-instrumented-tests.txt"?|tools/ci/live-instrumented-tests.txt', here, ci.group(1)))
    live = run_sh(re.sub(r'"?\$\(dirname "\$0"\)/live-instrumented-tests.txt"?', here, runner.group(1)))
    if not excluded or not live:
        return fail(
            "a live-list expansion came back EMPTY.\n"
            "      An empty filter excludes nothing (CI) or runs nothing (live phase), and both report\n"
            "      success having tested nothing."
        )
    problems = 0
    if any(":" in name for name in excluded.split(",")):
        problems += fail(
            "instrumented-shard.sh's exclusion still carries a `manual:` prefix, so it names classes that do not exist\n"
            "      — and the tests it meant to exclude would run in the ordinary job."
        )
    manual = [l.removeprefix("manual:") for l in LIVE_LIST.read_text().splitlines() if l.startswith("manual:")]
    if any(m in live.split(",") for m in manual):
        problems += fail("the live phase would run a `manual:` test, which no unattended run can pass")
    if problems == 0:
        print(f"  ok: {len(excluded.split(','))} excluded from CI, {len(live.split(','))} run in the live phase")
    return problems


def run_sh(command: str) -> str:
    """Through `sh`, one line, exactly as the workflow does it — not bash, where `\\s` would work."""
    return subprocess.run(["sh", "-c", command], cwd=ROOT, capture_output=True, text=True).stdout.strip()


def check_no_cross_line_variables(workflow: dict) -> int:
    """The 2026-08-18 bug: `LIVE=$(...)` on one line, `$LIVE` on the next, in an emulator-runner script."""
    problems = 0
    for step in steps(workflow):
        if EMULATOR_ACTION not in str(step.get("uses", "")):
            continue
        script = (step.get("with") or {}).get("script") or ""
        assigned: dict[str, int] = {}
        for number, line in enumerate(script.splitlines(), start=1):
            stripped = line.strip()
            if not stripped or stripped.startswith("#"):
                continue
            for name, where in assigned.items():
                if re.search(rf"\${{?{name}\b", stripped):
                    problems += fail(
                        f"{EMULATOR_ACTION} script line {number} uses ${name}, assigned on line {where}.\n"
                        "      Each line of `script:` runs in its OWN shell, so the value is empty here.\n"
                        "      Inline the substitution on the line that needs it."
                    )
            match = ASSIGNMENT.match(line)
            if match:
                assigned[match.group(1)] = number
    if not problems:
        print("  ok: no emulator-runner script line depends on an earlier line's variable")
    return problems


# DISCOVERED, not listed. The hand-kept version was already incomplete on the day it was written --
# it omitted tools/ci/test_summary_test.py, which CI runs -- while its docstring claimed to cover "the
# plain-Python test suites". That is the exact drift this file exists to prevent, on this file.
PYTHON_TEST_GLOBS = [
    "tools/ci/*_test.py",
    "**/src/test/python/*_test.py",
    "server/**/*_test.py",
    "tools/handoff/**/test_*.py",
    "tools/formats/*_test.py",
    "tools/pi/*_test.py",
    "tools/soak/*_test.py",
]


def skipped_in_scans(relative: pathlib.PurePath) -> bool:
    return any(part == "build" or part.startswith(".") for part in relative.parts)


def discover_python_tests(root: pathlib.Path) -> list:
    return sorted(
        {
            p
            for pattern in PYTHON_TEST_GLOBS
            for p in root.glob(pattern)
            if p.is_file() and not skipped_in_scans(p.relative_to(root))
        }
    )


CONFLICT_OPEN = re.compile(r"^<{7}(?: |$)")
CONFLICT_SPLIT = re.compile(r"^={7}$")
CONFLICT_CLOSE = re.compile(r"^>{7}(?: |$)")
CONFLICT_BASE = re.compile(r"^\|{7}(?: |$)")
MAX_SCANNED_BYTES = 2_000_000


def conflict_markers(text: str) -> list:
    """(line number, marker) for every leftover merge-conflict marker.

    `=======` alone is a legitimate Markdown underline and a legitimate ruler, so it counts only between
    an opener and a closer; `<<<<<<< ` and `>>>>>>> ` count wherever they start a line.
    """
    found = []
    inside = False
    for number, line in enumerate(text.splitlines(), start=1):
        if CONFLICT_OPEN.match(line):
            found.append((number, "<<<<<<<"))
            inside = True
        elif CONFLICT_CLOSE.match(line):
            found.append((number, ">>>>>>>"))
            inside = False
        elif inside and CONFLICT_SPLIT.match(line):
            found.append((number, "======="))
        elif inside and CONFLICT_BASE.match(line):
            found.append((number, "|||||||"))
    return found


def repo_text_files() -> list:
    listed = subprocess.run(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
        cwd=ROOT, capture_output=True, text=True, check=True,
    ).stdout.split("\0")
    paths = []
    for name in sorted({n for n in listed if n}):
        path = ROOT / name
        if not path.is_file() or path.stat().st_size > MAX_SCANNED_BYTES:
            continue
        if b"\0" in path.read_bytes()[:8000]:
            continue
        paths.append(path)
    return paths


def check_no_conflict_markers() -> int:
    """A merge that was committed half-resolved: one reached docs/adr/_index.md locally on 2026-11-27."""
    problems = 0
    scanned = 0
    for path in repo_text_files():
        scanned += 1
        for number, marker in conflict_markers(path.read_text(errors="replace")):
            problems += fail(f"{path.relative_to(ROOT)}:{number} is a leftover merge-conflict marker ({marker})")
    if not problems:
        print(f"  ok: no leftover merge-conflict markers in {scanned} text files")
    return problems


# At most this many suites at once: a CI runner has four cores.
PYTHON_TESTS_AT_ONCE = 4

# These measure real time or reuse a port they looked up, so another of them running could make one fail.
# They take one of the places above and run in it one after another.
TIMED_PYTHON_TESTS = {
    "server/totum-cli/airplay_helper_test.py": "waits 0.05 s and expects the player to have acted by then",
    "tools/formats/pi_cast_matrix_test.py": "plays against real clocks, on a port it found free a moment before",
    "tools/pi/kick_update_test.py": "expects a one-second timeout to be over within five",
    "tools/pi/update_to_latest_test.py": "expects a one-second timeout to be over within five",
}


# Each of these leaves the names of its tests in a file of this name. The others say only how many there were.
EVIDENCE_OF_PYTHON_TESTS = {
    "server/totum-audio/server_test.py": "torrent-sound-service.txt",
    "server/totum-auth/server_test.py": "sign-in-service.txt",
}


def run_python_test(path: pathlib.Path) -> subprocess.CompletedProcess:
    by_name = ["-v"] if str(path.relative_to(ROOT)) in EVIDENCE_OF_PYTHON_TESTS else []
    return subprocess.run([sys.executable, str(path), *by_name], cwd=ROOT, capture_output=True, text=True)


def run_python_tests(paths: list, timed: set, run=run_python_test) -> dict:
    """Every path's result. The timed ones share one place and never overlap each other."""
    def one_after_another(lane: list) -> list:
        return [(path, run(path)) for path in lane]

    lanes = [[path for path in paths if path in timed]] + [[path] for path in paths if path not in timed]
    with ThreadPoolExecutor(max_workers=PYTHON_TESTS_AT_ONCE) as pool:
        return dict(result for lane in pool.map(one_after_another, lanes) for result in lane)


def check_python_tests(evidence: pathlib.Path | None = None) -> int:
    """Runs the plain-Python suites, which no Gradle task knows about.

    The yt-dlp bridge's note collector is plain Python and had NO test, which is how a filter that was
    exactly backwards shipped: it kept every routine progress line and logged a ~1KB WARN on every
    resolve, flooding a bounded report buffer.

    Several run at once, and what is printed is in the order of the paths, whichever finished first.
    """
    problems = 0
    found = discover_python_tests(ROOT)
    if not found:
        return fail("no python test suites found — the globs no longer match anything")
    timed = {ROOT / name for name in TIMED_PYTHON_TESTS}
    for table, names in (("TIMED_PYTHON_TESTS", TIMED_PYTHON_TESTS), ("EVIDENCE_OF_PYTHON_TESTS", EVIDENCE_OF_PYTHON_TESTS)):
        for missing in sorted(set(names) - {str(path.relative_to(ROOT)) for path in found}):
            problems += fail(f"{table} names {missing}, which is not a suite; rename it there too")
    results = run_python_tests(found, timed)
    for path in found:
        relative = path.relative_to(ROOT)
        result = results[path]
        if evidence and str(relative) in EVIDENCE_OF_PYTHON_TESTS:
            # unittest names each test on stderr, and what the service itself says is on stdout.
            named = f"{result.stderr.strip()}\n\nWhat it printed meanwhile:\n{result.stdout.strip()}\n"
            (evidence / EVIDENCE_OF_PYTHON_TESTS[str(relative)]).write_text(named)
        if result.returncode != 0:
            problems += fail(f"{relative} failed:\n{result.stdout.strip()}\n{result.stderr.strip()}")
        else:
            ran = [line for line in result.stderr.splitlines() if line.startswith("Ran ")]
            print(f"  ok: {relative} — {ran[0] if ran else 'passed'}")
    return problems


def check_shell_syntax(workflow: dict) -> int:
    problems = 0
    for step in steps(workflow):
        body = (step.get("with") or {}).get("script") or step.get("run") or ""
        if not body.strip():
            continue
        # GitHub expressions are not shell; blank them so `sh -n` judges the shell alone.
        cleaned = re.sub(r"\$\{\{[^}]*\}\}", "PLACEHOLDER", body)
        result = subprocess.run(["sh", "-n"], input=cleaned, capture_output=True, text=True)
        if result.returncode != 0:
            problems += fail(
                f"step {step.get('name', '<unnamed>')!r} is not valid POSIX shell:\n"
                f"      {result.stderr.strip()}"
            )
    if not problems:
        print("  ok: every script/run block is valid POSIX shell")
    return problems


def check_manual_tests_are_marked() -> int:
    """
    A test no unattended run can pass must be `manual:` in the live list, and vice versa.

    Both directions, because both have cost. On 2026-08-19 `SignInOnThisDeviceTest` — which waits NINE
    MINUTES for a person to type a code at google.com/device — was registered as an ordinary live test,
    so CI ran it, failed it every time, and spent most of that wait doing so. The reverse is just as
    bad: marking something `manual:` that could run unattended silently drops its coverage, and nothing
    would ever say so.

    The declaration lives in the test, next to the reason, rather than in the list: a list entry is
    easy to copy without noticing, and a source file is where someone editing the test will see it.
    """
    listed = LIVE_LIST.read_text().splitlines()
    entries = [line.strip() for line in listed if line.strip() and not line.strip().startswith("#")]
    problems = 0
    for entry in entries:
        marked_in_list = entry.startswith("manual:")
        klass = entry.removeprefix("manual:")
        found = list(ROOT.glob(f"app/src/androidTest/**/{klass.rsplit('.', 1)[-1]}.kt"))
        if not found:
            print(f"  PROBLEM: {klass} is in the live list but no such test file exists")
            print("    A name that matches nothing filters nothing, and reports success having run less.")
            problems += 1
            continue
        declared = MANUAL_MARKER in found[0].read_text()
        if declared and not marked_in_list:
            print(f"  PROBLEM: {klass} declares {MANUAL_MARKER} but is not `manual:` in the live list")
            print("    CI will run it, and it cannot pass unattended.")
            problems += 1
        elif marked_in_list and not declared:
            print(f"  PROBLEM: {klass} is `manual:` in the live list but does not declare {MANUAL_MARKER}")
            print(f"    Say why in the test itself, or drop the prefix so its coverage actually runs.")
            problems += 1
    if not problems:
        manual = sum(1 for e in entries if e.startswith("manual:"))
        print(f"  ok: live list agrees with the tests ({len(entries) - manual} run live, {manual} manual-only)")
    return problems


def check_live_tests_skip_when_youtube_refuses() -> int:
    listed = [line.strip() for line in LIVE_LIST.read_text().splitlines()]
    entries = [e for e in listed if e and not e.startswith("#") and not e.startswith("manual:")]
    problems = 0
    for entry in entries:
        found = list(ROOT.glob(f"app/src/androidTest/**/{entry.rsplit('.', 1)[-1]}.kt"))
        if found and "YouTubeAnswers()" not in found[0].read_text():
            print(f"  PROBLEM: {entry} runs live but has no YouTubeAnswers rule")
            print("    A day YouTube refuses the home IP turns it red without anything being broken.")
            problems += 1
    jvm = sorted(ROOT.glob("app/src/test/**/video/live/*Test.kt"))
    for test in jvm:
        if "YouTubeAnswers()" not in test.read_text():
            print(f"  PROBLEM: {test.relative_to(ROOT)} runs in the nightly JVM live phase but has no YouTubeAnswers rule")
            print("    A day YouTube refuses the home IP turns it red without anything being broken.")
            problems += 1
    if not problems:
        print(
            f"  ok: all {len(entries)} unattended live tests and {len(jvm)} JVM live tests "
            "skip when YouTube refuses the address"
        )
    return problems


# Where a line cap is still legitimate, spelled out EXACTLY, with the reason. Everything else in
# the app WRAPS.
#
# Dewi, 2026-09-21: *"dont use ... please in the app - just wrap the text"*. A cap with no ellipsis
# is still truncation — it clips instead of dotting — so the cap is what is checked, not the dots.
# Each of these either cannot overflow or has an explicit affordance for the rest of the text.
#
# The VALUE is declared, not a count, because a count is evadable and was: deleting the declared cap
# in a file and adding an undeclared one elsewhere in the same file kept the count at 1 and passed.
# It also let this table state the wrong number — it claimed 1 for the diagnostics note, whose real
# cap is 6 — which is a comment that cannot be trusted rather than a check.
ALLOWED_MAXLINES = {
    "app/src/main/java/com/dewijones92/totum/ui/common/MediaThumbnail.kt": (
        ["maxLines = 1"], "the duration chip is a clock ('1:02:45') and can never need a second line",
    ),
    "app/src/main/java/com/dewijones92/totum/ui/common/ActionsHeader.kt": (
        ["maxLines = 1"],
        "a one-word screen title (its caller passes a string resource) beside its actions; "
        "TitleAndActions keeps it at least its own width, so it never needs a second line",
    ),
    "app/src/main/java/com/dewijones92/totum/ui/settings/DiagnosticsNoteDialog.kt": (
        ["maxLines = 6"], "minLines/maxLines on a text INPUT, which scrolls rather than truncating",
    ),
    "app/src/main/java/com/dewijones92/totum/ui/report/QuickReportSheet.kt": (
        ["maxLines = 6"], "minLines/maxLines on a text INPUT, which scrolls rather than truncating",
    ),
    "app/src/main/java/com/dewijones92/totum/ui/player/FullPlayer.kt": (
        ["maxLines = if (expanded) Int.MAX_VALUE else DESCRIPTION_COLLAPSED_LINES"],
        "the description collapses behind an explicit 'Show more', and clips rather than dotting",
    ),
    "app/src/main/java/com/dewijones92/totum/ui/player/CommentCard.kt": (
        ["maxLines = if (expanded) Int.MAX_VALUE else COMMENT_COLLAPSED_LINES"],
        "a long comment collapses behind an explicit 'Show more', and clips rather than dotting",
    ),
}
MAXLINES = re.compile(r"\bmaxLines\s*=\s*[^,\n]+")
# Every spelling of an ellipsis overflow, not just the one in use. `StartEllipsis` and
# `MiddleEllipsis` ship in this Compose BOM and both render dots; an `import …TextOverflow.Companion
# .Ellipsis` makes the bare name work too. A ban on one literal is a ban on one spelling.
ELLIPSIS = re.compile(
    r"\bTextOverflow\.(?:Companion\.)?\w*Ellipsis\b|\boverflow\s*=\s*(?:TextOverflow\.)?(?:Companion\.)?\w*Ellipsis\b"
)
# KDoc and `//` lines talk ABOUT the caps that went, and that prose is the record of why — so it
# has to survive a check on the code. Stripped rather than pattern-dodged: an "unless it looks
# like a comment" regex is the kind that quietly stops matching real code too.
#
# ONE pass over comments AND strings together, so whichever STARTS first consumes the other.
#
# Two passes cannot be right in either order, and both orders have now been tried. Comments first:
# the MIME literal "*/*" (ImportExportScreen has two) opens a fake block comment that swallows code
# to the next real `*/`. Strings first: a `"""` inside a `//` comment opens a fake raw string that
# swallows the file to the next `"""` — probed, and `code_only` returned the EMPTY STRING for a
# file holding a real cap and a real ellipsis. A char literal `'"'` does the same to its line.
#
# Alternation in a single scan is how a tokenizer does it, and it has no "which goes first"
# question to get wrong. Each match is replaced by something harmless of its own kind.
TOKENS = re.compile(
    r'(?P<block>/\*.*?\*/)'
    r'|(?P<line>//[^\n]*)'
    r'|(?P<raw>"""(?:.|\n)*?""")'
    r'|(?P<str>"(?:\\.|[^"\\\n])*")'
    r"|(?P<char>'(?:\\.|[^'\\\n])')",
    re.DOTALL,
)


def code_only(source: str) -> str:
    """Kotlin source with comments, string literals and char literals blanked out."""
    def blank(match: re.Match) -> str:
        # Newlines are kept so reported line numbers and blank-line structure survive.
        return "\n" * match.group(0).count("\n")

    return TOKENS.sub(blank, source)


def check_text_wraps_instead_of_truncating() -> int:
    """
    No `TextOverflow.Ellipsis` anywhere in the app, and a line cap only where it is declared above.

    Here rather than in detekt because it is a house rule about one library call, not a Kotlin
    smell — and here rather than in a Compose test because a truncated `Text` still reports its FULL
    string to the semantics tree, so no assertion on text can see the difference. A grep can.
    """
    problems = 0
    # Every module, not just `app`: there is no Compose outside it today, and the day some moves
    # into a library module a check scoped to one directory stops guarding without saying so.
    for path in sorted(ROOT.rglob("src/*/**/*.kt")):
        rel = path.relative_to(ROOT)
        # Generated output, and `.claude/worktrees` — a stale worktree is a snapshot of code that
        # was already reviewed under its own commit, and failing the gate on it would make this
        # check a nuisance rather than a guard.
        if skipped_in_scans(rel):
            continue
        rel = str(rel)
        body = code_only(path.read_text())
        for dots in sorted(set(ELLIPSIS.findall(body))):
            print(f"  PROBLEM: {rel} truncates with {dots.strip()}")
            print("    The app wraps instead (Dewi, 2026-09-21). Drop the overflow and the maxLines.")
            problems += 1
        caps = [" ".join(cap.split()).rstrip(",").strip() for cap in MAXLINES.findall(body)]
        allowed, reason = ALLOWED_MAXLINES.get(rel, ([], ""))
        undeclared = [cap for cap in caps if cap not in allowed]
        missing = [cap for cap in allowed if cap not in caps]
        if undeclared:
            print(f"  PROBLEM: {rel} caps text: {undeclared}")
            print("    A cap clips rather than dotting, which is still not wrapping.")
            if reason:
                print(f"    The declared allowance here is {allowed}, for: {reason}")
            problems += 1
        if missing:
            # A declared cap that is gone is not a failure of the app, it is a failure of this
            # table — and a stale allowance is exactly what lets the next undeclared cap in.
            print(f"  PROBLEM: {rel} no longer has its declared cap(s) {missing} — drop the allowance")
            problems += 1
    if not problems:
        print(f"  ok: no text truncation outside the {len(ALLOWED_MAXLINES)} declared allowances")
    return problems


DEX_ILLEGAL_IN_NAME = ",'"
BACKTICK_NAME = re.compile(r"fun\s+`([^`]*)`")


def dex_illegal_test_names(source: str) -> list[str]:
    return [name for name in BACKTICK_NAME.findall(source) if any(c in name for c in DEX_ILLEGAL_IN_NAME)]


def check_instrumented_test_names_dex() -> int:
    problems = 0
    for path in sorted(ROOT.glob("*/src/androidTest/**/*.kt")) + sorted(ROOT.glob("*/*/src/androidTest/**/*.kt")):
        for name in dex_illegal_test_names(path.read_text()):
            problems += fail(f"{path.relative_to(ROOT)}: test name `{name}` has a character dex cannot hold ({DEX_ILLEGAL_IN_NAME!r})")
    if not problems:
        print("  ok: every instrumented test name is dex-safe")
    return problems


RELEASE_CREATE = re.compile(r"gh release create")
RELEASE_EDIT = re.compile(r"gh release edit|make_latest")
PROMOTE_SCRIPT = "promote-release.py"
PUSH_TO_MAIN = ("github.event_name == 'push'", "github.ref == 'refs/heads/main'")
KICK_SECRET = "TOTUM_PI_KICK_SSH_KEY"
KICK_ENABLED = "vars.TOTUM_PI_KICK_ENABLED == 'true'"
KICK_ENVIRONMENT = "totum-pi"


def job_needs(job: dict) -> set[str]:
    needs = (job or {}).get("needs") or []
    return {needs} if isinstance(needs, str) else set(needs)


def jobs_after(jobs: dict, root: str) -> set[str]:
    after: set[str] = set()
    frontier = {root}
    while frontier:
        frontier = {name for name, other in jobs.items() if job_needs(other) & frontier and name not in after} - {root}
        after |= frontier
    return after


KICK_SECRET_MENTION = re.compile(re.escape(KICK_SECRET), re.IGNORECASE)
ALL_SECRETS_MENTION = re.compile(r"tojson\s*\(\s*secrets\s*\)", re.IGNORECASE)
BARE_SECRETS = re.compile(r"\$\{\{\s*secrets\s*\}\}", re.IGNORECASE)
KICK_ENVIRONMENT_MENTION = re.compile(rf"\b{re.escape(KICK_ENVIRONMENT)}\b", re.IGNORECASE)


def environment_name(job: dict) -> object:
    environment = (job or {}).get("environment")
    return environment.get("name") if isinstance(environment, dict) else environment


def pi_reach(job: dict) -> str | None:
    job = job or {}
    if str(environment_name(job) or "").strip().lower() == KICK_ENVIRONMENT:
        return f"it names environment: {KICK_ENVIRONMENT}"
    if "${{" in str(job.get("environment", "")):
        return "its environment is an expression, which preflight does not evaluate"
    if KICK_SECRET_MENTION.search(str(job)):
        return f"it mentions {KICK_SECRET}"
    if ALL_SECRETS_MENTION.search(str(job)):
        return "it uses toJSON(secrets)"
    if BARE_SECRETS.search(str(job)):
        return "it uses ${{ secrets }}"
    if str(job.get("secrets", "")).strip().lower() == "inherit":
        return "it passes secrets: inherit"
    if "uses" in job:
        return "it calls a workflow (uses:), which preflight does not open"
    if KICK_ENVIRONMENT_MENTION.search(str(job)):
        return f"it mentions {KICK_ENVIRONMENT}"
    return None


def and_terms(condition: object) -> list[str] | None:
    text = str(condition or "").strip()
    if text.startswith("${{") and text.endswith("}}"):
        text = text[3:-2]
    if "||" in text or "${{" in text or "}}" in text:
        return None
    terms = [" ".join(term.split()) for term in text.split("&&")]
    if any(term.count("(") != term.count(")") for term in terms):
        return None
    return terms


def push_to_main_problems(job_name: str, condition: object, message: str) -> list[str]:
    terms = and_terms(condition)
    if terms is None:
        return [
            f"{job_name}'s if: must be parts joined only by && (no ||, nothing grouped across an &&), so each "
            f"required part holds on its own; it is {str(condition)!r}"
        ]
    if not all(term in terms for term in PUSH_TO_MAIN):
        return [message]
    return []


def kick_job_problems(job_name: str, job: dict, promote_name: str) -> list[str]:
    problems = []
    terms = and_terms(job.get("if"))
    required = {KICK_ENABLED: "only once the Pi's side is set up and switched on"}
    if promote_name in job_needs(job):
        required[f"needs.{promote_name}.outputs.version != ''"] = f"only when {promote_name} promoted a release"
    for term, why in required.items():
        if terms is not None and term not in terms:
            problems.append(f"{job_name}'s if: must and in {term!r} as a part of its own, so it runs {why}")
    if job.get("permissions") != {}:
        problems.append(f"{job_name} must set permissions: {{}}, so its token can do nothing in the repo")
    if environment_name(job) != KICK_ENVIRONMENT:
        problems.append(
            f"{job_name} must run in environment: {KICK_ENVIRONMENT}, whose branch policy keeps the Pi's key to main"
        )
    return problems


def release_channel_problems(workflow: dict) -> list[str]:
    problems = []
    jobs = workflow.get("jobs") or {}
    for job_name, job in jobs.items():
        for step in job.get("steps") or []:
            body = step.get("run") or ""
            label = f"{job_name}: step {step.get('name', '<unnamed>')!r}"
            if RELEASE_CREATE.search(body):
                if not re.search(r"--prerelease(?!=false)", body):
                    problems.append(f"{label} creates a release without --prerelease, so it would skip the canary channel")
                if "--latest=false" not in body:
                    problems.append(f"{label} creates a release without --latest=false")
            if RELEASE_EDIT.search(body):
                if not re.search(r"--prerelease|prerelease=", body):
                    problems.append(f"{label} edits a release without setting prerelease explicitly")
                if not re.search(r"--latest|make_latest=", body):
                    problems.append(f"{label} edits a release without setting make_latest explicitly")
                if "outputs.promote" not in str(step.get("if", "")):
                    problems.append(f"{label} changes Latest without checking the decision in steps.<id>.outputs.promote")
    promoters = [
        name for name, job in jobs.items()
        if any(PROMOTE_SCRIPT in (step.get("run") or "") for step in job.get("steps") or [])
    ]
    after_promotion = set().union(*(jobs_after(jobs, name) for name in promoters))
    for name, job in jobs.items():
        reach = pi_reach(job)
        if reach is None or name in after_promotion:
            continue
        problems.append(
            f"{name} can reach the Pi's kick key ({reach}) but does not run after the promote job; only a job that "
            "needs promote, directly or through another job, may"
        )
        problems += push_to_main_problems(
            name, job.get("if"), f"{name} can reach the Pi's kick key and must be limited to a push to main"
        )
        problems += kick_job_problems(name, job, promoters[0] if promoters else "promote")
    for job_name, job in jobs.items():
        if job_name not in promoters:
            continue
        after = jobs_after(jobs, job_name)
        others = {name for name in jobs if name != job_name} - after
        needs = job_needs(job)
        for name in sorted(after):
            condition = str(jobs[name].get("if", ""))
            if "always()" in condition:
                problems.append(f"{name} runs after {job_name} but uses always(); use !cancelled()")
            problems += push_to_main_problems(
                name,
                condition,
                f"{name} runs after {job_name} and must be limited to a push to main as it is, so no pull_request "
                "run reaches its environment or secrets",
            )
            if "environment" in jobs[name] or pi_reach(jobs[name]):
                problems += kick_job_problems(name, jobs[name], job_name)
        if others - needs:
            problems.append(f"{job_name} must need every other job so a new job gates promotion; missing {sorted(others - needs)}")
        condition = str(job.get("if", ""))
        if "always()" in condition:
            problems.append(f"{job_name} uses always(), which also runs it when the workflow is cancelled; use !cancelled()")
        if "!cancelled()" not in condition:
            problems.append(f"{job_name} must start with !cancelled() so a cancelled run never promotes")
        problems += push_to_main_problems(
            job_name, condition, f"{job_name} must be limited to a push to main, as the release is"
        )
    return problems


NEWS_SCRIPT = "tools/ci/whats-new.py"


def news_job_problems(workflow: dict) -> list[str]:
    problems = []
    jobs = workflow.get("jobs") or {}
    for name, job in jobs.items():
        job_steps = job.get("steps") or []
        if not any(NEWS_SCRIPT in (step.get("run") or "") for step in job_steps):
            continue
        for step in job_steps:
            missing = [] if step.get("continue-on-error") is True else ["continue-on-error: true"]
            missing += [] if "timeout-minutes" in step else ["timeout-minutes"]
            problems += [
                f"{name}'s step {str(step.get('name'))!r} needs {part}, or a list that fails holds back the release"
                for part in missing
            ]
        rights = job.get("permissions")
        if not isinstance(rights, dict) or any(right != "read" for right in rights.values()):
            problems.append(f"{name} runs code of another repository, so its permissions: may only be read")
        problems += [
            f"{other} must not ask in its if: how {name} ended"
            for other, needing in jobs.items() if f"needs.{name}." in str(needing.get("if", ""))
        ]
    return problems


def check_release_channels(workflow: dict) -> int:
    problems = release_channel_problems(workflow) + news_job_problems(workflow)
    for message in problems:
        fail(message)
    if not problems:
        print("  ok: releases are published as prereleases and promoted only by the gated promote job")
    return len(problems)


SIGNING_MENTION = re.compile(r"\bSIGNING_", re.IGNORECASE)
SIGNATURE_SCRIPT = "tools/ci/release-signature.py"
UNPACKED_KEY = "totum-release.jks"
GATE_JOB = "build"
KEY_JOBS = {"ci.yml": "signed", "browser.yml": "signed"}
PUBLISHES = re.compile(r"gh release (?:create|upload)")


def signing_key_problems(workflows: dict[str, dict]) -> list[str]:
    problems = []
    holders = []
    for file, workflow in workflows.items():
        if SIGNING_MENTION.search(str({part: value for part, value in workflow.items() if part != "jobs"})):
            problems.append(f"{file} mentions SIGNING_* outside its jobs, which gives the key to every one of them")
        holders += [
            (file, name) for name, job in (workflow.get("jobs") or {}).items() if SIGNING_MENTION.search(str(job))
        ]
    allowed = [(file, name) for file, name in KEY_JOBS.items() if file in workflows]
    if sorted(holders) != sorted(allowed):
        named = ", ".join(f"{file}: {name}" for file, name in holders) or "none"
        only = " and ".join(f"{name} of {file}" for file, name in allowed)
        return [*problems, f"exactly {only} may mention the release's signing key (SIGNING_*), but these do: {named}"]
    for file, holder in holders:
        problems += key_job_problems(holder, workflows[file]["jobs"])
    return problems


def key_job_problems(holder: str, jobs: dict) -> list[str]:
    problems = push_to_main_problems(
        holder, jobs[holder].get("if"), f"{holder} is given the signing key and must be limited to a push to main"
    )
    if "continue-on-error" in jobs[holder]:
        problems.append(f"{holder} must not have continue-on-error:, which reports a failed job as a success")
    problems += signing_step_problems(holder, jobs[holder].get("steps") or [])
    for name, job in jobs.items():
        if any(PUBLISHES.search(step.get("run") or "") for step in job.get("steps") or []):
            for needed in (GATE_JOB, holder):
                passed = f"needs.{needed}.result == 'success'"
                if needed not in job_needs(job) or passed not in (and_terms(job.get("if")) or []):
                    problems.append(f"{name} publishes a release, so it must need {needed} and have {passed!r} in its if:")
    return problems


def signing_step_problems(holder: str, job_steps: list[dict]) -> list[str]:
    problems = []
    removes = [
        step for step in job_steps
        if "rm -f" in (step.get("run") or "") and UNPACKED_KEY in step["run"] and str(step.get("if")) == "always()"
    ]
    if not removes:
        problems.append(f"{holder} must remove {UNPACKED_KEY} in a step with if: always()")
    asks = [at for at, step in enumerate(job_steps) if SIGNATURE_SCRIPT in (step.get("run") or "")]
    hands_on = [at for at, step in enumerate(job_steps) if "upload-artifact" in str(step.get("uses", ""))]
    if not asks or any(at < asks[0] for at in hands_on):
        problems.append(f"{holder} must run {SIGNATURE_SCRIPT} before it hands anything on")
    problems += [
        f"{holder}'s step that runs {SIGNATURE_SCRIPT} must always count: no if: and no continue-on-error:"
        for at in asks if "if" in job_steps[at] or "continue-on-error" in job_steps[at]
    ]
    return problems


def check_signing_key() -> int:
    workflows = {path.name: yaml.safe_load(path.read_text()) or {} for path in sorted(WORKFLOWS.glob("*.yml"))}
    problems = signing_key_problems(workflows)
    for message in problems:
        fail(message)
    if not problems:
        print("  ok: only the jobs that sign have the signing key, and nothing is published unless its signature check passed")
    return len(problems)


GATE_TASKS = ("detekt", "cpdCheck", "test", "koverVerify", "lint", "assembleDebugAndroidTest")
APK_TASK = "assembleDebug"
APK_FOLDER = "outputs/apk"
EARLY_WORKFLOW = ROOT / ".github/workflows/style.yml"
EARLY_JOB = "the early answer"
TOOLS_ACTION = "./.github/actions/gate-tools"
PREFLIGHT_SCRIPT = "tools/ci/preflight.py"
GRADLE_LINE = re.compile(r"^\s*\./gradlew[ \t]+(.+)$", re.MULTILINE)


def gradle_tasks(step: dict) -> list[str]:
    return [word for line in GRADLE_LINE.findall(step.get("run") or "") for word in line.split()]


def gate_round_problems(job: dict) -> list[str]:
    job_steps = job.get("steps") or []
    problems = [
        f"{GATE_JOB} must not have continue-on-error: ({where}), which reports a red gate as a success"
        for where, part in [("the job", job), *((str(step.get("name")), step) for step in job_steps)]
        if "continue-on-error" in part
    ]
    for task in GATE_TASKS:
        runs = [step for step in job_steps if task in gradle_tasks(step)]
        if not runs:
            problems.append(f"{GATE_JOB} no longer runs the gate {task}")
        problems += [
            f"{GATE_JOB}'s gate {task} must have '!cancelled()' in its if:, or a red step before it hides what it would find"
            for step in runs if "!cancelled()" not in (and_terms(step.get("if")) or [])
        ]
    makes = [
        step for step in job_steps
        if APK_TASK in gradle_tasks(step) or APK_FOLDER in str((step.get("with") or {}).get("path", ""))
    ]
    if not makes:
        problems.append(f"{GATE_JOB} no longer runs {APK_TASK}")
    problems += [
        f"{GATE_JOB}'s step {str(step.get('name'))!r} must have no if:, so it never runs after a red gate"
        for step in makes if "if" in step
    ]
    return problems


def gradle_lines(job: dict) -> list[str]:
    return [line.strip() for step in job.get("steps") or [] for line in GRADLE_LINE.findall(step.get("run") or "")]


def early_id_problems(jobs: dict) -> list[str]:
    if list(jobs) == [GATE_JOB]:
        return []
    return [
        f"{EARLY_WORKFLOW.name} must have one job, with the gate's own id {GATE_JOB!r}: Gradle's cache is kept per job id, "
        "so under another one it has none of detekt's earlier results"
    ]


def early_answer_problems(early: dict, gate: dict) -> list[str]:
    problems = [
        f"{name} must set up its tools with {TOOLS_ACTION}, the one copy both use"
        for name, job in ((EARLY_JOB, early), (GATE_JOB, gate))
        if TOOLS_ACTION not in [step.get("uses") for step in job.get("steps") or []]
    ]
    wanted = [line for line in gradle_lines(gate) if "detekt" in line.split()]
    if gradle_lines(early) != wanted:
        problems.append(f"{EARLY_JOB} must run the gate's own detekt and no other Gradle task: {wanted}")
    if not any(PREFLIGHT_SCRIPT in (step.get("run") or "") for step in early.get("steps") or []):
        problems.append(f"{EARLY_JOB} must run {PREFLIGHT_SCRIPT}")
    if any("continue-on-error" in part for part in (early, *(early.get("steps") or []))):
        problems.append(f"{EARLY_JOB} must not have continue-on-error:, which reports a red check as a success")
    return problems


def check_gate_shows_everything_red(workflow: dict) -> int:
    gate = workflow["jobs"].get(GATE_JOB) or {}
    early = yaml.safe_load(EARLY_WORKFLOW.read_text())["jobs"]
    problems = gate_round_problems(gate) + early_id_problems(early) + early_answer_problems(early.get(GATE_JOB) or {}, gate)
    for message in problems:
        fail(message)
    if not problems:
        print("  ok: a red gate hides no other gate, no APK is built after one, and the early answer is the gate's own")
    return len(problems)


USES_LINE = re.compile(r"^\s*(?:-\s+)?uses:\s*(?P<action>[^\s#]+)\s*(?:#\s*(?P<comment>.*\S))?\s*$")
OUR_ACTIONS = ("actions/", "dewijones92/", "./")
PINNED_ACTION = re.compile(r"^[^@]+@[0-9a-f]{40}$")
PINNED_VERSION = re.compile(r"^v\d+(\.\d+)+$")
WAY_HOME = re.compile(r"\bsecrets\.WG_")
BY_HAND_OR_CLOCK = "(github.event_name == 'schedule' || github.event_name == 'workflow_dispatch') && "


def unpinned_actions(workflow_text: str) -> list[str]:
    problems = []
    for number, line in enumerate(workflow_text.splitlines(), 1):
        used = USES_LINE.match(line)
        if not used:
            continue
        action = used["action"].strip("'\"")
        if action.startswith(OUR_ACTIONS):
            continue
        if not PINNED_ACTION.match(action):
            problems.append(f"line {number}: {action} is not named by its 40-character commit")
        elif not PINNED_VERSION.match(used["comment"] or ""):
            problems.append(f"line {number}: {action} needs its version in a comment (# v1.2.3), for Renovate")
    return problems


def workflow_reach_problems(workflow: dict) -> list[str]:
    problems = []
    top = workflow.get("permissions")
    if top != {"contents": "read"}:
        problems.append(f"the workflow's own permissions: must be contents: read, not {top!r}")
    for name, job in (workflow.get("jobs") or {}).items():
        allowed = job.get("permissions", top)
        if allowed == "write-all" or (isinstance(allowed, dict) and allowed.get("contents") == "write"):
            problems += push_to_main_problems(
                name, job.get("if"), f"{name} may write to the repo's contents and must be limited to a push to main"
            )
        for value in [*map(str, (job.get("env") or {}).values()), *step_values(job)]:
            if WAY_HOME.search(value) and not value.startswith("${{ " + BY_HAND_OR_CLOCK):
                problems.append(f"{name} is given the way home on every event; start it with {BY_HAND_OR_CLOCK!r}")
    return problems


def step_values(job: dict) -> list[str]:
    found = []
    for step in job.get("steps") or []:
        found += [str(value) for part in ("env", "with") for value in (step.get(part) or {}).values()]
        found.append(str(step.get("run") or ""))
    return found


def check_workflow_reach(workflow: dict) -> int:
    problems = workflow_reach_problems(workflow)
    for path in (*sorted(WORKFLOWS.glob("*.yml")), *sorted(ACTIONS.glob("*/action.yml"))):
        problems += [f"{path.relative_to(ROOT)}, {problem}" for problem in unpinned_actions(path.read_text())]
    for message in problems:
        fail(message)
    if not problems:
        print("  ok: third-party actions are pinned, and only a push to main may write to the repo")
    return len(problems)


COMPOSE_RULE = re.compile(r"\bcreate(?:Android)?ComposeRule\b")
WORKER_DISPATCHER = re.compile(r"\bDispatchers\.(?:Default|IO)\b")


def worker_dispatchers_in_compose_test(source: str) -> list[str]:
    code = code_only(source)
    if not COMPOSE_RULE.search(code):
        return []
    return sorted(set(WORKER_DISPATCHER.findall(code)))


IO_BY_DEFAULT = re.compile(r"\b(LengthBackfill|SharedMetadataRepair)\(")
PASSES_IO = re.compile(r"\bio\s*=")


def call_arguments(code: str, opened: int) -> str:
    depth = 0
    for at in range(opened, len(code)):
        if code[at] == "(":
            depth += 1
        elif code[at] == ")":
            depth -= 1
            if depth == 0:
                return code[opened + 1:at]
    return code[opened + 1:]


def io_left_to_default_in_compose_test(source: str) -> list[str]:
    code = code_only(source)
    if not COMPOSE_RULE.search(code):
        return []
    return sorted({
        call.group(1) for call in IO_BY_DEFAULT.finditer(code)
        if not PASSES_IO.search(call_arguments(code, call.end() - 1))
    })


def check_compose_tests_stay_on_the_main_thread() -> int:
    problems = 0
    for path in sorted(ROOT.glob("*/src/androidTest/**/*.kt")) + sorted(ROOT.glob("*/*/src/androidTest/**/*.kt")):
        source = path.read_text()
        for name in io_left_to_default_in_compose_test(source):
            problems += fail(
                f"{path.relative_to(ROOT)}: a Compose test builds {name} without `io = Dispatchers.Main`. Its own default, "
                "Dispatchers.IO, overrides the scope it is given, mainThreadScope() included, so what it feeds a screen "
                "changes on a worker thread, which can corrupt the slot table."
            )
        for dispatcher in worker_dispatchers_in_compose_test(source):
            problems += fail(
                f"{path.relative_to(ROOT)}: a Compose test builds a scope on {dispatcher}. Flows it feeds a screen "
                "then resume Compose's collector, and sometimes its recomposition, on that worker thread, "
                "which corrupts the slot table (PlayOnPickerTest crashed CI at 48e556f1). Use mainThreadScope(), "
                "and pass a main dispatcher to any class with a worker default of its own (such as `io = Dispatchers.IO`), "
                "because that default overrides the scope's."
            )
    if not problems:
        print("  ok: no Compose test runs its coroutines on a worker thread")
    return problems


REAL_APP_REACH = re.compile(r"\b(?:TotumApplication|MainActivity)\b")
LEAVES_THE_APP_AS_IT_FOUND = "LeavesTheAppAsItFound"
APP_ANDROID_TESTS = "app/src/androidTest"
REAL_APP_TEST_EXEMPT = {
    "app/src/androidTest/java/com/dewijones92/totum/account/SignInOnThisDeviceTest.kt":
        "signing in is its whole purpose and the rule never touches the token store (hard stop 1)",
    "app/src/androidTest/java/com/dewijones92/totum/video/live/WhyTvUrlsAreRefusedTest.kt":
        "only asks the real account for a token; an expired one is refreshed by the account itself",
    "app/src/androidTest/java/com/dewijones92/totum/video/live/SignedInVersusAnonymousPlayerTest.kt":
        "only asks the real account for a token and prints what YouTube answers",
    "app/src/androidTest/java/com/dewijones92/totum/video/live/OneUntrackableVideoDoesNotBlockTheOutboxTest.kt":
        "builds its own watch-history sender from the real account's token and touches no store",
    "app/src/androidTest/java/com/dewijones92/totum/reminders/ScreensStayAwakeTest.kt":
        "draws the alarm and Exsurge screens and taps nothing",
    "app/src/androidTest/java/com/dewijones92/totum/exsurge/ExsurgeAndroidPortsTest.kt":
        "reads the Exsurge view and cancels the notifications it posted",
    "app/src/androidTest/java/com/dewijones92/totum/dailyalarms/DailyAlarmDeviceTest.kt":
        "posts its own notifications and puts the real alarm board notification back; no store changes",
    "app/src/androidTest/java/com/dewijones92/totum/playback/SkipSilenceSurvivesARestartTest.kt":
        "opens MainActivity but plays on a fresh controller over an in-memory store",
    "app/src/androidTest/java/com/dewijones92/totum/ui/RotationOpensTheVideoFromTheShellTest.kt":
        "launches MainActivity and replaces its content with a FakeAppContainer",
    "app/src/androidTest/java/com/dewijones92/totum/ui/ExternalSearchTakesTheStageTest.kt":
        "launches MainActivity and replaces its content with a FakeAppContainer",
}


def reaches_the_real_app_without_the_rule(source: str) -> bool:
    code = code_only(source)
    return (
        "@Test" in code
        and bool(REAL_APP_REACH.search(code))
        and LEAVES_THE_APP_AS_IT_FOUND not in code
    )


def check_real_app_tests_leave_the_app_as_found() -> int:
    problems = 0
    stale = [path for path in REAL_APP_TEST_EXEMPT if not (ROOT / path).exists()]
    for path in sorted((ROOT / APP_ANDROID_TESTS).rglob("*.kt")):
        rel = str(path.relative_to(ROOT))
        if rel in REAL_APP_TEST_EXEMPT or not reaches_the_real_app_without_the_rule(path.read_text()):
            continue
        problems += fail(
            f"{rel} reaches the real app (TotumApplication or MainActivity) without the LeavesTheAppAsItFound rule. "
            "Instrumented tests leave the emulator's queue, settings and history as they found them: declare "
            "`@get:Rule(order = LeavesTheAppAsItFound.OUTERMOST) val leavesTheAppAsItFound = LeavesTheAppAsItFound()`, "
            "or use a FakeAppContainer, or add the file to REAL_APP_TEST_EXEMPT in preflight.py with the reason it "
            "changes nothing."
        )
    for path in stale:
        problems += fail(f"REAL_APP_TEST_EXEMPT names {path}, which does not exist: drop the allowance")
    if not problems:
        print(f"  ok: every test that reaches the real app has the rule or one of {len(REAL_APP_TEST_EXEMPT)} reasons")
    return problems


AUDIO_WORKFLOW = ROOT / ".github/workflows/audio-quality.yml"
AUDIO_TESTS = ROOT / "core/sound/src/test/kotlin/com/dewijones92/totum/playback/audioquality"
PLAYBACK_MAIN = "core/sound/src/main/kotlin/com/dewijones92/totum/playback"
PLAYBACK_IMPORT = re.compile(r"^import com\.dewijones92\.totum\.playback\.([A-Z]\w*)", re.M)


def guarded_sources(test_texts, exists) -> list:
    names = sorted({name for text in test_texts for name in PLAYBACK_IMPORT.findall(text)})
    return [path for path in (f"{PLAYBACK_MAIN}/{name}.kt" for name in names) if exists(path)]


def uncovered_by(paths, globs) -> list:
    return [path for path in paths if not any(fnmatch.fnmatchcase(path, glob) for glob in globs)]


def check_audio_quality_paths() -> int:
    if not AUDIO_WORKFLOW.exists() or not AUDIO_TESTS.exists():
        return fail("the audio-quality workflow or its test package is missing")
    workflow = yaml.safe_load(AUDIO_WORKFLOW.read_text())
    globs = (workflow.get(True) or workflow.get("on") or {}).get("push", {}).get("paths", [])
    tests = [path.read_text() for path in AUDIO_TESTS.glob("*.kt")]
    missing = uncovered_by(guarded_sources(tests, lambda path: (ROOT / path).exists()), globs)
    for path in missing:
        fail(f"{path} is used by the audio-quality suite but a change to it would not trigger audio-quality.yml")
    if not missing:
        print("  ok: every source the audio-quality suite uses triggers its workflow")
    return len(missing)


BROWSER_WORKFLOW = ROOT / ".github/workflows/browser.yml"
BUILT_WITH = ["build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradle/libs.versions.toml",
              "gradle/wrapper/gradle-wrapper.properties", "config/detekt/detekt.yml", "config/cpd/baseline.txt"]
OTHER_MODULE = re.compile(r'project\("(:[^"]+)"\)')


def made_of(module: str, build_file_of) -> list[str]:
    found, left = [], [module]
    while left:
        now = left.pop()
        if now not in found:
            found.append(now)
            left += [other for other in OTHER_MODULE.findall(build_file_of(now)) if other not in found]
    return sorted(found)


def files_of(module: str) -> list[str]:
    folder = module.strip(":").replace(":", "/")
    return [f"{folder}/build.gradle.kts", f"{folder}/src/main/Any.kt"]


def check_browser_paths() -> int:
    workflow = yaml.safe_load(BROWSER_WORKFLOW.read_text())
    on = workflow.get(True) or workflow.get("on") or {}
    modules = made_of(":browser", lambda module: (ROOT / files_of(module)[0]).read_text())
    needed = BUILT_WITH + [file for module in modules for file in files_of(module)]
    missing = uncovered_by(needed, on.get("pull_request", {}).get("paths", []))
    for path in missing:
        fail(f"the browser is built from {path}, but a change to it would not start browser.yml")
    if not on.get("schedule"):
        missing.append("schedule")
        fail("browser.yml must also run by itself every night: the phone's gate does not build the browser")
    if not missing:
        print("  ok: everything the browser is built from starts its workflow, and it runs every night")
    return len(missing)


EXSURGE_WORKFLOW = ROOT / ".github/workflows/exsurge.yml"
EXSURGE_SEAMS = [
    "core/playback/src/main/kotlin/com/dewijones92/totum/playback/PlaybackController.kt",
    "core/playback/src/main/kotlin/com/dewijones92/totum/playback/PlaybackInterruption.kt",
    "app/src/main/java/com/dewijones92/totum/di/AppContainer.kt",
    "app/src/main/AndroidManifest.xml",
    "core/playback/src/main/kotlin/com/dewijones92/totum/playback/Media3PlaybackController.kt",
    "gradle/libs.versions.toml",
]


def exsurge_sources(paths) -> list:
    return sorted(
        path for path in paths
        if "exsurge" in path.lower() and not path.startswith(("docs/", "tools/ci/"))
    ) + [seam for seam in EXSURGE_SEAMS if seam in paths]


def check_exsurge_paths() -> int:
    if not EXSURGE_WORKFLOW.exists():
        return fail("the exsurge workflow is missing")
    workflow = yaml.safe_load(EXSURGE_WORKFLOW.read_text())
    globs = (workflow.get(True) or workflow.get("on") or {}).get("push", {}).get("paths", [])
    listed = subprocess.run(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard"],
        cwd=ROOT, capture_output=True, text=True, check=True,
    ).stdout.split()
    missing = uncovered_by(exsurge_sources(set(listed)), globs)
    for path in missing:
        fail(f"{path} is part of Exsurge et Disce but a change to it would not trigger exsurge.yml")
    if not missing:
        print("  ok: every Exsurge source triggers its workflow")
    return len(missing)


APP_CONTAINER = ROOT / "app/src/main/java/com/dewijones92/totum/di/AppContainer.kt"
DIRECT_METERED_READ = re.compile(r"\bnetworkStatus(?:::|\.)(?:isMetered\b|signal\b|look\(\)\.metered\b)")


def direct_metered_reads(source: str) -> list[int]:
    code = code_only(source)
    return [number for number, line in enumerate(code.splitlines(), start=1) if DIRECT_METERED_READ.search(line)]


def check_metered_reads_go_through_network_health() -> int:
    problems = 0
    for line in direct_metered_reads(APP_CONTAINER.read_text()):
        problems += fail(
            f"{APP_CONTAINER.relative_to(ROOT)}:{line}: reads metered from networkStatus directly. Metered is read through "
            "the NetworkHealth seam (`networkHealth.now().metered`, ADR 227) so every feature hears the same answer."
        )
    if not problems:
        print("  ok: AppContainer reads metered only through NetworkHealth")
    return problems


# A yt-dlp selector that begins with a sound. `[...]` may hold a Kotlin template, and a `/` starts the next alternative.
SOUND_SELECTOR = re.compile(r'"((?:ba|bestaudio)\*?(?:\[[^"\]]*\])*(?:/[^"\s]*)?)"')
BEST_FILM = re.compile(r"(?:b|best|bv|bestvideo)\*?(?:$|[\[+])")
SELECTORS_ARE_IN = (".kt", ".py", ".sh", ".yml")


def sound_selectors_that_take_a_film(source: str) -> list[tuple[int, str]]:
    return [
        (source.count("\n", 0, found.start()) + 1, found[1])
        for found in SOUND_SELECTOR.finditer(source)
        if any(BEST_FILM.match(step) for step in found[1].split("/")[1:])
    ]


def check_sound_never_ends_in_a_best_film() -> int:
    problems = 0
    for path in repo_text_files():
        if path.suffix not in SELECTORS_ARE_IN or path.name.startswith("preflight"):
            continue
        for line, selector in sound_selectors_that_take_a_film(path.read_text(errors="replace")):
            problems += fail(
                f"{path.relative_to(ROOT)}:{line}: \"{selector}\" asks for a sound and takes the best film there is when "
                "there is none, which is a silent 1 GB. Use `SoundSelector` (ADR 345)."
            )
    if not problems:
        print("  ok: no yt-dlp selector for a sound ends in a best film")
    return problems


APP_SOURCES = ROOT / "app/src/main/java/com/dewijones92/totum"
A_TOAST = re.compile(r"\bandroid\.widget\.Toast\b|\bToast\.makeText\b")
MAKES_A_TOAST = {
    "tell/Teller.kt": "the seam itself",
    "kidlock/KidLockWindow.kt": "under the kid lock the stage lies over the bar of the shell, and the words are the way out",
}


def app_sources() -> dict[str, str]:
    return {str(path.relative_to(APP_SOURCES)): path.read_text() for path in sorted(APP_SOURCES.rglob("*.kt"))}


def toast_problems(sources: dict[str, str], allowed: dict[str, str]) -> list[str]:
    problems = []
    for name, source in sources.items():
        if "Toast" not in source:
            continue
        lines = [number for number, line in enumerate(code_only(source).splitlines(), start=1) if A_TOAST.search(line)]
        if lines and name not in allowed:
            problems.append(
                f"{name}:{lines[0]}: makes a toast of its own, which Android cuts after two lines. Tell it through the "
                "teller: `rememberTelling()` on a page, `context.teller` elsewhere (ADR 291)."
            )
    for name in allowed:
        if not A_TOAST.search(code_only(sources.get(name, ""))):
            problems.append(f"{name} is in MAKES_A_TOAST and makes no toast any more: take it out")
    return problems


def check_toasts_are_made_in_one_place() -> int:
    problems = toast_problems(app_sources(), MAKES_A_TOAST)
    for problem in problems:
        fail(problem)
    if not problems:
        print(f"  ok: a toast is made only in {', '.join(MAKES_A_TOAST)}")
    return len(problems)


# The getters of 1.11.1 that `MediaSession` makes public and that verify the thread. The second line's names exist on a
# `MediaController` too, and `nearbySession` is our `NearbyCastSession`, so those count only on something called a session.
SESSION_GETTER = re.compile(
    r"\.(?:get)?(?:[cC]onnectedControllers|[cC]ontrollerForCurrentRequest|[mM]ediaNotificationControllerInfo)\b"
    r"|\b(?!nearbySession\b)\w*[sS]ession\??\."
    r"(?:player|sessionExtras|sessionActivity|customLayout|mediaButtonPreferences"
    r"|get(?:Player|SessionExtras|SessionActivity|CustomLayout|MediaButtonPreferences))\b"
)
NAMED_FUNCTION = re.compile(r"\bfun\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(\w+)\s*\(")
NO_FUNCTION = "(outside a function)"
SESSION_CALLBACK = "a session callback; Media3 calls it on the player's thread"
SESSION_GETTERS_ON_THE_MAIN_THREAD = {
    "ControllerAccess.kt:tellTheApp": "CastStatus.publish: its methods post to main, but for connected() and "
        "pictureParked(), which are called on main (Cast's availability listener, a session callback, a post from "
        "PcScreens or NearbyCastSession, HiddenPicture's handler and player listener)",
    "ItemActionButtons.kt:onCommand": SESSION_CALLBACK,
    "ListeningSwitchButton.kt:onCommand": SESSION_CALLBACK,
    "OutsideJumps.kt:onPositionDiscontinuity": "a player listener; every player it is added to calls it on the main "
        "looper",
    "OutsideJumps.kt:tellTheApp": "the same listener; or a jump on the PC screen page, which PcScreens posts to main",
    "QueueSkipButtons.kt:tellTheApp": SESSION_CALLBACK + "; or the PC screen page's skip, which PcScreens posts to main",
    "RemoteTintedNotificationProvider.kt:tinted": "Media3 builds a notification, and hands over late artwork, on the "
        "player's thread",
    "ShownCard.kt:inputs": "onUpdateNotificationAsync, player listeners and handlers on the main looper",
    "PlaybackService.kt:onCreate": "read by the notification's text, which Media3 builds on the player's thread",
    "PlaybackService.kt:onPlayerCommandRequest": SESSION_CALLBACK,
    "PlaybackService.kt:setUpChromecast": "the debug stand-in, called from a broadcast receiver's onReceive",
    "PlaybackService.kt:askTheAppForAnItem": "a PC screen or a nearby speaker was chosen: PcScreens and ConnectAttempts "
        "post to main",
    "PlaybackService.kt:switchTo": "sets the player: a session callback, Cast's availability listener, or a post to main",
    "PlaybackService.kt:askTheAppToStepThePictureDown": "PictureWatch's handler, on the main looper",
    "PlaybackService.kt:onUpdateNotificationAsync": "Media3 calls it on the main thread",
}


def function_at_each_line(source: str) -> list[str]:
    """For each line, the innermost named function with a body in braces that is open where the line starts."""
    code = code_only(source)
    lines, open_blocks, since = [NO_FUNCTION], [], 0
    for index, char in enumerate(code):
        if char == "\n":
            lines.append(next((name for name in reversed(open_blocks) if name), NO_FUNCTION))
        elif char == "{":
            named = NAMED_FUNCTION.findall(code[since:index])
            open_blocks.append(named[-1] if named else None)
            since = index + 1
        elif char == "}":
            if open_blocks:
                open_blocks.pop()
            since = index + 1
    return lines


def session_getters(source: str) -> list[tuple[int, str]]:
    """Each line that asks a session one of these, and its function. Strings are read too: a template can ask."""
    without_comments = TOKENS.sub(
        lambda match: "\n" * match.group(0).count("\n") if match.group("block") or match.group("line") else match.group(0),
        source,
    )
    asked = [n for n, line in enumerate(without_comments.splitlines(), start=1) if SESSION_GETTER.search(line)]
    if not asked:
        return []
    functions = function_at_each_line(source)
    return [(number, functions[number - 1]) for number in asked]


def session_getter_problems(found: dict[str, list[str]], allowed) -> list[str]:
    """`found` is `File.kt:function` to the places in it."""
    new = [
        f"{', '.join(places)}: {where} asks a MediaSession something it answers only on its player's thread (Media3 1.11 "
        "throws elsewhere). Trace who calls it, then add it to SESSION_GETTERS_ON_THE_MAIN_THREAD with the reason."
        for where, places in sorted(found.items()) if where not in allowed
    ]
    gone = [
        f"SESSION_GETTERS_ON_THE_MAIN_THREAD lists {where}, which asks a MediaSession nothing now. Take it out."
        for where in sorted(set(allowed) - set(found))
    ]
    return new + gone


def session_getters_in_the_app() -> dict[str, list[str]]:
    found: dict[str, list[str]] = {}
    for pattern in ("*/src/*/**/*.kt", "*/*/src/*/**/*.kt"):
        for path in sorted(ROOT.glob(pattern)):
            relative = path.relative_to(ROOT)
            if "test" in relative.parts[relative.parts.index("src") + 1].lower():
                continue
            for number, function in session_getters(path.read_text()):
                found.setdefault(f"{path.name}:{function}", []).append(f"{relative}:{number}")
    return found


def check_session_getters_are_asked_on_the_main_thread() -> int:
    problems = session_getter_problems(session_getters_in_the_app(), SESSION_GETTERS_ON_THE_MAIN_THREAD)
    for problem in problems:
        fail(problem)
    if not problems:
        print(f"  ok: {len(SESSION_GETTERS_ON_THE_MAIN_THREAD)} functions ask a MediaSession, each with its reason to be on main")
    return len(problems)


STATUS_INDEXES = ("docs/todos/_index.md", "docs/features/_index.md", "aerarium/docs/todos/_index.md", "aerarium/docs/features/_index.md")
MD_LINK = re.compile(r"\]\(([^)#\s]+\.md)(?:#[^)]*)?\)")
TESTS_PART = re.compile(r"tests?\s+written\s+in\s+part", re.I)
TESTS_WRITTEN = re.compile(r"tests?\s+written", re.I)
TESTS_OWED = re.compile(r"tests?\s+(?:still\s+)?(?:owed|to\s+follow|pending|to\s+add|to\s+write)", re.I)


def tests_state(text: str) -> str | None:
    if TESTS_PART.search(text):
        return "written in part"
    if TESTS_WRITTEN.search(text):
        return "written"
    if TESTS_OWED.search(text):
        return "owed"
    return None


def front_matter_status(source: str) -> str | None:
    lines = source.splitlines()
    if not lines or lines[0].strip() != "---":
        return None
    for line in lines[1:]:
        if line.strip() == "---":
            return None
        if line.startswith("status:"):
            return line[len("status:"):].strip()
    return None


def index_cells(line: str) -> list[str]:
    return [cell.strip() for cell in line.strip().strip("|").split("|")]


def index_status_disagreements(index_text: str, status_of) -> list[tuple[int, str, str, str]]:
    found = []
    status_column = None
    for number, line in enumerate(index_text.splitlines(), start=1):
        if not line.startswith("|"):
            continue
        cells = index_cells(line)
        if status_column is None:
            names = [cell.lower() for cell in cells]
            if "status" in names:
                status_column = names.index("status")
            continue
        if set(line.strip("| ")) <= set("-: |") or status_column >= len(cells):
            continue
        statuses = {}
        for target in MD_LINK.findall(line):
            status = status_of(target)
            if status is not None:
                statuses[target] = status
        if len(statuses) != 1:
            continue
        ((target, file_status),) = statuses.items()
        row_state, file_state = tests_state(cells[status_column]), tests_state(file_status)
        if row_state and file_state and row_state != file_state:
            found.append((number, target, row_state, file_state))
    return found


def check_index_statuses_agree_with_their_files() -> int:
    problems = 0
    for name in STATUS_INDEXES:
        path = ROOT / name
        if not path.exists():
            continue

        def status_of(target: str, base=path.parent) -> str | None:
            file = (base / target).resolve()
            return front_matter_status(file.read_text()) if file.is_file() else None

        for number, target, row_state, file_state in index_status_disagreements(path.read_text(), status_of):
            problems += fail(
                f"{name}:{number}: the row says tests are {row_state}, but {target} says {file_state} in its `status:` line. "
                "A status is a claim; re-read the file against the code and make the row and the file say the same."
            )
    if not problems:
        print("  ok: every docs index row agrees with its file about tests")
    return problems


SETTINGS_GRADLE = ROOT / "settings.gradle.kts"
ARCHITECTURE_DOC = ROOT / "docs/architecture.md"
GRADLE_INCLUDE = re.compile(r'include\("(:[^"]+)"\)')


def modules_missing_from(settings_text: str, architecture_text: str) -> list[str]:
    return [module for module in GRADLE_INCLUDE.findall(settings_text) if f"`{module}`" not in architecture_text]


def check_architecture_names_every_module() -> int:
    problems = 0
    for module in modules_missing_from(SETTINGS_GRADLE.read_text(), ARCHITECTURE_DOC.read_text()):
        problems += fail(
            f"docs/architecture.md never names `{module}`, which settings.gradle.kts includes. Add it to the module table "
            "and the module notes."
        )
    if not problems:
        print("  ok: docs/architecture.md names every Gradle module")
    return problems


SMALL_SCREEN_SCRIPT = ROOT / "tools/emulator/small-screen-itest.sh"
SMALL_SCREEN_FORBIDDEN = re.compile(r"\b(?:install|uninstall|gradle|gradlew)\b|\bpm\s+clear\b")
SMALL_SCREEN_REQUIRED = ("trap cleanup EXIT", "wm size reset", "wm density reset", "totum-api35")


def small_screen_script_problems(source: str) -> list[str]:
    code = "\n".join(line for line in source.splitlines() if not line.lstrip().startswith("#"))
    problems = [f"mentions `{match.group(0)}`" for match in SMALL_SCREEN_FORBIDDEN.finditer(code)]
    problems += [f"no longer contains `{needed}`" for needed in SMALL_SCREEN_REQUIRED if needed not in code]
    return problems


def check_small_screen_script_stays_safe() -> int:
    problems = 0
    for problem in small_screen_script_problems(SMALL_SCREEN_SCRIPT.read_text()):
        problems += fail(
            f"{SMALL_SCREEN_SCRIPT.relative_to(ROOT)} {problem}. It runs on the signed-in totum-api35 against the "
            "installed APKs, so it must never install, uninstall, clear data or run gradle (hard stop 1) and must "
            "always put the screen size and density back (a trap on EXIT)."
        )
    if not problems:
        print("  ok: small-screen-itest.sh never installs or clears and always resets the screen")
    return problems


PR_QUALITY_SETTINGS = ROOT / ".github/pr-quality.json"
MAX_TRACKED_MB = 5
SECRET_NAMES = (
    "*.keystore", "*.jks", "*.p12", "*.pfx", "*.pem", "*.key",
    "keystore.properties", "local.properties", "google-services.json",
    ".env", ".env.*",
    "youtube_account.xml",
)
NOT_SECRET = ".env.example"


def files_that_must_not_be_pushed(sizes: dict[str, int], big_on_purpose: dict[str, float]) -> list[str]:
    problems = []
    for path, size in sorted(sizes.items()):
        name = pathlib.PurePosixPath(path).name.lower()
        if name != NOT_SECRET and any(fnmatch.fnmatch(name, pattern) for pattern in SECRET_NAMES):
            problems.append(f"{path} is a secret, a sign-in or a local settings file by its name (hard stop 5)")
        limit = big_on_purpose.get(path, MAX_TRACKED_MB)
        megabytes = size / (1024 * 1024)
        if megabytes > limit:
            problems.append(
                f"{path} is {megabytes:.2f} MB, over its {limit} MB limit; one that is big on purpose goes in "
                f"{PR_QUALITY_SETTINGS.relative_to(ROOT)}"
            )
    return problems


def check_no_file_that_must_not_be_pushed() -> int:
    listed = subprocess.run(["git", "ls-files", "-z"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
    sizes = {name: (ROOT / name).stat().st_size for name in listed.split("\0") if name and (ROOT / name).is_file()}
    big_on_purpose = json.loads(PR_QUALITY_SETTINGS.read_text())["bigOnPurpose"]
    problems = files_that_must_not_be_pushed(sizes, big_on_purpose)
    for problem in problems:
        fail(problem)
    if not problems:
        print(f"  ok: none of {len(sizes)} tracked files is a secret by name or too big ({len(big_on_purpose)} big on purpose)")
    return len(problems)


RULESET = ROOT / ".github/rulesets/main.json"
WORKFLOWS = ROOT / ".github/workflows"
ACTIONS = ROOT / ".github/actions"
PATH_FILTERS = ("paths", "paths-ignore")
DEFAULT_PR_TYPES = {"opened", "synchronize", "reopened"}
STATUS_POSTERS = {"AI review": "dewijones92/semel-scriptum-ubique-valet/.github/workflows/ai-review.yml@"}
STATUS_PERMISSIONS = {"contents": "read", "pull-requests": "read", "statuses": "write"}


def required_contexts(ruleset: dict) -> list[str]:
    return [
        check["context"]
        for rule in ruleset.get("rules") or []
        if rule.get("type") == "required_status_checks"
        for check in (rule.get("parameters") or {}).get("required_status_checks") or []
    ]


def pull_request_trigger(workflow: dict) -> dict | None:
    on = workflow.get(True, workflow.get("on"))
    if isinstance(on, str):
        return {} if on == "pull_request" else None
    if isinstance(on, list):
        return {} if "pull_request" in on else None
    if isinstance(on, dict) and "pull_request" in on:
        return on["pull_request"] or {}
    return None


def trigger_problems(where: str, workflow: dict) -> list[str]:
    trigger = pull_request_trigger(workflow)
    if trigger is None:
        return [f"{where} does not run on pull_request, so no PR would ever get it"]
    problems = []
    filters = [key for key in PATH_FILTERS if key in trigger]
    if filters:
        problems.append(
            f"{where} filters pull_request by {' and '.join(filters)}: a PR the filter leaves out never gets the "
            "check and waits forever; skip the job's work with `if:` instead, which counts as passing (ADR 248)"
        )
    types = set(trigger.get("types") or DEFAULT_PR_TYPES)
    if not DEFAULT_PR_TYPES <= types:
        problems.append(
            f"{where} runs on pull_request types {sorted(types)}, missing {sorted(DEFAULT_PR_TYPES - types)}: "
            "a PR event without a run leaves the check missing on that commit"
        )
    return problems


def reports(context: str, job_id: str, job: dict) -> bool:
    if context in STATUS_POSTERS:
        return job.get("uses", "").startswith(STATUS_POSTERS[context])
    name = job.get("name", job_id)
    return context.startswith(f"{name} / ") if "uses" in job else context == name


def ungranted(permissions) -> list[str]:
    granted = permissions if isinstance(permissions, dict) else {}
    return [f"{scope}: {level}" for scope, level in STATUS_PERMISSIONS.items() if granted.get(scope) not in (level, "write")]


def required_check_problems(ruleset: dict, workflows: dict[str, dict]) -> list[str]:
    problems = []
    for context in required_contexts(ruleset):
        owners = [
            (file, job_id, job)
            for file, workflow in sorted(workflows.items())
            for job_id, job in (workflow.get("jobs") or {}).items()
            if reports(context, job_id, job)
        ]
        if not owners:
            problems.append(
                f"required check {context!r} comes from no job in .github/workflows, so every PR would wait for it forever"
            )
        for file, job_id, job in owners:
            where = f"required check {context!r} ({file}, job {job_id})"
            problems += trigger_problems(where, workflows[file])
            if "uses" in job and "if" in job:
                problems.append(f"{where} calls a shared workflow under an `if:`: skipped, it never reports the check")
            missing = ungranted(job.get("permissions", workflows[file].get("permissions")))
            if context in STATUS_POSTERS and missing:
                problems.append(f"{where} does not grant {', '.join(missing)}, so the shared workflow cannot post the status")
    return problems


def check_required_checks_always_report() -> int:
    if not RULESET.exists():
        return fail(f"{RULESET.relative_to(ROOT)} is missing, so the required checks cannot be checked (ADR 248)")
    ruleset = json.loads(RULESET.read_text())
    workflows = {path.name: yaml.safe_load(path.read_text()) or {} for path in sorted(WORKFLOWS.glob("*.yml"))}
    problems = required_check_problems(ruleset, workflows)
    for problem in problems:
        fail(problem)
    if not problems:
        print(f"  ok: every required check ({', '.join(required_contexts(ruleset))}) reports on every pull request")
    return len(problems)


# The titles an example of a download may have. Each is made up here, or in the public domain where it says so.
EXAMPLE_TITLES = {
    "a made up film", "alston", "amber flux", "bobbins", "cam", "caroline's web", "dorn part two", "film", "hill pass",
    "lumo", "movie", "my lamp is mended", "one pass", "plums and porridge", "public domain film", "public domain show",
    "show", "show name", "skrel", "slow otters", "some film", "some show", "spinel tub ii: the din continues",
    "the mallet", "the mallet 1-4 pack", "the show", "the white lupin", "tin stork 5", "walter's bone", "zib",
    "night of the living dead",  # 1968, public domain
    "nosferatu",  # 1922, public domain
    "sherlock jr",  # 1924, public domain
    "the bat",  # 1959, public domain
}
# Files that may still name real ones, each with the reason. One that names none any more comes off the list.
NAMES_REAL_DOWNLOADS = {
    "tools/finder-eval/cases.json":
        "asks a real model about films it knows; docs/todos/ai-examples-in-the-public-domain.md",
}
DOWNLOAD_QUALITY = re.compile(r"(?<![A-Za-z0-9])(?:720|1080|2160)p(?![A-Za-z0-9])", re.I)
DOWNLOAD_MADE_FROM = re.compile(
    r"(?<![A-Za-z0-9])(?:blu-?ray|b[rd]rip|web(?:-?dl|-?rip)?|hdtv|dvdrip|remux|(?:hd)?cam"
    r"|[xh]\.?26[45]|hevc|avc|av1|xvid|divx)(?![A-Za-z0-9])", re.I,
)
# A year (not the start of a date) or a season, then the short words a release puts after it, each with a capital or a
# digit.
DOWNLOAD_TAIL = re.compile(
    r"[ ._(\[]+(?:(?:19|20)\d\d(?!-?\d)|S\d\d(?:E[\w$%{}]+?)?)(?=[ ._)\]-])"
    r"(?:[ ._()\[\]-]+(?:[A-Z0-9][A-Za-z0-9+]*|web(?:rip)?|dl|bluray|brrip|dvdrip|hevc|[xh]26[45])"
    r"(?![A-Za-z0-9])){2,9}"
)
BEFORE_A_NAME = re.compile(r"""["“”`/|<>=;*{]|\\n""")


def title_words(text: str) -> str:
    return " ".join(re.findall(r"[^\W_]+", re.sub(r"\\?['’]", "", text.lower())))


def unknown_download_titles(text: str) -> list[tuple[int, str]]:
    """Line and name of each download-style name whose title is not in [EXAMPLE_TITLES].

    In a sentence nothing shows where a title of several words begins, so its words only have to come last before the
    year. A title of one word has to stand alone, or any title that ends in "film" would pass.
    """
    known = {title_words(title) for title in EXAMPLE_TITLES}
    several = tuple(f" {title}" for title in known if " " in title)
    found = []
    for number, line in enumerate(text.splitlines(), 1):
        if not DOWNLOAD_QUALITY.search(line):
            continue
        for tail in DOWNLOAD_TAIL.finditer(line):
            made = tail.group(0)
            if not (DOWNLOAD_QUALITY.search(made) and DOWNLOAD_MADE_FROM.search(made)):
                continue
            title = BEFORE_A_NAME.split(line[:tail.start()])[-1].strip()
            words = title_words(title)
            if words and words not in known and not f" {words}".endswith(several):
                found.append((number, f"{title}{made}"))
    return found


def example_title_problems(texts: dict[str, str], allowed: dict[str, str]) -> list[str]:
    problems = []
    for path, text in sorted(texts.items()):
        names = unknown_download_titles(text)
        if path in allowed:
            if not names:
                problems.append(f"{path} is in NAMES_REAL_DOWNLOADS but names no such download any more: take it off")
            continue
        problems += [
            f"{path}:{number} has an example written like a download, and its title is not on the list: `{name}`. "
            "This repo is public: use a title from EXAMPLE_TITLES in tools/ci/preflight.py with the same number of "
            "words, or add one you made up. In a sentence, put the name in quotes."
            for number, name in names
        ]
    problems += [f"NAMES_REAL_DOWNLOADS names {path}, which is gone" for path in sorted(allowed.keys() - texts.keys())]
    return problems


def texts_that_name_a_quality() -> dict[str, str]:
    """Asked of git, because reading every file for it takes seconds and git takes a fraction of one."""
    listed = subprocess.run(
        ["git", "grep", "-lzIiE", "--untracked", "(720|1080|2160)p"],
        cwd=ROOT, capture_output=True, text=True, check=True,
    ).stdout.split("\0")
    return {name: (ROOT / name).read_text(errors="replace") for name in listed if name}


def check_example_titles_are_made_up() -> int:
    problems = 0
    texts = texts_that_name_a_quality()
    for problem in example_title_problems(texts, NAMES_REAL_DOWNLOADS):
        problems += fail(problem)
    if not problems:
        print(f"  ok: every example written like a download has a made-up title ({len(texts)} files name a quality)")
    return problems


# The repo is public. When its owner is not at home is nobody's business, and it says nothing about a decision.
OWNER_NOT_AT_HOME = re.compile(
    r"\bDewi,?\s+(?:who\s+)?(?:is|was|will\s+be)\s+(?:still\s+)?(?:away|abroad|travelling|on\s+holiday|not\s+(?:at\s+)?home)\b"
    r"|\b(?:when|until|once|while|after|before)\s+Dewi\s+(?:is|was|gets|comes|returns)\s+(?:back|home)\b", re.I,
)


def says_the_owner_is_away(text: str) -> list[int]:
    """The line of each place, also where a line break falls inside it."""
    return [text.count("\n", 0, found.start()) + 1 for found in OWNER_NOT_AT_HOME.finditer(text)]


def texts_that_name_the_owner() -> dict[str, str]:
    listed = subprocess.run(
        ["git", "grep", "-lzIi", "--untracked", "-w", "-F", "Dewi"],
        cwd=ROOT, capture_output=True, text=True, check=True,
    ).stdout.split("\0")
    return {name: (ROOT / name).read_text(errors="replace") for name in listed if name}


def check_nothing_says_the_owner_is_away() -> int:
    problems = 0
    texts = texts_that_name_the_owner()
    for path, text in sorted(texts.items()):
        for number in says_the_owner_is_away(text):
            problems += fail(
                f"{path}:{number} says when the owner is not at home. This repo is public: write who chose "
                "(\"the choices are Claude's\") or what it waits for (\"a real phone\"), and leave the rest out."
            )
    if not problems:
        print(f"  ok: nothing says when the owner is not at home ({len(texts)} files name them)")
    return problems


def main() -> int:
    options = argparse.ArgumentParser(description="The parts of CI that the Gradle gate cannot see.")
    options.add_argument("--evidence", type=pathlib.Path, help="an existing folder for the names of some suites' tests")
    evidence = options.parse_args().evidence
    print(f"preflight: {WORKFLOW.relative_to(ROOT)}")
    problems, workflow = check_yaml()
    if problems:
        return problems
    print("  ok: ci.yml parses")
    registered = subprocess.run(
        [sys.executable, str(ROOT / "tools/ci/check-live-tests-registered.py")],
        capture_output=True, text=True,
    )
    if registered.returncode != 0:
        print(registered.stdout.rstrip())
        problems += 1
    else:
        print("  ok: all live instrumented tests are registered")
    problems += check_no_conflict_markers()
    problems += check_live_list_expands()
    problems += check_manual_tests_are_marked()
    problems += check_live_tests_skip_when_youtube_refuses()
    problems += check_python_tests(evidence)
    problems += check_no_cross_line_variables(workflow)
    problems += check_shell_syntax(workflow)
    problems += check_release_channels(workflow)
    problems += check_signing_key()
    problems += check_gate_shows_everything_red(workflow)
    problems += check_text_wraps_instead_of_truncating()
    problems += check_instrumented_test_names_dex()
    problems += check_compose_tests_stay_on_the_main_thread()
    problems += check_real_app_tests_leave_the_app_as_found()
    problems += check_audio_quality_paths()
    problems += check_exsurge_paths()
    problems += check_browser_paths()
    problems += check_metered_reads_go_through_network_health()
    problems += check_session_getters_are_asked_on_the_main_thread()
    problems += check_toasts_are_made_in_one_place()
    problems += check_sound_never_ends_in_a_best_film()
    problems += check_small_screen_script_stays_safe()
    problems += check_index_statuses_agree_with_their_files()
    problems += check_architecture_names_every_module()
    problems += check_no_file_that_must_not_be_pushed()
    problems += check_required_checks_always_report()
    problems += check_example_titles_are_made_up()
    problems += check_nothing_says_the_owner_is_away()
    problems += check_workflow_reach(workflow)
    if problems:
        print(f"\npreflight FAILED with {problems} problem(s) — none of these would show up in the Gradle gate.")
        return 1
    print("preflight passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
