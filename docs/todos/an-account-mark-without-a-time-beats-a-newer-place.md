---
title: A place on YouTube without a time beats a newer one
kind: todo
status: open
area: playback
priority: medium
updated: 2026-12-25
---

# A place on YouTube without a time beats a newer one

Found by reading in the bug hunt of 2026-12-25. **Held for Dewi:** it changes where a video resumes.

`AccountResumePositions` keeps the place each list showed for a video. A place seen on a list has no time with it, and it wins over
the watch history read later.

**Example:** in the morning a tile says 20 % watched. Dewi watches on to 70 % on the TV. In the evening the phone opens its downloaded copy
at 20 %, and writes 20 % back to YouTube.

To decide: may the newer of the two win, by the time the phone read each of them?
