#!/usr/bin/env python3
"""Prints the tables of ADRs, decisions, todos and tests from the files themselves, and finds an answer in them (ADR 364).

    python3 tools/docs/index.py find why is dynamic colour off      # looks in all of docs/ and in CLAUDE.md
    python3 tools/docs/index.py adr|decisions|todos|tests [words]   # one table, or its rows with these words
    python3 tools/docs/index.py next [aerarium]                     # an ADR number that no pushed branch holds
    python3 tools/docs/index.py check [--open]                      # before a merge; --open looks at the open pull requests too
"""
import collections
import datetime
import json
import math
import os
import pathlib
import re
import signal
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
APPS = ("docs", "aerarium/docs")
KINDS = ("adr", "decisions", "todos", "tests")
OLD_TABLES = tuple(
    f"{app}/{name}" for app in APPS for name in ("adr/_index.md", "decisions.md", "todos/_index.md", "tests/_index.md")
)
NO_NEW_ROWS_FROM = datetime.date(2027, 1, 3)
LONGEST_IN_SHORT = 240
NEEDED = {
    "adr": ("title", "kind", "status", "updated", "in_short"),
    "decisions": ("title", "kind", "updated", "in_short"),
    "todos": ("title", "kind", "status", "area", "priority", "updated", "in_short"),
    "tests": ("title", "kind", "updated"),
}
NOT_ASKED_FOR = set(
    "a an and any are as at be by can cover covers decide decides did do does for from get gets has have how i in is it its of off "
    "on or our out so that the their there they this to was we what when where which who why with you".split()
)

Entry = collections.namedtuple("Entry", "kind where title note short body")


def front_matter(text: str) -> dict:
    match = re.match(r"---\n(.*?)\n---\n", text, re.S)
    pairs = (line.partition(":") for line in match[1].splitlines()) if match else ()
    return {key.strip(): value.strip() for key, colon, value in pairs if colon}


def rows(text: str) -> list:
    """The rows and list items of a page without the heads of its tables: (line number, heading above it, cells)."""
    found, heading = [], ""
    for number, line in enumerate(text.splitlines(), start=1):
        if line.startswith("#"):
            heading = line.strip("# ")
        elif line.startswith("|") and not set(line) - set("|-: "):
            found = found[:-1]
        elif line.startswith("|"):
            found.append((number, heading, [cell.strip() for cell in line.strip().strip("|").split(" | ")]))
        elif line.startswith("- "):
            found.append((number, heading, [line[2:]]))
    return found


def files(root: pathlib.Path, app: str, kind: str) -> list:
    folder = root / app / kind
    names = sorted(folder.glob("*.md")) if folder.is_dir() else []
    return [path for path in names if path.name != "_index.md" and (kind != "adr" or re.match(r"\d{4}-", path.name))]


def old_table(root: pathlib.Path, app: str, kind: str) -> str:
    path = root / app / ("decisions.md" if kind == "decisions" else f"{kind}/_index.md")
    return path.read_text() if path.is_file() else ""


def linked(text: str) -> set:
    return set(re.findall(r"([\w.-]+\.md)\b", text))


