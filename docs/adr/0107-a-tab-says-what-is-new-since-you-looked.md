---
title: A tab says what is new since you last looked at it
kind: adr
status: accepted
updated: 2026-12-24
---

# 107. A tab says what is new since you last looked at it

- Status: Accepted
- Date: 2026-10-31

## Context

Dewi: *"our bottom tabs … podcasts especially … a number that pops … to indicate, hey, there's something new
here."* The Library tab already wore a "🆕 N" badge for its groups (ADRs 94, 95); nothing else did, so new
episodes that the six-hourly refresh (`NewContentWorker`) had already fetched sat unnoticed until the tab was opened.

## Decision

- One rule for the dock (`TabNews`): a tab wears "🆕 N" for what arrived since you last looked at it, and the tab
  you are on wears none (the Library's badge now also hides while you are on the Library; its tiles say the same).
- **Podcasts:** N is the episodes that **arrived** since the Podcasts tab was last opened or left, however long ago
  they were published: the ids of the last 60 days' episodes are kept when you look (`TabSeenStore`,
  `totum_tab_seen` prefs), and an episode not among them counts. (First built by publish time, which missed an
  episode published before you looked and fetched after, the six-hourly refresh's ordinary case; the Opus review
  caught it the same day.) Audiobook chapters never count. A tab never looked at (a fresh install, or the first
  run of this build) starts from what is there once the episodes have loaded, so it never shows every episode ever.
- **Videos:** no badge, by choice: the Videos feed is hidden until asked (ADR 19) and a count would be the pull that
  feature exists to remove. **Music** and **Queue** have nothing that arrives by itself, so no badge.
- Logged: when a tab is looked at and what it cleared, and the count whenever it is above zero.

## Consequences

- The badge only moves when episodes are fetched: by the six-hourly refresh, pull to refresh, or the All subscriptions
  page. No extra refresh was added.
- A new tab that wants a badge adds its count to the one map in `AppShell`'s `BottomBar`.

Amended 2026-12-24 ([ADR 271](0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md)): the badge reads only ids and dates newer than 60 days. An episode
with no date never counts, which is what keeps an audiobook's chapters out: the database does not store an item's kind.
