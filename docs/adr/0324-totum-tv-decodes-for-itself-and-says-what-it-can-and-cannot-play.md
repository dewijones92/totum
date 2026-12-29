---
title: Totum TV decodes for itself, and says what it can and cannot play
kind: adr
status: accepted
updated: 2026-12-28
---

# 324. Totum TV decodes for itself, and says what it can and cannot play

- Status: Accepted. Written, and not run on a real TV yet.
- Date: 2026-12-28
- Extends: [ADR 297](0297-totum-tv-is-a-small-app-that-follows-the-phones-screen-link.md) (the link between phone and TV),
  [ADR 304](0304-a-tv-that-plays-files-is-given-the-original.md) (the original first),
  [ADR 315](0315-totum-tv-plays-what-other-apps-send-over-dlna-once-somebody-allowed-it.md) (other apps)
- Source: Dewi, 26 Dec 2026: Totum TV gets the original and decodes it itself. 28 Dec 2026: "I never want it to not play".
  The plan is in [the todo](../todos/totum-tv-decodes-for-itself.md).

## Context

The phone packs everything for a Totum TV as it does for any receiver, because it does not know what that TV can decode. When something
does not play, the TV says so in words for people, from which the phone cannot tell what to convert.

## Decision: the words both sides share

They are `CanPlay` and `CannotPlay` in `:core:cast`, package `…cast.control`, so that any receiver can use them. The examples are pinned in
`totum-tv/version-1.txt`.

### `plays`: what the TV can play, in its hello

```json
{"picture":[{"kind":"video/hevc","by":"hardware","height":2160,"fps":60,"bits":10}],
 "sound":[{"kind":"audio/eac3","by":"passed-on","channels":8}],
 "hdr":["hdr10","hlg"]}
```

- `kind` is the type as Android and Media3 name it. `by` is `passed-on`, `hardware`, `software` or `other`.
- One entry is one set of limits that hold together. A kind may be there more than once.
- **A limit that is not there is not known**, so it is no limit. **A list that is not there was not said. A kind that is missing from a
  list that is there cannot be decoded.** `CanPlay.picture(…)` and `.sound(…)` answer `Yes(by)`, `No` or `Nothing` (not said).
- `hdr` is what the screen shows. Ten-bit decoding is `bits`.

### `cannot`: what does not play of this load, in each report

```json
[{"part":"picture","why":"too-slow","kind":"video/hevc","codecs":"hvc1.2.4.L120.B0","height":1080,"fps":24,"bits":10,"hdr":"hdr10"}]
```

- `part` is `picture`, `sound` or `file`. `why` is `no-decoder`, `too-much` (a decoder, but not for this size), `stopped`, `too-slow`,
  `unreadable` or `other`. Both parts can be there, so that the phone converts once and only what needs it.
- It is there only when converting can help. A failure without it, such as a TV that could not reach the phone, is not cured by converting.
- With an error beside it, the load has failed. Without one, the rest is playing.
- `too-slow` never comes with an error: the TV plays on as well as it can, and the phone decides whether to convert.
- `too-much` without an error means that the picture has more bits than the TV's decoders promise. The TV tries it all the same.

### `"anyway":true` on a load: play what you can

The phone has nothing left to try ([ADR 323](0323-nothing-is-refused-while-a-way-is-left.md): its last way). The TV
then plays the part that it can, also a picture that is too slow, and says the rest in `cannot`. It fails only when nothing is left to play. In the code: `CastLoad.playWhatYouCan`.

## Old and new together

The version stays 1. Every word is an extra that the other side may pass over.

- **An older phone** goes on with `codecs`, `height` and the error in words, which do not change.
- **An older TV** says no `plays` (`canPlay` is null) and no `cannot`, and passes `anyway` over.
- **A later one of either** may use words nobody knows yet. An unknown `by` or `why` reads as `other`, an unknown `hdr` as not said, and an entry
  that makes no sense is left out. What is missing from a list that lost an entry is not known, and a list of which nothing is understood was
  not said, never "none".
- The hello is one line, and a phone reads at most 16 KB of it. A list over 12 KB is not sent, so that the TV can always connect.

## Decision: who decodes, and in which order

**Sound:** passed on untouched to a soundbar or an amplifier that takes it, then a decoder of the TV itself, then ours. Passing on comes
first because a soundbar can do more with the original. At another speed than 1 nothing can be passed on, so the sound is decoded.

**Pictures:** the TV's hardware, then Android's own software. **We bring no picture decoder.** On the TVs that lack one the processor is
too slow for it as well, and it would make the app several times as large. What is left is the phone's to convert.

