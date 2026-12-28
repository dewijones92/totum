---
title: A film in pieces with no index starts slowly on Kodi for Android
kind: todo
status: open 2026-12-26
area: casting
priority: low
updated: 2026-12-26
---

# A film in pieces with no index starts slowly on Kodi for Android

Kodi reads the head of every piece before it plays, with one request each. Measured on 26 Dec 2026 with Kodi 21.3 for Android on GitHub's
emulator: about 20 s for 10 minutes in 300 pieces. It grows with the film. Ubuntu's Kodi took less than a second for the same file. A real
Fire Stick is not measured. See [ADR 304](../adr/0304-a-tv-that-plays-files-is-given-the-original.md), "Limits".

**Measure first:** how long a real device takes for one request.

**One idea to look at:** Totum knows where the pieces are once it has read their heads itself, so it could give an index with the file. The
file on the disk would stay as it is.
