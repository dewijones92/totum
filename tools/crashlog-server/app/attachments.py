from __future__ import annotations

import base64
import binascii
from typing import Any


KINDS = (
    (b"\xff\xd8\xff", "jpg", "image/jpeg"),
    (b"\x89PNG\r\n\x1a\n", "png", "image/png"),
)


def kind_of(data: bytes) -> tuple[str, str]:
    """The ending and the media type the bytes themselves show; what is not a picture we know is only bytes."""
    for start, ending, media_type in KINDS:
        if data.startswith(start):
            return ending, media_type
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "webp", "image/webp"
    return "bin", "application/octet-stream"


def _length(value: Any) -> int | None:
    return value if type(value) is int and 0 < value < 100_000 else None


def of(payload: Any) -> list[dict[str, Any]]:
    listed = payload.get("screenshots") if isinstance(payload, dict) else None
    if not isinstance(listed, list):
        return []
    kept = []
    for entry in listed:
        encoded = entry.get("base64") if isinstance(entry, dict) else None
        if not isinstance(encoded, str) or not encoded:
            continue
        try:
            data = base64.b64decode(encoded, validate=True)
        except (binascii.Error, ValueError):
            continue
        if not data:
            continue
        ending, media_type = kind_of(data)
        kept.append(
            {
                "name": f"screenshot-{len(kept) + 1}.{ending}",
                "type": media_type,
                "width": _length(entry.get("width")),
                "height": _length(entry.get("height")),
                "data": data,
            }
        )
    return kept


def note_of(payload: Any) -> str:
    note = payload.get("note") if isinstance(payload, dict) else None
    return note.strip() if isinstance(note, str) else ""
