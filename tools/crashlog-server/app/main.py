"""Crash and diagnostics sink for Totum.

Design rules, in priority order:

1. **Never lose a report.** The raw body is written to disk *before* anything is
   parsed or indexed. A malformed, truncated or unexpected payload is still stored
   and still visible — a crash report you dropped because it didn't validate is
   worse than useless.
2. **Readable without tooling.** Reports land as plain files under a bind-mounted
   directory, so they can be read over SSH with `cat` even if this service is down.
3. **Searchable.** Key fields are mirrored into SQLite so "every crash on commit
   abc123" or "group by exception" is one query, which is how you actually find a
   pattern rather than eyeballing files.
"""

from __future__ import annotations

import ipaddress
import html
import re
import json
import hashlib
import os
import sqlite3
import time
import uuid
import zlib
from contextlib import closing
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable

from fastapi import FastAPI, Query, Request
from fastapi.responses import HTMLResponse, JSONResponse, PlainTextResponse, RedirectResponse, Response
from fastapi.templating import Jinja2Templates

import attachments
import parts
import states

DATA_DIR = Path(os.environ.get("CRASHLOG_DATA", "/data"))
REPORTS_DIR = DATA_DIR / "reports"
STATES_DIR = DATA_DIR / "states"
PARTS_DIR = DATA_DIR / "parts"
DB_PATH = DATA_DIR / "index.db"

# Generous: a verbose report with a few hundred events is still tens of KB, and the
# instruction is to prioritise collecting data. This only stops a runaway upload.
MAX_BODY_BYTES = 8 * 1024 * 1024

# What the reports may take on the Pi's disk. Judged ones make room, oldest first; one nobody has judged is never
# deleted, so when only those are left a new report is refused and the phone keeps it.
MAX_TOTAL_MB = int(os.environ.get("CRASHLOG_MAX_TOTAL_MB", "512"))

STATE_REPORT_HEADER = "x-totum-report-id"
STATE_AGE_HEADER = "x-totum-state-age"
STATE_AGE_MAX_CHARS = 120

# A phone names each post (its pending file's name) so a repeat of one whose reply was lost on a
# bad link is answered with the id it already got, instead of being stored a second time.
POST_KEY_HEADER = "x-totum-report-key"
POST_KEY = re.compile(r"[A-Za-z0-9._-]{1,128}")
POST_KEY_KEEP_DAYS = 30
IN_FLIGHT_SECONDS = 60
STATE_BUDGET_BYTES = states.BUDGET_BYTES

# An upload in parts (ADR 263) comes to the same addresses as a whole one, because nginx has an entry per exact path.
# Only a reply that carries PART_REPLY_HEADER tells the phone that this server understood it as a part.
PART_HEADER = "x-totum-part"
PART_SHA_HEADER = "x-totum-part-sha256"
PART_REPLY_HEADER = "X-Totum-Part-Reply"
PART_FINAL = "final"

TEMPLATES = Jinja2Templates(directory=str(Path(__file__).parent / "templates"))

app = FastAPI(title="Totum crash log", docs_url="/api/docs", redoc_url=None)


def _connect() -> sqlite3.Connection:
    connection = sqlite3.connect(DB_PATH)
    connection.row_factory = sqlite3.Row
    return connection


def _init_storage() -> None:
    REPORTS_DIR.mkdir(parents=True, exist_ok=True)
    with closing(_connect()) as connection:
        connection.execute(
            """
            CREATE TABLE IF NOT EXISTS reports (
                id             TEXT PRIMARY KEY,
                received_at    TEXT NOT NULL,
                path           TEXT NOT NULL,
                kind           TEXT,
                app_version    TEXT,
                git_commit     TEXT,
                exception      TEXT,
                message        TEXT,
                device         TEXT,
                android        TEXT,
                install_id     TEXT,
                event_count    INTEGER,
                bytes          INTEGER,
                parsed         INTEGER NOT NULL DEFAULT 1,
                -- Triage. `new` until someone judges it; see TRIAGE_STATES.
                state          TEXT NOT NULL DEFAULT 'new',
                -- The version a fix landed in, so a recurrence AFTER it is obviously a
                -- regression rather than another copy of a known bug.
                fixed_in       TEXT,
                -- One line of why, so a later session inherits the reasoning instead of
                -- re-deriving it.
                note           TEXT,
                triaged_at     TEXT
            )
            """
        )
        # Migration for databases created before triage existed. ALTER TABLE ADD COLUMN is
        # the only schema change SQLite does cheaply, and each is idempotent via the guard.
        existing = {r["name"] for r in connection.execute("PRAGMA table_info(reports)")}
        for column, ddl in (
            ("state", "TEXT NOT NULL DEFAULT 'new'"),
            ("fixed_in", "TEXT"),
            ("note", "TEXT"),
            ("triaged_at", "TEXT"),
            ("screenshot_count", "INTEGER"),
            ("has_note", "INTEGER"),
            ("partial", "INTEGER NOT NULL DEFAULT 0"),
            ("state_age", "TEXT"),
        ):
            if column not in existing:
                connection.execute(f"ALTER TABLE reports ADD COLUMN {column} {ddl}")
        connection.execute("CREATE INDEX IF NOT EXISTS reports_received ON reports(received_at DESC)")
        connection.execute("CREATE INDEX IF NOT EXISTS reports_commit ON reports(git_commit)")
        connection.execute("CREATE INDEX IF NOT EXISTS reports_exception ON reports(exception)")
        connection.execute("CREATE INDEX IF NOT EXISTS reports_state ON reports(state)")
        # One report usually holds several separate things (the bug Dewi wrote about, an old
        # crash still in the logcat buffer, a noisy sync line), and one verdict per report hid
        # which of them had been judged. A finding is one of those things, judged on its own.
        connection.execute(
            """
            CREATE TABLE IF NOT EXISTS findings (
                id          INTEGER PRIMARY KEY AUTOINCREMENT,
                report_id   TEXT NOT NULL,
                title       TEXT NOT NULL,
                state       TEXT NOT NULL DEFAULT 'new',
                fixed_in    TEXT,
                note        TEXT,
                created_at  TEXT NOT NULL,
                updated_at  TEXT NOT NULL
            )
            """
        )
        connection.execute("CREATE INDEX IF NOT EXISTS findings_report ON findings(report_id)")
        connection.execute(
            """
            CREATE TABLE IF NOT EXISTS post_keys (
                scope       TEXT NOT NULL,
                key         TEXT NOT NULL,
                result      TEXT NOT NULL,
                created_at  TEXT NOT NULL,
                PRIMARY KEY (scope, key)
            )
            """
        )
        connection.commit()


_init_storage()


def _post_key(request: Request) -> str | None:
    value = (request.headers.get(POST_KEY_HEADER) or "").strip()
    return value if POST_KEY.fullmatch(value) else None


RESERVED = "~"


