---
title: Nothing is refused while a way is left
kind: adr
status: accepted
updated: 2026-12-28
---

# 323. Nothing is refused while a way is left

- Status: Accepted (28 Dec 2026; Dewi asked that anything plays on any device, the choices are Claude's while Dewi is away). No real TV has been tried.
- Date: 2026-12-28
- Extends: [ADR 304](0304-a-tv-that-plays-files-is-given-the-original.md) (the original first),
  [ADR 303](0303-one-card-says-what-is-happening-while-something-is-sent.md) (the card says what and why),
  [ADR 299](0299-every-casting-change-is-played-to-real-receivers.md) (the matrix),
  [ADR 200](0200-software-ffmpeg-audio-decoder-for-dolby-and-dts.md) (the bundled sound decoder)

## Context

Which way a film went to a TV was decided in several places. DLNA and AirPlay had one second try, a Chromecast stepped down through codecs, a
PC page did neither, and each had its own idea of what a refusal is. So there were films with a way left that were called failed. Three more
things ended in silence or in nothing:

- **DTS and TrueHD.** Many TVs take such a film, show it and play no sound. And when the phone had to convert the sound it could not, because
  Android has no decoder for them.
- **A live stream** went to a DLNA or AirPlay device as an address that only the phone itself can reach.
- **A sound at 96 kHz or in 24 bits** made the converter fail.

## Decision

**One ladder, and one place that decides.** `SendingLadder.rungsFor` puts the ways in order from plain facts, and `SendingWalk` walks them, for
every device, on the phone and on the Pi:

| | The way | When |
|---|---|---|
| 1 | the original | there is one file and the device may take it |
| 2 | the same picture in pieces of ours, the sound as AAC | always, where the picture can be cut |
| 3 | another version the source has | the source offers several |
| 4 | converting only the part that needs it | the sound now; the picture in the next pull request |
| 5 | the sound alone | a film whose every picture was refused, and the card says so |
| 6 | the original once more, and the TV plays what it can of it | only a Totum TV that says what it can play, for a film |
| 7 | a plain message with the reason | nothing is left |

What is not possible is left out, and what a device's list does not name goes last instead of away, because lists are often wrong.

**What a device takes decides, not the format of our pieces.** A Chromecast and a PC page read DASH and take no file, so they get pieces only
(`CastControl.takesNone`). A Totum TV reads DASH too and does take files.

**A Totum TV walks the same ladder** when it says what it can play
([ADR 324](0324-totum-tv-decodes-for-itself-and-says-what-it-can-and-cannot-play.md)).
Its own list answers whether it hears a sound: yes and the film goes as it is, no and the sound is converted at once, whatever sound it is.
What it refused counts until that list changes, so an update of the TV app gets every way again. An older one that says nothing is sent our
pieces and does not walk, so nothing is ever remembered against it.

**"Play what you can" is the last way** (`Rung.WHAT_PLAYS`, `CastLoad.playWhatYouCan`). It is tried only when every way
that gives both the picture and the sound was refused, and the sound alone too. The TV then plays the picture without its sound, or the other way round, and the card
says which half is missing. Never before, because the TV would take half of a film that could have come whole.

**Totum TV that may not open on the screen** refused nothing. That ends the walk with its own words, and no other way is tried.

**A refusal moves one rung, once.** Every device reports a refusal through the same seam (`CastLoad.ifRefused`; for a Chromecast and a PC page
`CastStepDownWatch`). Each rung is tried once for an item, so it always ends. The place, the pause and a jump made meanwhile are kept, and the
item is never marked as played. Only what has not played yet can be refused, and it has played once its place moved on: a page or a TV can
call itself ready while it still opens the film.

**Trouble on the way is no refusal.** A device that is gone, a network that breaks, an address it did not fetch and a source that does not
answer end the walk with that reason. Before each step the source is asked for one byte. A file that is gone says so in its own words
([ADR 303](0303-one-card-says-what-is-happening-while-something-is-sent.md) has what the phone does then), and nothing is held against the device.

**An address that ran out is asked for anew, once.** A signed address answers 403 or 410 after some hours, for example after a long pause. The
source is fine then. When a device stops with an error, on the way or at the start, and the source answers like that, the phone and the Pi
throw away the address they hold, look up a new one and go on from the same place. Nobody is told. If the new one is turned away too within
ten minutes, it is a failure with that reason. Something that is paused waits until Play.

**DTS and TrueHD are converted first, unless the device lists them.** A silent film counts as one that does not play. The picture stays as it
is. The card says that the surround sound is lost and offers **🔊 Send the original sound**. AC-3 and E-AC-3 go as they are, and the card
offers **🔇 No sound? Convert it**. Either choice is one per device and stays. It is a rule about sounds; no app has one of its own. Kodi decodes
everything itself, so it counts as hearing everything.

**What is only assumed keeps nothing back.** A DLNA TV does not say what its pictures may be, so Totum assumed H.264 up to 1080p for it and cut
no other film. With a way left after a refusal, HEVC is cut too, in any size. An HEVC film with DTS, a common one, would otherwise have gone
as the original and been silent.

**What worked and what was refused is remembered** for one device and one kind of file (`SendingMemory`), and only changes the order. The phone
keeps it in its settings and the Pi in `refused.json` in its data folder, because the Pi restarts with every update. It is forgotten after 14
days, and as soon as the device lists something else. The codecs a Chromecast refused have the same end; they were kept for ever.

**Dolby, DTS and TrueHD are decoded by the bundled FFmpeg when a cast is converted**, the same choice the player makes. A rate that is no common
one becomes 48 kHz, and 8, 24 and 32 bits and float become 16.

**A live stream of ours goes as HLS where DASH is not read**, over the same pieces, H.264 and AAC, with a list that slides with the clock. The list
ends one piece before the one the clock says, because a source can be a little behind and no device says what it does with a piece that is not
there yet. A few seconds later is better than stopping.

## What changes for what plays today

- **A film with DTS or TrueHD** goes with converted stereo first instead of as the original. That is the one deliberate change. The table test
  holds every other pair to what `main` did: what went as the original still does.
- A film whose picture cannot be cut for that device (an AVI) keeps going as the original with its DTS, because converting would lose the
  picture. The card offers the converted sound.
- A film that came as sound alone, because its picture could not be cut or the list did not name it, is now also offered as the original.
- A source that breaks off now ends with that reason. It used to be tried the other way, which could not work either.
- The refused codecs that an older version saved carry no time and are forgotten once.

## Alternatives

- **Convert whatever is not known to work.** Safe, but it costs the surround sound, the quality and the battery for the many devices that play
  the original.
- **A list of apps and models.** It would be right for those on it and wrong for the rest, and it ages. Decision 162 already says no.
- **Ask the person after a failure.** They are on the sofa and want the film. The only question left is one no program can answer: whether a
  sound is heard.

## Limits

- **A device that reads no HLS** has only the original left, because our pieces are HLS or DASH. What is converted is not yet offered as one file.
- **No picture is converted yet.** What a device cannot show at all comes as sound alone. The Pi never will: it says so and offers the phone.
- **Always stereo.** Only a Totum TV says how many channels it takes, and the converter does not ask yet.
- **A choice about the sound can only be made on the phone**, for a device the phone plays to by itself.
- **From outside the home, over the public address,** an item goes one way only.
- **A TV that calls a broken stream a normal stop** is not asked for its source: the item waits at its place, and Play asks for a new address.
- A Chromecast's codes for "I cannot play this" are taken from Google's list and were not seen on a device.
- **A Totum TV that says a picture is too slow** plays it on. Converting it then waits for the picture converter.
- Films with copy protection are out of scope.

## What was run and seen (28 December 2026)

On GitHub, before the pull request:

- **Five pretend receivers, each with its own taste,** were given 17 made-up files each, 85 pairs in all. 33 ended in the film and
  17 in the song. 24 films came as their sound alone: 13 on a device with no screen, and 11 that wait for the picture converter. The other 11
  ended in a plain no, all on the old TV that reads no pieces. The first round had three wrong and found two bugs: a repackaged film lost its
  picture over HLS, and HEVC was held back from a device that had said nothing about it.
- **On an emulator** DTS, TrueHD, AC-3, E-AC-3, a 24-bit and a 96 kHz sound came out as AAC, as long as they went in and not silent. The last
  two also kept their pitch.
- **Fourteen deliberate faults** each turned their test red, among them a ladder without its last ways, a live list that does not stay behind or
  does not slide, and float sound read as noise.
- **A look at a film took most of a second, and sometimes more than the three it is given.** `FrameClock` asked whether a number lies in a
  descending range, and Kotlin answers that by counting. A look that runs out does not know the codec or the sound, so the ladder would have
  started from too little. `main` had this too. Now it is one comparison, and `FrameClockTest` holds it.
- **A look at the requests in flight could fail** when the only one ended just then. One test met it, once. `main` had this too, and there the
  move to another codec would have been lost. The same look was mended in two more places where another thread can empty what is copied:
  the sounds offered to downloads, and saving the decks when the Pi stops.

Totum TV joined the ladder after these runs. Unit tests hold it, one of them over the real link to the real receiver with a pretended player.

No real TV has seen it yet.