def entries(root: pathlib.Path) -> list:
    found = []
    for app in APPS:
        of = " (Aerarium)" if app.startswith("aerarium") else ""
        for kind in KINDS:
            known = {}
            for number, heading, cells in rows(old_table(root, app, kind)):
                names = [name for name in linked(cells[0] + cells[min(1, len(cells) - 1)]) if (root / app / kind / name).is_file()]
                if kind in ("adr", "todos") and names:
                    known.update({name: cells for name in names})
                    continue
                table = "decisions.md" if kind == "decisions" else f"{kind}/_index.md"
                title = cells[0] if kind != "tests" else f"{cells[0]} [{heading}]"
                found.append(Entry(kind, f"{app}/{table}:{number}", title, "", " | ".join(cells[1:]), ""))
            for path in files(root, app, kind):
                text = path.read_text()
                facts = front_matter(text)
                title, old = facts.get("title", path.stem), known.get(path.name, [])
                where = str(path.relative_to(root))
                if kind == "tests":
                    found += [Entry(kind, f"{where}:{n}", f"{cells[0]} [{title}]", "", " | ".join(cells[1:]), "") for n, _, cells in rows(text)]
                    continue
                note = facts.get("status", "")
                if kind == "adr":
                    title = f"ADR {int(path.name[:4])}{of}: {title}"
                if kind == "todos":
                    area, priority = (old[1:3] if len(old) == 4 else ("", ""))
                    note = " · ".join(filter(None, (facts.get("area", area), facts.get("priority", priority), note)))
                found.append(Entry(kind, where, title, note, facts.get("in_short", ""), text))
        for path in sorted((root / app).rglob("*.md")):
            part = path.relative_to(root / app).parts
            if part[0] in KINDS or path.name == "decisions.md":
                continue
            text, where = path.read_text(), str(path.relative_to(root))
            if path.name == "_index.md":
                found += [Entry("page", f"{where}:{n}", cells[0], "", " | ".join(cells[1:]), "") for n, _, cells in rows(text)]
            else:
                facts = front_matter(text)
                found.append(Entry("page", where, facts.get("title", path.stem), facts.get("status", ""), "", text))
    rules = root / "CLAUDE.md"
    if rules.is_file():
        for part in re.split(r"\n(?=- |\n|\| )", rules.read_text()):
            if part.startswith("- **"):
                title, _, rest = part[4:].partition("**")
                found.append(Entry("rule", "CLAUDE.md", title, "", " ".join(rest.split()).strip(": "), ""))
    return found


def plain(text: str) -> str:
    return text.lower().replace("color", "colour").replace("’", "'")


def asked(words: list) -> list:
    """The words that say something, cut so that "deletes" and "deleted" find "delete"."""
    every = re.findall(r"\w+", plain(" ".join(words)))
    telling = [word for word in every if word not in NOT_ASKED_FOR] or every
    return [re.sub(r"(?<=\w{4})(ing|ed|es|s|e)$|(?<=\w{3})s$", "", word) for word in telling]


def ranked(found: list, words: list) -> list:
    """Those with one of the words, the best first. A rare word counts for more, and so does one in the title. "test",
    "todo", "adr" or "decision" says which kind is wanted."""
    kinds = [kind for kind in KINDS for word in words if plain(word).strip("?.,").rstrip("s") == kind.rstrip("s")]
    wanted = [word for word in asked(words) if word not in [kind.rstrip("s") for kind in kinds]] or asked(words)
    texts = [(plain(entry.title), plain(entry.short), plain(entry.body)) for entry in found]
    held = {word: sum(any(word in text for text in three) for three in texts) for word in wanted}
    scored = []
    for entry, (title, short, body) in zip(found, texts):
        score = here = 0
        for word in wanted:
            start = re.compile(r"\b" + re.escape(word))
            place = 4 * bool(start.search(title)) + 3 * bool(start.search(short)) + (word in body)
            score += place * math.log(1 + len(found) / max(held[word], 1))
            here += place > 0
        score *= 2 if entry.kind in kinds else 1
        if here:
            scored.append((here == len(wanted), score, -len(title) - len(short), entry))
    scored.sort(key=lambda one: one[:3], reverse=True)
    whole = [one for one in scored if one[0]]
    return [one[-1] for one in (whole if len(whole) >= 3 else scored)]


def named_tests(root: pathlib.Path, words: list) -> list:
    """The test files that have all the words in their name, so that no table has to name them."""
    wanted = [word for word in asked(words) if word != "test"]
    paths = (git(root, "ls-files", "*Test.kt", "*_test.py", "*.test.ts", "*.test.tsx", "*.spec.ts") or "").splitlines()
    return [path for path in paths if wanted and all(word in plain(path.rpartition("/")[2]) for word in wanted)]


