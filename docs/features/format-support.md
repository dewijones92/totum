---
title: Format support, measured
kind: feature
area: playback/casting
status: step 1 of 2; three gaps found here were fixed on 2026-12-24 (MPEG-TS on the phone, a sound with no decoder, naming a container a TV cannot be sent) and the tables below are from before that. Phone tables measured 2026-11-28 on totum-api35 (before ADR 200) and NOT re-run since, the emulator being down on 2026-12-02; cast-brain table measured 2026-12-02 on the JVM against main at 4730fa83. The Pi harness ran for real on 2026-12-02 against three targets (lg-tv, living-room, lg-airplay; 27 core files; summary under "What the real Pi targets did", hand-written because the generated table came from the old classifier); Kodi and kodi-dlna were run that evening (Kodi: 24 of 27 played, the VP9/AV1 three sound only, fixed for Kodi by ADR 205 on 3 Dec and not yet re-run) and the soundbar was not; the Pixel 7 has not been measured; Google Photos is blocked on Dewi's one-off Cloud setup
updated: 2026-12-29
---

# Format support, measured

Dewi, 28 Nov 2026: *"I want our app and casting to support a wide range of popular formats commonly used in torrents and YouTube. I
don't want to be surprised: I play a popular film or YouTube video and it doesn't work. I want our app to pre-empt that."* And, the
same day: the matrix must also cover *any file on my phone* and *Google Photos*.

This is step 1: **measure, and write down what the code does per path**. The fixes come after, from the ranked backlog in
[format-gaps](../todos/format-gaps.md), which is shaped around the one-planner direction described at the end of this file. Seven
tools make the measurements repeatable:

| Tool | What it measures | Where it runs | Output |
|---|---|---|---|
| `tools/formats/make-corpus.sh` | makes the test files (89 videos and sounds, 14 photos, from synthetic sources only) and checks each is what it claims | the laptop (system ffmpeg, mkvmerge, Pillow) | `~/claude-tasks/format-corpus/` and `manifest.json` |
| `tools/formats/pi-sound-check.py` | the Pi's two sound paths (ffmpeg decode, mpv) on every file: which track, decodes whole and non-silent | the laptop (same ffmpeg and mpv family as the Pi image) or the Pi | `pi-sound-check.json` / `.md` |
| `tools/formats/run-phone-matrix.sh` (runs `AFormatMatrixOnThisDeviceTest`, `:core:playback`) | the phone's own player, **direct**: tracks, decoders, first frame, sound, seek, subtitles, errors | `totum-api35`, or a real phone with `PHONE_SERIAL=` | `phone-matrix.json` / `.md` |
| `tools/formats/run-phone-route-matrix.sh` (runs `AFormatMatrixOnThisPhoneTest`, `:app`) | the **On this phone** route: what MediaStore lists, under which tab, what the row and the photo grid, viewer and "Show on a screen" make of it | `totum-api35`, or a real phone with `PHONE_SERIAL=` | `phone-route-matrix.json`; `phone_route_report.py` joins it |
| `FormatCorpusCastBrainTest` (`:core:cast`) | what `CastStreamServer` would send seven screens (the LG, the Ultra, a generic Chromecast, Kodi, a PC browser, and an LG and a model-less TV reached over HLS as AirPlay and DLNA are), for a file on the phone or the Pi and for an address | the JVM | `cast-brain-matrix.json` |
| `tools/formats/pi-cast-matrix.py` | what each real Pi target does with each file, and how long it takes to start (after a preflight that proves the Pi can fetch from the harness) | **the Pi**, Dewi runs it | `pi-cast-matrix.json` / `.md` |
| `tools/formats/render_results.py` | writes the tables below from the result files, so the numbers are never typed | the laptop | this file |

## What the matrix covers, per target