def _claim(scope: str, key: str | None, mine: str) -> tuple[str, str | None]:
    if key is None:
        return "owned", None
    now = datetime.now(timezone.utc)
    reserved = RESERVED + mine
    with closing(_connect()) as connection:
        taken = connection.execute(
            "INSERT OR IGNORE INTO post_keys (scope, key, result, created_at) VALUES (?,?,?,?)",
            (scope, key, reserved, now.isoformat()),
        ).rowcount
        if taken:
            connection.commit()
            return "owned", None
        row = connection.execute(
            "SELECT result, created_at FROM post_keys WHERE scope = ? AND key = ?", (scope, key)
        ).fetchone()
        if row is None:
            return "busy", None
        if not row["result"].startswith(RESERVED):
            return "duplicate", row["result"]
        age = now.timestamp() - datetime.fromisoformat(row["created_at"]).timestamp()
        if age < IN_FLIGHT_SECONDS:
            return "busy", None
        took = connection.execute(
            "UPDATE post_keys SET result = ?, created_at = ? WHERE scope = ? AND key = ? AND result = ?",
            (reserved, now.isoformat(), scope, key, row["result"]),
        ).rowcount
        connection.commit()
        print(
            f"dewidebug ingest: key {key} was reserved {int(age)} s ago by an upload that never finished; "
            f"{'taking it over' if took else 'another upload took it over first'}",
            flush=True,
        )
        return ("owned", None) if took else ("busy", None)


def _settle(scope: str, key: str | None, mine: str, result: str) -> None:
    if key is None:
        return
    now = datetime.now(timezone.utc)
    cutoff = datetime.fromtimestamp(now.timestamp() - POST_KEY_KEEP_DAYS * 86400, timezone.utc).isoformat()
    with closing(_connect()) as connection:
        connection.execute(
            "UPDATE post_keys SET result = ? WHERE scope = ? AND key = ? AND result = ?",
            (result, scope, key, RESERVED + mine),
        )
        connection.execute("DELETE FROM post_keys WHERE created_at < ?", (cutoff,))
        connection.commit()


def _release(scope: str, key: str | None, mine: str) -> None:
    if key is None:
        return
    with closing(_connect()) as connection:
        connection.execute(
            "DELETE FROM post_keys WHERE scope = ? AND key = ? AND result = ?", (scope, key, RESERVED + mine)
        )
        connection.commit()


def _busy(key: str | None, what: str) -> JSONResponse:
    print(f"dewidebug ingest: key {key} is still being stored by another upload; this {what} is told to retry", flush=True)
    return JSONResponse({"busy": True}, status_code=503, headers={"Retry-After": "5"})


def _dig(payload: Any, *keys: str) -> str | None:
    """First present, non-empty value among [keys], searched case-insensitively.

    Deliberately forgiving about the payload's shape: the app's report format will
    change, and a field rename should degrade to "unknown" rather than 500.
    """
    if not isinstance(payload, dict):
        return None
    lowered = {str(k).lower(): v for k, v in payload.items()}
    for key in keys:
        value = lowered.get(key.lower())
        if isinstance(value, (str, int, float)) and str(value).strip():
            return str(value)
    return None


def _reports_limit() -> int:
    return MAX_TOTAL_MB * 1024 * 1024


def _reports_bytes() -> int:
    return sum(f.stat().st_size for f in REPORTS_DIR.rglob("*.json"))


def _make_room(incoming: int) -> bool:
    """Whether a report of this size fits, once the oldest judged reports have made way for it if they must."""
    held = _reports_bytes()
    over = held + incoming - _reports_limit()
    if over <= 0:
        return True
    with closing(_connect()) as connection:
        judged = []
        for row in connection.execute("SELECT * FROM reports ORDER BY received_at").fetchall():
            path = Path(row["path"])
            if path.is_file() and _considered(row, _findings(connection, row["id"])):
                judged.append((row["id"], path, path.stat().st_size))
        if sum(size for _, _, size in judged) < over:
            print(
                f"dewidebug ingest: FULL: {held} bytes of reports against a limit of {_reports_limit()}, and the judged "
                f"ones do not free enough; refused {incoming} bytes. Consider the reports (triage.sh) or raise "
                f"CRASHLOG_MAX_TOTAL_MB",
                flush=True,
            )
            return False
        for report_id, path, size in judged:
            if over <= 0:
                break
            path.unlink(missing_ok=True)
            connection.execute("DELETE FROM findings WHERE report_id = ?", (report_id,))
            connection.execute("DELETE FROM reports WHERE id = ?", (report_id,))
            connection.commit()
            over -= size
            print(f"dewidebug ingest: deleted judged report {report_id} ({size} bytes) to make room", flush=True)
    return True


def _full(**about: str) -> JSONResponse:
    """507: a phone keeps what it has on any 5xx and tries again later."""
    return JSONResponse({"refused": "full", **about}, status_code=507, headers={"Retry-After": "3600"})


SCREEN_FILE = DATA_DIR / "screen.json"
SCREENS_FILE = DATA_DIR / "screens.json"
SCREEN_NETWORKS = [ipaddress.ip_network(n) for n in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "100.64.0.0/10")]
SCREEN_URL = re.compile(r"http://(\d{1,3}(?:\.\d{1,3}){3}):\d{1,5}/screen#key=[0-9a-z]{8,64}")
SCREEN_RELAY_URL = re.compile(r"https://([a-z0-9.-]+)/cast/c/[0-9a-f]{16}/screen#key=[0-9a-z]{8,64}")
SCREEN_RELAY_HOSTS = {
    host.strip().lower()
    for host in os.environ.get("CRASHLOG_SCREEN_RELAY_HOSTS", "totum.333133333.xyz").split(",")
    if host.strip()
}
SCREEN_INSTALL_ID = re.compile(r"[0-9a-fA-F-]{8,64}")
SCREEN_FRESH_MINUTES = int(os.environ.get("CRASHLOG_SCREEN_FRESH_MINUTES", "75"))
SCREEN_MAX_PHONES = 8
SCREEN_UNNAMED = "unknown"
SCREEN_LEGACY = "legacy"


def _screen_text(value: Any, limit: int) -> str | None:
    if not isinstance(value, str):
        return None
    cleaned = "".join(c for c in value if c.isprintable()).strip()
    return cleaned[:limit] or None


def _screen_home_address(url: Any) -> bool:
    relay = SCREEN_RELAY_URL.fullmatch(url) if isinstance(url, str) else None
    if relay is not None:
        return relay.group(1) in SCREEN_RELAY_HOSTS
    shape = SCREEN_URL.fullmatch(url) if isinstance(url, str) else None
    if shape is None:
        return False
    try:
        host = ipaddress.ip_address(shape.group(1))
    except ValueError:
        return False
    return any(host in network for network in SCREEN_NETWORKS)


