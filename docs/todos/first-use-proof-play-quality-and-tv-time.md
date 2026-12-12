---
title: First-use proof, play-quality stats and TV time
kind: todo
status: built 2026-12-11 (wave E pack I3) → ADR 234; not yet seen on the phone
area: diagnostics/stats
priority: high
requested: 2026-12-11
updated: 2026-12-11
---

# First-use proof, play-quality stats and TV time

Dewi, 11 Dec 2026 (wave E, pack I3): every new feature should prove itself the first time it runs on his phone; the Stats
page should show, per day, how plays went (advisory numbers); and the minutes played on each TV or cast target (a number
only, no allowance).

## Done (ADR 234)

- `FirstUses` registry and the `firstUses` report key, wired into the throttle rescue (route changed, gave up, stall blamed
  on the server), the channel chooser and its subscription, device colour from the name, the Long ones freshen and the
  decode-limit purge.
- `PlayQuality`, `LinkWeak` and `TargetTime` events in `:lib:stats`; the "📶 How plays went" and "📺 Time on TVs and cast
  devices" cards on the Stats page.

## Still to do or to watch

- Look at the two new cards on the emulator and on the phone after a week of real use; nothing was seen on a device in the
  builder's session (no emulator was allowed).
- A play still going when the process is killed is not recorded; if that turns out to lose long plays, add a pending-play
  recovery like `ListenRecorder`'s.
- Pi TV time is observation-based. If it under-counts badly, the Pi could report its own played minutes per target.
- Add a `FirstUses.Feature` entry for each new feature as it ships (a one-line change, see `docs/how-to/logging.md`).
