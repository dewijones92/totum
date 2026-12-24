---
title: The Podcasts badge reads every episode in full
kind: todo
status: open 2026-12-24 (likely, not measured; pull request 103 took the work off the main thread)
priority: low
updated: 2026-12-24
---

# 🆕 The Podcasts badge reads every episode in full

The "🆕 N" badge ([ADR 107](../adr/0107-a-tab-says-what-is-new-since-you-looked.md)) needs the ids of the last 60 days'
episodes. It collects every episode of every show, descriptions and chapters included, on every tab.

Pull request 103 (merged 2026-12-24) maps them off the main thread and stops a redraw of the bottom bar from reading them
all again. What it left:

- **Read less.** A query of only id, date and feed address for episodes newer than 60 days. No schema change:
  `PodcastDao`, one method on `SubscriptionStore` and `PodcastRepository`, and `TabNews` over that small type.
- **Measure it.** One line at the first read: how many episodes, how long to read and to map. Without it nobody can say
  whether this mattered.
- **Audiobook chapters.** ADR 107 says they never count, but the database does not store an item's kind, so every stored
  episode reads as an ordinary one. Chapters escape the count only because the Archive's items carry no date. Reading the
  feed address (`ArchiveBooks.isBook`) would make the rule hold by itself.
