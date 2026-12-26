---
title: Totum TV decodes for itself, and says what it can
kind: todo
area: cast
priority: high
status: open — after photos (ADR 297); the sizes are measured, no code yet
updated: 2026-12-26
---

# Totum TV decodes for itself, and says what it can

Dewi, 26 Dec 2026: who does the hard work, the phone or the TV? Totum TV gets the original and decodes it itself. Converting on the TV
makes no sense: it has to decode first, and then it can simply show it.

## The order for one item

1. **Passed on untouched**, for sound an amplifier or soundbar takes itself (Dolby, DTS over HDMI). A decoder of ours must not come
   before it, or a soundbar gets less than it could.
2. **The TV's hardware decoder.**
3. **A decoder in software**, Android's or our own.
4. **The phone converts.** The Pi never encodes a picture, it is too slow (Dewi, 26 Dec 2026): it sends the original, repackages, or
   converts sound.

## Sound: our own decoder

The gaps are AC-3, E-AC-3, DTS, TrueHD and ALAC. The phone already closes them with NextLib
([ADR 200](../adr/0200-software-ffmpeg-audio-decoder-for-dolby-and-dts.md)). Compressed sizes, read from the published files on
26 Dec 2026. Many TVs are 32-bit, so the TV's APK needs both kinds; it is 2.0 MB today.

| Decoder | 32-bit ARM | 64-bit ARM | Both | Licence | |
|---|---|---|---|---|---|
| NextLib `1.11.1-0.19.0`, the phone's | 5.7 MB | 5.9 MB | 11.6 MB | GPL-3.0 | exactly our Media3; brings pictures (H.264, HEVC, VP8, VP9, AV1) and subtitles along, which cannot be left out |
| Jellyfin `media3-ffmpeg-decoder` `1.9.0+1` | 0.7 MB | 0.7 MB | 1.4 MB | GPL-3.0 | sound only; made for Media3 1.9.0, ours is 1.11.1; an older FFmpeg |
| Media3's own FFmpeg module, built here | about 0.7 MB | about 0.7 MB | about 1.4 MB | Apache-2.0, with FFmpeg as LGPL | an estimate from Jellyfin's, which is that module; ours to build and keep up to date, as `tools/ffmpeg` is |

The sizes hold only while the libraries are packed (`useLegacyPackaging`, as `:app` does). Otherwise the APK carries them unpacked, about
double.

**Proposed: build Media3's own module**, sound only, and use the same one on the phone. There it would take the place of NextLib, of
which the phone uses only the sound, and make the phone's APK about 5 MB smaller. The phone's change is a step of its own, with a soak.

**Shared between phone and TV:** which kinds go to our decoder (`AudioDecoderRouting.kt`, which needs nothing but Media3 and the
decoder), the R8 rules and the log line that names the decoder. They move to one small Android module. The phone's silence cutting
(`AudioChain`) stays where it is.

**It is heard only with the original file.** The phone packs only AAC, Opus and Vorbis for a cast. So the decoder comes together with
sending the original file.

## Pictures: not yet

Software for HEVC, VP9 and AV1 is worth it only if a cheap TV box keeps up, and an emulator on a computer cannot show that. Measure on a
real one first: dropped frames over five minutes of 1080p at 24 and 50 frames a second, 8 and 10 bit. Android brings software decoders
of its own on many TVs, so measure those before adding any. Until then a picture the TV cannot decode goes to the next step.

## What the TV says about itself

Today's hello carries `codecs=AVC:1080+HEVC:2160` and the panel's height. `tallestPicture` counts Android's own software decoders
as well, so a TV may say 1080 and stutter.

- One more field, `plays`, a small JSON: each kind of picture and sound, whether it is hardware, software or passed on, with height,
  frame rate, bits and HDR.
- **An older phone** passes `plays` over and goes on with `codecs`, whose form therefore never changes: only what the TV plays well.
- **An older TV** has no `plays`. The phone then knows only `codecs`, and treats the rest as unknown, not as impossible.
- The version stays 1. `APhoneAndATvOfDifferentVersionsTest` holds today's phone to the first of these.

## The choice on the phone

For each TV: "Who does the hard work? Automatic · The TV · This phone". It appears only once something can convert.
