---
title: An item finished on a TV may end a second time on the phone
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-26
---

# An item finished on a TV may end a second time on the phone

Found by reading during the review of the nearby devices (ADR 201), 2026-12-26. Nobody has seen it.

When a TV is let go after its item ended, the phone's player takes the item over, paused at its end. In Media3 1.11.1
`ExoPlayerImplInternal.doSomeWork` goes to `STATE_ENDED` when the position has reached the length, also while paused. For a known
length a start at or past the end is set just before it, and a paused player stays there. Two cases are left:

- an item of unknown length;
- a file on the phone that is slightly shorter than the length the TV told.

`EndsCounted` leaves out a second end of the same item for 3 s only. After that the end is counted again, and
`AutoAdvancer` judges once more what comes after it. The queue had run out by then, so mostly nothing happens; an item added in
between could start on the phone.

A cure: the hand-over in `PlaybackService.switchTo` already knows that the item is over (`Player.goesOnElsewhere`), so the end the
phone's player reports for it can be left out until something is played. It needs a test with a real ExoPlayer that is paused at the
end of a file, one with a known length and one without.
