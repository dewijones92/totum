---
title: Two feeds that share an episode id take it from each other
kind: todo
status: open 2026-12-24
area: podcasts
updated: 2026-12-24
---

# Two feeds that share an episode id take it from each other

`podcast_episodes` is keyed by the episode's id alone, and the id is the feed's `guid`. A publisher that lists one episode in
two feeds (a main show and a "best of", or an ad-free copy of a show) sends the same `guid` twice. Each refresh saves with an
upsert, so whichever feed refreshed last owns the episode, and it disappears from the other show's page.

**Seen by reading, not on a phone.** Since [ADR 262](../adr/0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md) a save that takes episodes from another feed logs
`dewidebug saving feed … took episodes other feeds held under the same id`, with counts and feed ids. Wait for that line in a
report before building this: it says whether it happens to Dewi, and how often.

## Outline

1. **Key `(feedId, id)`** in `podcast_episodes`. Room cannot change a primary key in place, so the migration makes a new table,
   copies the rows, drops the old table and renames. Every existing row keeps its feed. Read
   [room-schema](../how-to/room-schema.md) first: the version goes up, and the whole `:core:database` instrumented suite runs.
2. **`PodcastDao`** already names the feed in its queries; `heldByOtherFeeds` and its log line go, as nothing is taken any more.
3. **List keys**: `PodcastsScreen` uses `key = { it.id.value }` over episodes of all feeds. Two rows with one id would crash the
   list, so the key becomes the feed and the id. Check every other list that can mix feeds.
4. **What stays shared on purpose**: progress, downloads, the queue and history are keyed by the item id, so an episode played
   in one show is played in the other. That is probably what a listener wants. Ask before changing it.
