---
title: Totum TV shows photos, and the album picture with a song
kind: todo
area: cast
priority: high
status: open — the first pull request after the one that brings Totum TV (ADR 297)
updated: 2026-12-26
---

# Totum TV shows photos, and the album picture with a song

Dewi, 26 Dec 2026: every kind of thing must play on every receiver. The first Totum TV plays video and sound only.

## What it must do

- Show a photo from the phone: JPEG and HEIC, turned the right way.
- Next and previous, from the phone and with the TV's remote.
- A slideshow, with pause.
- With a song, the album's picture instead of only its name.
- Say plainly on the phone when a photo cannot be shown.

## What is there to build on

- `AndroidScreenPictures` (`ScreenPictures.kt`) already makes an upright JPEG of at most 1920 px from any photo Android can read, for the
  phone's screen page and the Pi. Use it, so the TV never has to read a HEIC or turn a picture.
- `ScreenControl.load` already sends `{"do":"show"}` for an `image/` type.
- What a phone can send a photo to today is the screen page and the Pi's devices (`PhotoScreens`). A device the phone found nearby has
  no way in yet, whichever kind it is: that way in is one seam for all of them, not one for Totum TV. Settle first who builds it.

## How it fits today's messages

Nothing has to change first, and the version stays 1:

- **A newer phone, an older TV.** The answer to `/totum-tv/about` gets `"shows":["image/jpeg"]`. An older TV does not say it, which
  means it shows none, and the phone says so and sends nothing (`TotumTvControl.showsStills` reads it). Sent anyway, an older TV passes
  `show` over and what it plays goes on, so without this look the phone would believe the photo is there.
- **An older phone, a newer TV.** The phone passes `shows` over, and never sends a photo.
- **The album picture** is one more field of `load`, a path the phone serves. An older TV passes it over and plays the song.
- **The TV fetches a picture only from the phone that called**, like a stream (`TvLine.ownAddress`).
- **What the TV reports of a photo** (shown, or why not) needs a `load` number in `show`, as a stream has.

`TvReceiverTest` and `APhoneAndATvOfDifferentVersionsTest` hold today's halves to the first three.
