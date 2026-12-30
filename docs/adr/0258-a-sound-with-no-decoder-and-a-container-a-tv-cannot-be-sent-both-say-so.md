---
title: A sound with no decoder, and a video container a TV cannot be sent, both say so
kind: adr
status: accepted
updated: 2026-12-28
---

# 258. A sound with no decoder, and a video container a TV cannot be sent, both say so

- Status: Accepted (proved by JVM tests and on CI's emulator; not yet seen on Dewi's phone or on a real TV)
- Date: 2026-12-24
- Extends: [ADR 194](0194-best-means-the-best-this-device-decodes-and-a-failure-says-why-and-offers-a-way-out.md) (a failure says
  why and offers a way out), [ADR 156](0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md) (one casting brain)

## Context

Rows 1a and 5b of [format-gaps](../todos/format-gaps.md) are two silences:

- a file whose sound this phone has no decoder for played its picture and said nothing. Media3 raises no error for it: the
  track is simply not selected. Media3 does already pass over such a track when another can be decoded, so **no track switching
  had to be written**; what it did not do was tell anyone;
- a video in MPEG-TS, M2TS, FLV, MPEG-PS, WMV or AVI reached a TV as sound only, with nothing refused, because the probe could
  not tell it from a podcast.

## Decision

- **`SoundChoice.of` is the one answer to "what happened to this file's sound?"**, from the player's track list. No track
  decodes: silent. A track that would have come first (it is the default, or it stands earlier with the same flag) has no
  decoder and another plays: another track. Anything else: nothing to say, so a commentary nobody would have heard is not
  mentioned.
- **It is told through what exists.** `SoundDecoderWatch` reports `CouldNotPlay` with `PlaybackProblem.NoDecoderForSound`, once
  per item, so the toast, the "▶️ Play on" way out and the duplicate guard are the ones a refusal uses. The words do not say
  "Couldn't play", because the picture does. The way out is offered only when the item is silent.
- **The tracks are looked at when they change, when an item follows by itself and when an item is ready.** Media3 announces no
  track change when the next item's tracks equal the last one's (two episodes of one encode), so the change alone would miss it.
- **A silent item keeps a strip** under the player for as long as it is on (`PlaybackState.undecodableSound`), in the look of the
  cast strip (`PlayerStrip`). A toast alone is gone before someone wonders why there is no sound.
- **Nothing is said while a receiver plays**: the tracks are then not decoded here.
- **`VideoProbe` names a video container it cannot send** (`UnsendableContainer`, from the bytes, never the name) and the cast
  brain refuses the picture through the notice it already has, on the phone and the Pi alike. An audio-only TS, ASF or MP3 still
  refuses nothing. The Pi's notice now uses the phone strip's sentence.

## Consequences

- The remux that would let a TV show an H.264 picture from a TS or FLV is not built; it stays open as the M half of row 5b.
- The other half of the same silence, a **picture** with no decoder beside a sound that plays, is told since
  [ADR 327](0327-a-picture-that-fails-here-never-stops-the-queue.md).
- Since the same ADR an item with no picture track, whose sound has no decoder, no longer runs in silence to its end: the next item plays.
- When the preferred language picks a later track, an undecodable default is still named as passed over. It is true that it could
  not have played, though not always why the other was chosen.
