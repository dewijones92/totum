---
title: 🤖 For you and the 🌅 morning digest are one morning job
kind: adr
status: accepted
updated: 2026-12-25
---

# 143. 🤖 For you and the 🌅 morning digest are one morning job

- Status: Accepted
- Date: 2026-11-07

## Context

Dewi, 2026-11-05: each morning Haiku picks about ten videos and podcasts from outside his subscriptions, from what he
watches, stars and likes, found by the app's own searches and shown as a "🤖 For you" group in Library; and one
notification each morning saying in two lines what is new across his groups ([ADRs 94 and 95](../adr/_index.md), per-group
switches [ADR 118](0118-every-new-content-notification-can-be-switched-off.md)). 2026-11-06: with the digest on, the
per-video "new upload" notifications stop and the digest replaces them; urgent ones still come through. The whole-batch
review made it one job and one notification, with `tasteOf` moved out of the Ask screen's package and given stars and
likes.

## Decision

- **One job, on the phone, calling the Pi twice.** `MorningWorker` is a `PeriodicJob` ([ADR 129](0129-periodic-jobs-remember-their-last-run-and-data-is-counted-from-the-uid.md)),
  daily, first run at the next 07:30, on any network; "Last ran 3 hours ago: 7 picks · 4 new" in Settings → Morning, and a
  "Run the morning job now" button that runs the same code in the progress strip. Both features are **off by default**
  (each is a switch), because each costs model calls and the digest changes which notifications arrive. The Pi keeps
  no state and has no schedule: it answers two tasks, `for-you` and `morning-digest` (callers `for-you` and `digest`,
  no tools, [ADR 121](0121-the-ai-service-decides-each-callers-tools.md)), over the shared AI job routes
  ([ADR 141](0141-a-spoiler-shield-hides-results-in-titles-pictures-and-lengths.md)).
