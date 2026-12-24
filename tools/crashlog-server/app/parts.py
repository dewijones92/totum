"""Uploads that arrive in parts, so a cut-off one goes on from where it stopped (ADR 263).

The phone names an upload by the SHA-256 and the length of the whole body and sends it a slice at a time to the
same address a whole body goes to. The slices are appended to one file per upload here; once every byte is held
and the hash matches, the caller hands the body to the code a whole post uses. Nothing here imports the web
framework, and nothing here knows what a report or a state is.

`/ingest` is open to the internet, so everything is bounded: a slice, the length an upload may claim (the caller's
limit for its kind), how many unfinished uploads are held, their bytes, and their age.
"""

from __future__ import annotations

import hashlib
import re
from dataclasses import dataclass
from pathlib import Path

MAX_PART_BYTES = 8 * 1024 * 1024
MAX_UNFINISHED = 16
BUDGET_BYTES = 64 * 1024 * 1024
MAX_AGE_SECONDS = 48 * 60 * 60
SUFFIX = ".part"

_PLACE = re.compile(r"([0-9]{1,10})/([0-9]{1,10})")
_SHA = re.compile(r"[0-9a-f]{64}")


@dataclass(frozen=True)
class Part:
    offset: int
    total: int
    sha: str


def read(place: str | None, sha: str | None, max_total: int) -> Part | None:
    """What a request's headers ask for, or None when they are not a part this server takes."""
    match = _PLACE.fullmatch(place or "")
    if match is None or _SHA.fullmatch(sha or "") is None:
        return None
    offset, total = int(match.group(1)), int(match.group(2))
    if not 0 < total <= max_total or offset > total:
        return None
    return Part(offset, total, sha)


def _path(directory: Path, kind: str, part: Part) -> Path:
    return directory / f"{kind}-{part.sha}-{part.total}{SUFFIX}"


def held(directory: Path, kind: str, part: Part) -> int:
    path = _path(directory, kind, part)
    return path.stat().st_size if path.is_file() else 0


def append(directory: Path, kind: str, part: Part, body: bytes) -> tuple[int, bool]:
    """Bytes held afterwards, and whether the slice fitted. A slice already held changes nothing."""
    have = held(directory, kind, part)
    end = part.offset + len(body)
    if part.offset > have or end > part.total:
        return have, False
    if end > have:
        directory.mkdir(parents=True, exist_ok=True)
        with open(_path(directory, kind, part), "ab") as upload:
            upload.write(body[have - part.offset:])
        have = end
    return have, True


def whole(directory: Path, kind: str, part: Part) -> bytes | None:
    """The finished body, or None (and the upload is forgotten) when it is not what its hash says."""
    path = _path(directory, kind, part)
    body = path.read_bytes()
    if hashlib.sha256(body).hexdigest() != part.sha:
        path.unlink(missing_ok=True)
        return None
    return body


def drop(directory: Path, kind: str, part: Part) -> None:
    _path(directory, kind, part).unlink(missing_ok=True)


def _unfinished(directory: Path, kind: str = "*") -> list[tuple[Path, int, float]]:
    if not directory.is_dir():
        return []
    found = [(path, path.stat().st_size, path.stat().st_mtime) for path in directory.glob(f"{kind}-*{SUFFIX}")]
    return sorted(found, key=lambda entry: (entry[2], entry[0].name))


def make_room(directory: Path, kind: str, part: Part, incoming: int) -> list[tuple[str, int]]:
    """Forgets the longest-untouched uploads of this kind until this one fits; never this one itself."""
    others = [entry for entry in _unfinished(directory, kind) if entry[0] != _path(directory, kind, part)]
    needed = held(directory, kind, part) + incoming
    gone = []
    while others and (len(others) >= MAX_UNFINISHED or needed + sum(size for _, size, _ in others) > BUDGET_BYTES):
        path, size, _ = others.pop(0)
        path.unlink(missing_ok=True)
        gone.append((path.name, size))
    return gone


def prune(directory: Path, now: float) -> list[tuple[str, int]]:
    gone = []
    for path, size, touched in _unfinished(directory):
        if now - touched > MAX_AGE_SECONDS:
            path.unlink(missing_ok=True)
            gone.append((path.name, size))
    return gone
