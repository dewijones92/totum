---
title: Kodi gets VP9 and AV1 pictures over its HLS, cut from the file the way H.264 and HEVC are
kind: adr
status: accepted
updated: 2026-12-26
---

# 205. Kodi gets VP9 and AV1 pictures over its HLS, cut from the file the way H.264 and HEVC are

- Status: Accepted
- Date: 2026-12-03
- Builds on: [ADR 175](0175-dlna-airplay-and-kodi-carry-the-picture-over-the-one-stream-servers-hls.md) (Kodi is driven
  over HLS; WebM is not carried), [ADR 156](0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md) (one brain,
  per-device screens), [ADR 179](0179-a-silent-cast-moves-to-the-next-codec-and-an-unmeasured-tv-gets-h264-first.md)
  (the cast step-down, and why the LG is not offered VP9 or AV1)
- Dewi approved the behaviour on 3 December 2026 ("Kodi gets VP9 and AV1 pictures"; every other TV stays as it is).
  The shape below was chosen by the builder.

## Context

The Pi format matrix of 2 December 2026 against Kodi on the Fire Stick 4K Max (`kodi`, 27 core files plus the extras):
`c-webm-vp9-opus`, `v-vp9-p0-1080-webm` and `v-av1-1080-mp4` were **sound only**, with the notice "in a format Totum
cannot read for a TV". Kodi's own screen already says it decodes VP9 (and the Fire Stick 4K Max decodes AV1 in hardware),
so the picture was withheld by Totum, not by the device.

Two gates withheld it, in series:

1. **The remuxers refuse the codec.** `MkvVideo.videoTrack` (`core/cast/.../MkvVideo.kt`) throws "has no CodecPrivate" for
   a WebM VP9 track (VP9 in Matroska has none) and, past that, only knows `V_MPEGH/ISO/HEVC` and `V_MPEG4/ISO/AVC`;
   `Mp4Video.probe` (`Mp4Video.kt`, `VIDEO_ENTRIES`) knows only `avc1`, `avc3`, `hvc1` and `hev1`. Either throws
   `UnreadableLayout`, which `CastStreamServer.pickVideo` turns into the refusal above.
2. **HLS narrows the screen.** `CastFormat.HLS.families` is AVC and HEVC and its `containers` is MP4, so even a readable VP9
   or AV1 file is refused as "beyond the screen" or "in WEBM" when it is shown over HLS.

## Decision

- **Remuxing learns two codecs.** `MkvVideo` reads `V_VP9` (building the `vpcC` configuration the track does not carry,
  from the Matroska Colour element where it exists, else profile 0, 8-bit 4:2:0, and the level from the picture size) and
  `V_AV1` (its CodecPrivate already is the `av1C` record). `Mp4Video` accepts `vp09` and `av01` and copies their
  configuration box. Sample bytes are copied as they are, as for H.264 and HEVC; `CodecStrings.vp9` and `.av1` write the
  playlist's `CODECS` attribute.
- **A new format value, `CastFormat.HLS_FFMPEG`, says what the receiver is.** It is `HLS` (same playlist, same
  `hls.m3u8` file, same routes) for a receiver whose own player is ffmpeg-based and takes VP9 and AV1 in fragmented MP4.
  Kodi is the only one today. `CastFormat` gains `fileFamilies`: the families the brain may cut **from a file** for that
  format (AVC and HEVC for every format, plus VP9 and AV1 for `HLS_FFMPEG`), and `screenForFiles(screen)`: the screen as
  it applies to a file's picture (DASH and HLS unchanged; `HLS_FFMPEG` the screen's own families that `fileFamilies`
  allows).
- **Every other target is unchanged.** `CastStreamServer.use` throws `UnreadableLayout` for a remuxed or fragmented file
  whose family the format does not cut, so DASH (LG, Ultra, generic Chromecast, PC) and plain HLS (the model-less TV, AirPlay,
  Kodi's DLNA renderer) still answer a VP9 or AV1 file with sound only and the same notice, byte for byte, and a file on
  the phone still falls back to the ffmpeg repackage. The YouTube ladder is ranked with `screenFor` as before, so Kodi is
  offered the same rungs for a YouTube video as it was (ADR 179's step-down is not widened by this).
- **Kodi is told.** `KodiControl` states `HLS_FFMPEG` (also when it is not in DASH mode) and its screen gains AV1
  (AVC, HEVC, VP9, AV1; UHD; AVC capped at 1080p). `CastOutRoutes` labels the stream by "is it HLS" and not by
  `== CastFormat.HLS`.
- **Logged.** A refusal still names the file, the family and the format; a cut says `vp9`/`av1`, the codec string and
  the segment count, so a report from the Pi settles whether Kodi was given the picture.

## What this does not do

- The LG is not given VP9 or AV1 (ADR 179: it decodes neither reliably). The Ultra, the generic Chromecast, the PC page,
  AirPlay and the generic DLNA renderer are unchanged. Kodi's **DLNA** renderer (`kodi-dlna`) is the same Kodi app, but a
  DLNA sink cannot be told apart from a generic one by its protocol info, so it stays as it was; nor does Kodi in DASH
  mode (inputstream.adaptive), which keeps the DASH rules. Both are follow-ups, listed in the format-gaps todo.
  *(Amended 2026-12-26, [ADR 296](0296-a-kodi-over-dlna-is-known-by-its-name-and-told-that-a-video-is-a-video.md): Kodi's DLNA renderer is told apart by the model
  name in its description, and gets the same pictures.)*
- A VP9 WebM with no Colour element is declared profile 0, 8-bit: a 10-bit one (profile 2) would be declared wrongly.
  The probe does not read the bitstream.
- **Not proved on the device.** The JVM tests prove the playlist, the init segment (`vpcC`, `av1C`), the segment count and
  the frame count of every cut. That Kodi's ffmpeg plays VP9 and AV1 in fragmented MP4 over HLS on the Fire Stick is to be
  confirmed by re-running `pi-cast-matrix.py` for `kodi` after the Pi runs the new `totum serve`.

## Consequences

- `cli/` changed (`KodiControl`, `CastOutRoutes`): the Pi needs a `totum serve` deploy before Kodi sees any difference; the
  phone's own casts to a Kodi it reaches through the Pi's API are the Pi's decision, so the phone build does not change
  Kodi's pictures.
- Tests: `MkvRemuxTest` and `Mp4RemuxTest` (a VP9 WebM, an AV1 MKV, a VP9 MP4 and an AV1 MP4 cut into fragments with every
  frame), `CastStreamServerHlsPictureTest` (a Kodi session is cut each; the same files over HLS and DASH stay sound only),
  `CastFormatTest`, `KodiControlTest`. Fixtures: `core/cast/src/test/resources/cast/{vp9,av1}-320x180.{webm,mkv,mp4}`.
