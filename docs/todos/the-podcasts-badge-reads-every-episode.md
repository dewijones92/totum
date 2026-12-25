---
title: The Podcasts badge knows an audiobook only by its missing dates
kind: todo
status: open 2026-12-24 (reading less is built, ADR 271; the audiobook rule and the timing are left)
priority: low
updated: 2026-12-24
---

# 🆕 The Podcasts badge knows an audiobook only by its missing dates

The "🆕 N" badge ([ADR 107](../adr/0107-a-tab-says-what-is-new-since-you-looked.md)) needs the ids of the last 60 days'
episodes. It used to collect every episode of every show, descriptions and chapters included, on every tab.

**Done 2026-12-24** ([ADR 271](../adr/0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md)): it reads only the ids and dates
of episodes newer than 60 days, with no schema change, and one `🆕 the Podcasts badge watches N episode(s)` line says how many
each time the app comes to the front. Pull request 103 had already taken the work off the main thread.

What is left:

- **Audiobook chapters.** ADR 107 says they never count, but the database does not store an item's kind, so every stored
  episode reads as an ordinary one. Chapters escape the count only because the Archive's items carry no date. Reading the
  feed address too (`ArchiveBooks.isBook`) would make the rule hold by itself.
- **Time it, if it still matters.** The line says how many episodes, not how long the read took. Add that only if a report
  shows the app slow to start or to come back.
