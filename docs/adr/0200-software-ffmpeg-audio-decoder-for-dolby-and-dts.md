---
title: Dolby and DTS audio decode in software through FFmpeg on the phone
kind: adr
status: accepted
updated: 2026-12-30
---

# 200. Dolby and DTS audio decode in software through FFmpeg on the phone

- Status: Accepted
- Date: 2026-11-29

## Context

Report `20261129T015018-eb628f80` (Pixel 7, `v0.1.986`): playing a 1080p HEVC 10-bit MKV with 5.1 E-AC-3 Atmos sound
(`Possible Larch (2026) … EAC3 Atmos 5.1`) decoded the video in hardware (`c2.exynos.hevc.decoder`, 89 ms) and died on
the audio track at 0 ms:

```text
ERROR_CODE_DECODING_FAILED (4003): MediaCodecAudioRenderer error, index=1,
format=Format(2, null, video/x-matroska, audio/eac3, null, -1, ko, [-1, -1, -1.0, null], [6, 48000]),
format_supported=YES
```

This is the same Pixel 7 `c2.dolby.eac3.decoder` failure class first noted in report `20261122T070821`
([ADR 194](0194-best-means-the-best-this-device-decodes-and-a-failure-says-why-and-offers-a-way-out.md)). The crucial
detail is `format_supported=YES`: Pixel 7's `MediaCodec` advertises `audio/eac3` support and then throws on the first
sample. Merely adding `FfmpegAudioRenderer` behind `MediaCodecAudioRenderer` (`EXTENSION_RENDERER_MODE_ON`) would not
fix the crash, because `MediaCodecAudioRenderer` would still claim the track first.

Two prebuilt Maven Central FFmpeg extensions for Media3 were evaluated against Totum's `androidx.media3` `1.10.1`:

- `org.jellyfin.media3:media3-ffmpeg-decoder`: latest artifact is `1.9.0+1` (compiled against Media3 `1.9.0`; audio-only
  `libffmpegJNI.so`, ~0.7 MB compressed per ABI), lagging behind Media3 releases.
