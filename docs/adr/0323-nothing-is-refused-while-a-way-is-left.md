---
title: Nothing is refused while a way is left
in_short: What decides in which form a film or a song is sent to a device, and what is tried next when it is refused
kind: adr
status: accepted
updated: 2026-12-29
---

# 323. Nothing is refused while a way is left

- Status: Accepted (28 Dec 2026; Dewi asked that anything plays on any device, the choices are Claude's). No real TV has been tried.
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
| 4 | the picture converted to plain H.264, in pieces of ours | on a phone, for one file with a known length |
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

**A picture is converted on the phone when nothing else is left** (`Rung.CONVERTED`, `ConvertedPicture`). It becomes H.264 in 8 bits
without HDR, made while it is watched, in pieces of four seconds. The pieces, the lists and the sound beside it are those of every other cast.

- *How tall.* Never taller than the film, 1080p or what the device says of H.264, and what a measured link carries. Then 720p, then 480p. The
  frame rate stays; above 30 a second a 1080p picture is thinned out. The bit rate is twice the usual one, because a phone's encoder works in one pass.
- *HDR.* The decoder is asked for plain light. Where it leaves the picture as PQ or HLG, Totum maps it itself.
- *Where a piece begins.* A piece needs a key frame at its beginning, and asking an encoder for one is only a wish. So the encoder may empty first
  (it is waited for at most half a second, and once only for an encoder that always keeps pictures back), and when the picture it was asked for
  is no key frame it is asked again at once. Such a piece begins a few pictures late. The piece before is that much longer, the list goes on
  saying four seconds, and every picture carries its own time, so a film that plays through shows nothing of it. A jump to just there begins at
  the key frame. After such a jump over HLS, Media3's player counts from what the list says, so its place can be behind by as much as the piece
  was late. Picture and sound move together, because they share one offset (read in Media3's source, not measured). Seen with a
  piece that was a whole second late, over HLS and DASH; no TV was tried. The log says how often it happened and how long was waited.
- *Jumps and pauses.* A jump starts the converter at that piece. It stays three pieces ahead and then waits. When nobody has asked for half a
  minute it ends and gives its decoder and encoder back, because a phone has few. The next piece that is missing begins it again. That is no
  jump. The first piece of a run does not count as slow, because the source and the codecs open for it.
- *A picture that stands still* is sent again each second, and the converter waits there too. So a concert with one still picture is not made and
  kept all at once. A jump to where the picture had stopped, or to a hole in the middle, shows the picture that is up there. It is black
  only where nothing was before.
- *Several films.* A queue on a Chromecast opens the film that plays and the next one. Their first pieces are tried one after the other. What was
  slow while another film's converter was open is not remembered, is not told as falling behind and never refuses 480p. The next film can
  come out one height lower than it could, for that one time, because the film that plays is still being made.
- *A size the encoder refuses* is followed by the next smaller one. That is not remembered either: an encoder also refuses while others hold what
  it needs. When it takes no size at all, the card does not call the phone slow.
- *The end.* Sound often lasts a little longer than the picture. A rest of less than half a second is no piece of its own, because no picture
  need be in it, and the last piece is that much longer. Whoever waits for a piece that turns out not to exist hears so at once.
- *A film that was refused and is started afresh* goes as it is again. Only what is sent once more is converted.
- *A slow or hot phone.* The first piece is made before the device hears of the film. Slower than 1.2 times real time means one height lower. So do,
  while it plays, three slow pieces in a row or a phone that Android calls severely hot, from the same place. Below 480p the sound goes alone, and
  the card says that the phone is too slow. It never just stops. Where three quarters of the time or more went into reading the film, the source
  was slow and not the phone. A smaller picture would read just as much, so nothing is stepped down then. The three quarters are Claude's choice.
- *A decoder that breaks down.* One that says it takes the film comes before one that does not say so. When it breaks before the first picture,
  the next one is tried.
- *A film Android has no decoder for,* or on which all of Android's broke down, goes to the FFmpeg that is in the app for playing. It reads MPEG-2
  (DVD, old recordings) and H.264, HEVC, VP9 and AV1, also in 10 bits. It works on the processor alone, so it never goes first, and the
  log says why it was taken. A phone that is too slow for it gets fewer lines, like any other.
- *An MPEG-2 picture taken in two halves* (interlaced) loses every other line, so that nothing has the edge of a comb.
- *Times the file does not have.* An MPEG-2 file writes down the time of only some pictures (our test film: 19 of 150). Media3 counts on from those in
  the order the pictures are stored, not shown, and so puts some up to 0.12 s too late. `PictureOrder` believes only what the file wrote, and
  every other picture comes a step after the one shown before it. A counted time is known by being exactly a step after the one stored before.
  A film DVD of a country with 60 Hz holds 24 pictures a second, and every other one says that it stays up half a step longer; that is read too, also
  where a recording changes between the two. A written time is always believed: where the count was too early the film
  jumps to it, and where it was too late the next steps are a fifth shorter until it is right again, never out of order.
- *An old film has to end.* Media3 1.11.1 hands out the last picture of an MPEG-2 film (`.mpg`, or `.ts` from a TV broadcast) again each time its reader
  is asked at the end, so a converter never saw one. `StaysAtItsEnd` in `:lib:extractors` reads the end once, and can go with Media3 1.12, which has it
  mended ([before a Media3 bump](../how-to/media3-bump.md)). Whatever a source does, the converter also stops where the sound ends.
- *The Dolby sound of a DVD.* A DVD puts four bytes of its own before each piece of it. Media3 1.11.1 leaves them in the sound, and takes every language
  and the subtitles for one sound, so that many frames arrive damaged, on the phone too. `DvdDolby` in `:lib:extractors` takes them away, only where a
  frame begins at the place they name, and gives the first Dolby track alone. A recording that has no such bytes stays as it is.
- *Nothing stands still in silence.* When neither the reader, the decoder nor the encoder moves for ten seconds, that counts as a decoder that broke
  down, and the log says how far each had come.
- *The Pi never does it.* It has no such converter, and says so.

What comes in several versions (YouTube), a live stream and a film whose length nobody knows are not converted.

**A film without sound goes with silence beside its picture** when it goes in pieces, because the lists need a sound. A song without sound stays a failure.

**A photo goes to the nearby device that is connected**, as the file where the device says it takes photos, and otherwise as a film that stands still. What
was playing there comes back at its place and paused when the photo is put away.

**Subtitles go beside a film that a DLNA TV gets as it is**, as SubRip, for a TV that says it reads them. With subtitles switched on, for a TV
that does not say so, the pieces go first, because they carry the subtitles in themselves.

**"Play what you can" is the last way** (`Rung.WHAT_PLAYS`, `CastLoad.playWhatYouCan`). It is tried only when every way
that gives both the picture and the sound was refused, and the sound alone too. The TV then plays the picture without its
sound, or the other way round, and the card says which half is missing. Never before, because the TV would take half of a film that could have come whole.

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

**H.264 in ten bits is converted first** by a phone, for the same reason: hardly any TV decodes it, and many show black without a word, so no refusal
would ever come. The card says so. It goes as it is to a Totum TV that lists ten bits in so many words, to a device where a person chose the original,
and from a phone that is too slow to convert it. HEVC in ten bits stays as it is, because TVs that take HEVC mostly take that too.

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

- **A film with DTS or TrueHD** goes with converted stereo first instead of as the original.
- **An H.264 film in ten bits** goes converted from a phone. These two are the deliberate changes. The table test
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
- **The Pi converts no picture.** It says so and offers the phone.
- **VC-1 and WMV pictures are not converted.** Neither Android nor the FFmpeg in the app has a decoder for them, and another build of it would be a
  new binary to keep. In an MKV the sound can still go alone. A `.wmv` file the phone cannot even open, because Media3 has no reader for it, so
  only the original is left.
- **A `.mpg` of a Video CD (an MPEG-1 file) cannot be opened** on the phone: Media3 reads only the later kind. It has the original or nothing.
- **H.264 in ten bits is known by the profile High 10** in an MP4 or an MKV. In an AVI or a TS nobody looks, and 4:2:2 and 4:4:4 are not counted. The
  original can be chosen only for a film whose sound the card offers a choice for.
- **The place of an old film's pictures was only seen on made-up clips.** A written time that lies exactly a step after the picture stored before it
  cannot be told from a counted one, so then the next written time puts the film right. A film of 60 whole pictures a second that repeats whole
  pictures is not read as such.
- **Only MPEG-2 says that it was taken in two halves.** H.264 from a TV broadcast can be too; Totum does not look, so it keeps its combs.
- **No photo goes to a Chromecast from the phone.** Google's player cannot put another item in the place of the one that plays and bring it back safely.
- **No real phone has converted a film for a real TV yet.** The mapping of HDR in 10 bits depends on the phone's own decoder and graphics.
- **Always stereo.** Only a Totum TV says how many channels it takes, and the converter does not ask yet.
- **A choice about the sound can only be made on the phone**, for a device the phone plays to by itself.
- **From outside the home, over the public address,** an item goes one way only.
- **A TV that calls a broken stream a normal stop** is not asked for its source: the item waits at its place, and Play asks for a new address.
- A Chromecast's codes for "I cannot play this" are taken from Google's list and were not seen on a device.
- **A Totum TV that says a picture is too slow** plays it on. It is not converted for that.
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

**The picture converter, photos and silent films** (the same evening):

- **On a stand-in TV that shows only H.264, thirteen films sent the way a phone sends them** all came with a picture that moves and a sound that is
  heard, among them HEVC, VP9, MPEG-2, WMV and 10-bit H.264. FFmpeg stood in for the phone's codecs. A flash and its beep stayed within 0.12 s. A
  silent film came with silence, and a photo as a film.
- **On an emulator, with Android's own software codecs,** HEVC, an old AVI, a film shot upright, a jump and a photo came out in the right colours,
  size and place. A grey of 100 nits in HDR10 came out as bright as it should, mapped by Totum.
- **It found a bug:** an HEVC decoder said yes to a 10-bit film and then broke down. That is why the next decoder is tried. The emulator has none
  that can do it, so HEVC in 10 bits was not converted anywhere yet; the HDR film there is VP9.
- An emulator says nothing about the speed of a phone.

**Old films and ten bits** (29 December 2026):

- **An MPEG-2 film, one taken in two halves and an H.264 film in ten bits** came out on an emulator in the right colours, size and place, and the
  second without combs. The first tries never ended, because of the last picture that Media3 hands out again and again.
- **The FFmpeg in the app was not slower than Android's own software.** For ten seconds of 720p made into 480p, encoding included, on that emulator:
  H.264 7.2 s against 8.6 s, HEVC 7.4 s against 11.5 s, and MPEG-2 7.2 s, for which Android had nothing. A phone will differ.
- Each part was also broken on purpose, and its test turned red: no such decoder, the two halves left in, the times taken as they are, an end that
  is read again and again, and ten bits sent as they are.
- HEVC in ten bits was not converted there.
- **Reading it all again before the pull request found more weak places,** most of them beside or after the film: the hour of sound over
  one picture, the jump into it, codecs held by a paused film, two films tried at once, and an encoder that refuses. Each of these has a test that
  turns red without its cure. One more has none: the time the converter waits no longer counts as a decoder that stands still.

Totum TV joined the ladder after these runs. Unit tests hold it, one of them over the real link to the real receiver with a pretended player.

No real TV has seen it yet.
