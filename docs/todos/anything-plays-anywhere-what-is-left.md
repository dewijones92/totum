---
title: 🪜 Anything plays anywhere, what is left
kind: todo
status: open 2026-12-28 (the ladder, every sound, live, the converted picture, photos and subtitles are built, ADR 323)
area: casting
priority: high
updated: 2026-12-29
---

# 🪜 Anything plays anywhere, what is left

[ADR 323](../adr/0323-nothing-is-refused-while-a-way-is-left.md) has the ladder. This is missing:

1. **VC-1, WMV, and XviD where a phone has no decoder for it.** The FFmpeg in the app (nextlib) has none of the three either. In an MKV
   the sound can go alone. Media3 has no reader for a `.wmv` file at all, nor for the MPEG-1 file of a Video CD, so those go as the original or not.
   *A lead:* our own `libffmpeg.so` reads both files already. All its decoders and encoders are off (`tools/ffmpeg/build-ffmpeg-android.sh`). With
   `vc1`, `wmv1` to `wmv3`, `wmav1`, `wmav2`, `wmapro`, `mpeg4` and `msmpeg4v3` on, and raw pictures and sound as output, it grew by 0.34 MB for arm64,
   from 7.22 to 7.56 MB (built on GitHub, 29 Dec 2026, only its size was looked at). It is a program and not a library, so its pictures would come to the
   converter through a pipe.
2. **One converted file for a device that reads no HLS.** The stand-in "an old TV that reads no pieces" shows it: it gets a plain no for
   everything it does not take as the original. Such a TV wants MPEG-TS, so it goes with 3.
3. **TS pieces for YouTube**, so that Kodi for Android keeps its place at a jump.
4. **Several channels** where the device says it takes them.
5. **The choice about the sound for a device the Pi plays to.**
6. **The ladder over the public address**, for a cast from a friend's house.
7. **A photo on a Chromecast, straight from the phone.** Media3's `RemoteCastPlayer` owns the queue there, so a photo would have to go in and out of
   it without losing the item that plays. Nothing on GitHub can test that.
8. **A photo from the Pi to a DLNA TV, Kodi or AirPlay.** The Pi still refuses it, though a DLNA TV that takes photos could have the file.
9. **A film without sound that the Pi sends in pieces** still fails, because the Pi's sound converter calls it a source that does not answer.
10. **A 1080p that a TV refused is tried again the next time**, although 480p then played. The memory keeps the way, not the height.
11. **Fewer lines at first for a phone that is always too slow.** What was too much is forgotten when the cast ends.
12. **An old film on the phone's own screen.** Where Android has no decoder the phone plays the sound alone. The library that converts such a film for a TV
    also has a ready renderer for the screen (`FfmpegVideoRenderer`). It needs: that renderer after Android's own in `silenceAwareRenderers`
    (`AudioChain.kt`), the same waiting at a cut silence as `SilenceCutPauseVideoRenderer`, `PlatformVideoCodecSupport` that counts it, so a film is
    not turned away before, and a look at the battery and at a slow phone. It does not take the combs out of an interlaced picture.
13. **Combs in H.264 from a TV broadcast.** Only MPEG-2 is looked at.
14. **Take `StaysAtItsEnd` out when Totum moves to Media3 1.12.** 1.11.1 and 1.11.2 give the last picture of an MPEG-2 film again each time its reader
    is asked at the end. 1.12.0-rc01 and rc02 do not: `H262Reader.endOfInputReached` forgets the picture once it is given, so nothing has to be reported.
    That is the only picture reader an `.mpg` has, and its sound readers (MP2, AC-3) do nothing at the end; a `.ts` with MPEG-2 uses the same class (all
    read in their source, 29 Dec 2026; 1.12 was not run). `AnMpeg2FilmEndsOnceTest` tells: its `aKnownDifference...` turns red with the update. Then take
    the class out; the other two stay, and are red if an end still does not come.
15. **The Dolby sound of a DVD film arrives damaged.** Each piece of AC-3 in an `.mpg` begins with four bytes of the DVD's own, and Media3 1.11.1 leaves
    them in the sound. Of the 188 frames of a made-up film, 21 came out as they went in (emulator, 29 Dec 2026; nobody has listened to it). It is read
    the same way for the phone's player and for a converted cast. 1.12.0-rc02 skips the four bytes, by its source. A cure before that would be a small
    wrapper beside `StaysAtItsEnd`.
16. **An `.mpg` the converter cannot open.** One with H.264 (Media3 takes every picture in an `.mpg` for MPEG-2), and a sound-only one under 1 MB (it
    never says that it has found all tracks). Both seen with Media3's own reader on an emulator, 29 Dec 2026; the phone's player was not tried.

**On a real device, not tried:** which error a Chromecast gives for a sound or a container it does not take, and whether its next load comes
through after one.
