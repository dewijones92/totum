---
title: Every casting change is played to real receivers
kind: adr
status: accepted
updated: 2026-12-26
---

# 299. Every casting change is played to real receivers

- Status: Accepted
- Date: 2026-12-26
- Builds on: [ADR 201](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) (one Kotlin DLNA and AirPlay stack)
- Source: Dewi, 26 Dec 2026: "CastBay should be added as a first class citizen … to some sort of testing matrix. So it's always
  considered." And: "DLNA is a standard, apps are meant to work together", so when two apps misbehave with Totum, suspect Totum
  first. How it is built is the coordinator's and Claude's choice, while Dewi is away.

## Context

Our stand-in renderers accept what we send, because we wrote both sides. A real app does not. CastBay put a film on its music
screen, and Kodi says PLAYING while it shows nothing. Every unit test was green through both.

## Decision

**One set of tests plays the same media to every receiver we can run in CI, and reads what the receiver itself says it shows.**

- A receiver is one small entry: `tools/ci/receivers/<name>.sh` gets and starts it, `Receiver.kt` reads what it shows and names its
  known gaps. The versions are pinned with a checksum. Today: CastBay over DLNA and over AirPlay, Kodi for Android, and the Kodi
  Ubuntu ships, which has a newer FFmpeg.
- Every receiver gets every kind of thing (`Kind`) and every step (`Step`): start, start at a kept place, seek, pause and on, next, and
  one end. `ReceiverMatrixTest` is the same code for all of them.
- **PLAYING proves nothing.** What counts is the receiver's own log or its own API, the clock moving, and a picture of its screen with
  the test film on it.
- **A known gap is written down with its reason** and shows as 🟡. When it starts to work the run goes red (🎉) until the gap is taken
  out, so the table cannot go stale.
- The standard itself is checked without a receiver, in the ordinary unit tests (`DlnaByTheBookTest`).
- It runs on every pull request that touches casting, and every Sunday against the newest CastBay and Kodi. A red Sunday opens one
  issue, or brings that issue up to date. It is **not a required check**: it downloads other people's apps and drives an emulator.

An app never gets a rule of its own in our code because of a row here. The cure is one that is right by the standard for every
receiver, and the row shows whether it was.

## Consequences

- About 15 minutes of a runner per casting pull request, in two jobs beside each other.
- Chromecast and the PC page keep their own tests; they are in the table with the tests that cover them.
- **Not covered:** a real TV's own renderer, its decoder and its Wi-Fi. Kodi for Android is an ARM build that the emulator translates.
