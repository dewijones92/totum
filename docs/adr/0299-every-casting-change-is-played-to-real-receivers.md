---
title: Every casting change is played to real receivers
in_short: Which TV receivers every casting change is tested against, and where
kind: adr
status: accepted
updated: 2026-12-28
---

# 299. Every casting change is played to real receivers

- Status: Accepted
- Date: 2026-12-26
- Builds on: [ADR 201](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) (one Kotlin DLNA and AirPlay stack)
- Source: Dewi, 26 Dec 2026: "CastBay should be added as a first class citizen … to some sort of testing matrix. So it's always
  considered." And: "DLNA is a standard, apps are meant to work together", so when two apps misbehave with Totum, suspect Totum
  first. How it is built is the coordinator's and Claude's choice.

## Context

Our stand-in renderers accept what we send, because we wrote both sides. A real app does not. CastBay put a film on its music
screen, and Kodi says PLAYING while it shows nothing. Every unit test was green through both.

## Decision

**One set of tests plays the same media to every receiver we can run in CI, and reads what the receiver itself says it shows.**

- A receiver is one small entry: `tools/ci/receivers/<name>.sh` gets and starts it, `Receiver.kt` reads what it shows and names its
  known gaps. The versions are pinned with a checksum. Today: CastBay over DLNA and over AirPlay, Kodi for Android, and the Kodi
  Ubuntu ships, which has a newer FFmpeg.
- Every receiver gets every kind of thing (`Kind`) and every step (`Step`): start, start at a kept place, seek, pause and on, next, and
  one end. "Next" is a fresh load. For a song and a saved film, "queue goes on" puts two short items into the Pi's own
  `TargetDeck` and touches nothing: the second must play after the first one's end. `ReceiverMatrixTest` is the same code for all of them.
- A pause is looked at three times, 3 s apart, and the three places must lie within a second of each other: some receivers tell whole
  seconds only, and one paused at the edge of a second goes back and forth between two. A clock that goes on is 6 s further by then.
- **PLAYING proves nothing.** What counts is the receiver's own log or its own API, the clock moving, and a picture of its screen with
  the test film on it.
- **A known gap is written down with its reason** and shows as 🟡. When it starts to work the run goes red (🎉) until the gap is taken
  out, so the table cannot go stale.
- **The emulator's own video decoder crashes now and then** (seen 28 Dec 2026: `C2GoldfishAvcDec::removePts`, one crash in about 77
  decoders). A step that is wrong while Android's log says that this decoder died is done once more, and the report and the table say so
  (🔁). A second crash stays red, because then our file may be what kills it. A step that is wrong without a crash, or with a log that
  no longer reaches back to its beginning, is never done again. The real-app tests (ADR 301) only name the crash.
- **A gap is a job, not a fact of life** (Dewi, 26 Dec 2026: "there's no reason why we can't send photos, videos, audio, or anything to
  any receiver"). Before a receiver is blamed, it plays the same file from a plain server without Totum. Kodi for Android was: there it plays
  a song, an H.264 and an HEVC film and lists with TS pieces in every step, with and without a sound card. It loses any list with
  fMP4 pieces at a jump, FFmpeg's own too: the FFmpeg 6.0.1 in it does not read the header of the list again, and 6.1 does. A song
  stays silent for the same reason, because Kodi's song player tries a jump to 1 ms and back before it plays. So only the jump is
  Kodi's fault, and there is a way round it: the original file, or TS pieces.
- The standard itself is checked without a receiver, in the ordinary unit tests (`DlnaByTheBookTest`).
- It runs on every pull request that touches casting, and every Sunday against the newest CastBay and Kodi. A red Sunday opens one
  issue, or brings that issue up to date. It also runs on main after a casting merge, for the comparison. It is **not a required check**: it downloads other people's apps and drives an emulator.

### Its place in the test pyramid

From many and fast to few and slow. Each layer catches what the one below cannot.

1. **The contract**, in the ordinary unit tests, so on every push and required: one suite of what a person notices, run against every
   `CastControl` over its stand-in, and a check that fails when a control is in no contract run (`CastControlContract`, ADR 201).
2. **Our own TV app, for real**, in the emulator tests of every casting change. It comes with that app.
3. **This matrix.** Our own TV app becomes a row when it is on main.
4. **A real TV**: [at most eight checks](../how-to/check-a-real-tv.md) for whoever stands before one.

### The rule for merging

Every run says per row whether it is the same as on main, better or worse (`tools/ci/receivers-against-main.py`). A casting pull request
is not merged when a row that worked on main does not, unless it is shown to be the receiver's own change. A fault written down as
a known gap still shows as worse, so a gap cannot hide one. A step that is no longer tried and a receiver that did not start are said
too.

An app never gets a rule of its own in our code because of a row here. The cure is one that is right by the standard for every
receiver, and the row shows whether it was.

## Consequences

- About 15 minutes of a runner per casting pull request, in two jobs beside each other.
- Chromecast and the PC page keep their own tests; they are in the table with the tests that cover them.
- **Not covered: the phone's own half.** The bench drives `:core:cast` (what is served and how a device is told) and the choice the Pi
  makes of it. It does not drive `CastControlPlayer`, `PlayRoute` or the app. Those have the unit tests of `:core:playback` and
  `:core:domain`, the contract (when it is there) for the controls they use, and the emulator tests.
- **Not covered:** a real TV's own renderer, its decoder and its Wi-Fi. Kodi for Android is an ARM build that the emulator translates.
