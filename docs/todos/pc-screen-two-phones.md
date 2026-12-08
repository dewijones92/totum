---
title: The PC screen knows both phones
kind: todo
status: built; tests written
batch: A (2026-11)
priority: high
updated: 2026-12-08
---

# The PC screen knows both phones

Dewi 2026-11-06: the private-area link opened the Pixel 4a, not the Pixel 7. `tools/crashlog-server/app/main.py`
keeps one `screen.json` (last announcer wins). Decided: one entry per phone keyed by install id (named by model,
renameable); `/screen` goes straight to the only phone, else a chooser, preferring the phone that is playing, with a
"switch phone" link on the page. `ScreenAnnouncer` adds install id and model, never the page key. `/ingest` is
unauthenticated, so keyed entries need the device token (ties to publishing). Tests: `tests/test_screen.py`,
`ScreenAnnouncerTest`.

Whole-batch review: phase 7 lets the Pi serve browsers itself. Dewi 2026-11-06: keep it small now (a per-phone entry on the crash-log server); phase 7 later points the bookmark at the Pi's own page.

## Built 2026-11-06

`screens.json` holds one entry per install id; `/screen` redirects to the only fresh phone, or the only one playing,
else a chooser (`/screen?choose=1` forces it, and the phone's page links to it); `ScreenAnnouncer` sends install id,
model, playing (`wantsToPlay`) and title. Entries are still unauthenticated (device token and the Pi serving the page
itself come with phase 7). See ADR 93 (amended) and the crash-log server README.

Tests still to add (code-first stretch) *(written in part 2026-11-14: see "Tests written 2026-11-14" below for what is done and what is still owed)*: `test_screen.py` for the decision table (one fresh, two fresh with one playing,
two idle, stale only, `choose`), chooser escaping of model and title, the 8-phone cap, `legacy` and `unknown` handling;
`ScreenAnnouncerTest` for a re-announce when the playing flag or title changes.

## Tests written 2026-11-14

`tests/test_screen_phones.py` (the decision table, ordering, escaping, the eight-phone cap, legacy and unknown ids, text cleaning) and `ScreenAnnouncerStateTest`. The Python tests import the web framework through `main`, which is not on this laptop: they were run with the framework stubbed out.

## Fixed 2026-11-20: the relay address was refused with a 400

A phone on the tunnel announces `https://<home server>/cast/screen#key=…` (ADR 170's relay); the server accepted only
`http://<home IP>:<port>/screen#key=…`, so it answered `400` every 30 minutes. It now accepts the relay form on the hosts in
`CRASHLOG_SCREEN_RELAY_HOSTS` (default `totum.333133333.xyz`). Needs a rebuild of the crash-log container on the Pi. ADR 81
(amended).

## Fixed 2026-12-08: that relay address could never be opened (finding 307)

The 2026-11-20 fix made the announce succeed and nobody opened the address it announced: the Pi's guard answers `401` to
`/cast/screen`, since only `^/cast/(c/[0-9a-f]{16}/.*)$` is token-free (report 20261207T105649-8171bc2a). The status above ("built; tests
written") was true of the announce and said nothing of the page. The phone now serves its page under `/cast/c/<16 hex>/screen` (a session
derived from the screen key), announces that, and the crash-log server accepts only that relay shape. Needs the new app build and a rebuild
of the crash-log container; no nginx change. [ADR 221](../adr/0221-the-pc-screen-page-is-served-under-the-relays-session-path.md).
Still owed: opening the bookmark from a PC with a real phone on the tunnel.