def _read_phones() -> dict[str, dict[str, Any]]:
    """Every phone that has announced, by install id. A file from an older build, or a corrupt one, reads as empty."""
    try:
        known = json.loads(SCREENS_FILE.read_text()) if SCREENS_FILE.exists() else {}
    except (OSError, ValueError):
        print("dewidebug screen: screens.json unreadable; treating it as empty", flush=True)
        known = {}
    phones = known.get("phones") if isinstance(known, dict) else None
    phones = phones if isinstance(phones, dict) else {}
    if not phones and SCREEN_FILE.exists():
        try:
            single = json.loads(SCREEN_FILE.read_text())
        except (OSError, ValueError):
            single = None
        if isinstance(single, dict) and isinstance(single.get("url"), str) and isinstance(single.get("at"), str):
            phones = {
                SCREEN_LEGACY: {"url": single["url"], "at": single["at"], "model": None, "playing": False, "title": None}
            }
            print("dewidebug screen: read the single-phone screen.json left by an older build", flush=True)
    return {k: v for k, v in phones.items() if isinstance(k, str) and isinstance(v, dict)}


def remember_screen(parsed: Any) -> bool:
    """Keep where one phone serves its PC screen page; only a home or WireGuard address, or the Pi's own relay of one, is accepted."""
    url = parsed.get("url") if isinstance(parsed, dict) else None
    if not _screen_home_address(url):
        print(f"dewidebug screen: refused an announce, url shape or address not accepted ({str(url)[:80]!r})", flush=True)
        return False
    raw_id = parsed.get("installId")
    install_id = raw_id if isinstance(raw_id, str) and SCREEN_INSTALL_ID.fullmatch(raw_id) else SCREEN_UNNAMED
    phones = _read_phones()
    phones.pop(SCREEN_LEGACY, None)
    phones[install_id] = {
        "url": url,
        "at": datetime.now(timezone.utc).isoformat(),
        "model": _screen_text(parsed.get("model"), 60),
        "playing": parsed.get("playing") is True,
        "title": _screen_text(parsed.get("title"), 120),
    }
    while len(phones) > SCREEN_MAX_PHONES:
        oldest = min(phones, key=lambda k: str(phones[k].get("at")))
        phones.pop(oldest)
        print(f"dewidebug screen: more than {SCREEN_MAX_PHONES} phones; forgot {oldest}", flush=True)
    SCREENS_FILE.write_text(json.dumps({"phones": phones}))
    print(
        f"dewidebug screen: announce from {install_id} model={phones[install_id]['model']!r} "
        f"playing={phones[install_id]['playing']} phones={len(phones)}",
        flush=True,
    )
    return True


def screen_phones(now: datetime | None = None) -> list[dict[str, Any]]:
    """Known phones, re-checked on the way out so a file written by an older build cannot redirect anywhere.

    Fresh first, then playing, then the most recently heard from. `fresh` means it announced within the window.
    """
    now = now or datetime.now(timezone.utc)
    listed = []
    for install_id, entry in _read_phones().items():
        if not _screen_home_address(entry.get("url")):
            continue
        try:
            heard = datetime.fromisoformat(str(entry.get("at")))
        except ValueError:
            continue
        age_minutes = max(0.0, (now - heard).total_seconds() / 60)
        listed.append({
            "id": install_id,
            "url": entry["url"],
            "model": _screen_text(entry.get("model"), 60),
            "title": _screen_text(entry.get("title"), 120),
            "age_minutes": age_minutes,
            "fresh": age_minutes <= SCREEN_FRESH_MINUTES,
            "playing": entry.get("playing") is True,
        })
    listed.sort(key=lambda p: (not p["fresh"], not p["playing"], p["age_minutes"]))
    return listed


def screen_decision(phones: list[dict[str, Any]], choose: bool = False) -> tuple[str, Any]:
    """`("redirect", url)`, `("choose", phones)` or `("none", None)`.

    One fresh phone goes straight there; with several, straight to the one that is playing when only one is;
    otherwise the chooser. `choose` (the phone page's "switch phone" link) always shows the chooser.
    """
    if not phones:
        return "none", None
    if not choose:
        fresh = [p for p in phones if p["fresh"]]
        if len(fresh) == 1:
            return "redirect", fresh[0]["url"]
        playing = [p for p in fresh if p["playing"]]
        if len(playing) == 1:
            return "redirect", playing[0]["url"]
    return "choose", phones


def screen_target(now: datetime | None = None) -> str | None:
    kind, value = screen_decision(screen_phones(now))
    return value if kind == "redirect" else None


def _ago(minutes: float) -> str:
    if minutes < 1:
        return "just now"
    if minutes < 90:
        return f"{int(minutes)} min ago"
    if minutes < 48 * 60:
        return f"{int(minutes // 60)} h ago"
    return f"{int(minutes // (24 * 60))} days ago"


def screen_page(phones: list[dict[str, Any]] | None = None) -> str:
    head = (
        "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
        "<title>Totum screen</title><body style='font:18px/1.5 sans-serif;padding:24px;background:#fff;color:#1a1c20'>"
    )
    if not phones:
        return (head + "<h1>📭 No phone yet</h1>"
                "<p>Open Totum on your phone on the same Wi-Fi, then reload this page.</p></body>")
    rows = []
    for phone in phones:
        name = html.escape(phone["model"] or "Phone")
        status = "▶️ Playing" if phone["playing"] else "⏸️ Not playing"
        title = f" · {html.escape(phone['title'])}" if phone["title"] else ""
        seen = f"{'✅' if phone['fresh'] else '💤'} heard {_ago(phone['age_minutes'])}"
        rows.append(
            f"<li style='margin:14px 0'><a href=\"{html.escape(phone['url'], quote=True)}\" "
            f"style='font-size:22px;font-weight:600;color:#e8590c'>📱 {name}</a><br>"
            f"<span style='color:#565b64'>{status}{title} · {seen}</span></li>")
    return head + "<h1>📱 Which phone?</h1><ul style='list-style:none;padding:0'>" + "".join(rows) + "</ul></body>"


@app.get("/screen", response_model=None)
def screen(choose: bool = Query(default=False)) -> Response:
    phones = screen_phones()
    kind, value = screen_decision(phones, choose)
    print(
        f"dewidebug screen: /screen choose={choose} phones={[(p['id'][:8], p['fresh'], p['playing']) for p in phones]} -> {kind}",
        flush=True,
    )
    if kind == "redirect":
        return RedirectResponse(value, status_code=302, headers={"Cache-Control": "no-store"})
    return HTMLResponse(screen_page(value), headers={"Cache-Control": "no-store"})


@app.post("/ingest")
async def ingest(request: Request) -> JSONResponse:
    """Accept a report. Stores first, parses second — a bad payload is still kept."""
    body = await request.body()
    partial = len(body) > MAX_BODY_BYTES
    if partial:
        body = body[:MAX_BODY_BYTES]
    return _store_report(body, _post_key(request), partial=partial)


@app.post("/ingest/gz")
async def ingest_gz(request: Request) -> JSONResponse:
    """The same as /ingest for a gzipped body, which is a tenth of the size on a weak link. Takes one in parts too."""
    key = _post_key(request)
    part = _part_of(request, MAX_BODY_BYTES)
    if part is None:
        return _store_packed(await request.body(), key)
    return await _take_part(request, "report", part, key, lambda packed: _store_packed(packed, key))


