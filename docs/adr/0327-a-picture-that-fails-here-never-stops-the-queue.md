---
title: A picture that fails here never stops the queue
kind: adr
status: accepted
updated: 2026-12-28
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

**The 🎧 Listen button of such a message is gone**: its sound plays by itself. One button is left, the way out.

Rejected: a second path beside the taller copy's; a message for each lower picture; trying every rung of a ladder, which can be ten restarts
in silence; remembering for good which codecs failed, because one broken file would take the picture from the others.

## Consequences

- `CouldNotPlay` and `PictureLeftOut` say whether there is a sound *that a decoder here takes*. A sound without one is nothing to go on with,
  unless the item has its sound at an address of its own.
- A sound with no decoder beside a picture that plays is only told, as in ADR 258. An item that is sound alone and has no decoder for it
  still "plays" in silence to its end: that is not changed here.
- While a TV or speaker plays, nothing of this applies: it decodes for itself.
- The log says each step with `dewidebug`: `a decoder here failed on … going on with …`, `the copy at home will not play; going on from its
  stream`, `this device cannot show its picture, so its sound plays`, `will not play here in any way at all`, `would not play -> the queue
  goes on` or why it stops, and `not telling the user that …`.

Tests: `APictureThatFailsNeverStopsTheQueueTest`, `ATallerCopyAtHomeIsTheLastWayLeftTest`, `AutoAdvancerTest`, `StreamRecoveryTest`,
`PictureRuleTest`, `PictureDecoderWatchTest`, `ADuplicateProblemIsToldOnceTest`, `AnUnplayableVideoSaysWhyTest`; on the emulator
`APictureNoDecoderTakesGoesOnAsSoundTest` and `AnUnplayableVideoSaysWhyWordsTest`.
