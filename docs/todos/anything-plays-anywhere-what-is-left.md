---
title: 🪜 Anything plays anywhere, what is left
kind: todo
status: open 2026-12-28 (the ladder, every sound, live, the converted picture, photos and subtitles are built, ADR 323; what a phone cannot decode is next)
area: casting
priority: high
updated: 2026-12-28
---

# 🪜 Anything plays anywhere, what is left

[ADR 323](../adr/0323-nothing-is-refused-while-a-way-is-left.md) has the ladder. This is missing:

1. **What a phone has no decoder for**: MPEG-2, VC-1, XviD where a phone has none, and 10-bit H.264.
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

**On a real device, not tried:** which error a Chromecast gives for a sound or a container it does not take, and whether its next load comes
through after one.