def _store_packed(packed: bytes, key: str | None) -> JSONResponse:
    unpacker = zlib.decompressobj(wbits=31)
    try:
        body = unpacker.decompress(packed, MAX_BODY_BYTES)
        complete = unpacker.eof or len(body) >= MAX_BODY_BYTES
    except zlib.error as error:
        print(f"dewidebug ingest: refused {len(packed)} bytes at /ingest/gz: not gzip ({error})", flush=True)
        return JSONResponse({"refused": "not gzip"}, status_code=400)
    if not complete:
        print(f"dewidebug ingest: refused {len(packed)} bytes at /ingest/gz: the gzip stream is cut short", flush=True)
        return JSONResponse({"refused": "gzip stream cut short"}, status_code=400)
    partial = not unpacker.eof
    print(
        f"dewidebug ingest: /ingest/gz unpacked {len(packed)} bytes to {len(body)}"
        f"{', cut at the limit: stored as partial' if partial else ''}",
        flush=True,
    )
    return _store_report(body, key, partial=partial)


def _part_of(request: Request, max_total: int) -> parts.Part | None:
    place = request.headers.get(PART_HEADER)
    if place is None:
        return None
    part = parts.read(place, request.headers.get(PART_SHA_HEADER), max_total)
    if part is None:
        print(f"dewidebug ingest: {place[:40]!r} is not a part this server takes; treating it as a whole post", flush=True)
    return part


async def _take_part(
    request: Request,
    kind: str,
    part: parts.Part,
    target: str | None,
    store: Callable[[bytes], JSONResponse],
    unwanted: Callable[[], JSONResponse | None] = lambda: None,
) -> JSONResponse:
    """One slice of an upload. An empty slice asks how much is held. The last one is answered as a whole post is."""
    slice_ = await _read_at_most(request, parts.MAX_PART_BYTES)
    settled = _finished_part(kind, part, target) or unwanted()
    if settled is not None:
        return _final(settled)
    if slice_ is None:
        print(f"dewidebug ingest: a part of {kind} {part.sha[:12]} is over {parts.MAX_PART_BYTES} bytes", flush=True)
        return _so_far(parts.held(PARTS_DIR, kind, part), part, status=413)
    _prune_parts("a part arrived")
    for name, size in parts.make_room(PARTS_DIR, kind, part, len(slice_)):
        print(f"dewidebug ingest: forgot unfinished upload {name} ({size} bytes) to make room for another", flush=True)
    before = parts.held(PARTS_DIR, kind, part)
    have, fits = parts.append(PARTS_DIR, kind, part, slice_)
    body = _same_dump(part) if kind == "state" else None
    if body is None and have < part.total:
        if before == 0 and have > 0:
            print(f"dewidebug ingest: {kind} {part.sha[:12]} of {part.total} bytes has begun to arrive in parts", flush=True)
        if not fits:
            print(
                f"dewidebug ingest: {kind} {part.sha[:12]}: a part at {part.offset} does not follow the {have} bytes held",
                flush=True,
            )
        return _so_far(have, part, status=200 if fits else 409)
    if body is None:
        body = parts.whole(PARTS_DIR, kind, part)
    if body is None:
        print(f"dewidebug ingest: {kind} {part.sha[:12]} is whole but its hash is wrong; it starts again", flush=True)
        return _so_far(0, part, status=409)
    print(f"dewidebug ingest: {kind} {part.sha[:12]} is whole, {part.total} bytes that came in parts", flush=True)
    reply = store(body)
    if reply.status_code >= 500:
        reply.headers[PART_REPLY_HEADER] = f"have={part.total}"
        return reply
    _remember_part(kind, part, target, reply)
    parts.drop(PARTS_DIR, kind, part)
    return _final(reply)


async def _read_at_most(request: Request, limit: int) -> bytes | None:
    held = bytearray()
    async for chunk in request.stream():
        held += chunk
        if len(held) > limit:
            return None
    return bytes(held)


def _so_far(have: int, part: parts.Part, status: int) -> JSONResponse:
    return JSONResponse(
        {"have": have, "total": part.total}, status_code=status, headers={PART_REPLY_HEADER: f"have={have}"}
    )


def _final(reply: JSONResponse) -> JSONResponse:
    reply.headers[PART_REPLY_HEADER] = PART_FINAL
    return reply


def _part_key(kind: str, part: parts.Part, target: str | None) -> str:
    return f"{kind}:{part.sha}:{target or ''}"


def _remember_part(kind: str, part: parts.Part, target: str | None, reply: JSONResponse) -> None:
    """The last reply of an upload can be lost too; asking again must get it, not start the upload again."""
    kept = json.dumps({"status": reply.status_code, "body": json.loads(bytes(reply.body))})
    with closing(_connect()) as connection:
        connection.execute(
            "INSERT OR REPLACE INTO post_keys (scope, key, result, created_at) VALUES ('parts',?,?,?)",
            (_part_key(kind, part, target), kept, datetime.now(timezone.utc).isoformat()),
        )
        connection.commit()


def _finished_part(kind: str, part: parts.Part, target: str | None) -> JSONResponse | None:
    with closing(_connect()) as connection:
        row = connection.execute(
            "SELECT result FROM post_keys WHERE scope = 'parts' AND key = ?", (_part_key(kind, part, target),)
        ).fetchone()
    if row is None:
        return None
    print(f"dewidebug ingest: {kind} {part.sha[:12]} was already finished; giving the same answer again", flush=True)
    kept = json.loads(row["result"])
    return JSONResponse(kept["body"], status_code=kept["status"])


def _same_dump(part: parts.Part) -> bytes | None:
    """Reports sent together share one dump: when another report's held copy is the same bytes, nothing need be sent."""
    with closing(_connect()) as connection:
        rows = connection.execute(
            "SELECT key FROM post_keys WHERE scope = 'parts' AND key LIKE ?", (f"state:{part.sha}:%",)
        ).fetchall()
    for row in rows:
        report_id = row["key"].rsplit(":", 1)[1]
        path = states.linked_path(STATES_DIR, report_id)
        if path is None or path.stat().st_size != part.total:
            continue
        body = path.read_bytes()
        if hashlib.sha256(body).hexdigest() == part.sha:
            print(f"dewidebug state: {part.sha[:12]} is the dump already held for {report_id}; it is used again", flush=True)
            return body
    return None


def _prune_parts(why: str) -> None:
    for name, size in parts.prune(PARTS_DIR, time.time()):
        print(f"dewidebug ingest: forgot unfinished upload {name} ({size} bytes), nothing came for too long [{why}]", flush=True)