**When a decoder gives up** while it plays, the next one goes on from the same place, and the first is not asked again: for sound until
the app starts again, for a picture until the next film. A sound decoder that fails is broken on that TV. A picture decoder may have met
a damaged film, and without hardware every film after it would stutter. When none is left, that part has `stopped`.

A decoder is avoided under the kind it was opened for, which is not always the film's: on a TV without Dolby Vision, Media3 opens an HEVC
decoder for many such films.

**A picture that never appears** counts as a decoder that gave up: not one frame after eight seconds, although there is a screen, it is
meant to play, and there is something to show (`NeverAppears`). Cheap TV boxes are known for it. The decoder
itself reports nothing then, and the player would wait for ever.

**When only one half plays:** a phone that did not say `anyway` is refused, with what is missing, so that it can convert that half. For
other apps nobody converts, so what they send always counts as `anyway`: the half that plays is played, and the TV shows
"🔇 No sound: this TV cannot play …" or "🙈 No picture: …". Protected media is still refused as protected.

**Too slow** is measured, not guessed, by the player's own counts of frames shown and dropped (`KeepsUp`): a third or more missed over six
seconds. The first three seconds after a start, a jump or a wait do not count, nor does a speed over 1. It is said once for each load.

## Decision: our sound decoder

Media3's own FFmpeg module, `:lib:media3-ffmpeg`: AC-3, E-AC-3, DTS, TrueHD, ALAC and what else that module names.

- **Its files are Media3's, unchanged.** Google publishes them only as source. `tools/ffmpeg/same-as-media3.sh` compares them with the
  tag of our Media3 in CI, so a new Media3 is red until they are taken again with `--take`.
- **The native half is built on GitHub** by `tools/ffmpeg/build-media3-ffmpeg.sh`, from the release on ffmpeg.org with a pinned checksum,
  the same version as the phone's ffmpeg. No binary is in the repo. The script with its options is also what the LGPL asks for: no
  `--enable-gpl` and no `--enable-nonfree`.
- **For 32-bit and 64-bit ARM**, about 1.8 MB together in the app, which is 3.9 MB with both (28 Dec 2026). For the emulator x86 is built
  as well. CI is red when what is published would be over 6 MB (4 MB before the kids' games) or has no decoder in it.
- **It never holds up the phone's release.** If its build fails, the phone's release goes out, and the TV app stays the last one. It is
  built before the signing key is there, so before the phone's app, and then kept: only the first release after a change to it
  waits, for about one minute (62 seconds, measured on GitHub on 28 Dec 2026).
- **Not NextLib**, which the phone uses: 11.6 MB, because its picture decoders cannot be left out, and GPL.

## Decision: the TV is given the original

A TV that says `plays` walks the ladder of [ADR 323](0323-nothing-is-refused-while-a-way-is-left.md), as every device does. It is handed the
original first, unless its list has no decoder for the picture (`TotumTvControl.takes`) or for the sound (`hears`). What it refuses is sent
the next way. A TV that says no `plays` is served as before. YouTube's separate picture and sound stay packed.

So the TV reads the files itself, and what the phone learnt about reading them has to be there too: `totumExtractors()` moved from
`:core:playback` to `:lib:extractors`, which both apps use.

## Consequences

- The phone can choose before it sends, and convert only the part that needs it after a refusal.
- What to do with these words on the phone is ADR 323's. `too-slow` waits there for the picture converter.
- The list for other apps (ADR 315) grows by itself with the decoders.
- As with every original, the phone's volume boost and silence cutting do not reach the TV. The card on the phone says so.

## How it is tested

`tools/formats/make-tv-clips.sh` makes 25 films in CI, red and then blue over a tone of 440 Hz: H.264 and HEVC with 8 and 10 bits, VP8,
VP9, AV1, MPEG-2 and Xvid, with twelve kinds of sound, in seven containers. On an Android 8.1 TV emulator each is seen in both colours and
heard at the right pitch, or the TV names exactly what is missing. That Android has no AV1 and no MPEG-2, which is how the missing half is tried.
All of it was green on 28 Dec 2026. **Seen red** without our decoder: every film with AC-3, E-AC-3, DTS, TrueHD or ALAC was silent.

**Only a real TV can show:** passing on to a soundbar, a smooth 1080p and 4K, HDR, the speed of our decoder on 32-bit ARM, and TVs that
list a decoder they do not have. No test on the emulator makes a decoder give
up halfway or never show a frame; only the rules for that are tested.

**Left out by Media3 without a word:** DTS in a transport stream of the Blu-ray kind (stream type 0x82), on the phone as on the TV. American
recordings use the same number for subtitles. A flag of Media3's reads both as DTS. What tells them apart is the name "HDMV" in the
description of the whole programme, and Media3's `TsExtractor` skips that part before anybody can look at it. So the flag stays off.