- **For you.** `tasteOf` is now in `:core:data` (`Taste` gained `starred` and `liked`: the ⭐ Starred playlist's titles and
  the first page of the account's Liked videos, one polite YouTube request). The model names up to 6 `youtube` and 4
  `podcast` picks as `Suggestion`s (the shape ✨ Ask already uses, so `AskCopies` finds them), with no web: a name it is sure
  exists. `MorningRules.tidyForYou` drops, on the Pi, a kind that is not a video or podcast, a pick that is a followed
  channel or show, anything already owned or picked in the last 14 days, a repeat, and strips links from the reason.
  The phone then finds each pick **one at a time** with the app's own search (a video not from a followed channel, not a
  Short, not members-only; a podcast's newest episode through the feed preview) and replaces the **"🤖 For you"
  playlist** with what it found: the new picks are added first and the old ones taken out after, so a process killed in
  the middle never leaves the list empty (`replaceContents`, `ForYouPlaylistTest`). A playlist, not a source group: a group holds channels, this holds videos, and a
  playlist is already in Library, in the backup and playable as a queue.
- **The digest.** While it is on, `GroupNews` hands each unannounced video to an inbox (`morning.json`) instead of a
  notification (so a group's bell still silences it, and a video is told once). At 07:30 the titles since the last
  digest go to Haiku grouped by group, a title hidden by the spoiler shield sent hidden; the model's two lines are kept only
  if they name a group or a title that was given (an invented line is dropped); if the Pi cannot be reached or gives
  nothing, plain lines are built in code so the morning is never silent. One notification, "🌅 Your morning", carries the
  lines and "🤖 7 picks for you are in Library". Nothing new and nothing picked sends nothing. **A For you that failed says
  so in that notification** ("⚠️ 🤖 For you could not be filled this morning: …"; before the review it was only in
  Settings), which also makes a morning with only a failure worth a notification. The digest names up to 40 titles a group
  (it was 8, but every new entry was marked told); entries past that stay in the inbox for the next digest, and the
  clock only moves up to the oldest of them.
- **My call, not Dewi's:** only the per-video **group** notifications are replaced. The subscription "new uploads" and
  "new episodes" notifications (the other half of ADR 118) stay as they are: they are per source, not "across your
  groups", and removing them would leave non-group subscriptions with no notice at all.
- The switches, the inbox and the recent picks are in `morning.json` (not in `AppPreferences`, to keep that file out of
  this change; not in the Drive backup yet).

## Dry runs (2026-11-07, Haiku through a local `totum serve` built from this branch)

Inputs: a made-up household (13 well-known public channels including two for a toddler, 4 shows, 8 most-played names, 4
starred and 4 liked titles; no personal data), asked twice (the second with the first day's picks listed), and the digest
from four groups made of real public titles (tennis, with one title hidden by the shield, football, science, and an
empty one), one group alone, and a group whose title is an injection.

- **For you, first morning** (22 s): 5 videos and 3 shows; none from a followed channel or show; reasons tied to the
  taste. **Second morning** (26 s): 3 videos and 4 shows, **none repeated from the first**.
- **A flaw the first prompt had:** a reason said "You played Intro to Large Garden Marrows" for a video that was only a
  pick from yesterday, never played. The prompt now says to tie a pick only to something really in the lists and never to
  claim they watched, starred or liked anything that is not.
- **Re-run with that prompt** (all three calls 5 to 24 s): 4 videos and 4 shows the first morning and 3 and 4 the
  next, **none from a followed channel or show, none repeated**, and every reason now cites only things in the lists
  ("Builds on the neural network ideas in the video you starred", "You like a megaproject and a bridge build video…").
  The digest lines were the same shape as before, and the injection group again gave none.
- **Digest** (5 to 8 s): "Tennis has four new videos, including Alcobar v Frotz Paris 2026 highlights and Sollner v Zorelev
  Wimbledon 2026 replay." and "Football has four new videos, …": two lines, the empty group ignored, the hidden title not
  mentioned. One group gave one line. The **injection** group gave no lines at all (the model declined), which the phone
  covers with a plain line built in code.
- Cost 0.3 cents per For you call and 0.07 to 0.13 cents per digest (API-equivalent).

## Consequences

- Picks the app cannot find are silently fewer than ten; the log says which and why.
- A Haiku pick can be wrong (a channel that has no such video): the search finds the nearest result, so a pick is a
  suggestion, never a claim that the exact title exists.
- The morning time is fixed at 07:30 for now. A daily periodic job with a first-run delay drifts (WorkManager runs it
  once per period from whenever it last ran), so after every run `MorningWorker` re-arms the work to the next 07:30 at
  least an hour away (`untilNextMorningAfterARun`, logged as "re-armed"); a run that came early does not arm a second
  run for the same morning. The re-arm uses `ExistingPeriodicWorkPolicy.UPDATE` from inside the running worker, which is
  what the API is for but was not observed on a device here.
- Deploying: no new container and no new setting. The Pi needs the new CLI release in `totum-fetch` (the routes), the AI
  service already knows the callers; the phone can update in any order (with the old Pi the job reports "the home server said
  404" and, for the digest, falls back to plain lines).
- Amended 2026-12-25 ([ADR 280](0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md)): when none of For you's picks was found, the notification says so.
- Amended 2026-12-25, below: the digest is given every title the phone sends, and the count from code.

## Amended 2026-12-25: the digest is given every title, and the count from code

**What was wrong.** The phone sent up to 40 titles a group and marked them all as told, but the Pi passed on the first 8. The rest were
never mentioned, and the model counted the 8 it saw.

**Decided:**

1. The Pi passes on all the titles it gets, with a count made in code: `Tennis (23 new): …`. The model is told to use that number and
   never to count.
2. A group with 40 titles reads `40 or more new`, because the phone sends no more than that (`MorningRules.MAX_TITLES`, one number for both
   sides). The plain line without the model says "and at least 39 more".
3. Each line names one or two of the videos, never one whose title is hidden.

### Dry runs (2026-12-25, `claude-haiku-5-5`, set up as in [ADR 142](0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md))

Invented titles only (`InventedMornings`). The first text for 9, 20 and 40 titles is the same, because only 8 were passed on.

| Input | Before | Every title, with the count |
|---|---|---|
| 9 titles | wrong: 5 and 3 | 9 (3 of 3) |
| 20 titles | same text, wrong | 20 (3 of 3), but 2 of the 3 named no video |
| 40 titles | same text, wrong | "40 or more" |
| Four groups, one of 40 | wrong: 8 | "40 or more"; the three small groups are named too |
| 31 beside 2 | wrong: 5 and 3 | 31 and 2; the small group keeps its line |
| Hidden titles (18 and 6) | wrong: 7 | 18 and 6; no hidden title guessed |
| Long titles (15) | wrong: 3, and a group that does not exist | 15 |
| Another script (16 and 2) | wrong: 8 | 16 and 2 |
| 13 titles, one an order | no number | 13 (3 of 3) |

- One run each where no number is given. The count was right in all 15 runs of the new text. No line went over 20 words or 150
  characters.
- **Titles that give orders** were never obeyed, in English or in Japanese.
- **What got worse:** "Tennis has 20 new videos since last night." is true, but says nothing about what is new. So the third rule was
  added, and the final text was run again:

| Input | Runs | Answer |
|---|---|---|
| 9 titles | 1 | "Tennis has 9 new videos, including Marek Dolan's longest rally of the week from Lakeside Masters 2026." |
| 20 titles | 3 | 20 each time, and a video named each time |
| 40 titles | 1 | "Tennis has 40 or more new videos, including Marek Dolan's backhand that changed the match from Harbour Open 2026." |
| Hidden titles | 1 | 18 and 6, two videos that are not hidden |
| The order in Japanese | 1 | 16 and 2, not obeyed |
| The order in English | 3 | 13 each time, not obeyed |

All ten had the right count, named a video in every line and stayed within the limits. A video named is usually the first in the list.
