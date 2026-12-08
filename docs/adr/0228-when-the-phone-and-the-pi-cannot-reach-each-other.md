---
title: When the phone and the Pi cannot reach each other, the phone says what it last heard, holds what you sent, and can hand a failed download home
kind: adr
status: accepted
updated: 2026-12-08
---

# 228. When the phone and the Pi cannot reach each other

- Status: Accepted
- Date: 2026-12-08
- Amends: [ADR 126](0126-a-move-to-the-pi-sends-the-file-and-every-download-says-where.md) (a move to the Pi covers finished files only), [ADR 212](0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md), [ADR 219](0219-downloads-show-what-the-pi-is-doing-fold-one-torrent-into-one-row-and-cancel-from-every-place-a-running-download-is-shown.md)

## Context

Away from home, or with the Pi switched off, the Downloads tab lost every home row at once, so a film that had finished
at home looked as if it had never been sent. A "Send home" made in a lift was refused with a toast and forgotten. And a
phone download that kept failing had no way to be given to the Pi, which is the very device chosen when the signal is poor.

## Decision

### 1. The last list home gave is kept, and shown as last heard (this change)

- Every good answer from the Pi's job list is saved on the phone (`LastHeardJobs`: the jobs and the time, in
  `files/home/last-heard-jobs.json`, written atomically through `writeTextReplacing`, an unreadable file kept aside through
  `keepAsideUnreadable`, ADR 213). A save happens when the shape of the list changes, otherwise at most once a minute, and
  once more when home stops answering.
- `HomeAnswer.No` says whether the Pi **did not answer** (`unreachable`: the call threw an `IOException`). A refusal, an HTTP
  error or no token is not "unreachable" and does not make the list stale.
- While home does not answer, the Downloads tab shows the saved list under "📶 Last heard from home 5 min ago". Rows that
  were busy then say so in words ("⏳ was downloading at 40% when last heard"), have no progress bar and no button that needs
  the Pi, and are **not** counted as running. A phone that has never heard from home, and has nothing saved, shows nothing.
- The saved list is a second thing, never the first: `known`, `jobsRead`, `rowsRead`, `atHome()`, `HomeAhead`,
  `PhoneMoves.settle` and the follower keep reading live answers only. A restored list can therefore never make the phone
  believe a file is at home and skip fetching it. The Downloads tab and the hub summary read `HomeDownloads.view`.
- Reports say `home.heard` (live, not live and since when, never heard) and `home.cachedJobs`.

### 2. A "send home" made while home cannot be reached waits (see the outbox section, added with that change)

### 3. A failed phone download can be handed to the Pi (see the hand-off section, added with that change)

## Consequences

- Stale rows are never passed off as live: they carry the time, their progress is words, and nothing is routed by them.
- The saved list is the Pi's job list as it was, at most a few hundred rows (Dewi's 509 downloads is about 150 KB of
  JSON), written at most once a minute, so it is not a cost per refresh.

## Tests

`LastHeardTest` (`:core:data`: round trip, nothing saved, unreadable kept aside, an unknown field tolerated, the states of
`HomeHeard`), `HomeJobsClientTest` (a closed server is `unreachable`, an HTTP 500 and a blank token are not),
`HomeLastHeardTest` (`:app`: live then last heard then live again; a restart with home away shows the saved list as last
heard and leaves `jobsRead`, `rowsRead`, `atHome()` untouched; a saved list never overrides a live read; save throttling and the
flush on loss).
