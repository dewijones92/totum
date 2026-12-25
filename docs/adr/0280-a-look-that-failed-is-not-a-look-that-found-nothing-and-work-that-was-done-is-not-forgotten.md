---
title: A look that failed is not a look that found nothing, and work that was done is not forgotten
kind: adr
status: accepted
updated: 2026-12-25
---

# 280. A look that failed is not a look that found nothing, and work that was done is not forgotten

- Status: Accepted
- Date: 2026-12-25
- Extends: [ADR 59](0059-new-uploads-flow-into-shuffled-groups-and-an-inbox.md) (New),
  [ADR 111](0111-finished-torrents-at-home-are-filed-into-jellyfin.md) (filing),
  [ADR 142](0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md) (summaries),
  [ADR 143](0143-for-you-and-the-morning-digest-are-one-morning-job.md) (For you),
  [ADR 124](0124-work-apps-are-snoozed-outside-work-hours.md) (Work apps),
  [ADR 262](0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md)
  (an older or failed answer cannot replace a newer one)
- Source: eleven faults found by reading the code on 24 December 2026, while Dewi is away. None came from a report. The
  choices are Claude's.

## Context

Most of them are one of two mistakes. The app took "I could not look" for "there is nothing", or it did the work and then
lost it: a restart, a page that closed, a slower answer that arrived later.

## Decision

### On the Pi: a filed film keeps its place

The Pi moved a finished film into the Jellyfin library, made its subtitle files, told Jellyfin, and only then saved where the film
was. Stopping in between (an update restarts the server) left a download record pointing at a file that was gone.

- The move is written down first (`filing-moves.tsv` in the data folder), then made, and the new place is saved **straight after**.
  Subtitles and Jellyfin come after that, and a failure in the subtitles cannot undo a filing.
- If the note cannot be written, the move is not made. The film stays playable where it is.
- If the place cannot be saved after the move, saving is tried again until it works, and the note stays until it has.
- At start-up the notes left over are finished: file moved, so the place is saved; file not moved, so the note is dropped.
  When neither can be seen (the disk is not there yet), the note is kept for the next start.
- **A film lost before this existed is looked for once per start.** It counts as found only when exactly one library video has
  the same title and year (or the same show and episode), the same extension, was last written between an hour before and a day
  after the download ended, and belongs to no other record. Two fits, or none, change nothing and are logged.

### New: a channel whose feed fails

New read a channel's feed, and when that failed read its page instead. The page is a longer, different list, so old videos looked
new and were queued.

| The feed | What New does |
|---|---|
| fails for now (no network, a server error, a reply that is not a feed) | the channel is not read this time, its memory is kept, and it is named among the failed ones, as a failed source always was |
| is gone (404 or 410) | its uploads page is read, with a memory of its own. Only what stands above the newest video already known counts as new, also when a deleted video lets an older one onto the page. When nothing on it is known, it is a first look and adds nothing |
| is gone for more than 20 channels in one check | taken for a fault at YouTube's end: no page is read, all are named as failed |

So a channel whose feed never comes back does not go quiet, and one bad minute does not fill the queue. A channel without an
account id has no feed and always uses its page.

### Videos: a feed

- **Pull to refresh saves what it fetched and fetches Shorts**, as opening the app did. The Shorts cost up to **12 more YouTube
  calls per pull**, one for each of the first 12 channels, all through the one gate (at most 4 at once).
- A feed or a page of one that arrives after another feed was chosen is dropped.
- In a group, a channel that cannot be read keeps the videos last known for it. No extra calls.
- On a channel's page a video that stands on two pages is listed once. Two rows with one key could close the app.

### Summaries and questions

- "Summarise again" and a question belong to the app, not to the page: they finish when the page is left, and the answer is there
  on coming back. A summary that was asked for again and failed says so beside the old one. Cancel says "✋ Stopped".
- Questions and answers are kept until the app closes: 20 questions each for the last 20 items. They are not written to disk.

### Ask and For you: "could not look" has words

- A suggestion that was searched for without a result, when a search failed, says the search failed and not "nothing found".
- For you says "❌ Nothing it picked could be found (N looked for)" when none of its picks was found. It used to say nothing.

### Smaller

- A playlist deleted from its own page and brought back with Undo opens again. It used to close itself.
- Undoing a delete is no longer counted as a new download in the stats.
- Work apps: hours that end at or before their start are refused, and the day keeps the hours it had, with a line that says so. Before,
  they switched the day off, so work apps were silent all day.

## Consequences

- One more file on the Pi. It is empty except while something is being filed.
- The search for a lost film trusts a title, a date and an extension, never a guess between two. A film it does not find has to be
  downloaded again or found by hand.
- A dead channel's page costs one more call per check than its feed did, for at most 20 channels.
- Not built here, because both change what an AI is given and need dry runs with the real model first (done later the same day,
  [ADR 142](0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md) and [ADR 143](0143-for-you-and-the-morning-digest-are-one-morning-job.md)):
  [the morning digest is given fewer titles than the phone sends](../todos/the-morning-digest-drops-titles.md), and
  [a question about a long transcript can lose the parts chosen for it](../todos/a-long-transcript-loses-the-parts-chosen-for-a-question.md).

## Checked

By reading and by the tests in [tests/_index.md](../tests/_index.md) ("Bug hunt 6"). Not on a phone, nor with the Pi's real library.
