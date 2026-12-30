#!/usr/bin/env python3
"""Puts uBlock Origin, from its own releases and with its hash checked, where the browser app is built from."""
import hashlib
import json
import shutil
import sys
import tomllib
import urllib.request
import zipfile
from io import BytesIO
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ADDRESS = "https://github.com/gorhill/uBlock/releases/download/{0}/uBlock0_{0}.firefox.signed.xpi"
START = '<script src="js/start.js" type="module"></script>\n'
LAST_ADDRESS = {"js/biditrie.js": "const HAYSTACK_U8_SIZE = 8192;", "js/hntrie.js": "const NEEDLE_U8_SIZE = 256;"}
BRIDGE = '<script src="js/totum-bridge.js" type="module"></script>\n'


def pinned_version(root: Path = ROOT) -> str:
    return tomllib.loads((root / "gradle" / "libs.versions.toml").read_text("utf-8"))["versions"]["ublockOrigin"]


def pinned_hash(name: str, root: Path = ROOT) -> str | None:
    for line in (root / "browser" / "ublock.sha256").read_text("utf-8").splitlines():
        found, _, file = line.partition("  ")
        if file == name:
            return found
    return None


def checked(data: bytes, name: str, expected: str | None) -> bytes:
    found = hashlib.sha256(data).hexdigest()
    if found != expected:
        raise SystemExit(f"{name} has the hash {found}, and browser/ublock.sha256 says {expected}")
    return data


def built_in(xpi: bytes, folder: Path, bridge: str) -> None:
    shutil.rmtree(folder, ignore_errors=True)
    folder.mkdir(parents=True)
    with zipfile.ZipFile(BytesIO(xpi)) as packed:
        packed.extractall(folder)
    shutil.rmtree(folder / "META-INF", ignore_errors=True)
    (folder / "mozilla-recommendation.json").unlink(missing_ok=True)
    manifest = json.loads((folder / "manifest.json").read_text("utf-8"))
    manifest["permissions"] += ["nativeMessaging", "geckoViewAddons"]
    (folder / "manifest.json").write_text(json.dumps(manifest, indent=2), "utf-8")
    for file, place in LAST_ADDRESS.items():
        if place not in (folder / file).read_text("utf-8"):
            raise SystemExit(f"uBlock's {file} keeps the last address elsewhere, so Totum's bridge would not blank it")
    page = (folder / "background.html").read_text("utf-8")
    if page.count(START) != 1:
        raise SystemExit("uBlock's background.html is not as expected, so Totum's bridge has no place in it")
    (folder / "background.html").write_text(page.replace(START, START + BRIDGE), "utf-8")
    (folder / "js" / "totum-bridge.js").write_text(bridge, "utf-8")


def main() -> int:
    version = pinned_version()
    address = ADDRESS.format(version)
    name = address.rsplit("/", 1)[1]
    with urllib.request.urlopen(address, timeout=60) as answer:
        data = checked(answer.read(), name, pinned_hash(name))
    built_in(data, ROOT / "browser" / "build" / "ublock" / "ubo", (Path(__file__).parent / "totum-bridge.js").read_text("utf-8"))
    print(f"dewidebug uBlock Origin {version}: {len(data)} bytes, with the hash that is pinned")
    return 0


if __name__ == "__main__":
    sys.exit(main())
