---
title: A TV that drops out during the hand-over loses the chosen item without a word
kind: todo
status: open 2026-12-26
priority: low
updated: 2026-12-26
---

# A TV that drops out during the hand-over loses the chosen item without a word

Found by reading the code; not seen on a TV. See [casting](../features/casting.md) and
[ADR 294](../adr/0294-a-tv-that-does-not-connect-says-so-and-gets-nothing.md).

When something is loaded, it moves to the TV first and the item chosen for the TV follows, 1.5 to 21.5 s later. If the TV is gone by then, the
item is not played on the phone, and that is only logged (`… is not played: the TV that was connected is not there any more`). After a stop
by hand that is right. When the TV dropped out by itself, nobody is told that the chosen item was lost.

Likely answer: say it with the TV's name and **Try again**, as for a start that failed. `CastTarget.onSessionEnded` has the error code, which
tells a drop from a stop; `CastStarts.ended()` does not get it yet. Test: `ChromecastSendsTest`, a drop and a stop during the hand-over.
