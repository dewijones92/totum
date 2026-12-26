---
title: A size can break between its number and its unit
kind: todo
status: open
priority: low
area: ui
updated: 2026-12-26
---

# A size can break between its number and its unit

With the largest letters a card says "1.96" at the end of one line and "GB" on the next. Nothing is lost, but it reads badly.

**What would cure it:** a no-break space between the two in `formatBytes` (`:core:domain`). Every size in the app comes from there, so one
change is enough. Many tests compare a whole text with a size in it, and each needs the same space.
