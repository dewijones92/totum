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

You listen to an item on a TV and then press Watch. The film came as its original, without captions, and the button said that they were on. Two
things went wrong:

- **The TV was told too late.** An item is loaded the moment it is set, and the player is told the language of the captions just after that. While
  you listen, the text track of the player is switched off, because there is nothing to show words on. The part that sends to a TV read that as
  "no captions". So the film was sent without them.
- **The button repeated the choice**, and not what the TV was given.

[ADR 351](0351-a-new-choice-is-heard-on-the-tv-at-once.md) compares what was given with what is wanted, so it sends the film once more. Seen in
CI with the real service and a stand-in TV, for a film that was listened to on the phone and then watched on a TV: with ADR 351 it went first
without words, and 0.7 s later again with them. In the version before it, it went once and the words never came.

## Decision

- **An item carries the captions that were switched on when it was made**, with the moment it was made. The player that sends to a TV knows what
  was chosen since, and when. The newer of the two counts. So no order of events loses the choice, and an item made ready before you changed your
  mind does not bring the old one back.
- **Listening is not "off".** The sound goes without captions, and the choice stays.
- **The comparison of ADR 351 stays as the net** below this. There is no second one.
- **What was sent has the captions in it** (`Sending.captions`): which language, whether they lie beside the film or in its pieces, and whether the
  device fetched them. When they did not go, `Extra.CAPTIONS` has the reason. It is written in the place that hands them over, and nowhere else.
- **The button is lit only when the captions that you chose were given to the TV**, or when the TV has them all and is told while it plays which to
  show (`Sending.hasAllCaptions`: a Chromecast, the PC page). Nobody has to say that they were left out: the button asks what was given, not what
  is missing (`Sending.unavailable`), so a way that forgets to say it leaves the button dark. Until the item is made ready it says nothing. While
  other captions are on their way, it says that. An older Totum on the other side reads the new reason as unknown.
- **A song, or an item you listen to, never leaves its original because captions are on.**
- **AirPlay gets the film in pieces while captions are on.** It is told one address and nothing beside it, so an original had no captions there and
  nobody said so. Not every TV reads captions from the list. So the line about the captions says that until the TV has asked for their words, and
  names DLNA when the same TV has that too. No receiver has a rule of its own.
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

- The receiver matrix has a film with captions, whose words come and go every four seconds, and looks for them on the screen: at the start, at a
  kept place, after a seek, and when it follows its own sound. They were there on CastBay over DLNA (in the pieces, for it says that it reads no
  files), on Kodi for Android and on Ubuntu's Kodi (the original, with a file beside it).
- CastBay over AirPlay does not show them. It never asks for the captions in the list, and over DLNA it shows those of the same list. The matrix
  has it as a known gap. The button is lit there, because they were sent, and a report says that they were not fetched.
- With captions on, a film goes to AirPlay as pieces that the phone makes, and not as its original file. The picture is copied as it is. **The sound
  is made anew**, as in all pieces: AAC in stereo at 160 kbit/s, so surround sound is lost while captions are on. It was already so for a
  device that says over DLNA that it reads no subtitle files. The captions were asked for, and switching them off gives the original back. Over
  AirPlay the line about the captions says that the sound goes as stereo. The way out is
  [a todo](../todos/the-sound-in-pieces-is-always-made-anew.md).
- The original sound is not offered while the captions hold a film in pieces, because the original would not come.
- Captions of a YouTube film can come as TTML, which is given to no TV. The button then says that they are not sent, and
  [a todo](../todos/captions-in-ttml-do-not-reach-a-tv.md) has the rest.
- A live stream that is passed on is not sent again, so when you switch its captions off they stay on the TV while the button says off.
- Not seen: any real TV. A device that says that it reads subtitle files and does not show them is not found out: the button is lit.
- The TV app still [shows no captions](../todos/the-tv-app-shows-no-captions.md), and the button says so.