| Path or target | What stands in for it | Measured by | State |
|---|---|---|---|
| **The phone's own player** | `totum-api35` (38 decoders), the app's real `silenceAwareRenderers`, `playbackSources` and extractor wrappers | `AFormatMatrixOnThisDeviceTest` | measured on the emulator; **a real phone is a `PHONE_SERIAL=` run away and has not been done** |
| **Downloads** | none: a download writes the source's bytes unchanged (yt-dlp's remux for YouTube), so a downloaded file plays or fails exactly as the same file in the player; read from code (b) | the same run, plus code | code only |
| **📱 Files on this phone** | the corpus pushed to shared storage and scanned; the app's real `MediaStorePhoneSource`, `routeNow`, thumbnails | `AFormatMatrixOnThisPhoneTest` | measured on the emulator |
| **🖼️ Photos** (grid, viewer, slideshow, Show on a screen) | 14 photos through the app's own Coil request, the platform `ImageDecoder` and `AndroidScreenPictures` | the same test | measured on the emulator; the slideshow is the viewer, so it is not a separate row |
| **☁️ Google Photos** | none | none | **blocked on Dewi's one-off Cloud setup**; test list in (h) |
| **Phone to the LG's built-in Chromecast** (`lg-tv`) | the real `CastStreamServer` with `CastScreen.of("OLED65C24LA")`, DASH | `FormatCorpusCastBrainTest`, column LG | JVM; no TV |
| **Phone to the Chromecast Ultra** (`living-room`) | `CastScreen.of("Chromecast Ultra")`, DASH | same, column Ultra | JVM; no TV. A generic Chromecast is the column "generic" |
| **Phone to a nearby AirPlay or DLNA TV** ([ADR 201](../adr/0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md)) | the same brain asked for **HLS** with the screen the device's model gives (`CastScreen.of(model)`: an LG's model gives the LG profile, a device with no model the generic one) | same, columns **LG over HLS** and **unnamed TV over HLS** | JVM; the phone-side `DlnaControl` and `AirPlayControl` were verified against the real LG on 1 Dec by ADR 201 with Apple's test stream and Totum's own AVC + AAC HLS, **not with this corpus** |
| **Pi to the LG, the Ultra, Kodi, Kodi's DLNA, AirPlay to the LG** | `pi-cast-matrix.py` on the real Pi: one column per target, the real `/targets/queue` API | the harness | **run on the Pi on 2 Dec for `lg-tv`, `living-room`, `lg-airplay` and, that evening, `kodi` and `kodi-dlna` (27 core files)**: see "What the real Pi targets did" |
| **Pi to the Bluetooth soundbar** (`00005e0053a4`) | the Pi's two sound paths, laptop ffmpeg 6.1.1 and mpv 0.37, plus a harness column | `pi-sound-check.py`, the harness | the decode is measured; the speaker is not (the harness column was not run on 2 Dec) |
| **Kodi on the Fire Stick** | the brain's Kodi screen over HLS (what its own decoders do is not known here) | brain column Kodi; harness column `kodi` | JVM, plus the real Fire Stick run of 2 Dec evening (24 of 27 core files ✅, VP9 and AV1 sound only). **Since 3 Dec (ADR 205) Kodi's screen gains AV1 and its format is `HLS_FFMPEG`, so VP9 and AV1 files are cut for it; the JVM column below is the brain's answer for the other six screens and for Kodi before ADR 205** |
| **The PC screen in a browser** | the brain with the four 8-bit probes `screen.html` reports | brain column PC | JVM; **no browser was run** (so Shaka and the browser's decoders are untested) |

## The corpus

`tools/formats/corpus.py` holds the table (id, recipe, why it is there) and `tools/formats/photos.py` the photo table;
`tools/formats/corpus-manifest.json` is what they say each file should be (a test keeps them equal). Every file is probed after it is
made and compared with its recipe, so an encoder that quietly produced another profile fails the run (89 files and 14 photos
verified on 28 Nov 2026, ffmpeg 6.1.1, ImageMagick 6.9.12 for the stills).

**Sources.** The picture is ffmpeg's `testsrc2` (it prints a clock). The sound is a steady tone replaced for 200 ms at the start of
every second by a tone an octave higher: left 440 Hz, right 523 Hz, ×1.5 for the Welsh track, ×2 for the French one, so a test can
tell channel and track by pitch. Clips are 20 s (the 4K file is 10 s); the biggest video is 14 MB. A photo is drawn by Pillow: a
gradient, four coloured corners and a big F that is asymmetric both ways, so a wrong rotation or a mirror shows at a glance.

| Group | Files |
|---|---|
| Containers (H.264 + AAC unless the container cannot) | MP4 faststart, MKV, MOV, MPEG-TS (AAC; AAC written like a broadcast recorder; AC-3), M2TS (192-byte packets), FLV, 3GP, AVI (XviD + MP3, XviD + AC-3), WMV/ASF, MPEG-2 PS, WebM (VP9 + Opus, VP8 + Vorbis) |
| Video | H.264 High 1080p (MKV, MP4), **H.264 High 10 (Hi10P)**, HEVC Main 8-bit (MKV, MP4 hvc1), **HEVC Main10** 1080p (MKV, MP4), HEVC Main10 **HDR10**, HEVC Main10 **4K** (10 s), AV1 8-bit (MP4, MKV), AV1 10-bit, VP9 profile 0 (WebM, MP4), VP9 **profile 2**, VP8, MPEG-4 ASP in MKV |
| Audio under H.264 | AAC-LC stereo, AAC 5.1, AC-3 2.0 and 5.1 (MKV, MP4), E-AC-3 5.1 (MKV, MP4), DTS core 5.1, TrueHD 5.1, Opus stereo and 5.1, Vorbis, MP3, FLAC, PCM |
| Audio only | MP3, M4A, ADTS AAC, Ogg Vorbis, Opus, FLAC, WAV, raw AC-3, raw E-AC-3, raw DTS |
| More than one audio track | English + Welsh (English first), Welsh first, a stereo Welsh track flagged default over an English 5.1 one, E-AC-3 5.1 en + AC-3 5.1 cy + AAC fr, MP4 with two |
| Subtitles | SRT (en + cy), ASS, WebVTT, mov_text, **PGS** (made by `make_pgs.py`), an SRT sidecar |
| Frame rate | 23.976, 25, 29.97, 50, 60, **variable** |
| Real-world mixes | HEVC10 + DDP5.1 + SRT, H.264 + DD5.1, H.264 + DTS 5.1, HEVC10 + TrueHD + PGS, HEVC10 + three audio and three subtitle tracks, 2.40:1 `1920x800` |
| Awkward | **Tracks after cluster 1** and **Tracks after the last cluster** (diagnostics 187), an MKV with **no Cues**, Cues in front, an MKV of **unknown size**, an MP4 with **moov at the end**, a **fragmented** MP4, a **rotated** phone video, HEVC tagged `hev1` |
| Photos | JPEG (plain; 12 megapixel; progressive; **EXIF orientation 3, 6 and 8**), PNG with transparency, WebP still and **animated**, **animated GIF**, **animated PNG**, **AVIF**, **HEIC** (an HEVC still wrapped in HEIF by `make_heif.py`; ImageMagick's libheif reads it back), a **Google-style motion photo** (a JPEG whose XMP says a short MP4 follows it in the same file) |

**How diagnostics 187's layout is made.** ffmpeg and mkvmerge always write Tracks first, so `tools/formats/mkv_relayout.py` moves the
element in an ordinary file: the old Tracks becomes a Void of the same size (so the clusters before it do not move), the Tracks is
written after cluster 1 or after the last cluster, the later clusters' Cue positions are rewritten, the SeekHead is rebuilt to point at
everything's new place (in 8-byte positions) and the Segment's size is rewritten. ffmpeg, mkvinfo and Media3 all read the result; the
frames are the same bytes. 13 unit tests build a synthetic file and check the order, the SeekHead, the Cues and that the clusters are
untouched.

**What the laptop's ffmpeg (6.1.1), ImageMagick and Pillow cannot make, and why.**

| Not made | Why | What stands in |
|---|---|---|
| **E-AC-3 7.1, Atmos (E-AC-3 JOC)** | ffmpeg's `eac3` encoder stops at 5.1 (an attempt at 7.1 came out as 5.0) and cannot write object metadata | E-AC-3 5.1. Dewi's real Atmos/DDP 7.1 files are the case still to test: `pi-cast-matrix.py` is run on the Pi, where he can add one of his own to a copy of the corpus |
| **TrueHD 7.1, TrueHD Atmos** | the `truehd` encoder stops at 5.1(side) | TrueHD 5.1 |
| **DTS-HD MA, DTS:X** | the `dca` encoder writes a DTS core only | DTS core 5.1 |
| **Dolby Vision** | no encoder, no RPU writer | HDR10 HEVC |
| **VobSub (DVD bitmap subtitles)** | ffmpeg's `dvdsub` encoder takes bitmaps, not text | PGS (bitmap) |
| **Interlaced, anamorphic, multi-angle** | not asked for | none |
| **Apple Live Photo** | a HEIC plus a separate MOV, paired by an identifier Apple's software writes | the Google motion photo (one file) |
| **JPEG XL, RAW (DNG, CR2)** | not asked for; Android decodes neither | none |
| **HEIC from a real camera** (tiles, a thumbnail, Exif, a depth map) | the corpus HEIC is one HEVC image item; an iPhone's is a grid of tiles | the single-item HEIC: it proves the decoder path, not every camera |

## How to run it

```bash
tools/formats/make-corpus.sh                                   # ~4 minutes, ~370 MB, ~/claude-tasks/format-corpus
./gradlew :core:playback:assembleDebugAndroidTest              # once
tools/formats/run-phone-matrix.sh                              # the emulator, ~7 minutes; PHONE_SERIAL=<serial> for a real phone
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest     # once
tools/formats/run-phone-route-matrix.sh                        # the emulator, ~5 minutes
TOTUM_FORMAT_CORPUS=$HOME/claude-tasks/format-corpus ./gradlew :core:cast:test --tests '*FormatCorpusCastBrainTest'   # ~4 minutes
python3 tools/formats/pi-sound-check.py                        # ~3 minutes
tools/formats/pi-cast-matrix.py   # on the Pi: see "The Pi harness" below
python3 tools/formats/render_results.py CORPUS phone-matrix.json cast-brain-matrix.json phone-route-matrix.json OUT docs/features/format-support.md
```

When a file fails with an exception the matrix cannot place, **run it again with a control** before blaming a layer:
`PLAIN=true tools/formats/run-phone-matrix.sh CORPUS OUT c-ts` plays it with Media3's own extractors and data source and none of Totum's wrappers, and
`PLAIN=extractors …` adds only Totum's extractor wrappers (`totumExtractors()`). That is how the MPEG-TS failure was pinned on `StampsFrameRate`.

The direct phone matrix installs a separate app (`com.dewijones92.totum.playback.test`) with `adb install -r` and runs it with
`am instrument`; Totum itself is never touched, so the YouTube sign-in is safe. The On-this-phone run **does** install this tree's
`app-debug.apk` over Totum with `-r` (data kept, never `pm clear`; the sign-in file was present before and after) because its test
runs in Totum's own process, with the app's real `MediaStorePhoneSource`, Coil loader and `AndroidScreenPictures`. It pushes the
corpus to the phone's shared storage (`Download/format-corpus` for videos and sounds, `Pictures/format-corpus` for photos), asks
MediaStore to scan the volume and leaves the files there, so they show in the emulator's **📱 On this phone** page afterwards. Without a
corpus on the device both tests skip at once, so CI never measures anything with them. The On-this-phone test waits up to 4 minutes for
MediaStore only when the folder is on the device, and its skip message says whether the folder was missing or MediaStore listed nothing in it.

## What the code does today, path by path

Line numbers are for `main` at 4730fa83 (2 Dec 2026), which carries the 28 Nov MKV SeekHead, relayed-HLS captions and Jellyfin subtitle fixes,
[ADR 200](../adr/0200-software-ffmpeg-audio-decoder-for-dolby-and-dts.md) (Dolby and DTS decode in software on the phone), the one-pass
embedded-subtitle extraction in `EmbeddedSubtitles.kt` and [ADR 201](../adr/0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) (the phone's own DLNA and AirPlay casting and
Wi-Fi discovery), plus this change. **The phone measurements further down were taken before ADR 200 landed** (28 Nov, see the note at the top of "Results").

### (a) The phone's own player

| Piece | What it is | Where |
|---|---|---|
| Containers | Media3 1.11.1 `DefaultExtractorsFactory` (MP4, fragmented MP4, Matroska/WebM, TS, PS, AVI, FLV, Ogg, MP3, AAC ADTS, AC-3, AC-4, AMR, FLAC, WAV, MIDI), plus `media3-exoplayer-hls` and `-dash`. No ASF/WMV extractor | `PlaybackService.kt:961` (`playbackSources`), `libs.versions.toml:61-67` |
| `totumExtractors()` | wraps **every** extractor in `StampsFrameRate` (ADR 139), the AVI extractor in `FramedAvi` (re-frames MP3 stored as a byte stream, ADR 87) and the Matroska extractor in `TracksFromTheSeekHead` (reads Tracks the SeekHead puts after the first Cluster, ADR 223; Media3 1.11 does this too); the three share `DelegatingExtractor` | `AviMp3Framing.kt:28`, `:50-51`, `FrameRateStamp.kt:55` |
| Video decoders | `MediaCodecVideoRenderer` only, platform decoders: **no software video decoder** (the FFmpeg module of ADR 200 is audio only); decoder fallback is Media3's default (off); AV1 sample-dependency parsing on | `AudioChain.kt:77-99` |
| Audio decoders | **Since ADR 200 (29 Nov): AC-3, E-AC-3 (incl. JOC/Atmos), DTS, DTS-HD and TrueHD decode in software through `FfmpegAudioRenderer`** (the `nextlib-media3ext` FFmpeg library, 16-bit PCM into the same `HeardSilenceAudioSink` as every other track, so skip silence, boost and speed apply). `ffmpegPreferredAudioSelector` withholds those six MIME types from `MediaCodec` when FFmpeg supports them and neither a secure nor a tunnelling decoder is asked for. Everything else (AAC, Opus, MP3, Vorbis, FLAC, PCM) stays on the platform `MediaCodecAudioRenderer`, and FFmpeg is also the fallback for a format `MediaCodec` lacks. ADR 200 lists the library's decoders as `ac3 eac3 dca truehd mlp aac opus vorbis flac alac mp3`: MP2 decodes too (the 2 Dec re-run: `c-mpg` gives sound); **WMA does not**, and inside an MKV Media3 calls it an unknown format. Passthrough to an HDMI/USB sink is Media3's default and depends on what that sink reports | `AudioChain.kt:46-75`, `AudioDecoderRouting.kt:13-47`, ADR 200 |
| Track choice | **audio: no preferred language is set anywhere** (`setPreferredAudioLanguage` appears nowhere in the code), so Media3 takes the default-flagged track, else the first it can decode; text by `applySubtitleLanguage` (on in English, off sticks, `setSelectUndeterminedTextLanguage`) | `Media3PlaybackController.kt:1124-1148` |
| Subtitles in the file | whatever Media3's extractors turn into cues (SRT, ASS/SSA, WebVTT, mov_text, PGS) | measured below |
| YouTube | the resolver offers only codec families the phone's `MediaCodecList` can decode at that height, hardware first (software AV1 is ranked last, not withheld: only downloads refuse it, ADR 204); 10-bit, 4:2:2 and 4:4:4 are asked about since 24 Dec (ADR 194) | `PlatformVideoCodecSupport.kt`, `VideoCodecSupport.kt` |
| What the user is told | a decoder that cannot start becomes a toast with the reason and a way out (ADR 194, `PlaybackProblem`); a file with no tracks becomes "this file's track list is at its end, so this phone can't read it" (`NoTracksWatch`, ADR 164/179/223: since 8 Dec it speaks even while the clock runs, unless the controller cannot read tracks); a **picture whose sound has no decoder** says so once, "🔇 “X” plays without sound: no decoder for … on this phone", and keeps a strip while it plays; when another track plays in its place the toast names both (`SoundDecoderWatch`, ADR 258, 24 Dec; it was silent when the tables below were measured) | |

**Unknown here:** the Pixel 7's `MediaCodecList` (the emulator has 38 decoders, a Pixel has more), whether it has an E-AC-3 decoder
(report 217 says not, or not one that works), whether it passes AC-3/E-AC-3 through to a sink, and Hi10P/HEVC Main10 hardware
behaviour. `run-phone-matrix.sh` with `PHONE_SERIAL=` records all of it.

### (b) Downloads

| Source | What is written | Format handling | Where |
|---|---|---|---|
| YouTube video | yt-dlp's selector `bv*+ba/b` (height-capped, preferred audio language, codecs the phone cannot decode excluded, ADR 127), merged by the **bundled remux-only ffmpeg** (no decoders or encoders) | yt-dlp picks the container (MP4 or MKV/WebM by codec); no transcode | `EngineDownloadStrategy.kt:112-128`, CLAUDE.md "ffmpeg IS bundled" |
| YouTube audio | the stream's own bytes through the playback tee (ADR 186), else `ba[language^=…]/ba`, else the app's signed-in route, and only when none has a sound by itself the smallest film that has one (ADR 345) | as YouTube sends it | `Downloads.kt` in `:core:video` (`videoAndPodcastDownloads`), `SoundSelector.kt`, `TeeDownloadStrategy.kt` |
| Podcast enclosure, a torrent's file, a Pi file | the bytes exactly as served (`.part`, then rename), resumable | **no inspection and no conversion**: whatever container and codecs the torrent has are what lands, playable or not | `HttpDownloadStrategy.kt:44-117` |
| At home (the Pi fetches) | the app's own routes on the Pi, with the **phone's decoder list** (`PhoneDecoder`) choosing the YouTube format | same | `PlatformVideoCodecSupport.kt:62-67`, ADR 110 |
| Filing at home | a finished torrent file is filed into Jellyfin; a late-Tracks MKV is remuxed with `ffmpeg -map 0 -c copy` and kept if it reads (ADR 168); nothing is transcoded | | `MkvRemux.kt`, `MkvLayout.kt` |

A download therefore never fixes a format: the file that cannot play from the stream cannot play from the disk either.
`EmbeddedSubtitles` copies the **SubRip and WebVTT** tracks out of a **downloaded** MKV (or `.media`) with ffmpeg, **all in one pass** since 29 Nov
(one `ffprobe`, then one `ffmpeg` writing every track, with a per-track fallback if that fails); ASS and image tracks (PGS, VobSub) are named in the log and
left (`EmbeddedSubtitles.kt`, `EmbeddedSubtitleWarmer.kt`). Only an MKV is looked at (`EmbeddedSubtitles.supports`), so the `mov_text` track inside an MP4 is not extracted for a TV.

### (c) Phone to Chromecast / LG

One brain, `CastStreamServer` (ADR 156), decides what each screen is sent; the phone adds MediaCodec for the sound. A file on the phone (a
download, a torrent file on disk, or an **On this phone** file: see (f)) arrives as a `file:` address, so it takes the "file on this machine"
branch; a torrent stream, a Jellyfin film or a home copy arrives as `http:` and takes the "at an address" one.

| Step | Rule | Where |
|---|---|---|
| Is there a picture? | an `http` address by file name first: `mkv mp4 m4v mov webm avi ts 3gp` say video, `mp3 m4a m4b aac ogg oga opus wav flac` say sound (not probed), anything else is probed by its bytes; a `file:` address is always probed by its bytes | `Picture.kt:41-54`, `CastStreamServer.kt:925-935` |
| The probe | `VideoProbe` reads the first 64 KB: **EBML** is Matroska/WebM, **ftyp/styp/moov** is MP4 (this includes MOV and 3GP); since 24 Dec (ADR 258) a **video in MPEG-TS, M2TS, FLV, MPEG-PS, WMV or AVI** is recognised by its bytes (`UnsendableContainer`) and refused by name, "in the MPEG-TS container, which Totum can't send"; anything else is audio only: no picture, nothing refused | `VideoProbe.kt:11-24` |
| Matroska | only `V_MPEG4/ISO/AVC` and `V_MPEGH/ISO/HEVC`. **Since 28 Nov the Tracks (and Info) may be anywhere**: when they are not in the first 64 KB the SeekHead names them and they are fetched by a `Range` request (any source that answers ranges). **Still refused:** no SeekHead to say where, a source that will not give the range, **no Cues named by the SeekHead**, a Segment of unknown size, a compressed video track, a missing CodecPrivate. Any other video codec (VP9, VP8, AV1, MPEG-4 ASP, MPEG-2) is `UnreadableLayout` | `MkvVideo.kt:84-123` (`locate`, `rangeOf`), `:129-166` (`probe`), `:212-216` |
| MP4 | moov first and fragmented with a `sidx`: relayed by range; otherwise cut on demand by `Mp4Video`, **H.264 (`avc1`/`avc3`) and HEVC (`hvc1`/`hev1`) only** (`mp4v`, VP9, AV1 in a non-fragmented MP4 are refused). A fragmented stream's layout knows `avc1 avc3 av01 vp09 hev1 hvc1` and, for sound, `mp4a`, `Opus` | `Mp4Video.kt:70-97`, `:194`; `Mp4Layout.kt:80-87`, `:105-110` |
| Refused or unreadable | **a file on this machine** is repackaged whole by the bundled ffmpeg (`-map 0:v:0 -c copy`, to MP4 and then WebM) and probed again; **an address** (torrent, Jellyfin, home copy) has no such fallback: `refuse(...)` gives **sound only** and the strip says "📺 … can't show this video (…)" | `CastStreamServer.kt:275-290`, `:308-327`, `:359-366`, `VideoRemux.kt:9-36` |
| Is the screen able? | `CastScreen.canDecode(codec, height)`: the **family** (AV1/VP9/HEVC/AVC) and a height cap, **never the profile or bit depth**. HEVC Main10, H.264 High 10 and VP9 profile 2 all pass wherever their family passes. A family that is not in the screen's list (VP8, MPEG-4, MPEG-2, WMV) **passes**, because "unknown codecs are allowed through" | `CastScreen.kt:47-50`, `:94-107` |
| HDR | not looked at: an HDR10 file is sent like any HEVC; `docs/todos/hdr-casting.md` | |
| Sound | always decoded on the phone with `MediaCodec.createDecoderByType(<the track's mime>)`, mixed to **at most stereo** (`coerceIn(1, 2)`; `PcmDownmix` for 5.1), boosted and re-encoded to AAC in 4 s segments. **The first `audio/` track is the one cast** (no language, no channel count). A phone with no decoder for the mime fails each segment; `SoundDecoders.missing` turns that into the strip "🔇 pick another copy" | `MediaCodecAudioEngine.kt:45-63`, `:160-169`, `AudioTranscode.kt:87`, `SoundDecoders.kt`, `CastStreamServer.kt:393-402` |
| Subtitles | SRT/VTT sidecars; a **file on this machine**'s own tracks (SRT as WebVTT through ffmpeg); a **streamed torrent file**'s own tracks are not pulled out (`a streamed file's own subtitle tracks cannot be pulled out`: report 188); **since 28 Nov a Jellyfin item's own text subtitle streams are offered** (the Pi reads Jellyfin's WebVTT conversion; a picture stream such as PGS is skipped; the phone's own cast of a Jellyfin item is not done); **since 28 Nov a relayed YouTube HLS carries its caption tracks** as an `EXT-X-MEDIA:TYPE=SUBTITLES` group | `CastStreamServer.kt:603-638`, `EmbeddedSubtitles.kt`; `docs/features/casting.md` "Three real-device fixes of 28 November" |

`CastScreen` profiles (`CastScreen.kt:94-107`): **Chromecast Ultra** AVC, HEVC, VP9 to 1080p; **LG webOS / `OLED|QNED|NANO` models**
AVC to 1080p, HEVC and VP9 to 2160p; **any other model** AVC and VP9 to 1080p, H.264 first, **no HEVC** (ADR 179); **PC screen** whatever
the browser reports for 8-bit AVC/VP9/HEVC/AV1 profile 0 (`screen.html:278-304`); **AV1 is on no Cast screen**.

### (d) Pi to each target

The Pi uses the same `CastStreamServer` (ADR 156) with `FfmpegAudioEngine`, so rows (c) apply with two differences: **the Pi's ffmpeg decodes any
audio ffmpeg can**, and **its items are addresses, not files** (Jellyfin `Videos/<id>/stream?static=true`, a torrent's `/fetch/files`, a home copy), so
the no-fallback "address" rules above are the ones that apply (a home copy that is a file on the Pi's disk takes the file branch).

| Target | How it is driven | Picture | Sound | Where |
|---|---|---|---|---|
| **LG TV** (`lg-tv`, `192.168.0.219`, OLED65C24LA, built-in Chromecast) | `pychromecast`, DASH manifest | `CastScreen.of("OLED65C24LA")` matches the LG rule: AVC ≤1080p, HEVC/VP9 ≤2160p, **no AV1**. Measured 2026-10-21 through the relay: VP9 2160p plays; **AV1 errors at any size** (the TV decodes AV1 in its own apps, the Cast receiver does not, in that measurement); HEVC 1080p 8-bit plays (`hev1` and `hvc1`); **HEVC Main10 plays (2 Dec, the Pi harness: `v-hevc-main10-1080-mkv` and `real-hevc10-eac3-51` at ×1.0)**; VP9 in WebM and AV1 in MP4 gave sound only (the brain refuses them at an address) | Totum's AAC stereo 48 kHz | ADR 68, `CastScreen.kt:99-105` |
| **Chromecast Ultra** (`living-room`, `192.168.0.13`, HDMI_3, plugged into the LG: a separate column from the LG's own) | same | `contains("chromecast ultra")`: AVC, HEVC, VP9 **to 1080p**; measured 2026-10-21: VP9 2160p and AV1 error; HEVC 1080p plays; **HEVC Main10 plays at ×1.0 (2 Dec, the Pi harness, the same two files as the LG)**. **The model string the helper reports decides this**: ADR 179 says the phone's "Living Room TV" is a generic Chromecast (model `Chromecast`, H.264 first, no HEVC), so the first Pi run's log line `…: model=…` settles which profile `living-room` gets | same | ADR 68, ADR 179 |
| **Kodi on the Fire Stick** (`kodi`, HDMI_1) | Kodi JSON-RPC `Player.Open` of the brain's **HLS** | the brain says AVC/HEVC/VP9/AV1 ≤2160p, AVC ≤1080p, `known = false`; **its format is `HLS_FFMPEG` (ADR 205, 3 Dec): AVC and HEVC as before, and a VP9 or AV1 file is now cut into the same fMP4 playlist.** Before ADR 205 plain HLS narrowed it to AVC and HEVC in MP4, and the real stick gave sound only for the three VP9/AV1 files of the core set (2 Dec) although it decodes them. Still unchanged: a YouTube ladder (ranked as for HLS), `kodi-dlna`, Kodi in DASH mode | Totum's AAC | `KodiControl.kt`, `CastFormat.kt` (`HLS_FFMPEG`, `fileFamilies`) |
| **Kodi's DLNA renderer** (`kodi-dlna`), **AirPlay to the LG** (`lg-airplay`, once paired) | `CastFormat.HLS` through `DlnaControl` (now in `:core:cast`, ADR 201) / `PyCastControl` (pyatv helper); a device that lists no video gets `CastItem.soundOnly()`. **The LG is AirPlay video v2 only** (ADR 174, amended 28 Nov and 1 Dec: two upstream pyatv patches; verified live on 1 Dec with Apple's fMP4 HLS and Totum's own AVC + AAC HLS) | as Kodi's | as above | `CastDevices.kt:210-233`, ADR 174/175/201 |
| **Bluetooth soundbar** (`00005e0053a4`) | `mpv --no-video` on the Pi to the BlueZ sink | none | mpv plays the address itself (ffmpeg decodes anything: DTS, TrueHD, E-AC-3, Opus), unless skip silence or boost is on, when `ffmpeg -vn -ac 2 -ar 48000` feeds mpv PCM. Two paths, one answer on the corpus: both take the track flagged default (measured on all 6 multi-track files, `pi-sound-check.py`); with no flag ffmpeg takes the most channels and mpv the first; **neither looks at language** | `MpvPlayer.kt:80-97`, `ProcessedSound.kt:104-109` |
| A browser | DASH | as the PC screen's | as above | ADR 170 |

Every Pi path: **audio is always re-encoded to AAC stereo**; **no video is ever transcoded**; a picture that cannot be cut becomes sound only; the
audio track is ffmpeg's own pick (the default-flagged track, else the most channels), never the language (`ProcessedSound.kt:108` has no `-map`).
`pi-sound-check.py` ran the exact decode command and mpv on every file with ffmpeg 6.1.1 and mpv 0.37 (the Pi image's family): **every file decodes to
non-silent PCM** (DTS, TrueHD, E-AC-3, Opus, FLAC, PCM, MP2, WMA included), at its full length.

### (e) The PC screen

`screen.html` loads **Shaka Player 4.11.0 from jsDelivr** (a PC with no internet gets no page: `screen.html:8`), plays the same DASH manifest as a
TV, and reports what the browser can decode from four 8-bit probes (`avc1.640028`, `vp09.00.40.08`, `hvc1.1.6.L120.90`, `av01.0.08M.08`) with
`MediaCapabilities` at four sizes (`screen.html:278-304`, `ScreenLink.kt:356-365`). **10-bit and HDR are never probed**, so Edge is sent a HEVC Main10 or an
AV1 10-bit file as soon as 8-bit HEVC/AV1 says yes.

### (f) A file on the phone: 📱 On this phone ([ADR 176](../adr/0176-on-this-phone-is-a-source-behind-the-one-player.md), [phone-media.md](phone-media.md))

| Step | What it does | Where |
|---|---|---|
| What is listed | MediaStore decides. `MediaStorePhoneSource` queries `Video`, `Audio` and `Images` for the folder, with the columns `MediaStoreColumns.projection` names. A file MediaStore does not index in a collection is **not reachable from the app at all**; a row with no `_data` path is dropped (`toEntry` returns null) | `MediaStorePhoneSource.kt:27-66`, `MediaStorePlan.kt:131` |
| Which tab, which handle | the collection is the tab: a **Videos** row becomes `PlayHandle.LocalVideo(path)`, an **Audio** row `PlayHandle.Podcast(localPath = path)`, a photo is not playable. The id carries the path (`phone:<kind>:<ref>.<base64 path>`) | `PhoneMedia.kt:92-115` (`toPlayableOrNull`, `phoneHandle`) |
| Is there a picture? | by tab, never by looking inside: a Videos row is `Picture.YES`, an Audio row `Picture.NO`. An Audio-tab row holding a video plays as sound; a Videos-tab row holding only sound is offered Watch | `Picture.kt:10-11`, `PlayRoute.kt:137-150` |
| How it plays | `routeNow` takes the handle's own copy (`VideoFile` or `AudioFile`), and the controller builds the Media3 item from `File(path).toURI()`, **the same item the direct player matrix builds**. So once a file is listed, the player stage is the one in (a) | `PlayRoute.kt:137-150`, `Media3PlaybackController.kt:442` |
| Casting from the phone | the item's address is `file:`, so `CastStreams.urlFor` hands the brain a `file:` address and it takes the **"file on this machine"** branch of (c): probed by bytes, repackaged with ffmpeg when unreadable, subtitles from the file's own tracks. To a **nearby** DLNA or AirPlay TV (ADR 201) `CastStreams.urlForNearby` asks the same brain for `CastFormat.HLS` (or, for a home-only item away from home, the Pi's `/cast-out` HLS) | `CastStreams.kt:81-83`, `:108-119`, `CastStreamServer.kt:275-290` |
| To a Pi target | **never**: the Pi cannot reach a file only the phone holds, so Play on…, Send to… and the queue's redirect keep a phone file on the phone and say so | `TargetsRepository.kt:322-330` |

### (g) Photos on the phone

| Surface | What it does | Where |
|---|---|---|
| Grid | each cell is the platform's MediaStore thumbnail, `contentResolver.loadThumbnail` at the cell's size (64 to 1024 px), through Coil; the platform decodes it, so a format the phone cannot decode has no thumbnail | `PhotoGrid.kt:88`, `PhoneThumbnailFetcher.kt:41` |
| Viewer | `AsyncImage(model = entry.uri)`: Coil 3.6.3 loads the content address with its Android decoder. The build has `coil-compose` and `coil-network-okhttp` only (`app/build.gradle.kts:169-171`), **no `coil-gif` and no animated decoder**, so an animated GIF, WebP or APNG shows one still frame. EXIF orientation is Coil's default (applied) | `PhotoViewer.kt:211`, `app/build.gradle.kts:169-171` |
| Slideshow | the viewer advancing every 3, 5 or 10 s with the screen kept on: what the viewer shows, one picture at a time | `PhotoViewer.kt` |
| 🖥️ Show on a screen | the phone first makes a **JPEG of the photo at no more than 1920 px on its long edge, quality 88**, with `ImageDecoder` (so every format the platform decodes, rotated, flattened to a still), serves it with `SharedPictures` (`jpg`, `jpeg`, `png`, `webp`, `gif` by extension, but the file is always `.jpg`) and tells the page to show it. A photo the platform cannot decode shows nothing and logs why | `PhotoScreens.kt:52-55`, `ScreenPictures.kt:27-52`, `SharedPictures.kt:60-66`, `screen.html:258` |
| To a Chromecast or a Pi target | **not built**: [phone-media-follow-ups](../todos/phone-media-follow-ups.md) | |

### (h) ☁️ Google Photos: blocked on setup

**Not measured, and not set up here** (Dewi's instruction: do not try). Until the build has `totum.photosClientId` and `totum.photosClientSecret` the tab says
"⚙️ Google Photos needs one-off setup" and does nothing; the steps are in [phone-media.md](phone-media.md). What a pick brings back is **copied into the app's
own storage as an ordinary file** and listed in the same grid, so the copy goes through exactly the paths in (f) and (g): a copied video through (a), a copied
photo through the viewer and "Show on a screen". The thumbnail for a copy is the one difference: `ThumbnailUtils.createVideoThumbnail` / `createImageThumbnail` on the
file, not MediaStore (`PhoneThumbnailFetcher.kt:32-38`). **What to test once it is set up** (the corpus cannot stand in, because the file Google returns is
Google's to choose):

1. a plain JPEG, a HEIC, a PNG and a screenshot, a WebP, a GIF (animated), an AVIF if the account holds one, and a Google motion photo: what MIME type and size each comes back as, and whether Google has converted HEIC to JPEG;
2. an iPhone-style video (HEVC Main10 in a MOV), a 4K video, a slow-motion one and a long one (a 2 GB file) through the picker: does Google hand back the original or a transcoded MP4, and how long and how large is the copy;
3. each of those in the grid, the viewer, the slideshow and "Show on a screen", and each video through the player and the phone's own cast;
4. a file with no extension or an odd one: the copy's name decides `Picture` for casting.

## What happens to a format a path cannot handle

| Format | Phone player | Phone cast | Pi to a Chromecast/Kodi | Pi to the soundbar |
|---|---|---|---|---|
| E-AC-3 / AC-3 / DTS / TrueHD **with no phone decoder** | picture plays, **no sound, and a toast and strip say so** (ADR 258), unless the decoder is present but fails (then a toast, report 217) | strip "🔇 pick another copy" | plays (the Pi's ffmpeg) | plays |
| Container the brain cannot probe (AVI, TS, M2TS, FLV, MPEG-PS, WMV) | Media3 plays what it has an extractor for (WMV does not; M2TS is not recognised) | **sound only, and the strip names the container** (ADR 258); an XviD/AVI/AV1 *name* in a torrent result says so beforehand (`SoundOnlyByName`) | same: sound only, with the same sentence in its notice | plays |
| MKV with VP9/AV1/MPEG-4/MPEG-2 video | plays if the phone decodes it | a **file**: repackaged by ffmpeg, then `shows()` decides; an **address**: sound only, "in a format Totum cannot read" | address: sound only | plays |
| MKV whose Tracks are past 64 KB | Media3's Matroska reader **gives no tracks** (measured below), so nothing plays; **since 8 Dec (ADR 223) `TracksFromTheSeekHead` reads the Tracks the SeekHead names first, so it plays** (a late-Tracks MKV whose SeekHead names no Tracks is still told, not played) | read through the SeekHead by range since 28 Nov (measured below); refused only without a SeekHead or ranges | same | plays (ffmpeg follows the SeekHead) |
| HEVC Main10, H.264 Hi10P, VP9 profile 2 | the phone's decoder decides; a refusal is a toast | **sent**, because only the family is checked; the screen's decoder decides | **sent** | n/a |
| Second language track | Media3's language/default rules (measured below) | the first `audio/` track, always | the default-flagged track (ffmpeg), never the language | the default-flagged track (mpv and ffmpeg agree) |
| Embedded subtitles of a streamed torrent file | shown by the phone | **never reach the TV** (report 188) | never; a Jellyfin item's text subtitles do since 28 Nov | n/a |
| A photo in HEIC / AVIF / animated | see the photo results below | `Show on a screen` converts it to a still JPEG | not built | n/a |

## Results

Everything below is generated from the result files by `render_results.py`; the sentences between the tables are written by hand.

**Which build each table is from.**

| Table | Measured | Against |
|---|---|---|
| The phone's own player, and 📱 On this phone | 28 Nov 2026, `totum-api35` | `main` at f624d5b1, **before ADR 200**: the emulator's own `MediaCodecList` was the only audio decoder source |
| What the cast brain sends | 2 Dec 2026, the JVM | `main` at 4730fa83 (after ADR 200 and 201). All 890 rows measured on 28 Nov for the first five screens came out **identical** on this tree (compared row by row), so the 28 Nov brain findings hold; the two HLS screens are new |

**The phone tables could not be re-run after the merge**: `totum-api35` was not running on 2 Dec and a builder never boots it (hard stop 2). Because ADR 200 sends
AC-3, E-AC-3, DTS, DTS-HD and TrueHD through FFmpeg, **the 11 "🖼️ picture, no sound" rows and the 3 failing audio-only Dolby/DTS rows below are expected to change**; which of
them now play, and whether the software decoder keeps up with 5.1 and with the 4K file, is **not known**. The command that settles it is in "How to run it" (about 12 minutes).

### The phone's own player, direct

<!-- BEGIN device -->
Device: `sdk_gphone64_x86_64`, Android 15 (API 35), ranchu, Media3 1.10.1, **38 decoders** (an emulator).

| Profile | Decoders whose `MediaCodecInfo` lists it |
|---|---|
| H.264 High 10 | **none** |
| HEVC Main 10 | **none** |
| VP9 Profile 2 | c2.goldfish.vp9.decoder, c2.android.vp9.decoder, OMX.google.vp9.decoder |
| AV1 Main 10 | c2.android.av1-dav1d.decoder, c2.android.av1.decoder |
| MPEG-4 ASP | **none** |

HEVC decoders that take 3840x2160: c2.goldfish.hevc.decoder, c2.android.hevc.decoder, OMX.google.hevc.decoder.

Audio decoders present: `audio/3gpp`, `audio/amr-wb`, `audio/flac`, `audio/g711-alaw`, `audio/g711-mlaw`, `audio/mp4a-latm`, `audio/mpeg`, `audio/opus`, `audio/raw`, `audio/vorbis`.
<!-- END device -->

<!-- BEGIN phone-matrix -->
| File | What it is | Result | Why |
|---|---|---|---|
| `c-mp4-faststart` | h264 High 1280x720 + aac 2ch | ✅ plays |  |
| `c-mkv` | h264 High 1280x720 + aac 2ch | ✅ plays |  |
| `c-mov` | h264 High 1280x720 + aac 2ch | ✅ plays |  |
| `c-ts` | h264 High 1280x720 + aac 2ch | ❌ fails | +133ms ERROR_CODE_IO_UNSPECIFIED: ExoPlaybackException: Source error <- UnexpectedLoaderException: Unexpected ArrayIndexOutOfBoundsException: src.leng |
| `c-ts-cbr` | h264 High 1280x720 + aac 2ch | ❌ fails | +93ms ERROR_CODE_IO_UNSPECIFIED: ExoPlaybackException: Source error <- UnexpectedLoaderException: Unexpected ArrayIndexOutOfBoundsException: src.lengt |
| `c-ts-ac3` | h264 High 1280x720 + ac3 2ch | ❌ fails | +98ms ERROR_CODE_IO_UNSPECIFIED: ExoPlaybackException: Source error <- UnexpectedLoaderException: Unexpected ArrayIndexOutOfBoundsException: src.lengt |
| `c-m2ts` | h264 High 1280x720 + ac3 6ch | ❌ fails | the container gave the player no tracks; +770ms ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED: ExoPlaybackException: Source error <- UnrecognizedInputForma |
| `c-flv` | h264 High 1280x720 + aac 2ch | ✅ plays |  |
| `c-3gp` | h264 High 640x360 + aac 2ch | ✅ plays |  |
| `c-avi-xvid-mp3` | mpeg4 Advanced Simple Profile 1280x720 + mp3 2ch | ✅ plays |  |
| `c-avi-xvid-ac3` | mpeg4 Advanced Simple Profile 1280x720 + ac3 6ch | 🖼️ picture, no sound |  |
| `c-wmv` | wmv2  1280x720 + wmav2 2ch | ❌ fails | the container gave the player no tracks; +735ms ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED: ExoPlaybackException: Source error <- UnrecognizedInputForma |
| `c-mpg` | mpeg2video Main 1280x720 + mp2 2ch | 🔈 sound, no picture |  |
| `c-webm-vp9-opus` | vp9 Profile 0 1280x720 + opus 2ch | ✅ plays |  |
| `c-webm-vp8-vorbis` | vp8  1280x720 + vorbis 2ch | ✅ plays |  |
| `v-h264-high-1080-mkv` | h264 High 1920x1080 + aac 2ch | ✅ plays |  |
| `v-h264-high-1080-mp4` | h264 High 1920x1080 + aac 2ch | ✅ plays |  |
| `v-h264-hi10p-1080` | h264 High 10 1920x1080 + aac 2ch | ✅ plays | video track video/avc avc1.6E0028 is EXCEEDS_CAPABILITIES (decoders: c2.goldfish.h264.decoder, c2.android.avc.decoder) |
| `v-hevc-main-1080-mkv` | hevc Main 1920x1080 + aac 2ch | ✅ plays |  |
| `v-hevc-main-1080-mp4` | hevc Main 1920x1080 + aac 2ch | ✅ plays |  |
| `v-hevc-main10-1080-mkv` | hevc Main 10 1920x1080 + aac 2ch | ❌ fails | video track video/hevc hvc1.2.4.L120.90 is EXCEEDS_CAPABILITIES (decoders: c2.goldfish.hevc.decoder, c2.android.hevc.decoder); +135ms video codec erro |
| `v-hevc-main10-1080-mp4` | hevc Main 10 1920x1080 + aac 2ch | ❌ fails | video track video/hevc hvc1.2.4.L120.90 is EXCEEDS_CAPABILITIES (decoders: c2.goldfish.hevc.decoder, c2.android.hevc.decoder); +150ms video codec erro |
| `v-hevc-main10-hdr10-1080` | hevc Main 10 1920x1080 + aac 2ch | ❌ fails | video track video/hevc hvc1.2.4.L120.90 is EXCEEDS_CAPABILITIES (decoders: c2.goldfish.hevc.decoder, c2.android.hevc.decoder); +133ms video codec erro |
| `v-hevc-main10-4k-mkv` | hevc Main 10 3840x2160 + aac 2ch | ❌ fails | video track video/hevc hvc1.2.4.L150.90 is EXCEEDS_CAPABILITIES (decoders: c2.goldfish.hevc.decoder, c2.android.hevc.decoder); +139ms video codec erro |
| `v-av1-1080-mp4` | av1 Main 1920x1080 + aac 2ch | ✅ plays |  |
| `v-av1-1080-mkv` | av1 Main 1920x1080 + aac 2ch | ✅ plays |  |
| `v-av1-10bit-1080-mkv` | av1 Main 1920x1080 + aac 2ch | ✅ plays |  |
| `v-vp9-p0-1080-webm` | vp9 Profile 0 1920x1080 + opus 2ch | ✅ plays |  |
| `v-vp9-p2-1080-webm` | vp9 Profile 2 1920x1080 + opus 2ch | ✅ plays |  |
| `v-vp9-p0-720-mp4` | vp9 Profile 0 1280x720 + aac 2ch | ✅ plays |  |
| `v-vp8-720-webm` | vp8  1280x720 + vorbis 2ch | ✅ plays |  |
| `v-mpeg4asp-720-mkv` | mpeg4 Advanced Simple Profile 1280x720 + aac 2ch | ✅ plays |  |
| `a-aac-lc-stereo-mp4` | h264 High 640x360 + aac 2ch | ✅ plays |  |
| `a-aac-51-mp4` | h264 High 640x360 + aac 6ch | ✅ plays |  |
| `a-ac3-20-mkv` | h264 High 640x360 + ac3 2ch | ✅ plays |  |
| `a-ac3-51-mkv` | h264 High 640x360 + ac3 6ch | ✅ plays |  |
| `a-ac3-51-mp4` | h264 High 640x360 + ac3 6ch | ✅ plays |  |
| `a-eac3-51-mkv` | h264 High 640x360 + eac3 6ch | ✅ plays |  |
| `a-eac3-51-mp4` | h264 High 640x360 + eac3 6ch | ✅ plays |  |
| `a-dts-51-mkv` | h264 High 640x360 + dts 6ch | ✅ plays |  |
| `a-truehd-51-mkv` | h264 High 640x360 + truehd 6ch | ✅ plays |  |
| `a-opus-2-mkv` | h264 High 640x360 + opus 2ch | ✅ plays |  |
| `a-opus-51-mkv` | h264 High 640x360 + opus 6ch | ✅ plays |  |
| `a-vorbis-mkv` | h264 High 640x360 + vorbis 2ch | ✅ plays |  |
| `a-mp3-mkv` | h264 High 640x360 + mp3 2ch | ✅ plays |  |
| `a-flac-mkv` | h264 High 640x360 + flac 2ch | ✅ plays |  |
| `a-pcm-mkv` | h264 High 640x360 + pcm_s16le 2ch | ✅ plays |  |
| `ao-mp3` | mp3 2ch | ✅ plays |  |
| `ao-m4a-aac` | aac 2ch | ✅ plays |  |
| `ao-aac-adts` | aac 2ch | ✅ plays |  |
| `ao-ogg-vorbis` | vorbis 2ch | ✅ plays |  |
| `ao-opus` | opus 2ch | ✅ plays |  |
| `ao-flac` | flac 2ch | ✅ plays |  |
| `ao-wav` | pcm_s16le 2ch | ✅ plays |  |
| `ao-ac3` | ac3 6ch | ✅ plays |  |
| `ao-eac3` | eac3 6ch | ✅ plays |  |
| `ao-dts` | dts 6ch | ❌ fails | the container gave the player no tracks; +487ms ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED: ExoPlaybackException: Source error <- UnrecognizedInputForma |
| `m-aac-eng-cym` | h264 High 640x360 + aac 2ch + aac 2ch | ✅ plays |  |
| `m-cym-first` | h264 High 640x360 + aac 2ch + aac 2ch | ✅ plays |  |
| `m-eac3-ac3-aac` | h264 High 640x360 + eac3 6ch + ac3 6ch + aac 2ch | ✅ plays |  |
| `m-stereo-default-51-second` | h264 High 640x360 + aac 2ch + eac3 6ch | ✅ plays |  |
| `m-mp4-two-audio` | h264 High 640x360 + aac 2ch + aac 2ch | ✅ plays |  |
| `s-srt-mkv` | h264 High 640x360 + aac 2ch + srt + srt | ✅ plays |  |
| `s-ass-mkv` | h264 High 640x360 + aac 2ch + ass | ✅ plays |  |
| `s-webvtt-mkv` | h264 High 640x360 + aac 2ch + webvtt | ✅ plays |  |
| `s-mov_text-mp4` | h264 High 640x360 + aac 2ch + mov_text | ✅ plays |  |
| `s-pgs-mkv` | h264 High 640x360 + aac 2ch + pgs | ✅ plays |  |
| `s-sidecar` | h264 High 640x360 + aac 2ch | ✅ plays |  |
| `r-23976` | h264 High 640x360 + aac 2ch | ✅ plays |  |
| `r-25` | h264 High 640x360 + aac 2ch | ✅ plays |  |
| `r-2997` | h264 High 640x360 + aac 2ch | ✅ plays |  |
| `r-50` | h264 High 640x360 + aac 2ch | ✅ plays |  |
| `r-60` | h264 High 640x360 + aac 2ch | ✅ plays |  |
| `r-vfr` | h264 High 640x360 + aac 2ch | ✅ plays |  |
| `real-hevc10-eac3-51` | hevc Main 10 1920x1080 + eac3 6ch + srt | ❌ fails | video track video/hevc hvc1.2.4.L120.90 is EXCEEDS_CAPABILITIES (decoders: c2.goldfish.hevc.decoder, c2.android.hevc.decoder); +211ms video codec erro |
| `real-h264-ac3-51` | h264 High 1920x1080 + ac3 6ch + srt | ✅ plays |  |
| `real-h264-dts-51` | h264 High 1920x1080 + dts 6ch + srt | ✅ plays |  |
| `real-hevc10-truehd-51` | hevc Main 10 1920x1080 + truehd 6ch + pgs | ❌ fails | video track video/hevc hvc1.2.4.L120.90 is EXCEEDS_CAPABILITIES (decoders: c2.goldfish.hevc.decoder, c2.android.hevc.decoder); +173ms video codec erro |
| `real-hevc10-everything` | hevc Main 10 1920x1080 + eac3 6ch + ac3 6ch + aac 2ch + srt + srt + pgs | ❌ fails | video track video/hevc hvc1.2.4.L120.90 is EXCEEDS_CAPABILITIES (decoders: c2.goldfish.hevc.decoder, c2.android.hevc.decoder); +145ms video codec erro |
| `real-scope-1920x800` | hevc Main 1920x800 + ac3 6ch | ✅ plays |  |
| `odd-mkv-tracks-after-cluster1` | h264 High 1280x720 + aac 2ch + srt | ❌ fails | the container gave the player no tracks |
| `odd-mkv-tracks-end` | h264 High 1280x720 + aac 2ch + srt | ❌ fails | the container gave the player no tracks |
| `odd-mkv-no-cues` | h264 High 1280x720 + aac 2ch | ✅ plays |  |
| `odd-mkv-cues-front` | h264 High 1280x720 + aac 2ch | ✅ plays |  |
| `odd-mkv-unknown-size` | h264 High 1280x720 + aac 2ch | ✅ plays |  |
| `odd-mp4-moov-end` | h264 High 1280x720 + aac 2ch | ✅ plays |  |
| `odd-mp4-fragmented` | h264 High 1280x720 + aac 2ch | ✅ plays |  |
| `odd-mp4-rotated-90` | h264 High 640x360 + aac 2ch | ✅ plays |  |
| `odd-mp4-hevc-hev1` | hevc Main 640x360 + aac 2ch | ✅ plays |  |

Totals: ✅ plays 72, ❌ fails 15, 🖼️ picture, no sound 1, 🔈 sound, no picture 1
<!-- END phone-matrix -->

### What the cast brain sends

The columns are the screens the brain was asked for: **LG** (the LG's built-in Chromecast, DASH), **Ultra** (Chromecast Ultra, DASH), **generic** (any other Chromecast
model, DASH), **Kodi** (the Fire Stick's Kodi, HLS), **PC** (a browser that reports AVC, HEVC, VP9 and AV1 profile 0, DASH), **LG/HLS** (the same LG reached by
AirPlay or DLNA, which are fed HLS, if the device reports the model the LG does) and **TV/HLS** (an AirPlay or DLNA TV that reports no model, so the generic profile).

<!-- BEGIN brain -->
**download on this machine**: 46 of the 79 files with a picture get it on every screen; the other 33:

| File | What it is | LG | Ultra | generic | Kodi | PC | LG/HLS | TV/HLS |
|---|---|---|---|---|---|---|---|---|
| `c-avi-xvid-ac3` | mpeg4 Advanced Simple Profile 1280x720 + ac3 6ch | all seven: 🔈 no picture found | | | | | | |
| `c-avi-xvid-mp3` | mpeg4 Advanced Simple Profile 1280x720 + mp3 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-flv` | h264 High 1280x720 + aac 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-m2ts` | h264 High 1280x720 + ac3 6ch | all seven: 🔈 no picture found | | | | | | |
| `c-mpg` | mpeg2video Main 1280x720 + mp2 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-ts` | h264 High 1280x720 + aac 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-ts-ac3` | h264 High 1280x720 + ac3 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-ts-cbr` | h264 High 1280x720 + aac 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-webm-vp8-vorbis` | vp8  1280x720 + vorbis 2ch | ✅ | ✅ | ✅ | 🔈 in a layout HLS cannot be cut from | ✅ | 🔈 in a layout HLS cannot be cut from | 🔈 in a layout HLS cannot be cut from |
| `c-webm-vp9-opus` | vp9 Profile 0 1280x720 + opus 2ch | ✅ | ✅ | ✅ | 🔈 720p · VP9 | ✅ | 🔈 720p · VP9 | 🔈 720p · VP9 |
| `c-wmv` | wmv2  1280x720 + wmav2 2ch | all seven: 🔈 no picture found | | | | | | |
| `odd-mkv-no-cues` | h264 High 1280x720 + aac 2ch | ✅ | ✅ | ✅ | 🔈 in a layout HLS cannot be cut from | ✅ | 🔈 in a layout HLS cannot be cut from | 🔈 in a layout HLS cannot be cut from |
| `odd-mkv-unknown-size` | h264 High 1280x720 + aac 2ch | ✅ | ✅ | ✅ | 🔈 in a layout HLS cannot be cut from | ✅ | 🔈 in a layout HLS cannot be cut from | 🔈 in a layout HLS cannot be cut from |
| `odd-mp4-fragmented` | h264 High 1280x720 + aac 2ch | ✅ | ✅ | ✅ | 🔈 in a layout HLS cannot be cut from | ✅ | 🔈 in a layout HLS cannot be cut from | 🔈 in a layout HLS cannot be cut from |
| `odd-mp4-hevc-hev1` | hevc Main 640x360 + aac 2ch | ✅ | ✅ | 🔈 360p · HEVC | ✅ | ✅ | ✅ | 🔈 360p · HEVC |
| `real-hevc10-eac3-51` | hevc Main 10 1920x1080 + eac3 6ch + srt | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `real-hevc10-everything` | hevc Main 10 1920x1080 + eac3 6ch + ac3 6ch + aac 2ch + srt + srt + pgs | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `real-hevc10-truehd-51` | hevc Main 10 1920x1080 + truehd 6ch + pgs | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `real-scope-1920x800` | hevc Main 1920x800 + ac3 6ch | ✅ | ✅ | 🔈 800p · HEVC | ✅ | ✅ | ✅ | 🔈 800p · HEVC |
| `v-av1-1080-mkv` | av1 Main 1920x1080 + aac 2ch | 🔈 1080p · AV1 | 🔈 1080p · AV1 | 🔈 1080p · AV1 | 🔈 1080p · AV1 | ✅ | 🔈 1080p · AV1 | 🔈 1080p · AV1 |
| `v-av1-1080-mp4` | av1 Main 1920x1080 + aac 2ch | 🔈 1080p · AV1 | 🔈 1080p · AV1 | 🔈 1080p · AV1 | 🔈 1080p · AV1 | ✅ | 🔈 1080p · AV1 | 🔈 1080p · AV1 |
| `v-av1-10bit-1080-mkv` | av1 Main 1920x1080 + aac 2ch | 🔈 1080p · AV1 | 🔈 1080p · AV1 | 🔈 1080p · AV1 | 🔈 1080p · AV1 | ✅ | 🔈 1080p · AV1 | 🔈 1080p · AV1 |
| `v-hevc-main-1080-mkv` | hevc Main 1920x1080 + aac 2ch | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `v-hevc-main-1080-mp4` | hevc Main 1920x1080 + aac 2ch | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `v-hevc-main10-1080-mkv` | hevc Main 10 1920x1080 + aac 2ch | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `v-hevc-main10-1080-mp4` | hevc Main 10 1920x1080 + aac 2ch | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `v-hevc-main10-4k-mkv` | hevc Main 10 3840x2160 + aac 2ch | ✅ | 🔈 2160p · HEVC | 🔈 2160p · HEVC | ✅ | ✅ | ✅ | 🔈 2160p · HEVC |
| `v-hevc-main10-hdr10-1080` | hevc Main 10 1920x1080 + aac 2ch | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `v-mpeg4asp-720-mkv` | mpeg4 Advanced Simple Profile 1280x720 + aac 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `v-vp8-720-webm` | vp8  1280x720 + vorbis 2ch | ✅ | ✅ | ✅ | 🔈 in a layout HLS cannot be cut from | ✅ | 🔈 in a layout HLS cannot be cut from | 🔈 in a layout HLS cannot be cut from |
| `v-vp9-p0-1080-webm` | vp9 Profile 0 1920x1080 + opus 2ch | ✅ | ✅ | ✅ | 🔈 1080p · VP9 | ✅ | 🔈 1080p · VP9 | 🔈 1080p · VP9 |
| `v-vp9-p0-720-mp4` | vp9 Profile 0 1280x720 + aac 2ch | ✅ | ✅ | ✅ | 🔈 720p · VP9 | ✅ | 🔈 720p · VP9 | 🔈 720p · VP9 |
| `v-vp9-p2-1080-webm` | vp9 Profile 2 1920x1080 + opus 2ch | ✅ | ✅ | ✅ | 🔈 1080p · VP9 | ✅ | 🔈 1080p · VP9 | 🔈 1080p · VP9 |

**at an address**: 46 of the 79 files with a picture get it on every screen; the other 33:

| File | What it is | LG | Ultra | generic | Kodi | PC | LG/HLS | TV/HLS |
|---|---|---|---|---|---|---|---|---|
| `c-avi-xvid-ac3` | mpeg4 Advanced Simple Profile 1280x720 + ac3 6ch | all seven: 🔈 no picture found | | | | | | |
| `c-avi-xvid-mp3` | mpeg4 Advanced Simple Profile 1280x720 + mp3 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-flv` | h264 High 1280x720 + aac 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-m2ts` | h264 High 1280x720 + ac3 6ch | all seven: 🔈 no picture found | | | | | | |
| `c-mpg` | mpeg2video Main 1280x720 + mp2 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-ts` | h264 High 1280x720 + aac 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-ts-ac3` | h264 High 1280x720 + ac3 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-ts-cbr` | h264 High 1280x720 + aac 2ch | all seven: 🔈 no picture found | | | | | | |
| `c-webm-vp8-vorbis` | vp8  1280x720 + vorbis 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `c-webm-vp9-opus` | vp9 Profile 0 1280x720 + opus 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `c-wmv` | wmv2  1280x720 + wmav2 2ch | all seven: 🔈 no picture found | | | | | | |
| `odd-mkv-no-cues` | h264 High 1280x720 + aac 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `odd-mkv-unknown-size` | h264 High 1280x720 + aac 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `odd-mp4-fragmented` | h264 High 1280x720 + aac 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `odd-mp4-hevc-hev1` | hevc Main 640x360 + aac 2ch | ✅ | ✅ | 🔈 360p · HEVC | ✅ | ✅ | ✅ | 🔈 360p · HEVC |
| `real-hevc10-eac3-51` | hevc Main 10 1920x1080 + eac3 6ch + srt | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `real-hevc10-everything` | hevc Main 10 1920x1080 + eac3 6ch + ac3 6ch + aac 2ch + srt + srt + pgs | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `real-hevc10-truehd-51` | hevc Main 10 1920x1080 + truehd 6ch + pgs | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `real-scope-1920x800` | hevc Main 1920x800 + ac3 6ch | ✅ | ✅ | 🔈 800p · HEVC | ✅ | ✅ | ✅ | 🔈 800p · HEVC |
| `v-av1-1080-mkv` | av1 Main 1920x1080 + aac 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `v-av1-1080-mp4` | av1 Main 1920x1080 + aac 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `v-av1-10bit-1080-mkv` | av1 Main 1920x1080 + aac 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `v-hevc-main-1080-mkv` | hevc Main 1920x1080 + aac 2ch | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `v-hevc-main-1080-mp4` | hevc Main 1920x1080 + aac 2ch | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `v-hevc-main10-1080-mkv` | hevc Main 10 1920x1080 + aac 2ch | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `v-hevc-main10-1080-mp4` | hevc Main 10 1920x1080 + aac 2ch | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `v-hevc-main10-4k-mkv` | hevc Main 10 3840x2160 + aac 2ch | ✅ | 🔈 2160p · HEVC | 🔈 2160p · HEVC | ✅ | ✅ | ✅ | 🔈 2160p · HEVC |
| `v-hevc-main10-hdr10-1080` | hevc Main 10 1920x1080 + aac 2ch | ✅ | ✅ | 🔈 1080p · HEVC | ✅ | ✅ | ✅ | 🔈 1080p · HEVC |
| `v-mpeg4asp-720-mkv` | mpeg4 Advanced Simple Profile 1280x720 + aac 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `v-vp8-720-webm` | vp8  1280x720 + vorbis 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `v-vp9-p0-1080-webm` | vp9 Profile 0 1920x1080 + opus 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `v-vp9-p0-720-mp4` | vp9 Profile 0 1280x720 + aac 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |
| `v-vp9-p2-1080-webm` | vp9 Profile 2 1920x1080 + opus 2ch | all seven: 🔈 in a format Totum cannot read for a TV | | | | | | |

The ten audio-only files get sound on every screen by design and are left out.
<!-- END brain -->

### 📱 On this phone: videos and sounds

<!-- BEGIN route-media -->
| File | MediaStore lists it under | MediaStore says | Readable by path | Row thumbnail | Route | Direct player | On this phone |
|---|---|---|---|---|---|---|---|
| `c-mp4-faststart.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `c-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `c-mov.mov` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `c-ts.ts` | video | video/mp2ts, 20.2 s | readable | 540x304 | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `c-ts-cbr.ts` | video | video/mp2ts, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `c-ts-ac3.ts` | video | video/mp2ts, 20.2 s | readable | 540x304 | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `c-m2ts.m2ts` | video | video/mp2ts, 20.2 s | readable | 540x304 | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `c-flv.flv` | video | video/x-flv, no duration | readable | none | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `c-3gp.3gp` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `c-avi-xvid-mp3.avi` | video | video/avi, no duration | readable | none | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `c-avi-xvid-ac3.avi` | video | video/avi, no duration | readable | none | LocalVideo VideoFile | 🖼️ picture, no sound | 🖼️ picture, no sound via VideoFile |
| `c-wmv.wmv` | video | video/x-ms-wmv, no duration | readable | none | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `c-mpg.mpg` | video | video/mpeg, no duration | readable | none | LocalVideo VideoFile | 🔈 sound, no picture | 🔈 sound, no picture via VideoFile |
| `c-webm-vp9-opus.webm` | video | video/webm, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `c-webm-vp8-vorbis.webm` | video | video/webm, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-h264-high-1080-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-h264-high-1080-mp4.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-h264-hi10p-1080.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-hevc-main-1080-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-hevc-main-1080-mp4.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-hevc-main10-1080-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | none | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `v-hevc-main10-1080-mp4.mp4` | video | video/mp4, 20.0 s | readable | none | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `v-hevc-main10-hdr10-1080.mkv` | video | video/x-matroska, 20.0 s | readable | none | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `v-hevc-main10-4k-mkv.mkv` | video | video/x-matroska, 10.0 s | readable | none | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `v-av1-1080-mp4.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-av1-1080-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-av1-10bit-1080-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-vp9-p0-1080-webm.webm` | video | video/webm, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-vp9-p2-1080-webm.webm` | video | video/webm, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-vp9-p0-720-mp4.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-vp8-720-webm.webm` | video | video/webm, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `v-mpeg4asp-720-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-aac-lc-stereo-mp4.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-aac-51-mp4.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-ac3-20-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-ac3-51-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-ac3-51-mp4.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-eac3-51-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-eac3-51-mp4.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-dts-51-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-truehd-51-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-opus-2-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-opus-51-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-vorbis-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-mp3-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-flac-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `a-pcm-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `ao-mp3.mp3` | audio | audio/mpeg, 20.0 s | readable | none | Podcast AudioFile | ✅ plays | ✅ plays via AudioFile |
| `ao-m4a-aac.m4a` | audio | audio/mp4, 20.0 s | readable | none | Podcast AudioFile | ✅ plays | ✅ plays via AudioFile |
| `ao-aac-adts.aac` | audio | audio/aac-adts, 20.0 s | readable | none | Podcast AudioFile | ✅ plays | ✅ plays via AudioFile |
| `ao-ogg-vorbis.ogg` | audio | audio/ogg, 20.0 s | readable | none | Podcast AudioFile | ✅ plays | ✅ plays via AudioFile |
| `ao-opus.opus` | audio | audio/ogg, 20.0 s | readable | none | Podcast AudioFile | ✅ plays | ✅ plays via AudioFile |
| `ao-flac.flac` | audio | audio/flac, 20.0 s | readable | none | Podcast AudioFile | ✅ plays | ✅ plays via AudioFile |
| `ao-wav.wav` | audio | audio/x-wav, 20.0 s | readable | none | Podcast AudioFile | ✅ plays | ✅ plays via AudioFile |
| `ao-ac3.ac3` | audio | audio/ac3, no duration | readable | none | Podcast AudioFile | ✅ plays | ✅ plays via AudioFile |
| `ao-eac3.eac3` | nothing | - | - | - | - | ✅ plays | ❌ not listed: On this phone cannot reach it |
| `ao-dts.dts` | audio | audio/vnd.dts, no duration | readable | none | Podcast AudioFile | ❌ fails | ❌ fails via AudioFile |
| `m-aac-eng-cym.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `m-cym-first.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `m-eac3-ac3-aac.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `m-stereo-default-51-second.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `m-mp4-two-audio.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `s-srt-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `s-ass-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `s-webvtt-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `s-mov_text-mp4.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `s-pgs-mkv.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `s-sidecar.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `r-23976.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `r-25.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `r-2997.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `r-50.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `r-60.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `r-vfr.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `real-hevc10-eac3-51.mkv` | video | video/x-matroska, 20.0 s | readable | none | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `real-h264-ac3-51.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `real-h264-dts-51.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `real-hevc10-truehd-51.mkv` | video | video/x-matroska, 20.0 s | readable | none | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `real-hevc10-everything.mkv` | video | video/x-matroska, 20.0 s | readable | none | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `real-scope-1920x800.mkv` | video | video/x-matroska, 20.0 s | readable | 540x225 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `odd-mkv-tracks-after-cluster1.mkv` | video | video/x-matroska, no duration | readable | none | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `odd-mkv-tracks-end.mkv` | video | video/x-matroska, no duration | readable | none | LocalVideo VideoFile | ❌ fails | ❌ fails via VideoFile |
| `odd-mkv-no-cues.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `odd-mkv-cues-front.mkv` | video | video/x-matroska, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `odd-mkv-unknown-size.mkv` | video | video/x-matroska, no duration | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `odd-mp4-moov-end.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `odd-mp4-fragmented.mp4` | video | video/mp4, no duration | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `odd-mp4-rotated-90.mp4` | video | video/mp4, 20.0 s | readable | 304x540 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
| `odd-mp4-hevc-hev1.mp4` | video | video/mp4, 20.0 s | readable | 540x304 | LocalVideo VideoFile | ✅ plays | ✅ plays via VideoFile |
<!-- END route-media -->

### 📱 On this phone: photos

<!-- BEGIN route-photos -->
| File | Made as | Listed | Grid thumbnail | Viewer and slideshow | Platform decoder | Show on a screen | Verdict |
|---|---|---|---|---|---|---|---|
| `p-jpeg.jpg` | jpeg 1600x1200 | image/jpeg | 400x300 | 1080x810 BitmapImage | 1600x1200 | 1600x1200 jpeg, 42279 bytes | ✅ shown |
| `p-jpeg-12mp.jpg` | jpeg 4032x3024 | image/jpeg | 576x432 | 1080x810 BitmapImage | 4032x3024 | 1920x1440 jpeg, 60828 bytes | ✅ shown |
| `p-jpeg-progressive.jpg` | jpeg 1600x1200 | image/jpeg | 400x300 | 1080x810 BitmapImage | 1600x1200 | 1600x1200 jpeg, 51446 bytes | ✅ shown |
| `p-jpeg-exif3.jpg` | jpeg 1600x1200, EXIF 3, shown 1600x1200 | image/jpeg | 400x300 | 1080x810 BitmapImage | 1600x1200 | 1600x1200 jpeg, 46311 bytes | ✅ shown |
| `p-jpeg-exif6.jpg` | jpeg 1600x1200, EXIF 6, shown 1200x1600 | image/jpeg | 300x400 | 1080x1440 BitmapImage | 1200x1600 | 1200x1600 jpeg, 56538 bytes | ✅ shown |
| `p-jpeg-exif8.jpg` | jpeg 1600x1200, EXIF 8, shown 1200x1600 | image/jpeg | 300x400 | 1080x1440 BitmapImage | 1200x1600 | 1200x1600 jpeg, 56635 bytes | ✅ shown |
| `p-png.png` | png 1200x800 | image/png | 600x400 | 1080x720 BitmapImage | 1200x800 | 1200x800 jpeg, 25348 bytes | ✅ shown |
| `p-webp.webp` | webp 1600x1200 | image/webp | 400x300 | 1080x810 BitmapImage | 1600x1200 | 1600x1200 jpeg, 44648 bytes | ✅ shown |
| `p-webp-anim.webp` | webp 480x320, 12 frames | image/webp | 480x320 | 1080x720 BitmapImage | 480x320 animated | 480x320 jpeg, 12705 bytes | ⚠️ one still frame only: Coil gave a BitmapImage, not an animation |
| `p-gif-anim.gif` | gif 480x320, 12 frames | image/gif | 480x320 | 1080x720 BitmapImage | 480x320 animated | 480x320 jpeg, 11331 bytes | ⚠️ one still frame only: Coil gave a BitmapImage, not an animation |
| `p-apng-anim.png` | apng 480x320, 12 frames | image/png | 480x320 | 1080x720 BitmapImage | 480x320 | 480x320 jpeg, 11490 bytes | ⚠️ one still frame only: Coil gave a BitmapImage, not an animation; the platform decodes it still too |
| `p-avif.avif` | avif 1600x1200 | image/avif | 400x300 | 1080x810 BitmapImage | 1600x1200 | 1600x1200 jpeg, 48436 bytes | ✅ shown |
| `p-heic.heic` | heic 1600x1200 | image/heic | 400x300 | 1080x810 BitmapImage | 1600x1200 | 1600x1200 jpeg, 46130 bytes | ✅ shown |
| `p-motion.jpg` | jpeg 1600x1200 | image/jpeg | 400x300 | 1080x810 BitmapImage | 1600x1200 | 1600x1200 jpeg, 43251 bytes | ⚠️ a still: the embedded video is not offered |
<!-- END route-photos -->

### Key findings

All of this is the **emulator** (38 decoders, API 35) and the **JVM**; the Pixel 7 will differ in everything that depends on a decoder.

1. **🔇 Picture, no sound, no message (phone player), as measured on 28 Nov, before ADR 200.** Eleven files with AC-3, E-AC-3, DTS or TrueHD sound played their picture and nothing else (`🖼️`), and the three audio-only files in those codecs failed (`ao-ac3`, `ao-eac3`, `ao-dts`): the emulator's `MediaCodecList` holds no `audio/ac3`, `audio/eac3`, `audio/vnd.dts` or `audio/true-hd` decoder. The app said nothing in the picture-plus-silence case (a toast exists only when a decoder is present and fails: ADR 194). **ADR 200 (29 Nov) changed this in the player** by decoding those types in software, and the re-run on 2 Dec confirmed it: every one of these rows now plays in the phone player. **What ADR 200 does not touch is the phone's own cast**: `AudioTranscode` still decodes with `MediaCodec.createDecoderByType`, so the cast of the same files from the phone, and to a nearby DLNA or AirPlay TV, still says "pick another copy" on a phone with no (or a failing) Dolby decoder (from the code, not run: the brain test uses a fake sound engine). A Pi target plays them (the Pi's ffmpeg decodes every file: `pi-sound-check.py`). A file with an AAC track beside the Dolby one (`m-eac3-ac3-aac`, `m-stereo-default-51-second`) plays the AAC track by itself.
2. **HEVC Main 10 does not start here (seven files)**, with `EXCEEDS_CAPABILITIES` from Media3's own check and then a `CodecException`: the emulator's HEVC decoders list no Main 10 profile. **That is the emulator, not Totum**, but the table above also shows why a capability list cannot be trusted alone: H.264 High 10 and MPEG-4 ASP list **no** decoder either and both play. Only the Pixel run settles 10-bit.
3. **A bug of ours: every MPEG-TS fails in the phone's own player.** (✅ Fixed 24 Dec 2026, ADR 139's amendment; the hypothesis at the end was right.) `c-ts`, `c-ts-cbr` and `c-ts-ac3` throw `ArrayIndexOutOfBoundsException: srcPos=-157`. Three controls separate the causes (`PLAIN=… tools/formats/run-phone-matrix.sh CORPUS OUT c-ts`): **plain Media3 with none of Totum's wrappers plays all three** (`PLAIN=true`); Totum's extractor wrappers on Media3's own data source **fail again** (`PLAIN=extractors`); the stream's video codec (H.264 four ways, HEVC, MPEG-2) and the muxing (CBR with PCR every 20 ms and repeated headers) change nothing. So it is `StampsFrameRate` (ADR 139), which wraps every extractor; the arithmetic in `FrameRateStampingTrack.sampleMetadata` goes negative when a TS reader has already written a frame's bytes before its format arrives (a hypothesis from the code, to be proved by a test written first).
4. **Matroska with Tracks at the end: the phone's player could not (fixed 8 Dec by ADR 223, finding 299; the lines below are the 28 Nov measurement), the cast brain now can.** `odd-mkv-tracks-after-cluster1` and `odd-mkv-tracks-end` give the player "no tracks" (report 187's file, on the phone itself), while the cast brain gets a picture on **all five screens, as a file and at an address**, since the 28 Nov SeekHead range fetch (the same two files were refused at an address before that merge). `odd-mkv-no-cues` and `odd-mkv-unknown-size` play on the phone; at an address the brain refuses both.
5. **Containers Media3 does not take:** `c-m2ts` (192-byte packets: "None of the available extractors"), `c-wmv` (no ASF extractor) and raw `ao-dts`; MPEG-PS `c-mpg` had no `audio/mpeg-L2` decoder here (it has since ADR 200). FLV, AVI (XviD, with MP3), 3GP, MOV, WebM, MPEG-4 ASP, AV1 and VP9 profile 2 all play.
6. **The cast brain: 46 of the 79 files with a picture get one on every screen, as a file and at an address.** Pictures per screen, as a file: LG 66, Ultra 65, generic Chromecast 55, Kodi 57, PC 69, **LG over HLS 57, model-less TV over HLS 46**; at an address: 57, 56, 46, 57, 57, 57, 46. The refusals are all one of: HEVC on a generic Chromecast (no HEVC), 4K HEVC on the Ultra (1080p cap), **AV1 on every TV** and, for an address, on the PC too; **MPEG-4 ASP on every screen**; **TS, M2TS, FLV, MPEG-PS, WMV and AVI as sound only with nothing refused** (since 24 Dec they are refused by name, ADR 258; the bytes are not Matroska or MP4, so the brain finds no picture and says nothing, and no remux is tried); at an address also **every WebM, every VP9 or AV1 MP4, the fragmented MP4, the MKV with no Cues and the MKV of unknown size**, which a file on this machine recovers by repackaging with ffmpeg; Kodi's HLS refuses what it cannot cut ("in a layout HLS cannot be cut from") and every VP9.
7. **📱 On this phone (route in (f)).** MediaStore listed **102 of the 103 files**: all 79 files with a picture under **Videos**, 9 of the 10 audio-only files under **Audio**, all 14 photos under Photos. **`ao-eac3` (`.eac3`) is not indexed at all**, so On this phone cannot reach it. Every listed file is readable by its path. The route is `LocalVideo` → `VideoFile` for a video and `Podcast` → `AudioFile` for a song, so the result is the direct player's, row for row (the stage after the lookup is shared). **Eleven rows carry no duration** and many have no thumbnail: `.ac3`, `.dts`, `.avi`, `.flv`, `.wmv`, `.mpg`, a fragmented MP4, the MKV of unknown size and the two Tracks-late files, because the platform's own reader cannot open them, though most of them play.
8. **Photos (all through the app's own code).** All 14 are listed and the platform decodes all of them, **HEIC and AVIF included**; every grid cell has a thumbnail; the viewer shows each the right way up, **EXIF 3, 6 and 8 included** (a landscape file with orientation 6 is shown 1080x1440). **An animated GIF, WebP and APNG is one still frame**: Coil returns a `BitmapImage` for each (and the platform's own decoder says the APNG is a still too); a motion photo is a still of its JPEG. **Show on a screen** makes a JPEG of every format at no more than 1920 px on its long edge (the 12-megapixel photo becomes 1920x1440, the others keep their size), so HEIC, AVIF and WebP reach a browser, and every animation arrives as one frame.
9. **The Pi's sound paths decode all 89 files** to non-silent PCM at full length; with more than one track both take the default-flagged one and neither looks at language.
10. **The same TV gets less over AirPlay or DLNA than over Chromecast (new 2 Dec, JVM).** ADR 201's phone-side DLNA and AirPlay (and the Pi's) are fed **HLS**, which the brain cuts only from H.264 and HEVC in an MP4-like layout. So the LG, reached as an AirPlay or DLNA target, gets a picture for **57** files, against 66 over its Chromecast, **as a file**: it loses nine files, every VP9 (four: `v-vp9-p0-1080-webm`, `v-vp9-p2-1080-webm`, `v-vp9-p0-720-mp4`, `c-webm-vp9-opus`) and every layout HLS cannot be cut from (VP8 WebM twice, the MKV with no Cues, the MKV of unknown size, the fragmented MP4). At an address the two are the same, 57. Its picture set was **identical to Kodi's** (no file differs) until ADR 205 (3 Dec), which gives Kodi alone the VP9 and AV1 files too; the LG/HLS and TV/HLS columns are unchanged. **A TV that reports no model is given the generic profile, which has no HEVC, so it gets a picture for 46 of 79 and sound only for all eleven HEVC files**, 10-bit or not. Whether a real LG's AirPlay and DLNA announcements carry the model the LG profile keys on is not measured here; if they do not, this is the column that applies to it. (**Real LG over AirPlay, 2 Dec, Pi harness:** on the 27 core files it gave a picture for every file the Chromecast routes did, HEVC and Main10 included, which the model-less profile would not have sent, so on the Pi's route the LG profile applied. That is the Pi's own `lg-airplay` target, not the phone's nearby-discovery path of ADR 201, which is still unmeasured; the files HLS loses are outside the core set and not yet run.)

11. **The real LG and the Ultra play what the brain says they should (2 Dec, Pi harness; detail in "What the real Pi targets did").** On the 27 core files, all three Pi routes played H.264, HEVC, **HEVC Main10**, AC-3, E-AC-3, DTS, TrueHD, multi-audio, SRT/ASS/PGS and the late-Tracks and moov-at-end layouts at ×1.0, and gave sound only for `c-webm-vp9-opus`, `v-vp9-p0-1080-webm` and `v-av1-1080-mp4`. Picture files take **8-10 s** to start on `lg-tv`, 8-9 s on `living-room` and 5-7 s on `lg-airplay`, and sound-only files 2-4 s: a start-up cost the old classifier read as a stall.

## The Pi harness (Dewi runs it)

`tools/formats/pi-cast-matrix.py` runs **on the Pi**, plain Python 3, standard library only. It serves the corpus itself on the Pi's LAN
address with byte ranges (**port 8888 by default**, see the preflight below), queues each file on each target through the Pi's loopback API (`POST 127.0.0.1:8772/targets/queue?id=<target>`,
`{"items":[<BackupItem>],"mode":"PLAY","from":{"id":"claude-e2e","label":"🧪 Claude e2e"},"understandsStarting":true}`), waits until the target
says it is playing, **waits for the position to move for the first time (the start delay), then watches it for 15 s more**, records `problem`, `trouble`, `durationMs`, `captions`, the start delay and how many bytes the target fetched, and sends STOP.

```bash
scp -r ~/claude-tasks/format-corpus <pi>:~/format-corpus ; scp tools/formats/pi-cast-matrix.py <pi>:~/
python3 pi-cast-matrix.py --corpus ~/format-corpus --dry-run \
  --targets lg-tv=192.168.0.219,living-room=192.168.0.13,kodi=192.168.0.211,kodi-dlna,lg-airplay,00005e0053a4 \
  --volume-cmd 'lg-tv,living-room=docker exec totum-fetch /opt/venv/bin/python3 /tmp/cast-volume.py {host} 0.02' \
  --volume-cmd 'kodi,kodi-dlna,lg-airplay,00005e0053a4=<your command for those four>'
# drop --dry-run to play the files tagged `core` (--all for all 89, --only a-eac3 for some)
```

- **One column per target.** `--targets` is `id` or `id=host`; the table has a column for each, in the order given. **`lg-tv` (the LG's built-in
  Chromecast) and `living-room` (the Chromecast Ultra plugged into it) are two columns**, so the same picture on the same glass is compared through two
  receivers. `kodi`, `kodi-dlna`, `lg-airplay` (once paired) and the soundbar `00005e0053a4` (sound only) are the others.
- **The volume gate.** It refuses to start unless every target has a `--volume-cmd` (`[id,id=]TEMPLATE`, `{id}` and `{host}` filled in, run without a
  shell, **exit 0 = the volume reads back low**), runs every one once before anything plays and plays nothing at all if one fails, then runs the
  target's again **before every play** and skips a play whose check fails. It never sets a volume. Dewi owns the command.
- **The source preflight (2 Dec).** The Pi's server fetches each file from the harness, and the Pi's nftables INPUT policy is drop: only some ports are accepted
  from its Docker bridge (172.21.0.0/16), **8888 among them, 8799 not**. On the first real run (default port 8799) every play read "⏳ position moved 0ms" because
  the Pi's container could not reach the harness at all. So after the volume gate (and with the first target's volume checked again, since the probe is a play) the harness
  queues the **smallest chosen file** on the first target as a `format-corpus-preflight:` item, waits `--preflight-timeout` (20 s) for the Pi to request it from the
  harness's own server (the request counter it already keeps; any request counts, a HEAD included), and sends STOP. **If nothing was requested it exits with code 5 before the matrix**,
  naming the port, the firewall and the fix (`--serve-port 8888`, or open the port to 172.21.0.0/16). *Trade-off:* it needs no Docker and no knowledge of the Pi's container
  names, and it exercises the real path (the Pi's own server asking for a real corpus file), but the counter cannot tell *who* asked, so a fetch by the target itself would also
  pass it, and the probe is one real queue on a real target (stopped straight away, volume-checked first). The alternative, `docker exec totum-fetch` running a fetch from the
  bridge, proves exactly the container's path, but is not built: it would need the container name and a fetch tool known to exist there.
- **Start delay, not a window (2 Dec).** The old classifier compared the position moved over the whole 15 s window with half of real time, so a TV that sat at 0 for 4-10 s after
  it said playing (still loading) read as ⏳. Now the harness records the **start delay**, the seconds from "playing" to the first position movement, and judges the rate only
  **from the first movement on**; `--hold` is the watch time after it, and `--move-timeout` (30 s from "playing") caps the wait. ⏳ means the position **never moved**, or
  moved at **under half of real time after starting**. The delay is in the JSON as `startDelaySec` and in the table next to the mark ("✅ 9.8 s"); one movement right at the end
  of the watch is also ⏳, with a note that its rate was not judged. The resolution is one poll (1 s).
- **Marks.** ✅ position advanced and no notice · 🔈 advanced with the target's "sound only" notice · ⚠️ advanced with another notice · ❌ never started /
  gave a problem · ⏳ said playing and the position never moved, or moved slowly once started · ⚪ skipped. The notes under the table carry the target's own words.
- Twenty-one unit tests drive it against a fake Pi API and a virtual clock (the gate, the template, ranges, each mark, the start delay and the report, the preflight stopping the run
  after one probe, the default port). It plays videos and sounds only: a photo cannot go to a Pi target (not built).

### What the real Pi targets did (2 Dec 2026, 18:16 run, volume at 2%)

Hand-written: the generated table of that run came from the old classifier (the ⏳ marks below were start-up, not a stall), so it is not kept. Three targets, the 27 `core` files,
the Pi's `/targets/queue` API, port 8888. The marks are the Pi's reported position; nobody was recorded watching the glass.

| Target | Route | Result on the core set |
|---|---|---|
| `lg-tv` | the LG's built-in Chromecast | the files below played at ×1.0 |
| `living-room` | the Chromecast Ultra on the LG (the model it reports was not recorded) | same |
| `lg-airplay` | AirPlay video v2 to the LG, through the Pi | same |

- **Played at ×1.0 on all three routes:** every H.264, HEVC and **HEVC Main10** file (`v-hevc-main10-1080-mkv`, `real-hevc10-eac3-51`), every **AC-3, E-AC-3, DTS and TrueHD** file
  (`a-ac3-51-mkv`, `a-eac3-51-mkv`, `a-dts-51-mkv`, `a-truehd-51-mkv`, `real-h264-ac3-51`), the multi-audio files, **SRT, ASS and PGS** (`s-srt-mkv`, `s-ass-mkv`, `s-pgs-mkv`) and the odd layouts
  (**MKV with its Tracks late**: `odd-mkv-tracks-after-cluster1`, `odd-mkv-tracks-end`; **MP4 with its moov at the end**: `odd-mp4-moov-end`). "Plays" is the position
  advancing: whether a subtitle track was *drawn* was not observed.
- **Sound only on all three, each with the target's own notice:** `c-webm-vp9-opus`, `v-vp9-p0-1080-webm` and `v-av1-1080-mp4`. That is what the cast-brain table already said for an address
  (every VP9 WebM and every AV1 refused although the LG decodes VP9), now seen on real targets.
- **Start delays (the first position movement after "playing"):** picture files about **8-10 s on `lg-tv`, 8-9 s on `living-room`, 5-7 s on `lg-airplay`**; sound-only files **2-4 s**. Once moving
  they ran at ×1.0, so the ⏳ marks the old classifier gave were start-up latency, not stalls.
- **Kodi on the Fire Stick 4K Max (`kodi`) and Kodi's DLNA (`kodi-dlna`), run later the same evening (2 Dec, 20:11 UTC, the same 27 files; report on the Pi at `~/format-matrix-out/kodi-20261202/pi-cast-matrix.md`).**
  `kodi`: **24 of 27 ✅**, plays at ×1.0 with a start delay of 1-3 s, and **3 🔈 sound only**: `c-webm-vp9-opus`, `v-vp9-p0-1080-webm` and `v-av1-1080-mp4`, each with the notice "Kodi gets sound only: its video is in a format Totum cannot read for a TV".
  H.264, HEVC, **HEVC Main10**, the audio codecs, the subtitle files, the odd layouts and, with a picture, `c-avi-xvid-mp3` (XviD in AVI) all played. So Kodi's own decoders were never the limit on those three: Totum withheld them (ADR 205 changes that for Kodi alone;
  **to be re-run on the Fire Stick after the Pi runs the new `totum serve`**). `kodi-dlna`: every file ⏳ with a **negative** position (about -50 to -120 ms in 15 s), which is a position-reading problem of that route and not a verdict on the
  picture (its notices say "gets sound only" for HEVC and VP9/AV1, the HLS rules of a generic DLNA sink); not investigated here.
- **Not run:** the soundbar `00005e0053a4`. **Not covered by the figures recorded here:** `c-avi-xvid-mp3` (XviD in AVI) is in the 27-file set and belongs to none of the families above,
  so its result on the three routes is not written down in this file; the 2 Dec JSON on the Pi is the authority for it and for every per-file figure.
- **A silent failure the run exposed:** while the harness's server was unreachable the Pi target reported playing with no problem and never moved. It is a finding for the next batch:
  [pi-target-silent-when-source-unreachable](../todos/pi-target-silent-when-source-unreachable.md).

## Not confirmed

- **The phone tables are re-run (2 Dec 2026, main `f6a3bc18`, `totum-api35`).** After ADR 200 every AC-3, E-AC-3, DTS and TrueHD file that gave
  `🖼️` picture-no-sound now plays, and `ao-ac3` / `ao-eac3` play; `ao-dts` (a raw `.dts` file) still fails because no extractor reads the container, and
  `c-mpg` now gives sound (MP2 decoded) but no picture. HEVC Main 10 still fails **on the emulator only**: goldfish has no 10-bit HEVC decoder, which a Pixel 7 has.
  Not run on a real phone.
- **The phone's own DLNA and AirPlay sessions with this corpus.** ADR 201's `NearbyCastSession` needs a real TV on the Wi-Fi (`NsdManager` and `MulticastLock` discovery was not verified on a phone by ADR 201 itself);
  the brain columns LG/HLS and TV/HLS say what the stream would carry, not that a TV plays it.
- **Which model an AirPlay or DLNA TV reports** (it decides LG/HLS against TV/HLS).
- **The Pixel 7.** Its decoder list, its E-AC-3 behaviour (report 217), 10-bit and Hi10P, its MediaStore classification and its HEIC/AVIF decoders: not measured;
  `PHONE_SERIAL=<serial> tools/formats/run-phone-matrix.sh` and `…/run-phone-route-matrix.sh` record all of it.
- **Kodi's VP9 and AV1 pictures on the real Fire Stick (ADR 205).** The JVM proves the cut (playlist, init segment, segment and frame counts) but not that Kodi's ffmpeg plays VP9 and AV1 in fragmented MP4 over HLS; re-run
  `pi-cast-matrix.py` for `kodi` once the Pi has the new `totum serve`. A 10-bit VP9 WebM with no Colour element is declared profile 0.
- **The Pi targets the 2 Dec run did not reach.** The soundbar was not run. The four that ran
  (`lg-tv`, `living-room`, `lg-airplay` and, later that evening, `kodi` and `kodi-dlna`) covered the 27 core files only, not the other 62 videos and sounds, so the files the brain says HLS loses against DASH (VP8 WebM, the MKV with no Cues or of unknown size, the fragmented MP4) are
  **not yet measured on the real LG over AirPlay**. The harness's own table of that run was not kept (old classifier); the per-file JSON is on the Pi.
- **Whether `living-room` is an Ultra or a generic Chromecast** (see (d)): the 2 Dec run did not record the model the helper reports, and it gave a picture for HEVC with no sound-only notice, which the generic Chromecast profile (no HEVC) would not do; that points to the Ultra profile, but it is an inference from the marks, not a read model string.
- **A 5.5 GB MKV with Tracks late over a real stream.** The corpus file is 3 MB and local: it shows what the layout does to an extractor, not what reading
  most of 5.5 GB costs (ADR 164 said the same of its own test). **Measured 8 Dec (ADR 223):** the real extractor does not read on, it stops at the
  seek map with no tracks; a replica of the real film (first 4 MB, last 3 MB, ranges over loopback) gives a real ExoPlayer 0 groups through the bare
  chain and 2 through the Totum chain. Still not run: the real stream through the Pi's proxy to a phone.
- **Atmos, TrueHD 7.1, DTS-HD, Dolby Vision, a real camera's HEIC, Apple Live Photos**: no encoder or no source.
- **PGS drawn on a TV.** The stream is real PGS (ffmpeg's decoder renders it) with a placeholder picture and no text.
- **What the viewer draws frame by frame.** Coil's result for an animated file is a `BitmapImage` (measured), and the build has no animated decoder
  (`app/build.gradle.kts:169-171`); nobody watched the screen. A screenshot of the viewer on a GIF would settle it.
- **The cast brain's sound.** `FormatCorpusCastBrainTest` fakes the audio engine, so a phone with no decoder for a track is read from `SoundDecoders` and not run.
- **The player stage of the On-this-phone route was not re-run through the real queue**: the route shares the Media3 item with the direct matrix
  (`Media3PlaybackController.kt:442`), the routing and tab are measured, and `PhoneMediaPlaybackTest` already plays a pushed MP4 and a WAV through the queue.
- **Google Photos**: blocked on setup, see (h).

## The direction for the fix phase

Fable's suggestion, which the gaps in [format-gaps](../todos/format-gaps.md) are written to feed (**not built**, and nothing here changes behaviour):
one pure function in `:core:cast`, shared by the phone and the Pi, `planFor(MediaFacts, TargetCaps) -> PlayPlan`, where a `PlayPlan` is one of **direct**,
**remux**, **audio-transcode only**, **video-transcode to one safe profile** (H.264 High 4.1 8-bit up to 1080p, AAC stereo, fragmented MP4), **sound only
with a reason**, or **refused with a reason**. `MediaFacts` come from ffprobe or the probes (`VideoProbe`, `MkvVideo`, `Mp4Video`, the ffmpeg probes), never
from a file name. `TargetCaps` are declared, measured or learned, and live where the device can answer. The door is chosen by the cheapest plan.
Overnight "TV copy" transcodes happen on the Pi when live transcoding is too slow. What this file gives that design: today four places answer "can this
screen show it?" and they disagree (`pictureVerdict` by name, `VideoProbe` by bytes, `CastScreen.canDecode` by family, `SoundOnlyByName` by torrent name),
and none of them looks at the profile, the bit depth, the audio track or the container's tracks.
