---
title: A jump made during a rescue is kept
kind: adr
status: accepted
updated: 2026-12-29
---

# 331. A jump made during a rescue is kept

- Status: Accepted
- Date: 2026-12-29 (Claude's choice)

## Context

When something fails, Totum takes the place, does what it must (wait for the network, look the stream up again, choose another way) and
then starts the item from that place. Between the two can be a moment or half a minute. Whoever jumped in the film meanwhile was put back:
in a CI run a jump to 87 s was followed, 12 ms later, by a start from 8 ms. A pause made in that time was already kept
([ADR 210](0210-a-rescue-that-comes-back-late-is-dropped-when-you-have-moved-on.md) builds on it); a jump was not, in any of the rescues.

## Decision

**One memory, `JumpsDuringRestarts`, which belongs to the player's controller.** Whoever takes a place says so (`began`) and says when it is
done with it (`ended`). A jump on that item in between is remembered, the last one wins, and every start of it goes there. When the last
of them has ended, nothing is left behind.

- **Who says so.** `RescueIntent.keeping`, so every rescue; `StreamRecovery` from the failure itself, so its waits count; and
  `Media3PlaybackController.play`, which reads the saved speed and place before the player gets the item. The switch between Listen
  and Watch and the move between the phone and Google Cast take a place in the same way, so they say so too.
- **What a jump is.** Something a person asked for: the bar, the skip buttons, a chapter or a moment, "mark as unplayed" (it goes to the start,
  [ADR 310](0310-marking-an-item-unplayed-resets-play-progress-to-zero-everywhere.md)), and the same from the notification, a headset or a watch. The app hears of
  those last ones from the session (`OutsideJumps`), because only the session knows who asked. The page a browser plays on moves the
  player itself, so it says so (`OutsideJumps.jumpedOnAPage`).
- **A jump that the player refuses** because nothing of the item has loaded yet counts too, and that place is shown at once
  (`JumpsWhileItOpens`). No rescue need be about: the item may only be slow to open. When it opens it goes there, once; when its start fails,
  the next one goes there. Another item in the player ends it, so it never gets that jump. A jump that is refused for another reason, in something
  that cannot be jumped in, does not count.
- **A TV that refuses an item, or breaks off, counts too (added 2026-12-29).** Another way to send it, or its source, is looked up first, which can
  take seconds. A jump, play or pause made meanwhile is kept by `CastStepDownWatch` itself: that look-up is in the service, before the app's
  memory is asked. When the source needs a new address, the place and the pause go to the app with the refusal (`RefusedThere.isPaused`).
  A pause does not stop the look at the source: the item gets its new address and waits there, still paused.
- **What is not.** Playing on, and Totum's own moves: past a segment, past silence, to a start that waited for the length, or to where
  another device had got to.
- **A jump to 0 is a place.** A start at 0 means "look up the saved place", so the jump is handed over as a jump and not as a number.
- **A tap on the item lets go of the jump**, as it does of a pause, and so does "repeat one", which starts at the beginning. A live stream still starts at its edge.
- **A switch between Listen and Watch is no such tap.** The last jump survives it. Without a jump, a rescue that was already on its way goes on
  where the switch did, and not back to the place it took before. The line of that start then names the switch. Only an item that had ended
  begins again. An item that is started again for another device (its other file, or with its picture) gives its place in the same way.
- **A start that never comes ends its turn too.** When the saved speed or place cannot be read, the play stops there; it would else have left
  the memory open, and the next rescue would have gone back to an old jump (`untilTheStart`).
- **Recovery cannot be built without the memory.** `StreamRecovery` asks for it, so wiring that leaves it out does not compile.
- **A change of device reads the place last.** `followTheDevice` first looks on the disk and at home for what to play there, and only then
  reads where the item is. It used to read it before, so what was played or jumped to during that look-up was played again.
- **The log** has it in the line of the start: `<item> starts at 87000ms: jumped there during its sound-only rescue, which had taken the place 8ms`.

## Not chosen

- **Reading the place again at each start.** A player that failed says 0 or the place where it broke, and moves by itself; that is why the place
  is taken first.
- **A fix in each rescue.** There are eleven, and the next one would forget it.

## Consequences

- Playback goes on from where the person jumped to, not from there plus what was played before the restart. Mostly that is a few seconds.
  With two rescues at once it is as long as the slower one takes, which can be half a minute.
- YouTube's own protocol (SABR) cannot begin in the middle, so recovery offers it only near the start. It judges by where the item will start:
  the jump if there is one, else the place where the stream failed. A jump far ahead that comes after that choice, while SABR is being looked
  up, can still send it there. It may fail then, and the next failure has the new place and goes past it.
- A new way to start the current item again must go through `RescueIntent.keeping` or `jumps.during`.

## How it is tested

`JumpsDuringRestartsTest`, `JumpsWhileItOpensTest`, `ARefusedCastIsSentAnotherWayTest`, `TvRefusalsTest`, `AJumpDuringARescueIsKeptTest` and `AJumpWhileAStreamRecoversIsKeptTest` on the JVM; `AJumpDuringARestartIsKeptTest`
with the real player and session, also with a server that is slow to answer, and `APictureNoDecoderTakesGoesOnAsSoundTest`, which jumps right after the message.
A jump by media key was tried on a device while the phone plays, and not while casting.
