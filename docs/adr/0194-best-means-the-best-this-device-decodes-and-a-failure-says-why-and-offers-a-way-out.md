---
title: "Best" means the best this device decodes, and a playback failure says why and offers a way out
kind: adr
status: accepted
updated: 2026-12-28
---

# 194. "Best" means the best this device decodes, and a playback failure says why and offers a way out

- Status: Accepted
- Date: 2026-11-27

## Context

Dewi's reports of 21 to 24 November (v0.1.944):

- **20261123T094934 (Fire tablet).** A download asked for "best" took 4K VP9, a 2.7 GB file the tablet cannot play: it
  decodes VP9 only up to 1080p. "Best" is `DownloadChoice.Video(null)`, so no height reached
  `codecsToAvoid(null)`, which asks `canDecode(vp09, null, null)`; without a size the answer is yes. Streaming had
  withheld such heights all along (`canDecode` per height), so the same video offered 1080p to watch and 4K to download.
- **20261122T070821.** A Dolby E-AC-3 decoder stopped on one file (`ERROR_CODE_DECODING_FAILED`, `format_supported=YES`,
  `c2.dolby.eac3.decoder` UNKNOWN_ERROR) and the toast said "this phone can't play this sound (E-AC-3)", which is
  untrue: the same phone played E-AC-3 on 7 November. Each failure also produced two identical `ui toast` lines 2 ms
  apart.

## Decision

- **One seam for what a device decodes.** `VideoCodecSupport` answers `canDecode(codec, width, height)`; streaming's
  withholding reads it directly, while `codecsToAvoid`, and now `bestHeight()` and `reach(family)`, read `usable`, the
  one predicate `codecsToAvoid` already used: decodable at that height, and AV1 only in hardware. *(Corrected
  2026-12-02, ADR 204: this said streaming used `usable` too. It does not: streaming asks plain `canDecode` and only
  ranks software AV1 last, so "AV1 only in hardware" is a rule for downloads and for `bestHeight()`.)* `bestHeight()` is the highest rung of
  a height ladder (4320 to 144) that any usable codec reaches, and null (uncapped) when the top rung is reachable or
  nothing is known.
- **"Best" downloads are capped at that height.** `EngineDownloadStrategy` takes `bestHeight` and, with no explicit
  height, builds the same capped selector an explicit height does:
  `bv*[height<=H][vcodec!^=?…]+ba/b[height<=H]/bv*[vcodec!^=?…]+ba/b`. An explicit height still wins. The Pi's
  downloads use the same code through `PhoneCodecs`, which implements `VideoCodecSupport` from the decoders the phone
  told it, so "At home" gets the same answer. The selector log line carries `deviceBestHeight=`.
- **A failure says whose fault it is.** `ErroredFormat` and `PlaybackProblem.CannotDecode` carry whether the renderer
  said the format is supported (`ExoPlaybackException.rendererFormatSupport == FORMAT_HANDLED`, else the message's
  `format_supported=YES`), the mime type and the size. `format_supported=YES` is "this phone's E-AC-3 decoder stopped on
  this sound"; anything else keeps "this phone can't play this". A video beyond what its codec reaches says "VP9 at
  3840×2160 is beyond this device, which reaches 1080p".
- **The toast offers a way out where there is one** (`wayOutOf`, one function, through the existing Play on… and
  download seams): a torrent, a Jellyfin item or a file the Pi holds is offered "▶️ Play on <the first Pi device that is
  on>" (`PlayOnOption.plays` respected, a sleeping device last); a downloaded video beyond the device's reach is
  offered "⬇️ Get a 1080p copy", which deletes the undecodable file and downloads again capped. *(Changed 2026-12-24,
  below: a TV that is on comes before 🎧 Listen, and a picture is never offered on a speaker.)*
- **A failure is told once.** `PlayAttempts.announceProblem` drops the same item's problem repeated within a second,
  and the toast collector keeps a process-wide `DuplicateTaps` guard on identical words, each saying why it dropped
  one and which collector it was, so a report settles whether it was two emissions or two collectors.
