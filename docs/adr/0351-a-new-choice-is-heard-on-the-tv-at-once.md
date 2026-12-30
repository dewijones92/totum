---
title: A new choice is heard on the TV at once
kind: adr
status: accepted
updated: 2026-12-29
---

# 351. A new choice is heard on the TV at once

- Status: Accepted
- Date: 2026-12-29 (Dewi reported it; the choices are Claude's)

## Context

Dewi pressed the volume boost while a TV played, and nothing was heard of it until the next item. On the phone the boost works on the sound
as it plays. A TV fetches pieces of sound that this phone has made, holds some of them, and the phone keeps the last ones it made and gives
those out again. So a TV went on with the old sound, and nothing on the screen said so. Only the PC page was told to fetch its sound again,
and it too could be given pieces made before. The players of the Pi did it right: a deck knows with which settings its sound was loaded.

## Decision

**What the pieces were made with is compared with what is wanted now. When they differ, the item is sent again from its place.**

- **One place decides, `HeardAtOnce`**, for DLNA, AirPlay, Totum TV, Google Cast and the PC page. `HeldThere` remembers for each item the
  settings its pieces were made with (`MadeWith`: the `SoundSettings` of the Pi's players, moved to `:core:sound`, and how
  silences are cut).
- **It compares, it does not count taps.** 0.7 s after the last change it looks once. Three quick taps are one sending, and a boost switched
  on and off again is none.
- **Skip silences counts too**, and how they are cut (Settings), where only the sound is sent. Beside a picture none are cut. The choice of
  now goes with the new sending: before, the item carried the one of the moment it was started. A song or a book keeps a choice of its own
  (`SilencesChosen` holds the choice together with the item it was made for).
- **A sound file on this phone is only sound.** Each file on the phone counted as one that may have a picture, so its silences stayed in on a
  TV, while those of the same episode from the web were cut. Now what is known of the item counts, or else what its bytes say. They are read
  in the one place that every way to a device goes through (`CastItem.lookedAt`).
- **Captions count too** where they are written into what is sent: into the pieces for DLNA and AirPlay, and beside an original. Another language,
  on or off is sent again with the same rule. A language the item does not have changes nothing. Google Cast and the PC page are told while they
  play, as before.
- **The place is the one in the item**, not the one on the clock of the TV. The two differ once silences were cut. A pause counts for the piece it
  was in: the sound is made some seconds ahead, and a pause still to come was counted already, on the phone and on the Pi.
- **Nothing made before is given out after.** The pieces made so far are dropped, and one that is being made at that moment is not given
  out either: whoever waits for it gets the new one.
- **The PC page is not sent the item again** for the boost: it fetches the sound anew while it plays on. For its silences it
  is, because every place on its clock moves.
- **Paused, it is sent when you press play.** Many devices cannot load without playing, and a paused TV should not make a sound. Sending it tells
  the device to play too, and that play is only a play: with the Wi-Fi gone it would be sent again for ever.
- **In the last 8 s nothing is sent**, not to the PC page either: a TV needs some seconds to begin again, and the page has its last pieces. The next
  item has the new sound. When somebody jumps back in the same item, there is time enough again, and it is sent after all.
- **What an item had there before says nothing about it now.** An item that is started afresh counts as not open yet (`Held.NotYet`) until it has
  its new address. Till then nothing is compared, and no place is worked out with the old times of it.
- **A choice made while the last one is on its way is compared once more** when the device has the new pieces, because silences and captions are
  settled when an item is opened. That is one more sending at most for each choice, and none when nothing differs.
- **An original file, a live stream and a stream that is passed on stay as they are** for a choice about the sound. Our work on the sound is not
  in them, so sending them again would change nothing, and a live stream would lose its place. For all three the button
  says so ([ADR 304](0304-a-tv-that-plays-files-is-given-the-original.md)), also for a next item that the TV was given before the boost was switched.
- **A device that refuses the new sending** gets the next way, from the same place, as after any refusal
  ([ADR 323](0323-nothing-is-refused-while-a-way-is-left.md)). A sending that fails for another reason waits at its place; the queue does not go on, and
  [nothing tries it once more](../todos/a-tv-that-lost-the-item-over-a-new-choice-is-not-tried-again.md).
- **The button that was pressed says how far it is**: `⏳ On its way to <TV>`, `⏸️ … when you press play`, `⏭️ … with the next`. "On its
  way" ends when the device has been given a new piece and plays; that the first one failed does not matter. An item that is over takes its note
  with it. When it has not after 45 s, the button says `⚠️ <TV> did not take this yet`.
  Each of these controls is lit only where its choice counts, or is on its way.
  While a TV plays, the page has the captions as an icon only. What there is to say about them stands in a line below the strip of the TV.
- **A control that changes nothing there says so.** `Sending.unavailable(feature)` answers from the facts of the sending, with the type that
  the players of the Pi use for it (`PlayerFeature`, `Unavailable`), so there is one list of reasons. The control can still be pressed: the
  choice is this phone's, and goes with the next item or device. It says it for the speed over DLNA and AirPlay, and above 2x on Google Cast; for
  Skip silences beside a picture, with an original, or where the home server makes the sound; for captions in the TV app; and for the boost
  with an original or a live stream.
- **Totum TV is not sent an item again for captions**, because it shows none.
- **The kinds of segments to skip** (Settings) count at once for what plays from this phone, here or on a TV, because the phone does the skipping. A
  kind that was taken away goes at once, without asking anyone; then the segments are looked up anew. Each item that starts after that is
  looked up once more, because it may have been got ready before the change.
- **The log** has the change with what is done about it, the sending with its reason, and how long it took until the new sound was there.

## Not chosen

- **Sending at every tap.** The service hears the settings at every start of an item too, so a podcast followed by a song would be sent twice.
- **Changing the pieces without a new sending on a TV.** A TV holds up to a minute of old sound and offers no way to drop it.
- **Sending at once when paused.** The TV would light up and play a moment.

## Consequences

- On a TV the sound stops for as long as the TV needs to begin again. On the PC page it does not stop.
- Pressing play after a change made while paused takes that long too.
- An item with a boost of its own that goes to a Google Cast device by the home server's address is loaded twice at its start, because its boost
  is known just after it was sent. Before, it played with the wrong boost.
- The app that plays decides how fast it is. Times of a real TV are not measured.
- Measured with a real receiver app, CastBay, beside Totum on one emulator in CI, with a made-up film that is very quiet. In all three runs it
  was at -86.5 dB before the boost and at -56.7 dB after it. Those 30 dB are the most that the boost ever adds (`LoudnessBoost.MAX_GAIN`), and
  only so quiet a film gets them: it is no promise for another film. The first louder look of the second run says -73.2 dB. That is no loudness
  that was ever heard: each look takes the middle of about a second, and in that one half of the second was from before the boost.
- When it is heard, in the last two of those runs: pressed at second 15 of the film, heard at second 17 and at second 20. Without this change
  it was pressed at 17 and heard at 29, and pressed at 16 and heard at 30, after the pieces that CastBay had already fetched. CI wants 8 dB
  more within 8 seconds of the film.
- How late it is without this change depends on how much CastBay has in hand. In a later run it had little: pressed at second 21, it was heard at
  second 28 without the change too. So being heard soon is no proof by itself, and CI also wants Totum's own log to say that it sent the film again.
- Those numbers are what Android writes down about all the sound it puts out, while only CastBay plays: not a measurement of a loudspeaker.
- An original with captions beside it is not seen here to be fetched anew, so there "on its way" ends when the device plays again.
- What the Pi plays gets other kinds of segments from the next item on, as before. The line in Settings says so.
- The sound alone of a film that a device refused has its silences left in, and Skip silences [does not say so
  there](../todos/skip-silences-does-not-say-that-it-leaves-a-films-sound-alone.md). A stream that can only be passed on as HLS has no chosen captions at
  all, and [the caption button does not say that either](../todos/captions-chosen-for-a-stream-that-is-passed-on-are-not-shown.md).
- Checked in the code, not on a device: Media3 1.11.1 keeps the speed of a Google Cast device between 0.5x and 2x (`RemoteCastPlayer`), while our
  button shows the chosen one; and the Pi skips no intro or outro that was set for a show.
- Left for later: [captions in the TV app](../todos/the-tv-app-shows-no-captions.md), [a real speed over
  AirPlay](../todos/airplay-always-plays-at-normal-speed.md), [the skips of a show on the Pi](../todos/the-pi-does-not-skip-the-intro-set-for-a-show.md) and
  [the sleep fade on the PC page](../todos/the-pc-page-does-not-fade-with-the-sleep-timer.md).
