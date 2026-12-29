#!/usr/bin/env python3
"""The browser's engine and its uBlock Origin: how far behind they are, and how a new one gets in.

Usage: engine.py age     exits 1 when a newer engine or uBlock Origin has been out for more than seven days
       engine.py pin     writes the hashes of the versions in gradle/libs.versions.toml, asked from their own makers
"""
import datetime
import hashlib
import json
import pathlib
import re
import sys
import tomllib
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[2]
MOZILLA = "https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview-{0}/"
CHIPS = ("arm64-v8a", "armeabi-v7a", "x86_64")
UBLOCK = "https://github.com/gorhill/uBlock/releases/download/{0}/uBlock0_{0}.firefox.signed.xpi"
UBLOCK_RELEASES = "https://api.github.com/repos/gorhill/uBlock/releases?per_page=100"
MOST_DAYS = 7


def fetch(address: str) -> bytes:
    with urllib.request.urlopen(address, timeout=60) as answer:
        return answer.read()


def pinned(root: pathlib.Path = ROOT) -> dict:
    return tomllib.loads((root / "gradle" / "libs.versions.toml").read_text("utf-8"))["versions"]


def numbers(version: str) -> tuple[int, ...]:
    return tuple(int(part) for part in version.split("."))


def built_on(version: str) -> datetime.date:
    return datetime.datetime.strptime(version.rsplit(".", 1)[1][:8], "%Y%m%d").date()


def days_behind(ours: str, all_there_are: list[str], today: datetime.date) -> int:
    """For how many days a newer engine than ours has been there."""
    newer = [version for version in all_there_are if numbers(version) > numbers(ours)]
    return max(((today - built_on(version)).days for version in newer), default=0)


def ublock_days_behind(ours: str, releases: list[dict], today: datetime.date) -> int:
    """For how many days a newer uBlock Origin than ours has been there, test versions left out."""
    newer = [one for one in releases if not one["draft"] and not one["prerelease"]
             and re.fullmatch(r"[0-9.]+", one["tag_name"]) and numbers(one["tag_name"]) > numbers(ours)]
    return max(((today - datetime.date.fromisoformat(one["published_at"][:10])).days for one in newer), default=0)


def age() -> int:
    versions, today, late = pinned(), datetime.datetime.now(datetime.timezone.utc).date(), 0
    listed = fetch(MOZILLA.format(CHIPS[0]) + "maven-metadata.xml").decode("utf-8")
    behind = {
        "geckoview": days_behind(versions["geckoview"], re.findall(r"<version>([0-9.]+)</version>", listed), today),
        "ublockOrigin": ublock_days_behind(versions["ublockOrigin"], json.loads(fetch(UBLOCK_RELEASES)), today),
    }
    for name, days in behind.items():
        print(f"dewidebug {name} {versions[name]}: a newer one has been out for {days} days")
        if days > MOST_DAYS:
            late += 1
            print(f"::error::{name} {versions[name]} is {days} days behind. Raise it in gradle/libs.versions.toml, then run "
                  "python3 tools/browser/engine.py pin")
    return 1 if late else 0


def pin() -> int:
    versions = pinned()
    engine = versions["geckoview"]
    lines = []
    for chip in CHIPS:
        file = f"geckoview-{chip}-{engine}.aar"
        found = fetch(f"{MOZILLA.format(chip)}{engine}/{file}.sha256").decode("ascii").split()[0]
        if not re.fullmatch(r"[0-9a-f]{64}", found):
            raise SystemExit(f"Mozilla's server gave no hash for {file}")
        lines.append(f"{found}  {file}\n")
    (ROOT / "browser" / "engine.sha256").write_text("".join(lines), "utf-8")
    address = UBLOCK.format(versions["ublockOrigin"])
    found = hashlib.sha256(fetch(address)).hexdigest()
    (ROOT / "browser" / "ublock.sha256").write_text(f"{found}  {address.rsplit('/', 1)[1]}\n", "utf-8")
    print(f"dewidebug pinned GeckoView {engine} and uBlock Origin {versions['ublockOrigin']}")
    return 0


if __name__ == "__main__":
    asked = sys.argv[1:]
    if asked not in (["age"], ["pin"]):
        raise SystemExit(__doc__)
    sys.exit(age() if asked == ["age"] else pin())
