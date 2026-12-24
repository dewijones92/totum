#!/usr/bin/env python3
"""Keeps the pictures a pull request's evidence upload has room for, and never drops one its description names.

The shared evidence step refuses a folder of more than 50 files, and every pull request takes every test's
pictures. Past the limit this removes pictures the description does not name. Naming one is enough, however it
is written: with backticks, in bold, under any bullet or none. Reading too much as a claim keeps a picture
nobody needed; reading too little would delete the one a reviewer was told to look at. Any other file a test left,
such as a measurement in a .txt, counts towards the limit and is never removed.

The emulator tests run in shards and each uploads its own pictures, so a claimed picture that is not here may
be in another shard's upload, or its test may not have taken it. The log names each one either way.

Usage:
    pick-evidence.py --folder evidence --most 50 --description description.md
"""
import argparse
import pathlib
import re
import sys

NAME = r"[a-z0-9]+(?:-[a-z0-9]+)*"
CLAIM = re.compile(rf"(?<![a-z0-9-])({NAME})(?:\.png)?[`*_\s]*\([`*_\s]*screenshot\b", re.IGNORECASE)


def claimed_in(description: str) -> list[str]:
    """Every picture the description claims, in its order, each once."""
    return list(dict.fromkeys(name.lower() for name in CLAIM.findall(description)))


def is_named(name: str, description: str) -> bool:
    return re.search(rf"(?<![a-z0-9-]){re.escape(name)}(?![a-z0-9-])", description, re.IGNORECASE) is not None


def left_out(names: list[str], description: str, most: int) -> list[str]:
    """The pictures to remove so that `most` remain, taken only from those the description does not name."""
    over = len(names) - most
    if over <= 0:
        return []
    return [name for name in sorted(names) if not is_named(name, description)][-over:]


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--folder", required=True, type=pathlib.Path)
    parser.add_argument("--most", required=True, type=int)
    parser.add_argument("--description", required=True, type=pathlib.Path)
    args = parser.parse_args(argv)

    description = args.description.read_text(encoding="utf-8")
    pictures = {path.stem: path for path in args.folder.glob("*.png")}
    print(f"dewidebug {len(pictures)} screenshot(s): {', '.join(sorted(pictures)) or 'none'}")
    others = sorted(path.name for path in args.folder.iterdir() if path.suffix != ".png")
    if others:
        print(f"dewidebug {len(others)} other file(s), always kept: {', '.join(others)}")
    for name in left_out(list(pictures), description, args.most - len(others)):
        pictures.pop(name).unlink()
        print(f"dewidebug left out {name}: the description does not name it, and evidence holds {args.most} files")

    here = {name.lower() for name in pictures}
    for name in claimed_in(description):
        if name in here:
            print(f"dewidebug claimed picture kept: {name}")
        else:
            print(f"dewidebug claimed picture not here: {name} (another shard may have it, or its test took none)")
    total = len(pictures) + len(others)
    if total > args.most:
        print(
            f"::warning::{total} files are left, each named by the description or not a picture, "
            f"and evidence holds {args.most}"
        )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
