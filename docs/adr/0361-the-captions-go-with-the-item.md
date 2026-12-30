---
title: The captions go with the item, and the button says what was sent
kind: adr
status: accepted
updated: 2026-12-30
---

# 361. The captions go with the item, and the button says what was sent

- Status: Accepted
- Date: 2026-12-30 (Dewi reported it; the choices are Claude's)

## Context

Dewi had listened to an item on a TV and then pressed Watch. The film came as its original, without captions, and the button said that they
were on. Two things went wrong:

- **The TV was told too late.** An item is loaded the moment it is set, and the player is told the language of the captions just after that. While
  you listen, the text track of the player is switched off, because there is nothing to show words on. The part that sends to a TV read that as
  "no captions". So the film was sent without them.
- **The button repeated the choice**, and not what the TV was given.

[ADR 351](0351-a-new-choice-is-heard-on-the-tv-at-once.md) compares what was given with what is wanted, so it would send the film once more. In CI, with the real service and a
stand-in TV, it did: the film went first without words and then a second time with them. In the version before ADR 351 it went once, and the
words never came. Whether it went wrong hung on which of the two came first: a TV that takes the original got them in some orders and not in others.

## Decision

- **An item carries the captions that were switched on when it was made**, with the moment it was made. The player that sends to a TV knows what
  was chosen since, and when. The newer of the two counts. So no order of events loses the choice, and an item made ready before you changed your
  mind does not bring the old one back.
- **Listening is not "off".** The sound goes without captions, and the choice stays.
- **The comparison of ADR 351 stays as the net** below this. There is no second one.
- **What was sent has the captions in it** (`Sending.captions`): which language, whether they lie beside the film or in its pieces, and whether the
  device fetched them. When they did not go, `Extra.CAPTIONS` has the reason. It is written in the place that hands them over, and nowhere else.
- **The button is lit only when they were sent.** Otherwise it says why not, like the other controls (`Sending.unavailable`). An older Totum
  on the other side reads the new reason as unknown.
- **A song, or an item you listen to, never leaves its original because captions are on.**
- **AirPlay gets the film in pieces while captions are on.** It is told one address and nothing beside it, so an original had no captions there and
  nobody said so.
- **A stream that is only passed on carries the choice** where its list has a place for our captions, and is sent again for another language. Where it
  has none (a list of pieces only, or one with captions of its own), the button says that they are not sent. A live stream is not sent again for
  captions, because it would lose its place.
- **A line about the state of a cast is logged only when more than the volume or the place has changed.** It came every five seconds and
  pushed out the line that says how the item was sent.

## Not chosen

- **Telling the player the language before the item.** That cures one order of events. The next item of a queue, another TV and a restart each have
  their own.
- **Saying "sent" when the TV fetched them.** Some TVs fetch the file late or keep it. The button says what was given, and a report also
  says whether it was fetched.

## Consequences

- SCREENS-MEASURED
- With captions on, a film goes to AirPlay as pieces that the phone makes, and not as its original file.
- Not seen: any real TV. A device that says that it reads subtitle files and does not show them is not found out: the button is lit.
- The TV app still [shows no captions](../todos/the-tv-app-shows-no-captions.md), and the button says so.
