---
title: The WebM over HLS test went red once
kind: todo
status: open 2026-12-26 (seen once in CI, green in the next run; no cause proven)
area: casting
priority: low
updated: 2026-12-26
---

# The WebM over HLS test went red once

`CastStreamServerHlsPictureTest`, "an ffmpeg-based HLS player is sent a VP9 WebM and an AV1 MKV at an address cut the same way", failed once in
a trial run of `:core:cast` on 26 Dec 2026, after 5 ms:

```
java.lang.AssertionError at CastStreamServerHlsPictureTest.kt:315
```

Line 315 asks for `CODECS="vp09.` in the first playlist. So the first answer had no codec in it, or was no playlist. The change under trial did not
touch that path, and the next run was green.

When it is seen again: have the assertion print the whole answer and `tv.refused`, because the log did not say what came back. The first
thing to look at is whether the test's own origin already answers when the playlist is asked for.