- **A hand-picked quality may exceed the network cap, and says so** *(added 2026-12-03; the Wi-Fi and mobile caps have
  no ADR of their own, so this is where the rule is recorded)*. The cap (`preferredMaxHeight`, which also folds in a cast
  screen's height) limits what Totum chooses for itself. A rung the person picks in the quality sheet is deliberate, so
  `VideoPlaybackLauncher.selectQuality` plays it whatever the cap, as before, and now logs one line when it is above it:
  `hand-picked 1080p above the network cap 240p; allowed, a hand pick is deliberate`. Test:
  `ChoicesSurviveTheNextVideoTest`.

## Consequences

- Dewi's tablet downloads 1080p where it used to fetch 2.7 GB it could not play. A device that decodes everything is
  unchanged (`bestHeight()` is null, the selector is the old `bv*+ba/b`).
- The "At home" refusal that preceded the tablet download in the 23 November log ("Not signed in", then the tablet
  fetched it) was not found to fall back automatically: `HomeDownloads.start` notifies the refusal and stops. The
  refusal line now says so explicitly ("nothing falls back to the phone by itself").
- Tests: `ABestDownloadIsTheBestThisDeviceDecodesTest`, `PlaybackProblemTest`, `WayOutTest`,
  `ADuplicateProblemIsToldOnceTest`, `DuplicateTapsTest`; instrumented words in `AnUnplayableVideoSaysWhyWordsTest`.
- *(Built 2026-12-24, below: the profile is now asked about.)* Not built at first: probing real hardware per profile
  (10-bit, level) for a codec; the ladder asked the platform's `findDecoderForFormat` by size only.

## Amended 2026-12-24: the profile counts, and a TV that is on comes first

**What happened.** On an Amazon tablet a 3840x2160 HEVC Main10 level 5.0 film failed with `DECODER_INIT_FAILED` and
`NO_EXCEEDS_CAPABILITIES`. The words were "this phone can't play this video (HEVC 10-bit)", although a 1080p Main10 film
played in hardware ten seconds later, and the only offer was 🎧 Listen. The size question was asked for plain HEVC, whose
8-bit reach is 2160p, so the film did not look too big. The download had reached 1.29 GB by then.

**Decided:**

- **`canDecode` reads the profile from the codec string.** `VideoProfile.of` (`:core:domain`) names the profiles an everyday
  decoder may lack (10-bit HEVC, VP9 and AV1; H.264 High 10, 4:2:2 and 4:4:4) and `PlatformVideoCodecSupport` puts it in the
  format it asks about. The platform then judges the size against the decoder's own limit *for that profile*.
  `CodecWords` reads the same parser, so there is one.
- **Unknown still means allowed.** An everyday 8-bit profile, a profile nobody can name, a decoder that declares no profiles,
  and a codec Totum does not know are all asked about by size alone, as before. The **level** is in the log but never
  refuses: files are often labelled with a higher level than they use, and a wrong refusal is worse than a failed play.
- **The words use the failed format's own codec string**: "HEVC 10-bit at 3840×2160 is beyond this device, which reaches
  1080p".
- **A film is only offered on a device with a picture** (`TargetKind.hasPicture`), whether its picture or its sound failed. A
  speaker is offered only for an item that is sound alone. **A TV that is on comes before 🎧 Listen**. A sleeping TV, or a smaller copy, comes after it. The snackbar has room for one action. Someone
  watching a film wants the picture first; with no TV on, the sound is the best there is.
- **A film in Jellyfin has one size**, so "Get a 1080p copy" is no longer offered for one: it fetched the same file again.
- **A warning before it starts.** The Pi's Jellyfin listing now carries each film's codec string and size
  (`JellyfinItem.video`, optional: an old phone ignores it, and from an old Pi nothing is known). A download to this device
  asks first, with "⬇️ Download it anyway"; a play shows "⚠️ This may not play here: …" and starts anyway. Neither blocks.
- **A decoder that will not start is logged once per failure** under `codec`, from the player's own process: its name,
  whether it is hardware, its highest level per profile, its largest size, the diagnostic and the cause.

**Known limits.** The film's facts are kept in memory from the last listing or search, so a film started from the queue after a
restart gets no warning (it still gets the right words if it fails). `CastScreen` still judges a TV by codec family and height
alone, so the TV offered may not show the film either ([format-gaps](../todos/format-gaps.md) #2).

Tests: `VideoProfileTest`, `WhatThisDeviceCannotShowTest`, `PlaybackProblemTest`, `WayOutTest`, `DecoderFailureTest`,
`JellyfinVideoFactsTest`, `JellyfinClientTest`, `DownloadChooserTest`, `AFilmBeyondThisDeviceIsWarnedAboutTest`; on the
emulator `TheDecoderIsAskedAboutTheProfileTest` and `ADownloadBeyondThisDeviceTest`.

## Amended 2026-12-28: [ADR 313](0313-what-stays-on-this-device-is-capped-at-what-it-decodes-and-the-pi-keeps-the-best.md)

The cap holds for every download kept on this device, an explicit height included, and no longer for a copy meant for the Pi.
For some hours a failure could show two buttons. Since [ADR 327](0327-a-picture-that-fails-here-never-stops-the-queue.md) the sound goes on by itself,
so 🎧 Listen is no button any more and the way out is the only one.
