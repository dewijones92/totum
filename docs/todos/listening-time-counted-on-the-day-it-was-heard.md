---
title: Listening time is counted on the day a play began, not the day it was heard
kind: todo
status: open 2026-12-24, waits for Dewi (it changes numbers already shown)
area: stats
updated: 2026-12-24
---

# Listening time is counted on the day a play began, not the day it was heard

`ListenRecorder` writes one line per play, stamped with the time the play began and holding all the time heard in it.
`ListenStats` puts that whole time on that day and that hour. A podcast begun on Monday evening and finished on Tuesday
counts wholly as Monday, a two-hour play begun at 20:55 is two hours in the 20:00 square of the heatmap, and a Tuesday spent only finishing
Monday's episode breaks the streak.

**Found by reading, not reported.** It waits for Dewi because putting it right changes totals, streaks and the heatmap they have already seen.

## Questions for Dewi

- Should the time go to the day and hour it was heard in?
- Old lines only know when the play began. Leave them as they are (recommended: nothing already shown moves), or guess by
  spreading the heard time forward from the start?

## Outline

1. `ListenRecorder.tick` keeps the heard time per clock hour, and the line gains an optional list of hour and milliseconds.
   `:lib:stats` is an append-only log ([ADR 44](../adr/0044-stats-are-an-append-only-event-log.md)), so an old line without the list
   reads as it does now.
2. `heatmap`, the per-day totals and `streaks` read the list when there is one. A play still counts once, on the day it began.
3. Tests: a play over midnight, over an hour, over a clock change, with a long pause in the middle, and an old line.