def _store_report(body: bytes, key: str | None, partial: bool = False) -> JSONResponse:
    try:
        announced = json.loads(body.decode("utf-8", errors="replace"))
    except (json.JSONDecodeError, UnicodeDecodeError):
        announced = None
    if isinstance(announced, dict) and announced.get("kind") == "screen":
        kept = remember_screen(announced)
        return JSONResponse({"screen": "kept" if kept else "refused"}, status_code=202 if kept else 400)

    now = datetime.now(timezone.utc)
    report_id = f"{now.strftime('%Y%m%dT%H%M%S')}-{uuid.uuid4().hex[:8]}"
    verdict, earlier = _claim("report", key, report_id)
    if verdict == "busy":
        return _busy(key, f"{len(body)} byte report")
    if verdict == "duplicate":
        print(
            f"dewidebug ingest: key {key} was already stored as {earlier}; this {len(body)} byte repeat is not stored again",
            flush=True,
        )
        return JSONResponse({"id": earlier, "duplicate": True}, status_code=202)
    try:
        if not _make_room(len(body)):
            _release("report", key, report_id)
            return _full()
        stored = _write_report(body, report_id, now, partial)
    except Exception:
        _release("report", key, report_id)
        raise
    _settle("report", key, report_id, report_id)
    return stored


