---
title: A throttled client could start the next item on another route
kind: todo
status: open 2026-12-11 (wave E pack L; not built, waiting for the counts)
area: playback
priority: medium
requested: 2026-12-11
updated: 2026-12-11
---

# A throttled client could start the next item on another route

[ADR 231](../adr/0231-a-stream-the-server-holds-back-is-a-fact-about-its-route.md) remembers a throttled route **per item**
for 15 minutes. In report 20261211T190737 the next item (`6PgLSKvye2s`) was resolved straight after the give-up through
the same signed-in TV client, so each item pays one stall (about 20 s) before it moves on.

If the next reports show `playback.throttledStreams.TVHTML5` high against the number of plays, the cheaper rule is a
short per-client memory across items (for example: after two different items were throttled on one client within ten
minutes, start new items on the next route). Not built: it changes which client every item starts on, which is Dewi's
call, and one report is not a rate.

Evidence to read first: `playback.throttledStreams.<client>` against plays, and the `route chosen after a throttle` lines.
Related: [stalls near the end of an item](stalls-near-the-end-of-an-item.md).
