---
title: A sound that broke off is asked for the rest, and is not called finished
kind: adr
status: accepted
updated: 2026-12-25
---

# 282. A sound that broke off is asked for the rest, and is not called finished

- Status: Accepted, for the Pi's own speakers. Casts are unchanged.
- Date: 2026-12-25
- Extends: [ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md) (targets),
  [ADR 155](0155-a-target-repeats-plays-files-on-the-pi-and-says-why-it-could-not-play.md) (a failed player says why)
- Source: found by reading in bug hunt 8, then measured in CI. No report asked for it. Decided under Dewi's go-ahead while Dewi is
  away.

## Context

A speaker on the Pi is played by mpv, with ffmpeg in front of it for skip silence or a boost. When the connection to the source
breaks half way, both **exit with code 0**, as if the file had ended (measured on arm64 with ffmpeg 8.0.1 and mpv 0.41.0: closed and
reset connections, mp3, m4a and webm). The queue then marked the item as finished and went on. When the source only goes quiet, both
wait: still running after 40 s.

What ffmpeg prints is no sign either. A whole sound that states no length prints the same "Stream ends prematurely" as a broken one.

## Decision

**The relay is what knows.** Every ordinary web sound for a speaker now comes through the Pi's own relay (`StreamRelay`), as a
YouTube sound already did. The relay knows how many bytes the source promised and how many it passed on.

- **A break is healed there** (`HealingRead`). The relay asks for the rest from the byte where the source stopped, after 1, 2 and 4
  seconds. Three tries in a row, counted afresh only after 256 KB have come, and no new try once the source has failed for 15 s.
  A sound is given up after ten heals that each followed less than 1 MB. A heal after 1 MB or more is not counted, because a sound
  read at the speed of listening keeps one connection open for hours, and some hosts drop such a connection every few minutes.
- **The rest is joined on only when it is surely the same file:** a 206, from the byte asked for, with the same total length and the
  same `ETag`, or the same `Last-Modified` when there is no tag. A weak tag counts, because the total has to match as well.
- **When neither answer has a tag or a date, the same total is enough.** mpv healed such a podcast by itself before, so a no would make
  something fail that worked. Another file of exactly the same length is nearly always the same episode with another advert of the
  same size, and there the join does no harm; a wrong no loses the rest of an episode. A tag or date on one side only is a no.
- **The same rule holds when the player asks for the rest by itself.** mpv connects again after a break and asks from the byte it
  reached, looking only at the place and not at the file. When that is the byte where the sound broke off, the answer is passed on only
  if it is surely the same file. If not, mpv gets a 502 and the sound stays cut short. A seek to any other place is not checked.
- **A refusal (any 4xx but a 416) is never asked again.** For 60 s the relay answers the player's own new tries with the same
  refusal.
- **While YouTube is being left alone (`BotBackOff`), the relay does not ask again by itself.** mpv may still ask a few times by itself
  (after 0, 1, 3 and 7 s), and the relay passes that on. The sound's own bytes are outside the YouTube gate, and a sound that has not
  broken goes on fetching them during a back-off, so one more request adds no real load. A no would cost the listener the rest of the
  sound for as long as the back-off lasts, up to an hour.
- **A 416 is about the bytes asked for, not about the sound.** It goes to the player as it is and nothing is remembered. As the answer
  for the rest it means that the file ends sooner than promised, so nothing is joined on and that reader has a cut.
- **A cut is: the source ended or failed before the length it promised, for the reader that was listening.** Then the player reports a
  failure, "the sound broke off before its end (… of … KB came)", the item is not marked as watched, and the next one starts.
- **When in doubt it is finished, as before:** no stated length, less than 64 KB missing, a reader that left (stop, skip, seek, another
  device, a player that closes before the tags at the end), or a sound the relay left to the player.
- **A source that goes quiet** is given up after 20 s without a byte. That limit is on reading from the source, so it cannot run while
  the speaker is paused or its output is full: the relay is not reading then.
- **The length in time decides nothing.** A feed's length, or an mp3's without a proper header, can be wrong. How far the sound was
  read is logged beside the length, for processed sound only.

**A podcast is asked for as the player asked for it:** its `User-Agent`, `Accept` and `Range`, one request, up to 8 redirects. The relay
leaves a sound to the player, with a redirect to the source itself, when it cannot count it: no length, a compressed answer, a
playlist, a radio stream with titles in it, an address on the home network, or a source it could not open at the start (such as one
with a bad certificate, which mpv accepts). Addresses with a login in them do not go through the relay at all.

