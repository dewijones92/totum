---
title: Before a Media3 bump, what to run and what of ours to read against it
kind: reference
updated: 2026-12-29
---

# Before a Media3 bump

`media3` in `gradle/libs.versions.toml` (nextlib goes with it, always the exact match). Written after the move from 1.10.1 to
1.11.1 on 24 December 2026, which switched off one of our overrides without a word
([ADR 14](../adr/0014-playback-service-stays-foreground-after-a-pause.md)) and changed four other things nobody had asked about.

**The release notes are a start, not the proof.** Fetch both versions' source jars (`media3-<part>-<version>-sources.jar` on
Google's Maven), compare the classes in the table below, and ask of each: is our method still called, by whom, on which thread,
with the same meaning; did a default change; did an interface we wrap get a new method we do not pass on? Then the soak
([ADR 41](../adr/0041-renovate-runs-at-weekends-and-media3-waits-for-a-soak.md)).

## Run

These ask the real library, not our idea of it. All are instrumented, so CI runs them on the bump's pull request.

| Test | Asks |
|---|---|
| `APausedServiceStaysInTheForegroundTest`, `RemoteTargetSessionTest` | does Media3 still obey our foreground and card rules, and tell us when Android refuses a foreground start |
| `HowManyOpensAChapterListCostsTest` | how often a book is opened before its first sound |
| `AFragmentedMp4WithNoIndexTest` | does a stream that only reads on still make a sound |
| `WhatAnUntrustedAppMayDoOnEachCardTest` | what another app may do on the phone's card and on the device's |
| `WhatATvIsToldAboutTheStreamTest` | what a Chromecast is told about an item |
| `AnMpeg2FilmEndsOnceTest` | does Media3 still give the last picture of an `.mpg` and a `.ts` again and again. **1.12 should turn its `aKnownDifference...` red: then `StaysAtItsEnd` goes** |
| `ADvdsDolbyArrivesWholeTest` | does Media3 still leave the four bytes of a DVD in its Dolby sound. **1.12 should turn its `aKnownDifference...` red: then `DvdDolby` goes, or all of it but the choice of one track, if the test with two tracks says so** |
| `AnMkvWhoseTracksComeLastTest`, `AnAviWithMp3CutAcrossFramesPlaysTest`, `DolbyAndDtsPlayThroughTheBundledDecoderTest` | our extractor and decoder wrappers |

Two kinds of name say that a test pins what Media3 does **today, not what we want**:

- `aKnownDifference...` goes red on any change. Read which way it went: better is good news, so change the test and this page.
- `aKnownCost...` is the most it may cost, and stays green when Media3 gets better. The numbers are in the log under
  `dewidebug`, and today's are in [the todo](../todos/a-book-with-many-chapters-can-start-late.md).

## Take

`:lib:media3-ffmpeg` holds Media3's own files (ADR 324). The TV app's workflow is red until `tools/ffmpeg/same-as-media3.sh --take` has
fetched them for the new version. Look at what changed in them, above all in `ffmpeg_jni.cc`.

## Read

What of ours extends, wraps or relies on Media3, and what 1.11.1 changed there. The rows for `PlaybackService` and its session
callbacks are in pull request #148.

