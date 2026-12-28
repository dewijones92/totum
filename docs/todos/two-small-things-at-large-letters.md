---
title: Two small things at large letters
kind: todo
status: open
priority: low
area: ui
updated: 2026-12-28
---

# Two small things at large letters

Found while the actions of a list were checked at the largest letters ([ADR 326](../adr/0326-the-actions-of-a-whole-list-come-back-with-a-small-scroll-up.md)).

- **"⏯️ In progress" breaks in the middle of a word** in the play-state filter on Videos and on a podcast's page: "progre", then "ss". The
  three parts share the width equally, so the longest word does not fit its third. Nothing is lost, but it reads badly.
- **The limit for "large letters" is written twice**: `lettersAreLarge()` in `ui/common/LargeLetters.kt`, and a copy of the same 1.5 in the
  kids' `VoiceCheck.kt`. The kids' page should ask the shared one.

**What would settle it:** let the filter wrap onto more lines, or scroll, at large letters; and one call in `VoiceCheck.kt`.
