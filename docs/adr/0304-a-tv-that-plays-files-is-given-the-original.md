---
title: A TV that plays files is given the original
kind: adr
status: accepted
updated: 2026-12-26
---

# 304. A TV that plays files is given the original

- Status: Accepted (26 Dec 2026; the choices are Claude's while Dewi is away). Tried on the receiver matrix. No real TV has been tried.
- Date: 2026-12-26
- Extends: [ADR 201](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) (nearby devices),
  [ADR 156](0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md) (the Pi casts with the phone's code),
  [ADR 299](0299-every-casting-change-is-played-to-real-receivers.md) (the matrix)

## Context

Totum sent every DLNA, AirPlay and Kodi device an HLS list of fMP4 pieces that it cut itself, also when the item was one ordinary file on
the phone. Two things came of that on the matrix:

- **An HEVC film was not sent as a picture at all.** The list is cut for the TVs that were measured, and a device nobody measured counts as
  one that shows no HEVC. A phone's camera makes HEVC, so its videos came as sound.
- **Kodi 21.3 for Android lost the list at every jump**, and played no song, because its song player tries a jump before it plays.

The same file by its own address, with byte ranges, played on all of them, jumps and pauses included, and started sooner.

## Decision

**Where there is one file, the device is given that file.** `CastStreamServer.originalFor` answers `Original.Given` with an address, the
type and the facts of the file, or `Original.None` with a typed reason (`NoOriginal`). The phone and the Pi ask it first and go on as before
when the answer is a reason. It holds for Kodi and for a DLNA or AirPlay device with a screen. A Chromecast keeps its DASH manifest.

**A device with no screen keeps what it had.** On a speaker or a soundbar nothing was broken, and Skip silences and the volume boost work
there because Totum works on the sound. So it is given no original (`CastControl.takesNone`, from `showsPictures`, for the phone and the
Pi alike), and nothing is fetched to find that out.

| What | Is sent |
|---|---|
| A film or a video in one file, HEVC too, also when it is in pieces inside (fMP4), with an index or without one | the original |
| A song, a podcast, only the sound of a video that has a file of its own for it | the original |
| Any of these on a device with no screen | the list with Totum's sound, as before |
| Picture and sound that come apart (YouTube) | the list, as before |
| A live stream, or a list of pieces | as before |
| Only the sound of a film | the list with sound alone, as before |
| Anything to a Totum TV | as before, from the phone, for now |
| Something still being downloaded | as before: it plays from where it comes from. The half file has a name of its own (`.part`) and is never given out |

**The device says what it takes.** `CastControl.takes(FileKind)`: a DLNA device by its own list (`GetProtocolInfo`), under the name it uses
itself, so an `audio/x-wav` is not turned away for being called `audio/wav`. A device that gives no list is offered the file. AirPlay carries
MP4 and QuickTime with H.264 or HEVC, and the usual sound files. No app has a rule of its own.

**By the book, and no more.** `res` says length and size to the millisecond and byte, and the fourth field says `DLNA.ORG_OP=01`, because ranges
work, with the flags for streaming. `DLNA.ORG_PN` is left out: we do not check a file against a DLNA profile, and a wrong one is worse than
none. `getcontentFeatures.dlna.org` and `transferMode.dlna.org` are answered.

**The device never learns where the file is.** The address is ours, with a random token, for one item on one device. It goes when the device
is let go, and 30 s after the next item was loaded, so the last requests for the old one do not look like a fault. The phone or the Pi reads
the disk or asks the source for that range only, never the whole file first. An address with a key or a token in it reaches no device, and no
redirect does.

**What counts as an answer.** Whole, a part, open-ended, the last so many bytes; past the end is a 416 with the length. A source that goes away
halfway ends the answer short, and the next request asks it again.

**A refused original is tried the other way once.** `OriginalFirst` stands before every such control. When the device ends the original with an
error before it has moved from its place, it is given what it gets today, from the same place, with the pause and the jump that were made
meanwhile. A device that can start paused is told so with that load, from what was asked for last. That second try is not a second refusal for [ADR 201](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md)'s count.
The kind of file (type and codec) is remembered until the device is let go, so the next one does not pay for it again. When the source broke,
nothing is held against the device. A film that has played and then fails is told as before.

**The volume boost and Skip silences do not reach a TV that plays the original**, because the file is not touched. The choice is the
picture or the song over the setting. On a speaker they work as before. The card of [ADR 303](0303-one-card-says-what-is-happening-while-something-is-sent.md)
says so under "What does not work this way", with the original as the reason, and only for what is switched on. For a film only the boost is
named, because the silences of a film were never cut. When the original is refused the lines go, for the old way has both again, and the
refused original stands under "Tried before".

## Limits

- **On the Pi an address that redirects has no original**, mostly `http` to `https`. The Pi reads the web without following a redirect to
  another scheme, and that rule is not changed here. Such an item goes as before.
- **A source that ignores ranges has no original**, and neither has one that does not say its length. The device could not jump in it. The
  phone reads through its own cache, which answers in parts whatever the source does. So it goes by the source's own `Content-Range`, and when
  the first bytes come from the cache it asks the source for one byte.
- **A refusal over DLNA is only sure after 20 s** when the device says nothing about an error, as before.
- An original at more than the network carries is sent all the same: nothing here lowers the picture.
- What a real TV's list says and what it plays are two things. The other way is for that.
- **A film in pieces with no index starts slowly on Kodi for Android.** Kodi reads the head of every piece first, with one request each. For 10
  minutes in 300 pieces that took about 20 s on the emulator of GitHub (21 s and just under 20 s in two runs); Ubuntu's Kodi took less than
  one. Then it plays, and a kept place, a jump and a pause are right. It grows with the film: two hours would be about 4 minutes, which is
  worked out and not measured. The old way plays nothing of such a film there. A real Fire Stick, and a far jump over a slow line, are not
  tried.
- **A film whose pieces of sound and picture do not line up falls back a little on Kodi**, at a kept place and at a jump: about 5 s on Ubuntu's
  Kodi and 3 s on Kodi for Android. The old way is exact on Ubuntu's Kodi, so there it is a small step back, and loses its place on Kodi for
  Android. CastBay is exact both ways. The bench made that file; ordinary ones do not do it.

## Consequences

- A phone video in HEVC is a picture on every receiver of the matrix, and songs play on Kodi for Android.
- Less work on the phone and the Pi: a file is copied, not cut.
- **A film in pieces in one file** was the sound alone when it had no index, and lost its place at every jump on Kodi for Android when it had
  one. Given as it is, both kinds play in every step on all four receivers, and a film of 10 minutes keeps its place at 5:00 and 8:00.
- YouTube still goes as a list of fMP4 pieces. TS pieces are the next step.
