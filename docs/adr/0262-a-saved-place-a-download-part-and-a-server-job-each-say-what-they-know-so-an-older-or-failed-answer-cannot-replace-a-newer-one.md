---
title: A saved place, a download part and a server job each say what they know, so an older or failed answer cannot replace a newer one
kind: adr
status: accepted
updated: 2026-12-25
---

# 262. A saved place, a download part and a server job each say what they know, so an older or failed answer cannot replace a newer one

- Status: Accepted
- Date: 2026-12-24
- Related: [ADR 53](0053-google-drive-backup.md) (backup), [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (UI work),
  [ADR 80](0080-choose-episodes-to-download-and-resume-interrupted-ones.md) (interrupted downloads),
  [ADR 110](0110-downloads-at-home-the-pi-fetches-with-the-apps-own-code.md) and
  [ADR 126](0126-a-move-to-the-pi-sends-the-file-and-every-download-says-where.md) (polling the Pi),
  [ADR 213](0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md) (guarded scopes)
- Source: nine faults found by reading the code, each then argued against by a second reader. Dewi approved fixing them,
  visible changes included. The details are Claude's call.

## Context

Most of the nine share one shape: a value arrived with no word on how old it was, or on whether it was an answer at all, and
replaced a better one. A failed read looked like an empty one. A backup's place had no time. A half-fetched file did not say
which file it was half of. A refresh saved a feed without asking whether it was still followed.

## Decision

1. **One failed disk write does not stop the Pi.** `serveAsk` runs its background work in one guarded scope
   (`withGuardedWork`), so a job that throws is logged and its siblings carry on. A guard alone would leave a download's row
   "Downloading" with no job behind it, so the job looks after its own writes: a failed progress write is skipped and counted;
   a failed final write, or one in start-up recovery, is tried again after 1, 5, 15 and then every 60 s inside the job
   (`untilWritten`), catching `IOException` only, which is what the Pi's store throws; the phone's Room store throws its own
   error, so nothing changes there. Recovery asks before each try, under the lock a delete takes, whether the row is still
   stranded, so a download deleted during the wait stays deleted. `/health` answers 503 when that scope has ended, and the process exits with 1
   when the server throws, so Docker starts it again.
2. **A refresh saves only what is still subscribed.** `SubscriptionStore.saveIfSubscribed` checks and saves in one
   transaction. `saveSource` still inserts, because subscribing and restoring need it to.
3. **"Not read" is not "signed out".** `watchedPositions()` answers `Read`, `PartlyRead`, `NotRead` or `SignedOut`. A failed
   read keeps what is held, a partly read answer is laid over it, and only signing out clears it. Signing out also clears the
   positions seen in lists, and a read begun for the old account is dropped when it lands. After a failure YouTube is asked
   again at the earliest 30 s later.
4. **A Pi that has gone is asked slowly.** `HomePace` counts reads of the job list that failed for any reason. From the third
   in a row the pause is at least the outbox's 30 s; with the phone offline, one failure is enough and the pause is the idle
   10 minutes. The network coming back, or any other caller hearing an answer, wakes the loop.
5. **A source that could not be read is said.** The subscriptions source throws on a failure, and the count of failed sources
   reaches the job's outcome and Settings ("so there may be more"). It is not a retry: that would fetch every podcast again.
6. **The Podcasts badge does not re-read every episode.** The flow is remembered, and the rows are mapped off the main thread.
7. **A part says which file it came from.** Beside `x.media.part`, `x.media.part.origin` holds the size and a strong ETag, or
   else the Last-Modified date. A resume sends `If-Range` with it, and joins a 206 only when `Content-Range` starts where the
   part ends, the total is the same, and the server names no other version. Anything else drops the part and fails in a way
   that is tried again, as a 416 does. A part from an older build has no such file: it resumes, and is noted from then on.
   Part and note are deleted by one function. A 206 that ends early is a failure that keeps its bytes, not a finished file.
8. **Two feeds that share an episode id** are logged when one takes episodes from the other (counts and feed ids, no titles).
   The schema is not changed here: see [the todo](../todos/two-feeds-that-share-an-episode-id.md).
9. **The newest place wins a restore**: see the amendment in [ADR 53](0053-google-drive-backup.md).

## Consequences

- With a server that names no version and replaces a file with another of exactly the same size, a resume still joins the
  two. Nothing the server sends could tell them apart. The Pi's own `/files` is such a server.
- A server that names a new version on every request (some hosts that stitch in adverts) starts over each time. Those are
  different bytes, so a joined file would have been broken.
- While the Pi's disk stays full, a finished download keeps its slot and its row says "Downloading" until the row can be
  written.
- The Pi must be updated for 1, and for 7 on the Pi's own downloads. The phone and the Pi can be updated in either order.

Amended 2026-12-25 ([ADR 279](0279-the-phone-names-the-pi-job-list-it-holds-and-is-sent-only-what-changed.md)): `HomePace` has one more pace, 15 s while a job runs and no Totum screen is shown. The Pi's job list now
follows this record's title too: it carries a number, and an answer older than the list held is not used.