- `io.github.anilbeesetti:nextlib-media3ext`: publishes an exact `1.10.1-0.13.0` match for Media3 `1.10.1` (and tracks
  every Media3 release through `1.11.1`), GPL-3.0 (compatible with Totum's GPL-3.0, [ADR 146](0146-gpl-3-and-reports-go-to-the-pi-only-when-signed-in.md)),
  16 KB ELF page-aligned (`0x4000`), and ships FFmpeg decoders for `ac3`, `eac3`, `dca` (DTS/DTS-HD), `truehd`, `mlp`,
  `aac`, `opus`, `vorbis`, `flac`, `alac`, and `mp3` (~2.5 MB compressed on `arm64-v8a`).

Bytecode and `libmedia3ext.so` inspection of `nextlib-media3ext:1.10.1-0.13.0` revealed one upstream packaging defect:
`libmedia3ext.so` resolves `FfmpegAudioDecoder.growOutputBuffer(SimpleDecoderOutputBuffer, int)` via JNI `GetMethodID`,
but the AAR's bundled `proguard.txt` keeps only `native <methods>` and `VideoDecoderOutputBuffer`, omitting
`growOutputBuffer`. Under R8 minification in release builds, stripping or renaming `growOutputBuffer` would crash JNI
audio decoding at runtime.

## Decision

- **Add `io.github.anilbeesetti:nextlib-media3ext:1.10.1-0.13.0`** in `gradle/libs.versions.toml` and `:core:playback`.
  Keep it in the `media3` group in `renovate.json` (`needs-soak`, never auto-merged) so it upgrades in lockstep with
  `androidx.media3`, and credit it in `THIRD-PARTY-NOTICES.md`.
- **Wire `FfmpegAudioRenderer` directly in `silenceAwareRenderers` (`AudioChain.kt`)** right after
  `MediaCodecAudioRenderer`, sharing the same `HeardSilenceAudioSink` (so skip-silence, loudness boost, and playback
  speed apply identically, with 16-bit PCM output because `enableFloatOutput` remains false). We do not use
  `NextRenderersFactory` or `FfmpegVideoRenderer`, keeping video on `SilenceCutPauseVideoRenderer` and hardware
  `MediaCodec`.
- **Prefer FFmpeg for Dolby and DTS via `ffmpegPreferredAudioSelector` (`AudioDecoderRouting.kt`).** For `audio/ac3`,
  `audio/eac3`, `audio/eac3-joc`, `audio/vnd.dts`, `audio/vnd.dts.hd`, and `audio/true-hd`, when neither a secure
  decoder nor tunneling is requested and `FfmpegLibrary.supportsFormat(mimeType)` is true, `MediaCodecAudioRenderer`'s
  `MediaCodecSelector` returns an empty list so ExoPlayer selects `FfmpegAudioRenderer` straight away. Standard formats
  (AAC, Opus, MP3, Vorbis, FLAC) and all video formats stay on `MediaCodec`, while `FfmpegAudioRenderer` still acts as a
  fallback for any audio format `MediaCodec` lacks, and `MediaCodec` stays as fallback if the FFmpeg native library is
  unavailable.
- **Keep `FfmpegAudioDecoder.growOutputBuffer` under R8** in `core/playback/consumer-rules.pro` (via
  `consumerProguardFiles`, matching `:lib:ytdlp-chaquopy`), with `-keep,includedescriptorclasses` on
  `growOutputBuffer(SimpleDecoderOutputBuffer, int)` and `-keepclasseswithmembernames` on `ffdecoder.**` native methods.
  Workaround for `nextlib-media3ext`'s incomplete `proguard.txt` — candidate for a short upstream issue/PR on
  `anilbeesetti/nextlib` per CLAUDE.md.
- **Make the chosen audio decoder provable in phone diagnostics (`dewidebug`).**
  - `AudioChain` logs `dewidebug audio renderers built: ffmpegAvailable=… version=… audioRenderers=… preferFfmpeg=…`.
  - `ffmpegPreferredAudioSelector` logs every Dolby/DTS routing decision and reason (`routing … to FfmpegAudioRenderer`
    or `keeping MediaCodec for … (<reason>)`).
  - `PlaybackAnalytics.onAudioDecoderInitialized` publishes `playback.audioDecoder` in `Vitals` and logs
    `dewidebug audio decoder <name> (<kind>) ready in <ms>ms`, classifying `ffmpeg*` names as `ffmpeg` via shared
    `classifyDecoderKind`.

## Consequences

- E-AC-3 (including 5.1 Atmos / `audio/eac3-joc`), AC-3, DTS, DTS-HD, and TrueHD tracks play in software on the phone
  instead of crashing Pixel 7's `c2.dolby.eac3.decoder` at 0 ms, while keeping AAC/Opus/MP3/Vorbis/FLAC on platform
  `MediaCodec`.
- Release `arm64-v8a` APK grows by ~2.5 MB compressed (`libavcodec.so`, `libavutil.so`, `libmedia3ext.so`,
  `libswresample.so`, `libswscale.so`); `libffmpeg.so`/`libffprobe.so` in `app/src/main/jniLibs` are untouched with no
  filename collision.
- Every future Media3 upgrade in `gradle/libs.versions.toml` must bump `nextlibMedia3ext` to the matching Media3 version
  (enforced by Renovate grouping).
- Next phone report will confirm `ffmpegAvailable=true`, `audio selector routing audio/eac3 to FfmpegAudioRenderer`, and
  `audio decoder ffmpeg…-eac3 (ffmpeg) ready in …ms`.
- Tests: `:core:playback` `AudioDecoderRoutingTest` (7 JVM cases, two observed failing against the pre-fix stub before
  implementation). Not yet verified on a physical Pixel 7 with a real E-AC-3 Atmos MKV.

## Amendment (2026-12-24, `1.11.1-0.19.0` with Media3 1.11.1)

- `FfmpegAudioDecoder` and `FfmpegAudioRenderer` are the same source as in 0.13.0; the FFmpeg under them went to 9.0.1.
- The AAR now also carries `libass.so`, `libavformat.so` and dav1d for its own subtitle, container and AV1 features. Totum uses
  none of them, but `libmedia3ext.so` links against them, so they cannot be left out: the `arm64-v8a` libraries go from 2.6 MB to
  5.9 MB compressed.
- `consumer-rules.pro` is still needed: upstream ships the `growOutputBuffer` rule only from 0.20.0 (nextlib #249). The other
  callbacks that change protects belong to its progressive extractor, which Totum never builds, and `JNI_OnLoad` looks nothing up.

## Amendment (2026-12-30, a decoder is let go in peace)

- **Seen:** Totum ended with a SIGSEGV in `avcodec_send_packet` on the thread `ExoPlayer:SimpleDecoder`, 14 ms after one production of a DTS
  sound for a TV was stopped and the next one began (once, on an emulator in CI). Without the cure the device test ends the app within 0.6 s, for a sound and for a picture.
- **Read**, in Media3 1.11.1 (`SimpleDecoder`) and `nextlib-media3ext` 1.11.1-0.19.0 (`DrainingDecoder` for pictures): `release()` waits for the
  decoding thread with a `join()`, an interrupt ends that wait, and the library then frees the memory the thread still works in. Casting stops
  a production with an interrupt, so a jump, a new boost or the end of casting could end the app.
- **Decision:** the two doors to the library, `BundledSoundDecoder` and `BundledFilmDecoder`, let a decoder go only through `DecodersGoing`:
  on a thread that nobody interrupts, and the interrupt is handed back afterwards. When 4 are still going, a new one waits for room.
- **A decoder that hangs is waited for once, 3 s at most.** The next picture waits until the last one gave its decoder back, so the one that
  hangs is left behind and logged, and no later one waits for it. A wait for room ends after 3 s too, and the new decoder is made all the
  same. A refusal there would be taken for "this phone cannot decode it" and remembered for the device.
- The player on the phone and Totum TV release theirs on ExoPlayer's own thread, which Totum never interrupts. The Pi uses the `ffmpeg` program.
- Tests: `ADecoderIsLetGoInPeaceTest` (JVM) and `ADecoderIsLetGoWhileItWorksTest` (4,000 sounds and 200 pictures stopped while they are decoded).
- In a report: `… is let go after …ms [going at once=… of 4 left behind=… stopped by an interrupt=…]`.
