---
title: The engine loses the page of a new tab now and then
kind: todo
status: open 2026-12-30 (the tab asks once more by itself; the cause is a guess)
updated: 2026-12-30
---

# The engine loses the page of a new tab now and then

A new tab in Totum Browser first stands on a blank page and then goes on to the real one (ADR 334). Rarely the real page begins and the tab is empty after that. The tab
notices it and asks once more. This is what is not known.

**Seen on GitHub's emulators, GeckoView 162.0.20261218144139, without uBlock:**

| Run | Android | Order after the blank page |
|---|---|---|
| 52630700181 | 8 | start, `about:blank`, nothing more |
| 52630700181 | 14 | start, the page, `about:blank`, end |
| 52641951641, round 9 | 14 | start, the page, `about:blank`, nothing more |
| 52641951641, round 25 | 14 | start, `about:blank`, nothing more |
| a good one | all | start, `about:blank`, the page, title, end |

Each time the same site was open in another tab. The blank page and the real one live in two processes of the engine, and `about:blank` belongs to the change between them. A
race there would explain all four. That is a guess.

**Once, in round 16 of the same run**, a page came whole, and 0.3 seconds later the engine said `about:blank` and began it again. The test closed the tab in that moment, so
whether it came is not known. If it did not, the tab would stay white: it stops watching once a page has come whole.

**What would settle it:** a small app with nothing but GeckoView that opens three tabs of one site over a page of another one, a few hundred times. If it happens there
too, it goes to Mozilla. The count `page came to nothing` in the log says how often it happens on a real tablet.