def show(entry: Entry) -> str:
    short = re.sub(r"\]\([^)]*\)", "]", entry.short)
    lines = [entry.title + (f"  [{entry.note}]" if entry.note else "")]
    lines += [f"    {short[:LONGEST_IN_SHORT]}{'…' if len(short) > LONGEST_IN_SHORT else ''}"] if short else []
    return "\n".join([*lines, f"    {entry.where}"])


def table(root: pathlib.Path, kind: str) -> list:
    found = entries(root)
    of_kind = [entry for entry in found if entry.kind == kind]
    if kind == "decisions":
        rows_of_old = " ".join(old_table(root, app, kind) for app in APPS)
        of_kind += [
            entry for entry in found
            if entry.kind == "adr" and entry.short and pathlib.Path(entry.where).name not in rows_of_old
        ]
    return of_kind


def git(root: pathlib.Path, *arguments: str, given: str = None) -> str:
    done = subprocess.run(["git", "-C", str(root), *arguments], capture_output=True, text=True, input=given)
    return done.stdout if done.returncode == 0 else None


def before(root: pathlib.Path):
    """How a file was in the commit that this change starts from, or None when git does not hold that commit."""
    base = "HEAD^1" if os.environ.get("GITHUB_ACTIONS") else (git(root, "merge-base", "HEAD", "origin/main") or "").strip()
    known = git(root, "rev-parse", "--verify", "-q", f"{base}^{{commit}}") if base else None
    return (lambda path: git(root, "show", f"{base}:{path}") or "") if known else None


def incomplete(root: pathlib.Path) -> list:
    problems = []
    for app in APPS:
        for kind in KINDS:
            has_a_row = linked(old_table(root, app, kind)) if kind in ("adr", "todos") else set()
            for path in files(root, app, kind):
                if path.name in has_a_row:
                    continue
                facts, where = front_matter(path.read_text()), path.relative_to(root)
                missing = [name for name in NEEDED[kind] if not facts.get(name)]
                if missing:
                    problems.append(f"{where}: its front matter has no {', '.join(missing)}. The tables are made from it")
                if kind == "tests" and not rows(path.read_text()):
                    problems.append(f"{where}: it has no line with a test in it")
                if len(facts.get("in_short", "")) > LONGEST_IN_SHORT:
                    problems.append(f"{where}: in_short is longer than {LONGEST_IN_SHORT} characters. It is one line of a table")
    return problems


def same_number(held: dict) -> list:
    """`held` is who holds which ADR files, such as {"main": {"docs/adr/0001-a.md"}}."""
    by_number = collections.defaultdict(lambda: collections.defaultdict(set))
    for holder, paths in held.items():
        for path in paths:
            folder, _, name = path.rpartition("/")
            if re.match(r"\d{4}-", name):
                by_number[f"{folder}/{name[:4]}"][name].add(holder)
    return [
        f"{number}: two ADRs with one number: "
        + ", ".join(f"{name} ({', '.join(sorted(who))})" for name, who in sorted(names.items()))
        + ". `python3 tools/docs/index.py next` gives a free one"
        for number, names in sorted(by_number.items()) if len(names) > 1
    ]


def new_rows(root: pathlib.Path, was) -> list:
    problems = []
    for name in OLD_TABLES:
        path = root / name
        more = len(rows(path.read_text())) - len(rows(was(name))) if path.is_file() else 0
        if more > 0:
            problems.append(
                f"{name}: {more} new row(s). New ones no longer go here, because two pull requests then clash in one line: "
                "write them in the file of the ADR, the decision, the todo or the test (ADR 364)"
            )
    return problems


