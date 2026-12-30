#!/usr/bin/env python3
"""Checks that the shards of the instrumented tests ran every test between them, each once.

Splitting the tests must not lose one silently, and a shard's own green says nothing about a test no shard was
given. So the full list comes from somewhere else: the test runner itself, asked on the device for every test
without running any (`-e log true`) and without being told about shards.

    instrumented-tests.py ran                     what Gradle's results say this shard ran
    instrumented-tests.py list --not-class A,B    every test the runner finds on the emulator
    instrumented-tests.py compare <folder>        the two against each other, over every shard's files

`ran` and `list` write to build/ci-logs/, which each shard uploads. `list` needs the app and every test app installed.
"""
import argparse
import pathlib
import re
import subprocess
import sys
import xml.etree.ElementTree as ElementTree
from collections import Counter

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = pathlib.Path("build/ci-logs")
RAN = "ran-tests.txt"
ALL = "all-tests.txt"
OURS = "com.dewijones92."
# As in app/build.gradle.kts: these run in exsurge.yml. If the two differ, `compare` names every test it is about.
NOT_PACKAGE = "com.dewijones92.totum.exsurge"
# Modules whose tests run in a workflow of their own, so that they cannot hold up a release of the phone app: the TV app
# on a TV (ADR 297), and the browser, which is only in the build when it is asked for (ADR 334).
IN_THEIR_OWN_WORKFLOW = {"tv": "tv.yml", "browser": "browser.yml"}
DEVICE_TIMEOUT_S = 300
SHOWN = 30
REPORTS = re.compile(r"instrumented-reports-(\d+)-attempt-(\d+)")
STATUS = re.compile(r"^INSTRUMENTATION_STATUS: (class|test|numtests)=(.*)$")


def fail(message: str) -> int:
    print(f"::error::{message}")
    return 1


