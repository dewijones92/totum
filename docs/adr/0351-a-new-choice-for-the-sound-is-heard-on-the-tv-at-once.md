---
title: A new choice for the sound is heard on the TV at once
kind: adr
status: accepted
updated: 2026-12-29
---

# 351. A new choice for the sound is heard on the TV at once

- Status: Accepted
- Date: 2026-12-29 (Dewi reported it; the choices are Claude's)

## Context

Dewi pressed the volume boost while a TV played, and nothing was heard of it until the next item. On the phone the boost works on the sound
as it plays. A TV fetches pieces of sound that this phone has made, holds some of them, and the phone keeps the last ones it made and gives
those out again. So a TV went on with the old sound, and nothing on the screen said so. Only the PC page was told to fetch its sound again,
and it too could be given pieces made before. The players of the Pi did it right: a deck knows with which settings its sound was loaded.

## Decision

**What the pieces were made with is compared with what is wanted now. When they differ, the item is sent again from its place.**

- **One place decides, `HeardAtOnce`**, for DLNA, AirPlay, Totum TV, Google Cast and the PC page. `SoundsHeld` remembers for each item the
  settings its pieces were made with (`SoundMade`: the `SoundSettings` of the Pi's players, moved to `:core:sound`, the speech gate, and
  how silences are cut).
- **It compares, it does not count taps.** 0.7 s after the last change it looks once. Three quick taps are one sending, and a boost switched
  on and off again is none.
- **Skip silences counts too**, and how they are cut (Settings), where only the sound is sent. Beside a picture none are cut. The choice of
  now goes with the new sending: before, the item carried the one of the moment it was started. A song or a book keeps a choice of its own
  (`SilencesChosen` holds the choice together with the item it was made for).
- **The place is the one in the item**, not the one on the clock of the TV. The two differ once silences were cut.
- **Nothing made before is given out after.** The pieces made so far are dropped, and one that is being made at that moment is not given
  out either: whoever waits for it gets the new one.
- **The PC page is not sent the item again** for the boost or the speech gate: it fetches the sound anew while it plays on. For its silences it
  is, because every place on its clock moves.
- **Paused, it is sent when you press play.** Many devices cannot load without playing, and a paused TV should not make a sound.
- **In the last 8 s nothing is sent**: a TV needs some seconds to begin again. The next item has the new sound.
- **An original file, a live stream and a stream that is passed on stay as they are.** Our work on the sound is not in them, so sending
  them again would change nothing, and a live stream would lose its place. For the original the button says so
  ([ADR 304](0304-a-tv-that-plays-files-is-given-the-original.md)).
- **A device that refuses the new sending** gets the next way, from the same place, as after any refusal
  ([ADR 323](0323-nothing-is-refused-while-a-way-is-left.md)). A sending that fails for another reason waits at its place; the queue does not go on.
- **The button that was pressed says how far it is**: `⏳ On its way to <TV>`, `⏸️ … when you press play`, `⏭️ … with the next`. "On its way" ends
  when the device has asked for a new piece and plays. When it has not after 45 s, the button says `🔇 <TV> did not take the new sound yet`.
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
- Still open: captions, speed and the kinds of segments on a TV.