def problems_here(root: pathlib.Path, today: datetime.date = None, was=None) -> tuple:
    """What is wrong, and what is only a warning: a new row in an old table until NO_NEW_ROWS_FROM, and always on main,
    where it is too late to say no and a red gate would only hold up a release."""
    mine = {f"{app}/adr/{path.name}" for app in APPS for path in files(root, app, "adr")}
    wrong = incomplete(root) + same_number({"here": mine})
    was, event = was or before(root), os.environ.get("GITHUB_EVENT_NAME")
    if was is None:
        late = ["nobody can tell whether the old tables got new rows: this checkout has no commit before its own (fetch-depth: 2)"]
        late = late if event == "pull_request" else []
    else:
        late = new_rows(root, was)
    binding = (today or datetime.date.today()) >= NO_NEW_ROWS_FROM and event != "push"
    return (wrong + late, []) if binding else (wrong, late)


def adrs_of(root: pathlib.Path, ref: str) -> set:
    listed = git(root, "ls-tree", "--name-only", ref, "docs/adr/", "aerarium/docs/adr/") or ""
    return {path for path in listed.splitlines() if re.search(r"/\d{4}-[^/]*\.md$", path)}


def held_by_open_pull_requests(root: pathlib.Path) -> dict:
    listed = subprocess.run(
        ["gh", "pr", "list", "--limit", "100", "--json", "number,headRefName"], cwd=root, capture_output=True, text=True, check=True,
    )
    main = adrs_of(root, "origin/main")
    held = {"main": main}
    for one in json.loads(listed.stdout):
        ref = f"origin/{one['headRefName']}"
        fork = (git(root, "merge-base", "origin/main", ref) or "").strip()
        added = adrs_of(root, ref) - main
        held[f"#{one['number']}"] = added - adrs_of(root, fork) if added else added
    return held


def next_number(root: pathlib.Path, app: str) -> int:
    refs = (git(root, "for-each-ref", "--format=%(refname)", "refs/remotes/origin") or "").split()
    asked_for = "\n".join(f"{ref}:{app}/adr" for ref in [*refs, "HEAD"])
    trees = {line.split()[0] for line in (git(root, "cat-file", "--batch-check", given=asked_for) or "").splitlines() if " tree " in line}
    names = [name for tree in trees for name in (git(root, "ls-tree", "--name-only", tree) or "").splitlines()]
    names += [path.name for path in files(root, app, "adr")]
    return max((int(name[:4]) for name in names if re.match(r"\d{4}-", name)), default=0) + 1


def main(arguments: list) -> int:
    command, words = (arguments[0], arguments[1:]) if arguments else ("", [])
    if command == "find" and words:
        found, tests = [show(entry) for entry in ranked(entries(ROOT), words)[:8]], named_tests(ROOT, words)[:8]
        found = tests + found if "test" in asked(words) else found + tests
        print("\n".join(found) or "nothing has any of these words")
        return 0 if found else 1
    if command in KINDS:
        found = table(ROOT, command)
        found = [show(entry) for entry in (ranked(found, words) if words else found)]
        found = named_tests(ROOT, words) + found if command == "tests" else found
        print("\n".join(found) or "nothing has any of these words")
        return 0
    if command == "next":
        git(ROOT, "fetch", "-q", "origin")
        print(f"{next_number(ROOT, 'aerarium/docs' if 'aerarium' in words else 'docs'):04d}")
        return 0
    if command == "check":
        wrong, late = problems_here(ROOT)
        if "--open" in words:
            git(ROOT, "fetch", "-q", "origin")
            wrong += same_number(held_by_open_pull_requests(ROOT))
        for problem in wrong:
            print(f"❌ {problem}")
        for problem in late:
            print(f"⚠️ {problem}. A pull request is red for this from {NO_NEW_ROWS_FROM}")
        print("" if wrong else "ok: the docs tables")
        return 1 if wrong else 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    signal.signal(signal.SIGPIPE, signal.SIG_DFL)
    sys.exit(main(sys.argv[1:]))
