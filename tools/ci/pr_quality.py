#!/usr/bin/env python3
"""The checks behind the `pr-quality` required check (ADR 248), runnable on any clone.

    pr_quality.py pr      the pull request's title and description, from $PR_TITLE and $PR_BODY
    pr_quality.py files   every tracked file: size, secret or local-config names, YAML, relative markdown links

The title is a Conventional Commit, because it becomes the subject of the merge or squash commit and so a
line of the release notes; GitHub's Revert button's own title, `Revert "<title>"`, is accepted as it comes. The description must say something beyond the template: the template's own
headings, comments and checklist lines count for nothing, ticked or not. Emojis are welcome in both
(ADR 43); this is the one difference from the outdoor-ar-poc checks it was copied from.

No tracked file may exceed 5 MB, except the bundled ffmpeg and ffprobe binaries (CLAUDE.md, Architecture:
~7 MB each per ABI), which have their own ceiling so a runaway rebuild is still caught. `preflight.py`
runs the `files` checks too, so a broken link or an oversized file is caught before a push.
"""
import fnmatch
import os
import pathlib
import re
import subprocess
import sys
from dataclasses import dataclass
from urllib.parse import unquote

ROOT = pathlib.Path(__file__).resolve().parents[2]
TEMPLATE = ROOT / ".github/PULL_REQUEST_TEMPLATE.md"

TYPES = ("feat", "fix", "docs", "test", "chore", "refactor", "style", "ci", "perf", "build", "revert")
TITLE = re.compile(rf"^({'|'.join(TYPES)})(\([a-z0-9._/-]+\))?!?: \S.{{2,}}$")
GITHUB_REVERT = re.compile(r'^Revert ".*\S.*"$')
MIN_DESCRIPTION_CHARS = 40

MB = 1024 * 1024
MAX_BYTES = 5 * MB


@dataclass(frozen=True)
class BigOnPurpose:
    glob: str
    ceiling: int
    reason: str


BIG_ON_PURPOSE = (
    BigOnPurpose(
        "app/src/main/jniLibs/*/libffmpeg.so", 10 * MB,
        "ffmpeg is bundled per ABI (CLAUDE.md, Architecture: the tracked binaries are not a mistake)",
    ),
    BigOnPurpose(
        "app/src/main/jniLibs/*/libffprobe.so", 10 * MB,
        "ffprobe is bundled per ABI beside ffmpeg (CLAUDE.md, Architecture)",
    ),
)

FORBIDDEN_NAMES = (
    "*.keystore", "*.jks", "*.p12", "*.pfx", "*.pem", "*.key",
    "keystore.properties", "local.properties", "google-services.json",
    ".env", ".env.*",
    "youtube_account.xml",
)
ALLOWED_NAMES = frozenset({".env.example"})

COMMENT = re.compile(r"<!--.*?-->", re.DOTALL)
TICK = re.compile(r"\[[xX]\]")
EMPTY_BULLET = re.compile(r"^[-*]\s*(\[[ xX]\])?\s*$")
LINK = re.compile(r"!?\[[^\]]*\]\(([^)]+)\)")
FENCE = re.compile(r"(```|~~~).*?\1", re.DOTALL)
CODE_SPAN = re.compile(r"`[^`\n]+`")
EXTERNAL = ("http://", "https://", "mailto:", "#")


def title_problems(title: str) -> list[str]:
    if TITLE.match(title.strip()) or GITHUB_REVERT.match(title.strip()):
        return []
    return [
        f"PR title is not a Conventional Commit: {title.strip()!r}. Expected '<type>(<optional scope>): <summary>', "
        f"type one of {', '.join(TYPES)}, or GitHub's own 'Revert \"<title>\"'"
    ]


def normalised(line: str) -> str:
    return TICK.sub("[ ]", line.strip())


def template_lines(template: str) -> frozenset[str]:
    return frozenset(normalised(line) for line in COMMENT.sub("", template).splitlines() if line.strip())


def written_text(body: str, template: str) -> str:
    own = template_lines(template)
    kept = []
    for line in COMMENT.sub("", body or "").splitlines():
        text = normalised(line)
        if not text or text.startswith("#") or EMPTY_BULLET.match(text) or text in own:
            continue
        kept.append(text)
    return " ".join(kept)


def description_problems(body: str, template: str) -> list[str]:
    written = written_text(body, template)
    if len(written) >= MIN_DESCRIPTION_CHARS:
        return []
    return [
        f"PR description has {len(written)} characters of its own beyond the template (needs {MIN_DESCRIPTION_CHARS}): "
        "say what changed and why"
    ]


