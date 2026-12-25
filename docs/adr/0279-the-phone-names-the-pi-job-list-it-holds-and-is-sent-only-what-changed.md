---
title: The phone names the Pi job list it holds and is sent only what changed
kind: adr
status: accepted
updated: 2026-12-25
---

# 279. The phone names the Pi job list it holds and is sent only what changed

- Status: Accepted
- Date: 2026-12-25
- Related: [ADR 126](0126-a-move-to-the-pi-sends-the-file-and-every-download-says-where.md) (the 2-second poll),
  [ADR 262](0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md)
  (`HomePace`; an older answer never replaces a newer one),
  [ADR 271](0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md) (what an answer costs the Pi),
  [ADR 100](0100-a-stalled-main-thread-logs-where-it-was.md) (the other user of "is a screen shown")
- Source: found by reading the code on 24 Dec 2026. Nothing was measured on a phone or on the Pi. The details are Claude's call.

## Context

While a job ran at home the phone asked for every job every 2 seconds, on mobile data too, whether or not anybody could see the
progress. An answer held every job, finished ones included: about 320 KB of JSON with some 500 downloads. The todo put that at 10 MB
a minute. That is the JSON, not the traffic: since 24 Dec the Pi compresses an answer of 8 KB or more, so less was sent. How much less
nobody has measured, so both sides now count it.

The phone and the Pi are updated at different times, so each must work with the other's older version.

## Decision

1. **With no Totum screen shown, a busy Pi is asked every 15 seconds, not every 2** (`HomePace`, `Pacing.offScreenMs`). Showing a screen
   again asks at once. The slower paces of ADR 262 still apply on top. `ScreensShown` is the one count of started activities; the
   main-thread watch (ADR 100) uses it too and lost its own. So does the log of a Google Photos pick (`InFrontDuringAPick`, ADR 176).
2. **The Pi numbers its list.** `JobChanges` compares each list with the one before. When a job is new, different, moved or gone, the number goes
   up by one. The number is `<list>.<count>`; the first part is new each time the server starts, so a number from before a restart
   is never taken for one from after it.
3. **`GET /jobs?since=<number>` is answered with what changed since**: the jobs that are new or different, and any that stand behind one of those, `gone` with the ids that left,
   `changesSince` with the number it starts from and `listNumber` with the number it leads to. A number that is empty, from another run,
   or older than the last 500 leavers gets the whole list, with a number and without `changesSince`.
4. **An app that sends no `since` gets the plain whole list**, as before.
5. **The phone puts the changes into the list it holds** (`HomeJobList`, `:core:data`), and what it shows is always a whole list, in the Pi's order.
   Four rules keep it right:
   - Only an answer that names `changesSince` is changes. One that does not is the whole list. So an older Pi, which names nothing, is
     read whole each time.
   - An answer older than what is held is not used: a lower number of the same list, or, when the numbers cannot be compared, one that was asked
     for earlier than the one shown. It is logged and is not a failure.
   - Changes join only when they start at or before the number held. Otherwise they are thrown away and the whole list is asked for, once.
     If that does not join either, the answer "made no sense", as any unreadable one.
   - Each job in a set of changes goes to the end of the list, in the order sent. The Pi sends every job from the first one that changed or moved, so the
     result is its own order. It moves a job to the end itself whenever it writes it, so a running download is still sent alone. A change that leaves
     a job in its place, such as an old file that vanished, brings the jobs behind it once.
6. **Both sides count** (`JobListTally`): at most every 30 minutes one line with answers, whole lists, answers with only changes, and KB of
   JSON; the Pi adds KB as sent. The totals are in a report as `home.jobListAnswers`.

## Where this differs from the todo's outline

- The outline sent every running job each time. A running job is sent only when it changed. Its bytes moving is a change, so one that is
  moving is still sent each time; one that waits is not.
- A file that vanishes from the disk needed no rule of its own. The Pi compares the jobs as it would send them, not the stored rows, so
  anything that changes a job counts.
- The order is kept, which the outline did not mention. Not everything on the phone sorts: when two jobs share a file the first one gives the row its
  buttons (`HomeJobFolds`), equal rows in the Library stay as they came, and copies start in the order of the list. With another order after a
  restart than before it, those could change by themselves.

## Consequences

- With the app closed or behind another one, the progress in the notification moves every 15 seconds, and "🏠 Ready at home" and the copy to the
  phone can start up to 15 seconds later than before. On screen nothing is slower.
- The Pi still reads its whole list for every answer. ADR 271 made that cheap; this makes the answer small.
- The Pi keeps one copy of the last list and up to 500 ids in memory. Its number starts afresh with the server, so every phone reads the whole
  list once after an update.
- The phone and the Pi can be updated in either order. The gain comes when both have it; the slower pace needs only the phone.

## Tests

`:core:data` `HomeJobListTest` (late, restarted, unjoined and old answers), `JobListTallyTest`, `HomeJobsClientTest`; `:cli` `JobChangesTest`
(with 2,000 random steps and three phones, the order included) and `APhoneFollowsThePisJobsByTheirChangesTest` (over HTTP: an old app with a new Pi, a new app with an
old Pi, a file that vanishes); `:app` `ABusyPiIsAskedLessWithNoScreenShownTest`, `ScreensShownTest`. Not checked: a real phone against the
real Pi, and how many bytes it saves there.