| Ours | Theirs | 1.10.1 to 1.11.1 |
|---|---|---|
| `totumExtractors()` (`AviMp3Framing.kt` in `:lib:extractors`), also used by `MediaCodecAudioEngine` and Totum TV | `DefaultExtractorsFactory`, `Mp4Extractor`, `FragmentedMp4Extractor` | ⚠️ chapter titles are read before the first sound ([todo](../todos/a-book-with-many-chapters-can-start-late.md)); ⚠️ a fragmented MP4 with no index is looked up from its end. The factory has a new method we do not pass on (`setParseHagcMetadata`), which nothing calls |
| `TracksFromTheSeekHead`, `DelegatingExtractor`, `BoundedInput`, `FrameRateStamp`, `Mp3Framer` | `Extractor`, `ExtractorInput`, `TrackOutput`, `MatroskaExtractor`, `AviExtractor` | the interfaces are the same. Media3 now finds an MKV's late track list itself, so ours is nearly a duplicate |
| `StaysAtItsEnd` | `PsExtractor`, `TsExtractor`, `H262Reader` | written for 1.11.1. ⚠️ 1.12.0-rc02 has it mended (`sampleTimeUs = C.TIME_UNSET` in `H262Reader.endOfInputReached`), so take it out |
| `DvdDolby` | `PsExtractor` | written for 1.11.1, and leans on how it reads a packet: a peek at four bytes, then all of it. ⚠️ 1.12.0-rc02 skips the four bytes (`maybeSkipPrivateStream1SubStreamHeader`), and still mixes the tracks |
| `SabrDataSource` | `DataSource`, `ProgressiveMediaPeriod` | the same, but see the fragmented MP4 above: it cannot follow a jump |
| `TotumCastConverter` | `DefaultMediaItemConverter` | ⚠️ the stream type is no longer sent as a recording |
| `RemoteSessionController.RemoteSessionCallback` | `MediaSession.Callback` | ⚠️ the default gives an untrusted app read-only commands; `ControllerAccess` answers for the phone's session itself |
| `RemoteCastPlayer` in `PlaybackService` | the Cast player | clears what is pending when the TV's connection changes |
| `RemoteTargetPlayer`, `CastControlPlayer`, `ScreenPlayer`, `TimeMappedCastPlayer` | `SimpleBasePlayer`, `ForwardingPlayer` | the same |
| `silenceAwarePlayer`, `PlayerAssembly` | `ExoPlayer.Builder`, `DefaultLoadControl` | dynamic scheduling is on by default and we switch it off; no buffer constant changed |
| `HeardSilenceAudioSink`, `SilenceCuttingAudioProcessor`, `BoostingAudioProcessor`, `SkipSilenceOutputBuffer` | `ForwardingAudioSink`, `BaseAudioProcessor`, `DefaultAudioSink` | `configure` takes one object; `flush` carries a real position, which we ignore; the buffer's default size changed and we set our own |
| `AudioChain`, `SilenceCutPauseVideoRenderer`, `FrameCounts` | the renderers | sound waits 100 ms before "not ready"; frames dropped just after a seek count as skipped |
| `AudioDecoderRouting` | `MediaCodecSelector`, `MimeTypes` | a new DTS Express type is not on our FFmpeg list |
| `DoNotRetryWhatSabrHasGivenUpOn` | `DefaultLoadErrorHandlingPolicy` | the same for us |
| `PicturePinning`, `VideoTrackSwitch`, `HiddenPicture`, `SubtitleChoices`, `SoundChoice`, `ErroredFormats` | `DefaultTrackSelector`, `Tracks` | an unknown codec profile is "exceeds" instead of "supported" |
| `RefusedSubtitlesLoadEmpty`, `SideLoadedText`, `SubtitleTrail` | the text renderer and `SubtitleExtractor` | captions are read at most 1 s ahead |
| `PlaybackCache`, `ChunkedDataSource`, `HomeServerSources`, `RelayOpenTimes`, `PlaybackTee`, `CachedUpstream` | the data sources and `SimpleCache` | the same |
| `StartsAtSource`, `MergingAudioVideoFactory`, `NextItemPreloader` | `ForwardingTimeline`, `MergingMediaSource`, `DefaultPreloadManager` | the same for us, so ADR 245's rewind code is still needed |
| `Media3PlaybackController`, `PlaybackAnalytics`, `PlaybackDiagnostics` | `MediaController`, `AnalyticsListener`, `Player.Listener` | no false "new item" on a seek within one item |
| who asks a session (`connectedControllers` and the like) | `MediaSession` | throws off the player's thread; preflight check 20 holds the list |

Not read in both versions then, so start there next time: `HlsMediaPeriod`, the second half of `HlsSampleStreamWrapper` and
`DefaultHlsPlaylistTracker`, most of `MediaSessionImpl`, `PlayerWrapper` and `MediaUtils`, and nextlib's own source.