**Who may ask:** only the Pi itself. A speaker's sound has an address of its own that names no source, and any other machine is
answered 404. The player gives the address back when it ends, is stopped or starts again for a seek, so 64 seeks on one speaker do not push out
the address another device is playing from. An outside address that redirects into the home network is refused (`outsideOnly`).

## Where it starts the next time (amended 2026-12-25)

An item that fails part-way, for any reason and on any device the Pi plays to, used to start from its beginning the next time. Now the
deck keeps the place it broke off at (`BrokenOffPlaces`) and starts it there. **Nothing starts by itself:** the next item plays as before.

- **It counts for every way of playing it again on that device:** a tap in the device's queue, Previous or Next, its turn, Play after the
  queue or the sleep timer ended on it, and the phone sending it again.
- **When the phone sends it, something new wins.** The phone sends its own place, or none. The same as last time says nothing new, so the
  place of the break wins. Another place, or none where there was one, is a change, and the phone wins.
- **An item that broke off on its turn** was not asked for with a place: the phone sends one only for the item it starts. When it is sent
  later with a place of the phone's, the phone wins too. The Pi cannot tell an old place from a newer one, and may not pass over a newer one.
- **From the beginning is always possible.** A 0 from the phone means the beginning and always wins. The phone sends it with Send to… at
  0:00, and since the same day also for an item that was finished, or marked as not played, on the phone since it was last sent
  ([ADR 284](0284-each-half-heard-item-of-a-queue-starts-at-the-phones-place-on-a-device.md)). In any other case, seek back: the item
  plays, so the bar is there.
- **Nothing is kept** for music, a live item, the first 5 seconds, an item nearly at its end (`isNearlyFinished`), and a video shorter
  than ten minutes of which something was heard. The deck knows the kind, but a song found as an ordinary video is not marked as music.
- **A source that breaks at the same place again** within 5 seconds of it is tried from there once. After that the item starts from its
  beginning, or it could never be heard again. It counts as tried only when something was heard: a place was read, or the relay passed some of
  the sound on before it was cut short (`soundCutShort`). After starts without a sound, as when the internet is down, the place holds until the fifth. A source that a TV
  says it could not reach does not count at all.
- **The place is gone** once the item starts again or somebody seeks in it. The 50 newest are held for each device.
- **It is saved in the deck's own file only**, as the field `brokenOff` beside the queue. It is not in `TargetState`, so the phone is not sent it
  and an Undo is not spoiled by a changed revision. An older `totum serve` skips the field and keeps the queue. A damaged place is left
  out by itself (`salvageRows`). The places are one list that is replaced whole, because a shutdown saves without waiting for a busy deck.

The place is the last one read, up to 5 seconds before the break.

## Consequences

- mpv without ffmpeg tries again by itself for up to about 30 s before it ends, so the next item can start that much later.
- A cast still takes a cut for an end: [todo](../todos/a-cast-sound-that-breaks-off-counts-as-finished.md). It waits for a real TV.
- A source that sets a cookie on one redirect and wants it on the next is not served by the relay as ffmpeg would do it. None is known.

## How to see it in a report

The Pi's log has, under `sound`: `the source broke off at byte … of …, … still owed`, `the rest from byte …, asked for by …, is joined on` with who
asked (the relay or the player) and `joinedOn` (`total and mark` or `total only`), `healed at byte …`, and the verdict
`cut off` or `counted as finished` with `promised`, `passedTo` and `owed`. No line holds an address or a token.

Under `targets`: `… broke off at …ms, the place is kept for its next start` or `the place is not kept: …` with the length, the kind and what the phone
had asked for; `… was sent again: …` with which place won, `askedNow` and `askedLastTime`; and `playing … from=…ms (where it broke off, …)`.

## Tests

`RelayedSoundTest` (the counting, on a clock of its own), `SpeakerRelayTest` (what podcasts and YouTube do through the relay),
`BrokenOffSoundTest` (the real ffmpeg and mpv: whole, healed, broken, reset, stalled, scratched, changed under way and without tag or date, in mp3, m4a and webm).
`MpvPlayerSeekTest` (each address is given back once).
`TargetDeckBrokenOffPlaceTest` (every way of playing it again), `BrokenOffPlacesTest` (what is kept), `DeckStoreTest` (an older server, an older
file, a damaged place).
