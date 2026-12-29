---
title: Totum TV decodes for itself, and says what it can
kind: todo
area: cast
priority: medium
status: open — written (ADR 324); to try on a real TV, and the phone could use the same decoder
updated: 2026-12-28
---

# Totum TV decodes for itself, and says what it can

Written on 28 Dec 2026: how and why is in [ADR 324](../adr/0324-totum-tv-decodes-for-itself-and-says-what-it-can-and-cannot-play.md).

## To try on a real TV

- [ ] Dolby and DTS with a soundbar: does it get the original? The log says "the sound is passed on as it is".
- [ ] 1080p and 4K for five minutes, at 24 and 50 frames a second, 8 and 10 bits. The log says how many frames were missed. Software for
      pictures is worth thinking about again only if a cheap TV box keeps up.
- [ ] HDR.
- [ ] TrueHD and DTS with eight channels on a 32-bit TV: does our decoder keep up?

## Left to do

- [ ] **"Who does the hard work? Automatic · The TV · This phone"**, for each TV, on the phone. Only once something can convert (ADR 323).
- [ ] **The phone's own sound decoder.** NextLib could make way for the same module there: about 5 MB less, a step of its own with a soak.
- [ ] **DTS in a transport stream of the Blu-ray kind** (stream type 0x82) has no sound, on the phone and on the TV, and nobody is told. The
      same number means subtitles in American recordings, so Media3's flag for it (`FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS`) stays off: it would
      take those for sound. Only the name "HDMV" in the description of the programme tells them apart, and Media3's `TsExtractor`
      skips it. To do it, `totumExtractors()` would have to read that table itself, or Media3 to offer it.