def size_problems(sizes: dict[str, int]) -> list[str]:
    problems = []
    for path, size in sorted(sizes.items()):
        exception = next((big for big in BIG_ON_PURPOSE if fnmatch.fnmatchcase(path, big.glob)), None)
        limit = exception.ceiling if exception else MAX_BYTES
        if size <= limit:
            continue
        if exception:
            problems.append(
                f"{path} is {size / MB:.2f} MB, over even its own {limit / MB:.0f} MB ceiling ({exception.reason})"
            )
        else:
            problems.append(f"{path} is {size / MB:.2f} MB, over the 5 MB limit for a tracked file")
    return problems


def forbidden_problems(paths: list[str]) -> list[str]:
    problems = []
    for path in sorted(paths):
        name = os.path.basename(path)
        if name in ALLOWED_NAMES:
            continue
        pattern = next((p for p in FORBIDDEN_NAMES if fnmatch.fnmatch(name, p) or fnmatch.fnmatch(path, p)), None)
        if pattern:
            problems.append(f"{path} matches {pattern!r}: a secret, keystore or local config file must not be tracked")
    return problems


def yaml_problems(paths: list[str], read) -> list[str]:
    import yaml

    problems = []
    for path in sorted(paths):
        try:
            list(yaml.safe_load_all(read(path)))
        except (yaml.YAMLError, UnicodeDecodeError) as error:
            problems.append(f"{path} is not valid YAML: {error}")
    return problems


def link_target(raw: str) -> str | None:
    target = raw.strip()
    if target.startswith("<") and ">" in target:
        target = target[1:target.index(">")]
    target = target.split()[0] if target.split() else ""
    if not target or target.startswith(EXTERNAL):
        return None
    path = unquote(target.split("#", 1)[0].split("?", 1)[0])
    return path or None


def link_problems(md_path: str, text: str, exists) -> list[str]:
    prose = CODE_SPAN.sub("", FENCE.sub("", text))
    base = os.path.dirname(md_path)
    problems = []
    for match in LINK.finditer(prose):
        path = link_target(match.group(1))
        if path is None:
            continue
        resolved = path.lstrip("/") if path.startswith("/") else os.path.normpath(os.path.join(base, path))
        if not exists(resolved):
            problems.append(f"{md_path} links to {match.group(1).strip()!r}, which resolves to {resolved!r} and does not exist")
    return problems


def tracked(*patterns: str) -> list[str]:
    output = subprocess.check_output(["git", "ls-files", "-z", *patterns], cwd=ROOT)
    return [path for path in output.decode("utf-8").split("\0") if path]


def file_problems() -> tuple[list[str], str]:
    paths = [path for path in tracked() if (ROOT / path).is_file()]
    sizes = {path: (ROOT / path).stat().st_size for path in paths}
    yaml_files = [path for path in paths if path.endswith((".yml", ".yaml"))]
    markdown = [path for path in paths if path.endswith(".md")]

    def read(path: str) -> str:
        return (ROOT / path).read_text(encoding="utf-8")

    def exists(path: str) -> bool:
        return (ROOT / path).exists()

    problems = size_problems(sizes) + forbidden_problems(paths) + yaml_problems(yaml_files, read)
    for path in markdown:
        problems += link_problems(path, read(path), exists)
    allowed = sorted(path for path in paths if sizes[path] > MAX_BYTES and not size_problems({path: sizes[path]}))
    summary = (
        f"{len(paths)} tracked files, {len(yaml_files)} YAML, {len(markdown)} markdown; "
        f"over 5 MB on purpose: {', '.join(allowed) or 'none'}"
    )
    return problems, summary


def run_pr() -> int:
    title = os.environ.get("PR_TITLE", "")
    body = os.environ.get("PR_BODY", "")
    template = TEMPLATE.read_text(encoding="utf-8") if TEMPLATE.exists() else ""
    problems = title_problems(title) + description_problems(body, template)
    print(f"dewidebug pr-quality: title={title.strip()!r} description_chars_beyond_template={len(written_text(body, template))}")
    return report(problems, "title and description pass")


def run_files() -> int:
    problems, summary = file_problems()
    print(f"dewidebug pr-quality: {summary}")
    return report(problems, "tracked files pass")


def report(problems: list[str], ok: str) -> int:
    for problem in problems:
        print(f"::error::{problem}")
    if problems:
        print(f"pr-quality: {len(problems)} problem(s)")
        return 1
    print(f"pr-quality: {ok}")
    return 0


def main(argv: list[str]) -> int:
    commands = {"pr": run_pr, "files": run_files}
    if len(argv) != 2 or argv[1] not in commands:
        print(__doc__)
        return 2
    return commands[argv[1]]()


if __name__ == "__main__":
    sys.exit(main(sys.argv))
