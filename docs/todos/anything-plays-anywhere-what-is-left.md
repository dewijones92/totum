---
title: 🪜 Anything plays anywhere, what is left
kind: todo
status: open 2026-12-28 (the ladder, every sound and live are built, ADR 323; the picture is next)
area: casting
priority: high
updated: 2026-12-28
---

# 🪜 Anything plays anywhere, what is left

[ADR 323](../adr/0323-nothing-is-refused-while-a-way-is-left.md) has the ladder. These rungs are missing:

1. **Convert the picture on the phone** to H.264 when no other way is left, with 480p tried before sound only on a slow or hot phone, and the
   card saying why. The Pi never converts a picture.
2. **A photo on every nearby device**: the JPEG where the device takes one, otherwise a still video.
3. **What a phone has no decoder for**: MPEG-2, VC-1, XviD and 10-bit H.264.
4. **One converted file for a device that reads no HLS.** The stand-in "an old TV that reads no pieces" shows it: it gets a plain no for
   everything it does not take as the original.
5. **TS pieces for YouTube**, so that Kodi for Android keeps its place at a jump.
6. **Several channels** where the device says it takes them.
7. **The choice about the sound for a device the Pi plays to.**
8. **The ladder over the public address**, for a cast from a friend's house.
9. **Subtitles beside an original.** A file sent to a DLNA TV as it is carries no separate subtitle file. Send it along where the TV takes one,
   and otherwise repackage the film with them when subtitles are on.

## 🗺️ The plan for 1, 2 and 9 (28 December 2026)

**Reused.** The ladder gets one more way, `Rung.CONVERTED`, before the sound alone. A converted picture is a `RemuxedVideo`, so the DASH and
HLS lists, the pieces and `Session` stay as they are. `Part.Sent(made = Made.Converted)` already has its words on the card. The machine
in `ProcessedAudio` that makes pieces on demand (a window, waiting while ahead, starting again after a jump) moves to a class of its own,
and sound and picture both use it.

**New.** In `:core:cast`: `PictureEngine` (the port, beside `AudioEngine`), `ConvertedPicture`, `ConvertedShape` (what it becomes) and
`ConvertPace` (does the phone keep up). In `:core:playback`: `MediaCodecPictureEngine` with its GL part. The Pi has no such port, so it never
converts a picture. A Chromecast and a PC page are not walked, so for them `refusedThere` gets the same step.

**What it becomes.** H.264 in 8 bits, SDR, never taller than the source, 1080p or what the device says of H.264, and lower when a measured link does
not carry it (`LinkCarries`). 1080p, 720p, 480p. The frame rate stays; above 30 a second every other picture goes when it is taller than
720p. The bit rate is twice the usual one of `LinkCarries`, because a phone's encoder works in one pass.

**HDR and 10 bits.** The decoder is asked for SDR (`KEY_COLOR_TRANSFER_REQUEST`). Where it does not do that, the GL part maps PQ and HLG to SDR.

**Jumps and pauses.** Pieces of 4 seconds, each from a key frame. A jump starts the converter at that piece. It stays 3 pieces ahead and then waits,
so a pause costs nothing more.

**Slow or hot.** The first piece is made before the device gets the address. Slower than 1.2 times real time, or a phone that Android calls
severely hot: one height lower. Later on, three pieces in a row slower than real time do the same, from the same place. Below 480p the sound
goes alone and the card says why. It never stops. The log has the speed of each stretch.

**Heat and battery.** The card and the playing notification are there already. The card says that this phone converts, and to what.

**A photo.** The way in is `controller.showPictureOnScreen`, as for the PC page: the connected device joins the photo viewer's list. The JPEG goes to a
device that takes one (`showsStills`), otherwise a still video, made by the same converter. Totum TV's own photo page is not in here.

**Subtitles beside an original.** For DLNA: a second `res` and `sec:CaptionInfoEx`, and the header `CaptionInfo.sec`. With subtitles switched on and
a TV that does not list a subtitle kind, the pieces go first, because they carry them.

**Tests, no new job.** The table and random pairs: seconds. The fussy receivers convert with the runner's ffmpeg in place of the phone's codecs:
about 1 minute in the Kodi job. The real converter on the emulator with tiny clips: about 2 minutes over the two shards.

**Not in here:** one converted file for a device that reads no HLS. Such a TV wants MPEG-TS, so it goes with 5.

**On a real device, not tried:** which error a Chromecast gives for a sound or a container it does not take, and whether its next load comes
through after one.