def write(path: pathlib.Path, tests: list[str]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("".join(f"{test}\n" for test in sorted(tests)), encoding="utf-8")


def modules_with_tests(root: pathlib.Path) -> list[pathlib.Path]:
    """Every module with an instrumented test in it, from the sources, so one Gradle never built is noticed."""
    sources = [folder / "src/androidTest" for pattern in ("*", "*/*") for folder in root.glob(pattern)]
    return sorted(
        source.parents[1]
        for source in sources
        if source.is_dir()
        and source.parents[1].relative_to(root).as_posix() not in IN_THEIR_OWN_WORKFLOW
        and any("@Test" in path.read_text(encoding="utf-8") for path in source.rglob("*.kt"))
    )


def tests_in_results(root: pathlib.Path) -> list[str]:
    """`class#test` for every test in Gradle's results, a skipped one included: it was given to this shard."""
    return [
        f"{case.get('classname')}#{case.get('name')}"
        for module in modules_with_tests(root)
        for path in sorted((module / "build/outputs/androidTest-results").rglob("TEST-*.xml"))
        for case in ElementTree.parse(path).getroot().iter("testcase")
    ]


def tests_listed(output: str) -> tuple[list[str], int]:
    """The tests in `am instrument -r` output, and how many the runner said there are."""
    found: set[str] = set()
    said = 0
    seen: dict[str, str] = {}
    for line in output.splitlines():
        if line.startswith("INSTRUMENTATION_STATUS_CODE:"):
            if "class" in seen and "test" in seen:
                found.add(f"{seen['class']}#{seen['test']}")
            seen = {}
        elif match := STATUS.match(line.rstrip("\r")):
            seen[match.group(1)] = match.group(2)
            if match.group(1) == "numtests":
                said = int(match.group(2))
    return sorted(found), said


def adb(*arguments: str) -> str:
    done = subprocess.run(["adb", *arguments], capture_output=True, text=True, timeout=DEVICE_TIMEOUT_S)
    if done.returncode != 0:
        raise SystemExit(fail(f"adb {' '.join(arguments[:3])} failed: {done.stdout.strip()} {done.stderr.strip()}"))
    return done.stdout


def ran() -> int:
    tests = tests_in_results(ROOT)
    write(OUT / RAN, tests)
    print(f"dewidebug this shard ran {len(tests)} test(s)")
    return 0 if tests else fail("this shard has no test results at all")


def list_all(not_class: str) -> int:
    modules = [str(module.relative_to(ROOT)) for module in modules_with_tests(ROOT)]
    runners = re.findall(r"^instrumentation:(\S+)", adb("shell", "pm", "list", "instrumentation"), re.MULTILINE)
    ours = sorted(runner for runner in runners if runner.startswith(OURS))
    if len(ours) != len(modules):
        return fail(f"{len(modules)} modules have instrumented tests ({modules}) but the device has these test apps: {ours}")

    every: list[str] = []
    for runner in ours:
        tests, said = tests_listed(
            adb(
                "shell", "am", "instrument", "-w", "-r", "-e", "log", "true",
                "-e", "notClass", not_class, "-e", "notPackage", NOT_PACKAGE, runner,
            )
        )
        print(f"dewidebug {runner}: {len(tests)} test(s), and the runner said {said}")
        if not tests or len(tests) != said:
            return fail(f"{runner} listed {len(tests)} test(s) and said there are {said}, so the list cannot be trusted")
        every += tests
    write(OUT / ALL, every)
    return 0


def problems_between(every: list[str], shards: dict[str, list[str]]) -> list[str]:
    """What is wrong with the shards' tests against the full list, one line for each kind."""
    times = Counter(test for tests in shards.values() for test in tests)
    kinds = (
        ("ran in no shard", sorted(set(every) - set(times))),
        ("ran in more than one shard", sorted(test for test, count in times.items() if count > 1)),
        ("ran but the runner did not list them", sorted(set(times) - set(every))),
    )
    return [
        f"{len(tests)} test(s) {kind}: {', '.join(tests[:SHOWN])}" + (" and more" if len(tests) > SHOWN else "")
        for kind, tests in kinds
        if tests
    ]


def latest_reports(folder: pathlib.Path) -> list[pathlib.Path]:
    """Each shard's reports from its latest attempt: one that was run again leaves those of the failed attempt too."""
    latest: dict[int, tuple[int, pathlib.Path]] = {}
    for path in folder.iterdir():
        if match := REPORTS.fullmatch(path.name):
            shard, attempt = int(match.group(1)), int(match.group(2))
            latest[shard] = max(latest.get(shard, (0, path)), (attempt, path))
    return [path for _, (_, path) in sorted(latest.items())]


def compare(folder: pathlib.Path) -> int:
    reports = latest_reports(folder)
    lists = [path for report in reports for path in report.rglob(ALL)]
    if len(lists) != 1:
        return fail(f"expected one full list of the instrumented tests and found {len(lists)}")
    every = lists[0].read_text(encoding="utf-8").splitlines()
    shards = {
        str(path.relative_to(folder)): path.read_text(encoding="utf-8").splitlines()
        for report in reports
        for path in report.rglob(RAN)
    }
    for name, tests in shards.items():
        print(f"dewidebug {name}: {len(tests)} test(s)")
    print(f"dewidebug the runner lists {len(every)} test(s); the {len(shards)} shard(s) ran {sum(map(len, shards.values()))}")
    if not every:
        return fail("the full list of the instrumented tests is empty")
    problems = problems_between(every, shards)
    for problem in problems:
        fail(problem)
    return 1 if problems else 0


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("ran")
    commands.add_parser("list").add_argument("--not-class", required=True)
    commands.add_parser("compare").add_argument("folder", type=pathlib.Path)
    args = parser.parse_args(argv)
    if args.command == "ran":
        return ran()
    if args.command == "list":
        return list_all(args.not_class)
    return compare(args.folder)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
