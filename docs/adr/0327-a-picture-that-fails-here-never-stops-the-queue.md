---
title: A picture that fails here never stops the queue
kind: adr
status: accepted
updated: 2026-12-29
---

# 327. A picture that fails here never stops the queue

- Status: Accepted (the choices are Claude's while Dewi is away). Tested with stand-ins and on GitHub's emulator, not yet on a phone
- Date: 2026-12-28
- Supersedes in part: [ADR 157](0157-a-player-error-with-no-recovery-tells-the-user-and-offers-listen.md) (🎧 Listen as an offer) and
  the two buttons of [ADR 313](0313-what-stays-on-this-device-is-capped-at-what-it-decodes-and-the-pi-keeps-the-best.md)
- Builds on: [ADR 194](0194-best-means-the-best-this-device-decodes-and-a-failure-says-why-and-offers-a-way-out.md) (a failure says why),
  [ADR 302](0302-a-screen-gets-the-picture-and-a-speaker-the-sound.md) (one rule for sound or picture)

## Context

Dewi, 28 December 2026: "I never wanted to not play".

A stream that fails has a long ladder of other ways (`StreamRecovery`). A decoder that fails had none. The player stopped, a message
offered 🎧 Listen, and the queue stood still, because the auto-advance only knows an end. A picture that no decoder takes was worse to
understand: the sound played, the screen stayed black, and only the log said why. ADR 313 had solved both for one case, the taller copy at
home. This makes that case the rule for every item.

## Decision

**1. One rule for a picture that fails here** (`PlaybackQueue.goOnWithWhatIsLeft`), with an error (`CouldNotPlay`) or without one
(`PictureLeftOut`), after a tap and by auto-play alike. What is left is tried from the same place, best first:

1. **another picture of the same stream**: the same height in another codec, else a lower one. At most three, and without a message,
   because the item still plays with a picture. A file has no other picture;
2. **its stream**, when a copy at home was what played and the stream was not asked for yet;
3. **its sound alone**, by the route 🎧 Listen takes, with a message that says why and offers a TV or a smaller copy;
4. **the next item.** With auto-play off, or when the sleep timer ends with this item, it stops there, as after any item.

**2. A copy at home that does not answer leaves its stream, picture and all.** The stream was never refused, so it comes right after the
disk in the order of [streaming reliability](../features/streaming-reliability.md). The copy gets one more chance instead of three. A file
on the disk that cannot be read was streamed already; when that does not start, the queue now moves on instead of standing still.

**3. "Sound only" lasts as long as its reason.** What a decoder here failed on is remembered for the item that plays, on this phone only
(`SoundWhy.PICTURE_NOT_SHOWN_HERE`). It is forgotten when the item is started again, when Watch is tapped, when a height is picked by hand
and when a full copy finishes downloading. A TV gets the picture. A picture that a *server* refused stays given up on as before.

**4. Told once per item, in plain words.** "🎧 Only the sound plays: this phone can't play this video (…). “…”". Items that follow by
themselves and fail in the same way (the same kind of file, the same outcome) are told once in ten minutes, and the rest is only logged. An
item that somebody tapped is always answered.

**5. An item that failed is not an end.** It is not marked as played. Repeat one does not try it again and Explore follows nothing from it. A
repeated queue or group goes round only if something played since the last time, so a queue in which nothing plays comes to rest.
An item that was paused when it failed does not start the next one.

**6. A stream that is given up on ends in the same way.** `StreamRecovery` had an end of its own: it asked only whether auto-play is on, told
nobody and started the next item, also for somebody who had paused, or whose sleep timer ended with this item. When a stream did not
resolve any more on a retry it did not even get there: it wrote a line in the log and waited for a failure that never comes, because nothing
played. Now:

- a retry that starts nothing goes down the ladder at once: the disk, home, the sound, each as before;
- when nothing is left, recovery only says so (`PlaybackQueue.nothingIsLeftOfTheStream`). The rest is rules 4 and 5, and with them the
  sleep timer, a pause, the kids' rule and staying with music or with talk;
- the message gives the reason that the stream itself had, not that of the last way tried. A video that gives no stream while nobody is
  signed in still says "🔑 Sign in";
- **with no network it waits.** After the disk nothing else is tried and nothing is given up: the place is held, with its line in the progress
  strip, and the same item goes on when the network is back;
- **while YouTube asks to wait** (`Politeness.asksToWait`: too many requests, or a check for bots) the queue asks for one more item, because
  a signed-in account may still be served. When that gives nothing either, only what needs no asking is played: a download, a copy at home,
  a podcast, a video that was looked up already. Nothing is removed from the queue.

**7. A sound with no decoder and no picture beside it is nothing.** Media3 lets such an item run in silence to its end. `SoundDecoderWatch` now
reports it as one that cannot be decoded, so it is told ("❌ Couldn't play … this phone can't play this sound") and the next item plays.

**8. The queue follows the player before it judges.** With the gapless queue the player crosses to the next item by itself, and can say in
the same moment that this device cannot play it. The queue was still on the item before, so it told of the failure and did nothing. It now
hears the player in one place and in the player's order (`PlaybackQueue.follow`), and adopts a crossover before anything else about that item.
The same holds for a stream that fails there: `StreamRecovery` waits, one second at most, until the queue has started the item that the player
is on already, instead of dropping the failure as one of an item that is over. And only the first play after a crossover may adopt what the
player holds. The next one is a rescue: a decoder that fails at the crossover fails at 0 ms, and adopting would have kept the dead player.

**9. What is given up on does not run on in silence.** A track with no decoder is no error to the player. It ran on to a real end, and that end
started the next item after a sleep timer that had fired already, played the last item over and over with repeat one, and counted it as
played. It is now stopped as soon as nothing is left of it, before the next item is looked for. ▶️ tries it again and is always answered.
The start of the next item is a ▶️ too, and the player's controller still has the stopped item's tracks then. So a new item is never judged at that
moment, only once its own tracks are there: else one bad file would have the good ones after it passed over.

**The 🎧 Listen button of such a message is gone**: its sound plays by itself. One button is left, the way out.

Rejected: passing over every YouTube item while YouTube asks to wait, which would stop a queue that a signed-in account still plays; giving a
stream up while there is no network, which loses its picture, or the item, to an outage; a second path beside the taller copy's; a message for each lower picture; trying every rung of a ladder, which can be ten restarts
in silence; remembering for good which codecs failed, because one broken file would take the picture from the others.

## Consequences

- `CouldNotPlay` and `PictureLeftOut` say whether there is a sound *that a decoder here takes*. A sound without one is nothing to go on with,
  unless the item has its sound at an address of its own.
- A sound with no decoder beside a picture is only told, as in ADR 258. The file's own tracks decide that, not what the queue thinks it is: a
  film that plays as sound alone, and has no decoder for it, is still only told.
- An item that is tapped and does not resolve at its very first start is told, and the queue stays there, as before.
- When the queue stops because YouTube asks to wait, it does not start again by itself when the wait is over.
- While a TV or speaker plays, nothing of this applies: it decodes for itself.
- An item that was stopped because nothing of it is left stays paused when a TV is connected or a copy arrives, until ▶️. The "play it on the
  TV" button of its message starts it there. A player that stopped with an error is left as it was.
- The log says each step with `dewidebug`: `a decoder here failed on … going on with …`, `the copy at home will not play; going on from its
  stream`, `this device cannot show its picture, so its sound plays`, `will not play here in any way at all`, `would not play -> the queue
  goes on` or why it stops, `is stopped at … nothing of it is left to play`, `is not asked for: YouTube asks to wait`, and `not telling the user that …`.

Tests: `APictureThatFailsNeverStopsTheQueueTest`, `WhatFailsRightAfterACrossoverTest`, `WhatIsGivenUpOnDoesNotRunOnInSilenceTest`, `GaplessQueueTest`,
`AStreamThatIsGoneNeverStopsTheQueueTest`, `ATallerCopyAtHomeIsTheLastWayLeftTest`, `AutoAdvancerTest`, `StreamRecoveryTest`,
`PictureRuleTest`, `PictureDecoderWatchTest`, `SoundDecoderWatchTest`, `AStreamThatLostItsConnectionSaysSoTest`, `PolitenessTest`, `ADuplicateProblemIsToldOnceTest`, `AnUnplayableVideoSaysWhyTest`; on the emulator
`APictureNoDecoderTakesGoesOnAsSoundTest` and `AnUnplayableVideoSaysWhyWordsTest`.