def _write_report(body: bytes, report_id: str, now: datetime, partial: bool) -> JSONResponse:
    day_dir = REPORTS_DIR / now.strftime("%Y-%m-%d")
    day_dir.mkdir(parents=True, exist_ok=True)
    path = day_dir / f"{report_id}.json"
    path.write_bytes(body)

    parsed: Any = None
    try:
        parsed = json.loads(body.decode("utf-8", errors="replace"))
    except (json.JSONDecodeError, UnicodeDecodeError):
        parsed = None

    events = parsed.get("events") if isinstance(parsed, dict) else None
    with closing(_connect()) as connection:
        connection.execute(
            """
            INSERT INTO reports (id, received_at, path, kind, app_version, git_commit,
                                 exception, message, device, android, install_id,
                                 event_count, bytes, parsed, screenshot_count, has_note, partial)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,
            (
                report_id,
                now.isoformat(),
                str(path),
                _dig(parsed, "kind", "reportKind") or "unknown",
                _dig(parsed, "appVersion", "versionName", "version"),
                _dig(parsed, "gitCommit", "commit", "buildCommit"),
                _dig(parsed, "exception", "exceptionClass", "throwable"),
                _dig(parsed, "message", "exceptionMessage"),
                _dig(parsed, "device", "model", "deviceModel"),
                _dig(parsed, "android", "androidVersion", "sdk"),
                _dig(parsed, "installId", "installationId"),
                len(events) if isinstance(events, list) else None,
                len(body),
                1 if parsed is not None else 0,
                len(attachments.of(parsed)),
                1 if attachments.note_of(parsed) else 0,
                1 if partial else 0,
            ),
        )
        connection.commit()
    _prune_parts("a report arrived")
    _sweep_states("a report arrived")
    # The app must never block or retry on our response body; a bare id is plenty.
    return JSONResponse({"id": report_id}, status_code=202)


@app.post("/ingest/state")
async def ingest_state(request: Request, report: str | None = Query(default=None)) -> JSONResponse:
    """Accept a whole-app state dump: linked to its report when it carries a report id, else the newest few are kept."""
    report_id = (request.headers.get(STATE_REPORT_HEADER) or report or "").strip() or None
    age = (request.headers.get(STATE_AGE_HEADER) or "").strip()[:STATE_AGE_MAX_CHARS] or None
    key = _post_key(request)

    def store(body: bytes) -> JSONResponse:
        if report_id is not None:
            return _ingest_linked_state(report_id, body, age)
        return _ingest_unlinked_state(body, key)

    part = _part_of(request, states.MAX_BYTES)
    if part is None:
        return store(await request.body())
    return await _take_part(
        request, "state", part, report_id or key, store, unwanted=lambda: _state_not_needed(report_id, part.total)
    )


def _state_not_needed(report_id: str | None, size: int) -> JSONResponse | None:
    """Said before the bytes are sent rather than after, which on a weak link is most of the point."""
    if report_id is None:
        return None
    unwanted = _linked_state_unwanted(report_id, size)
    if unwanted is not None:
        return unwanted
    path = states.linked_path(STATES_DIR, report_id)
    if path is None:
        return None
    print(f"dewidebug state: {report_id} already has its dump; no more of this {size} byte upload is needed", flush=True)
    return JSONResponse({"state": path.name, "report": report_id, "duplicate": True}, status_code=200)


def _ingest_unlinked_state(body: bytes, key: str | None) -> JSONResponse:
    mine = uuid.uuid4().hex
    verdict, earlier = _claim("state", key, mine)
    if verdict == "busy":
        return _busy(key, f"{len(body)} byte state")
    if verdict == "duplicate":
        print(f"dewidebug state: key {key} was already stored as {earlier}; this {len(body)} byte repeat is not kept", flush=True)
        return JSONResponse({"state": earlier, "duplicate": True}, status_code=200)
    try:
        saved = states.save(STATES_DIR, body, datetime.now(timezone.utc))
    except states.Refused as refusal:
        _release("state", key, mine)
        print(f"dewidebug state: refused {len(body)} bytes: {refusal}", flush=True)
        return JSONResponse({"refused": str(refusal)}, status_code=400)
    except Exception:
        _release("state", key, mine)
        raise
    _settle("state", key, mine, saved.name)
    print(
        f"dewidebug state: kept {saved.name} ({len(body)} bytes) with no report id; "
        f"{len(states.listing(STATES_DIR))} held",
        flush=True,
    )
    return JSONResponse({"state": saved.name}, status_code=202)


def _linked_state_unwanted(report_id: str, size: int) -> JSONResponse | None:
    if not states.valid_report_id(report_id):
        print(f"dewidebug state: refused {size} bytes: {report_id[:40]!r} is not a report id", flush=True)
        return JSONResponse({"refused": "not a report id"}, status_code=400)
    with closing(_connect()) as connection:
        row = connection.execute("SELECT * FROM reports WHERE id = ?", (report_id,)).fetchone()
        if row is None:
            print(f"dewidebug state: refused {size} bytes for {report_id}: no such report", flush=True)
            return JSONResponse({"refused": "no such report"}, status_code=404)
        findings = _findings(connection, report_id)
        if _considered(row, findings):
            print(
                f"dewidebug state: discarded {size} bytes for {report_id}: the report is already considered "
                f"({row['state']}, {len(findings)} finding(s)), so its dump is not kept",
                flush=True,
            )
            return JSONResponse(
                {"report": report_id, "kept": False, "discarded": "report already considered"}, status_code=202
            )
    if states.linked_path(STATES_DIR, report_id) is None and not states.has_room(STATES_DIR, size, STATE_BUDGET_BYTES):
        print(
            f"dewidebug state: FULL: {states.linked_bytes(STATES_DIR)} bytes of dumps for unconsidered reports against a "
            f"budget of {STATE_BUDGET_BYTES}; refused {size} bytes for {report_id}. Consider the reports (triage.sh) or "
            f"raise CRASHLOG_MAX_UNCONSIDERED_STATE_MB",
            flush=True,
        )
        return _full(report=report_id)
    return None


def _ingest_linked_state(report_id: str, body: bytes, age: str | None = None) -> JSONResponse:
    unwanted = _linked_state_unwanted(report_id, len(body))
    if unwanted is not None:
        return unwanted
    try:
        saved, created = states.save_linked(STATES_DIR, report_id, body)
    except states.Refused as refusal:
        print(f"dewidebug state: refused {len(body)} bytes for {report_id}: {refusal}", flush=True)
        return JSONResponse({"refused": str(refusal)}, status_code=400)
    if not created:
        print(
            f"dewidebug state: {report_id} already has its dump; this {len(body)} byte upload was not stored",
            flush=True,
        )
        return JSONResponse({"state": saved.name, "report": report_id, "duplicate": True}, status_code=200)
    if age is not None:
        with closing(_connect()) as connection:
            connection.execute("UPDATE reports SET state_age = ? WHERE id = ?", (age, report_id))
            connection.commit()
    print(
        f"dewidebug state: kept {saved.name} ({len(body)} bytes) for unconsidered report {report_id} [{age}]; "
        f"{len(states.linked_files(STATES_DIR))} linked dump(s), {states.linked_bytes(STATES_DIR)} bytes held",
        flush=True,
    )
    return JSONResponse({"state": saved.name, "report": report_id}, status_code=202)


def _state_verdict(connection: sqlite3.Connection, report_id: str) -> str | None:
    row = connection.execute("SELECT * FROM reports WHERE id = ?", (report_id,)).fetchone()
    if row is None:
        return "its report no longer exists"
    findings = _findings(connection, report_id)
    if _considered(row, findings):
        return f"its report is considered (state {row['state']}, {len(findings)} finding(s))"
    return None


def _sweep_states(why: str) -> None:
    with closing(_connect()) as connection:
        for path in states.linked_files(STATES_DIR):
            report_id = states.report_id_of(path)
            reason = _state_verdict(connection, report_id)
            if reason is None:
                continue
            freed = states.release(STATES_DIR, report_id)
            print(f"dewidebug state: deleted linked dump {path.name} ({freed} bytes): {reason} [{why}]", flush=True)


def _state_rows() -> list[dict[str, Any]]:
    rows = states.listing(STATES_DIR)
    with closing(_connect()) as connection:
        for row in rows:
            if row["report"] is None:
                continue
            report = connection.execute(
                "SELECT app_version, install_id FROM reports WHERE id = ?", (row["report"],)
            ).fetchone()
            if report is not None:
                row["appVersion"] = report["app_version"]
                row["install"] = (report["install_id"] or "")[:8] or None
    return rows


@app.get("/api/states")
def api_states() -> JSONResponse:
    return JSONResponse(_state_rows())


@app.get("/api/report/{report_id}/state", response_model=None)
def api_report_state(report_id: str) -> Response:
    path = states.linked_path(STATES_DIR, report_id)
    if path is not None:
        return Response(
            path.read_bytes(),
            media_type="application/gzip",
            headers={"Content-Disposition": f'attachment; filename="{path.name}"'},
        )
    with closing(_connect()) as connection:
        row = connection.execute("SELECT * FROM reports WHERE id = ?", (report_id,)).fetchone()
        if row is None:
            return JSONResponse({"error": "no such report"}, status_code=404)
        considered = _considered(row, _findings(connection, report_id))
    why = (
        "the report is considered, so its dump was deleted (or it never had one)"
        if considered
        else "none held: it never arrived, or was refused because the dumps were full"
    )
    return JSONResponse({"error": f"no state dump for this report: {why}", "considered": considered}, status_code=404)


@app.get("/state/latest", response_model=None)
def state_latest() -> Response:
    newest = states.latest(STATES_DIR)
    if newest is None:
        return PlainTextResponse("No state dump yet.", status_code=404)
    return Response(
        newest.read_bytes(),
        media_type="application/gzip",
        headers={"Content-Disposition": f'attachment; filename="{newest.name}"'},
    )


#: What a report can be judged as.
#:
#: `noise` earns its place alongside `fixed`: on 2026-07-28 one "crash" was Claude's own
#: `adb` killing the app during testing, and another eleven were an already-fixed R8 bug.
#: Both cost real attention. A report that has been judged worthless should never cost it
#: again.
TRIAGE_STATES = ("new", "triaged", "fixed", "wontfix", "noise")


def _signature(row: sqlite3.Row) -> str:
    """What makes two reports "the same bug", for grouping.

    Exception plus the first line of the message. Deliberately coarse: eleven reports of one
    already-fixed crash should read as one row, and "11 crashes" that are all one build is a
    very different story from 11 spread across three.
    """
    exception = row["exception"] or row["kind"] or "unknown"
    message = (row["message"] or "").strip().splitlines()
    return f"{exception}: {message[0][:80]}" if message else exception


@app.post("/api/report/{report_id}/triage")
def api_triage(
    report_id: str,
    state: str = Query(...),
    fixed_in: str | None = Query(default=None),
    note: str | None = Query(default=None),
) -> JSONResponse:
    """Record a judgement. The point of the whole feature: 26 of 27 reports were unread on
    2026-07-28 because nothing tracked whether anyone had looked."""
    if state not in TRIAGE_STATES:
        return JSONResponse({"error": f"state must be one of {TRIAGE_STATES}"}, status_code=400)
    with closing(_connect()) as connection:
        updated = connection.execute(
            "UPDATE reports SET state = ?, fixed_in = ?, note = ?, triaged_at = ? WHERE id = ?",
            (state, fixed_in, note, datetime.now(timezone.utc).isoformat(), report_id),
        ).rowcount
        connection.commit()
    if not updated:
        return JSONResponse({"error": "no such report"}, status_code=404)
    _sweep_states(f"report {report_id} triaged as {state}")
    return JSONResponse({"id": report_id, "state": state, "fixed_in": fixed_in, "note": note})


@app.post("/api/triage/signature")
def api_triage_signature(
    exception: str = Query(...),
    state: str = Query(...),
    fixed_in: str | None = Query(default=None),
    note: str | None = Query(default=None),
) -> JSONResponse:
    """Judge every report sharing an exception at once — because they usually arrive in
    elevens, and triaging them one at a time is how they end up untriaged."""
    if state not in TRIAGE_STATES:
        return JSONResponse({"error": f"state must be one of {TRIAGE_STATES}"}, status_code=400)
    with closing(_connect()) as connection:
        updated = connection.execute(
            "UPDATE reports SET state = ?, fixed_in = ?, note = ?, triaged_at = ? WHERE exception = ?",
            (state, fixed_in, note, datetime.now(timezone.utc).isoformat(), exception),
        ).rowcount
        connection.commit()
    _sweep_states(f"{updated} report(s) of {exception} triaged as {state}")
    return JSONResponse({"exception": exception, "state": state, "updated": updated})


def _findings(connection: sqlite3.Connection, report_id: str) -> list[dict[str, Any]]:
    return [
        dict(r)
        for r in connection.execute("SELECT * FROM findings WHERE report_id = ? ORDER BY id", (report_id,))
    ]


def _considered(report: sqlite3.Row, findings: list[dict[str, Any]]) -> bool:
    """Every finding judged, or (for a report triaged before findings existed) the report itself."""
    if findings:
        return all(f["state"] != "new" for f in findings)
    return report["state"] != "new"


def _summarise(connection: sqlite3.Connection, report_id: str) -> None:
    """Keeps the report's own state in step with its findings, so the list, the filters and
    /api/unread stay true without knowing findings exist: any unjudged finding leaves the report
    `new`; one shared verdict becomes the report's; a mix reads `triaged`."""
    findings = _findings(connection, report_id)
    if not findings:
        return
    states = {f["state"] for f in findings}
    if "new" in states:
        state = "new"
    elif len(states) == 1:
        state = states.pop()
    else:
        state = "triaged"
    fixed = {f["fixed_in"] for f in findings if f["state"] == "fixed" and f["fixed_in"]}
    fixed_in = fixed.pop() if len(fixed) == 1 else None
    note = "; ".join(f"{f['state']}: {f['title']}" for f in findings)
    connection.execute(
        "UPDATE reports SET state = ?, fixed_in = ?, note = ?, triaged_at = ? WHERE id = ?",
        (state, fixed_in, note, datetime.now(timezone.utc).isoformat(), report_id),
    )


@app.post("/api/report/{report_id}/findings")
def api_add_finding(
    report_id: str,
    title: str = Query(..., min_length=1),
    state: str = Query(default="new"),
    fixed_in: str | None = Query(default=None),
    note: str | None = Query(default=None),
) -> JSONResponse:
    if state not in TRIAGE_STATES:
        return JSONResponse({"error": f"state must be one of {TRIAGE_STATES}"}, status_code=400)
    now = datetime.now(timezone.utc).isoformat()
    with closing(_connect()) as connection:
        if connection.execute("SELECT 1 FROM reports WHERE id = ?", (report_id,)).fetchone() is None:
            return JSONResponse({"error": "no such report"}, status_code=404)
        finding_id = connection.execute(
            "INSERT INTO findings (report_id, title, state, fixed_in, note, created_at, updated_at) "
            "VALUES (?,?,?,?,?,?,?)",
            (report_id, title, state, fixed_in, note, now, now),
        ).lastrowid
        _summarise(connection, report_id)
        connection.commit()
        finding = connection.execute("SELECT * FROM findings WHERE id = ?", (finding_id,)).fetchone()
    _sweep_states(f"finding added to {report_id} as {state}")
    return JSONResponse(dict(finding), status_code=201)


@app.post("/api/finding/{finding_id}")
def api_update_finding(
    finding_id: int,
    state: str = Query(...),
    title: str | None = Query(default=None),
    fixed_in: str | None = Query(default=None),
    note: str | None = Query(default=None),
) -> JSONResponse:
    if state not in TRIAGE_STATES:
        return JSONResponse({"error": f"state must be one of {TRIAGE_STATES}"}, status_code=400)
    with closing(_connect()) as connection:
        existing = connection.execute("SELECT * FROM findings WHERE id = ?", (finding_id,)).fetchone()
        if existing is None:
            return JSONResponse({"error": "no such finding"}, status_code=404)
        connection.execute(
            "UPDATE findings SET state = ?, title = ?, fixed_in = ?, note = ?, updated_at = ? WHERE id = ?",
            (
                state,
                title or existing["title"],
                fixed_in if fixed_in is not None else existing["fixed_in"],
                note if note is not None else existing["note"],
                datetime.now(timezone.utc).isoformat(),
                finding_id,
            ),
        )
        _summarise(connection, existing["report_id"])
        connection.commit()
        finding = connection.execute("SELECT * FROM findings WHERE id = ?", (finding_id,)).fetchone()
    _sweep_states(f"finding {finding_id} of {existing['report_id']} set to {state}")
    return JSONResponse(dict(finding))


@app.get("/api/report/{report_id}/findings")
def api_report_findings(report_id: str) -> JSONResponse:
    with closing(_connect()) as connection:
        report = connection.execute("SELECT * FROM reports WHERE id = ?", (report_id,)).fetchone()
        if report is None:
            return JSONResponse({"error": "no such report"}, status_code=404)
        findings = _findings(connection, report_id)
    return JSONResponse(
        {
            "id": report_id,
            "app_version": report["app_version"],
            "state": report["state"],
            "considered": _considered(report, findings),
            "findings": findings,
        }
    )


@app.get("/api/considered")
def api_considered(
    since: str = Query(default="", description="received_at >= this, e.g. 2026-10-01"),
    unconsidered: str = Query(default="", description="`all` also lists every unconsidered report older than `since`"),
) -> JSONResponse:
    """Reports since a date with whether each has been considered and what was found in it —
    the ticked-off list, newest first. `unconsidered=all` adds every unconsidered report whatever its
    age, so a window can never hide one. `unconsidered_total` is server-wide; `unconsidered_hidden`
    counts those the list leaves out."""
    with closing(_connect()) as connection:
        rows = connection.execute("SELECT * FROM reports ORDER BY received_at DESC").fetchall()
        out = []
        total_unconsidered = 0
        for row in rows:
            findings = _findings(connection, row["id"])
            is_considered = _considered(row, findings)
            total_unconsidered += not is_considered
            if row["received_at"] < since and not (unconsidered == "all" and not is_considered):
                continue
            dump = states.linked_path(STATES_DIR, row["id"])
            out.append(
                {
                    "id": row["id"],
                    "kind": row["kind"],
                    "app_version": row["app_version"],
                    "state": row["state"],
                    "considered": is_considered,
                    "has_state": dump is not None,
                    "state_bytes": dump.stat().st_size if dump is not None else None,
                    "screenshots": row["screenshot_count"] or 0,
                    "has_note": bool(row["has_note"]),
                    "note": row["note"],
                    "findings": findings,
                }
            )
    listed_unconsidered = sum(not r["considered"] for r in out)
    return JSONResponse(
        {
            "reports": out,
            "unconsidered": listed_unconsidered,
            "unconsidered_total": total_unconsidered,
            "unconsidered_hidden": total_unconsidered - listed_unconsidered,
            "reports_bytes": _reports_bytes(),
            "reports_limit_bytes": _reports_limit(),
        }
    )


def _backfill_report_facts() -> None:
    with closing(_connect()) as connection:
        rows = connection.execute(
            "SELECT id, path FROM reports WHERE screenshot_count IS NULL OR has_note IS NULL"
        ).fetchall()
        for row in rows:
            payload = _read_payload(row["path"])
            connection.execute(
                "UPDATE reports SET screenshot_count = ?, has_note = ? WHERE id = ?",
                (len(attachments.of(payload)), 1 if attachments.note_of(payload) else 0, row["id"]),
            )
        connection.commit()
    if rows:
        print(f"dewidebug report: counted the screenshots and note of {len(rows)} report(s) stored before they were recorded", flush=True)


def _read_payload(path: str) -> Any:
    try:
        return json.loads(Path(path).read_text(encoding="utf-8", errors="replace"))
    except (OSError, ValueError):
        return None


@app.get("/api/report/{report_id}/brief")
def api_report_brief(report_id: str) -> JSONResponse:
    with closing(_connect()) as connection:
        row = connection.execute("SELECT * FROM reports WHERE id = ?", (report_id,)).fetchone()
        if row is None:
            return JSONResponse({"error": "no such report"}, status_code=404)
        findings = _findings(connection, report_id)
    payload = _read_payload(row["path"])
    dump = states.linked_path(STATES_DIR, report_id)
    return JSONResponse(
        {
            "id": report_id,
            "kind": row["kind"],
            "received_at": row["received_at"],
            "app_version": row["app_version"],
            "git_commit": row["git_commit"],
            "device": row["device"],
            "android": row["android"],
            "exception": row["exception"],
            "message": row["message"],
            "note": attachments.note_of(payload),
            "screenshots": [
                {"n": n, "name": s["name"], "width": s["width"], "height": s["height"], "bytes": len(s["data"])}
                for n, s in enumerate(attachments.of(payload), start=1)
            ],
            "has_state": dump is not None,
            "state_bytes": dump.stat().st_size if dump is not None else None,
            "considered": _considered(row, findings),
            "findings": len(findings),
        }
    )


@app.get("/api/report/{report_id}/screenshot/{number}", response_model=None)
def api_report_screenshot(report_id: str, number: int) -> Response:
    with closing(_connect()) as connection:
        row = connection.execute("SELECT path FROM reports WHERE id = ?", (report_id,)).fetchone()
    if row is None:
        return JSONResponse({"error": "no such report"}, status_code=404)
    found = attachments.of(_read_payload(row["path"]))
    if not 1 <= number <= len(found):
        return JSONResponse({"error": f"this report has {len(found)} screenshot(s)"}, status_code=404)
    shot = found[number - 1]
    return Response(shot["data"], media_type=shot["type"], headers={"X-Content-Type-Options": "nosniff"})


@app.get("/api/unread")
def api_unread() -> JSONResponse:
    """How many reports nobody has judged, grouped by signature.

    The single number that would have surfaced 26 unread reports, and the grouping that
    turns "11 crashes" into "one bug, 11 times, on one build".
    """
    with closing(_connect()) as connection:
        rows = connection.execute("SELECT * FROM reports WHERE state = 'new'").fetchall()
    groups: dict[str, dict[str, Any]] = {}
    for row in rows:
        group = groups.setdefault(
            _signature(row),
            {"count": 0, "versions": set(), "newest": "", "ids": []},
        )
        group["count"] += 1
        group["versions"].add(row["app_version"] or "unknown")
        group["newest"] = max(group["newest"], row["received_at"] or "")
        group["ids"].append(row["id"])
    return JSONResponse(
        {
            "unread": len(rows),
            "groups": sorted(
                (
                    {
                        "signature": signature,
                        "count": g["count"],
                        # Sorted so the report reads deterministically, and so a fix landing
                        # in a later build is obvious from the list alone.
                        "versions": sorted(g["versions"]),
                        "newest": g["newest"],
                        "ids": g["ids"][:MAX_LISTED_IDS],
                    }
                    for signature, g in groups.items()
                ),
                key=lambda g: -g["count"],
            ),
        }
    )


@app.get("/healthz")
def healthz() -> PlainTextResponse:
    return PlainTextResponse("ok")


@app.get("/", response_class=HTMLResponse)
def index(
    request: Request,
    commit: str | None = None,
    exception: str | None = None,
    state: str | None = None,
    limit: int = Query(default=100, le=1000),
) -> HTMLResponse:
    clauses, params = [], []
    if state:
        clauses.append("state = ?")
        params.append(state)
    if commit:
        clauses.append("git_commit LIKE ?")
        params.append(f"{commit}%")
    if exception:
        clauses.append("exception LIKE ?")
        params.append(f"%{exception}%")
    where = f"WHERE {' AND '.join(clauses)}" if clauses else ""
    with closing(_connect()) as connection:
        rows = connection.execute(
            f"SELECT * FROM reports {where} ORDER BY received_at DESC LIMIT ?",
            (*params, limit),
        ).fetchall()
        totals = connection.execute(
            "SELECT exception, COUNT(*) AS n FROM reports GROUP BY exception ORDER BY n DESC LIMIT 10"
        ).fetchall()
        unread = connection.execute("SELECT COUNT(*) AS n FROM reports WHERE state = 'new'").fetchone()["n"]
    return TEMPLATES.TemplateResponse(
        request=request,
        name="index.html",
        context={
            "rows": rows,
            "totals": totals,
            "commit": commit or "",
            "exception": exception or "",
            "state": state or "",
            "unread": unread,
        },
    )


@app.get("/report/{report_id}", response_class=HTMLResponse)
def report(request: Request, report_id: str) -> HTMLResponse:
    with closing(_connect()) as connection:
        row = connection.execute("SELECT * FROM reports WHERE id = ?", (report_id,)).fetchone()
    if row is None:
        return HTMLResponse("<h1>No such report</h1>", status_code=404)
    raw = Path(row["path"]).read_text(encoding="utf-8", errors="replace")
    try:
        payload = json.loads(raw)
    except json.JSONDecodeError:
        payload = None
    return TEMPLATES.TemplateResponse(
        request=request,
        name="report.html",
        context={"row": row, "payload": payload, "raw": raw},
    )


@app.get("/report/{report_id}/raw")
def report_raw(report_id: str) -> PlainTextResponse:
    with closing(_connect()) as connection:
        row = connection.execute("SELECT path FROM reports WHERE id = ?", (report_id,)).fetchone()
    if row is None:
        return PlainTextResponse("not found", status_code=404)
    return PlainTextResponse(Path(row["path"]).read_text(encoding="utf-8", errors="replace"))


@app.get("/api/reports")
def api_reports(limit: int = Query(default=50, le=1000)) -> JSONResponse:
    """Machine-readable list — how Claude triages without opening a browser."""
    with closing(_connect()) as connection:
        rows = connection.execute(
            "SELECT * FROM reports ORDER BY received_at DESC LIMIT ?", (limit,)
        ).fetchall()
    return JSONResponse([dict(r) for r in rows])


MAX_LISTED_IDS = 5


@app.get("/latest", response_class=PlainTextResponse)
def latest() -> PlainTextResponse:
    """The newest report as plain text — the one-command triage over SSH or curl."""
    with closing(_connect()) as connection:
        row = connection.execute("SELECT * FROM reports ORDER BY received_at DESC LIMIT 1").fetchone()
    if row is None:
        return PlainTextResponse("no reports yet")
    raw = Path(row["path"]).read_text(encoding="utf-8", errors="replace")
    try:
        pretty = json.dumps(json.loads(raw), indent=2)
    except json.JSONDecodeError:
        pretty = raw
    header = f"# {row['id']}  {row['received_at']}  {row['app_version']} @ {row['git_commit']}\n\n"
    return PlainTextResponse(header + pretty)


_backfill_report_facts()
_prune_parts("start-up")
_sweep_states("start-up")
