---
title: When the phone and the Pi cannot reach each other, the phone says what it last heard, holds what you sent, and can hand a failed download home
kind: adr
status: accepted
updated: 2026-12-26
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

### 2. A "send home" made while home cannot be reached waits in an outbox and goes when home answers

- A send the user made (⬇️ At home, Send home from the share sheet, an episode batch) that gets no answer from the Pi
  (`HomeAnswer.No.unreachable`) is held in `SendOutbox`, persisted in `files/home/send-home-outbox.json` (atomic,
  durable, an unreadable file kept aside). A refusal (no room, not signed in, an item the Pi cannot fetch) is **not**
  held: it is told as before. An automatic send (`HomeAhead`) is not held either; it keeps its own 30-minute retry.
- An entry is `QueuedJob` (the exact `HomeJobRequest`, keyed by the item id) or `QueuedShare` (a shared magnet, which
  cannot be prepared without the Pi, keyed by its text). The same key sent again replaces the entry (the latest ask
  wins), so tapping twice in a lift is one waiting send.
- A waiting send shows as a progress-strip row ("⏳ Waiting for home · title", Cancel withdraws it), as a row at the
  top of the Pi section with "Don't send", in the Pi chip's count, and as a notification that says whether the phone
  has no signal or only home cannot be reached (`PhoneSide.online`, from the existing `NetworkStatus`).
- It is sent after every successful read of the Pi's jobs, and while any entry waits the app checks every 30 s
  (`Pacing.outboxMs`) instead of every ten minutes; a network change triggers a read at once. The first entry that waits wakes
  the check (2026-12-26): it used to begin only when the ten minutes already begun were over. Nothing is attempted
  while the phone itself is offline. The sign-in handover runs before a waiting video is sent, as for a direct send.
- An entry leaves the outbox only when the Pi answers: accepted (the job is then followed like any other), or
  refused (told, not retried for ever). A send whose answer was lost stays, and its resend reaches the Pi again.
- **Idempotency needs no wire change.** The Pi's job id is the item id and `DefaultDownloadManager.start` keeps one
  fetch per id ("already fetching, not starting a second") and treats a held copy as done ("already on the phone"),
  so the same request twice is one job and both answers are `ok`. The request itself is byte-for-byte what a direct
  send makes. Deploy order is therefore **any**: an old Pi receives what it always received, and a new Pi never needs
  anything an old phone does not send. `HomeJobResendIsIdempotentTest` (`:cli`) proves the Pi side;
  `SendHomeOutboxTest` proves the lost-answer resend on the phone.
- Both sides are logged: `dewidebug outbox: held / replaced / sending / dropped` with the key, the reason and the count
  left on the phone; the Pi logs each `job <id>` it receives. Reports say `home.outbox`, `home.lastAnswerUnreachable`
  and `home.phoneOnline`.

### 3. A failed phone download is offered to the Pi, and the phone's row goes once the Pi has it

- A download that **stopped** (a row under "Failed", not a retry that is still pausing under ADR 212) shows
  "🏠 Download at home instead" when the home server is configured and the failure is not `PERMANENT` (members-only,
  age-gated, gone, an ffmpeg-only format: the Pi, with no account of its own, would meet the same wall). Out of space, a
  refusal and anything unclassified qualify; out of space is the case it was built for.
- It is an **offer, not automatic.** Sending home spends the Pi's disk, bandwidth and a YouTube call, and a phone that
  has just failed may be failing for a reason the Pi shares. The person chooses. (Automatic hand-off is the open question
  in the report to Dewi, not a thing this ADR settles.)
- The tap goes through the one send path (`HomeDownloads.startNow`, so the outbox, the sign-in handover, the refusal
  wording and idempotency of section 2 all apply) with the remembered "Download at home" choice (`chosenForHome`): a
  failed record keeps no audio-only or height intent, so the remembered choice is the only honest one.
- The hand-off is **recorded** in `PhoneSide.handedOff` (`KeptAtHome`, `totum_handed_off_home` preferences) from the tap
  until the Pi lists the job. While it waits, nothing on the phone changes: the failed row stays, so a hand-off made
  while home is away (held in the outbox) or refused loses nothing. A refusal or "no home server" releases the record.
- When the Pi lists a job for a handed-off id, the phone's failed row is removed (`deleteOnPhoneOnly`: the id is kept
  at home, so it is not copied back by itself) and the record is released. If a copy finished on the phone meanwhile
  (the person retried), nothing is deleted: both copies are kept. Reports say `home.handedOff`, and each step logs
  `dewidebug hand-off:` with the id, the cause that made it, the answer and why a row stays or goes.

## Consequences

- Stale rows are never passed off as live: they carry the time, their progress is words, and nothing is routed by them.
- A waiting send and a hand-off both end in the Pi's own answer, never in the phone's guess: nothing is dropped on a
  timeout, and a resend can only repeat a job the Pi already deduplicates.
- Not built here: offering the hand-off on a retry that is still pausing (ADR 212 says that is a pause, not a failure),
  and sending a hand-off automatically.
- The saved list is the Pi's job list as it was, at most a few hundred rows (Dewi's 509 downloads is about 150 KB of
  JSON), written at most once a minute, so it is not a cost per refresh.
- Amended 11 December 2026 (Wave E, pack H): withdrawing a held hand-off from the Downloads list also releases its record in
  `totum_handed_off_home` (it used to remove only the outbox entry, so a job of the same id listed later was settled and the
  phone's row removed for a hand-off the person had withdrawn). "Not a job at home yet" is logged once per item until it is
  listed or withdrawn, not on every Pi read. The settled line says what is true for the job's state (`whereTheFileIs`: done,
  still being fetched, or failed so there is no file at home); the behaviour is unchanged, the phone's row still goes once home
  lists the job whatever its state, and a failed job is then retried from home's own row.

## Tests

`LastHeardTest` (`:core:data`: round trip, nothing saved, unreadable kept aside, an unknown field tolerated, the states of
`HomeHeard`), `HomeJobsClientTest` (a closed server is `unreachable`, an HTTP 500 and a blank token are not),
`HomeLastHeardTest` (`:app`: live then last heard then live again; a restart with home away shows the saved list as last
heard and leaves `jobsRead`, `rowsRead`, `atHome()` untouched; a saved list never overrides a live read; save throttling and the
flush on loss).

Item 2: `HomeOutboxTest` (`:core:data`: round trip, an unreadable file kept aside, an unknown field tolerated),
`SendHomeOutboxTest` (`:app`: held and persisted, sent once when home answers, a lost answer plus a resend is one Pi job,
the latest ask wins, a restart sends what waited, a refusal is dropped, the phone offline holds without trying, a
withdrawn send is never sent, an automatic send is never held, the outbox's request equals a direct send's, shared video
and magnet wording), `HomeJobResendIsIdempotentTest` (`:cli`: three identical starts are one Pi job).

Item 3: `HomeHandOffTest` (`:app`: the same request as a send, the failed row removed only once the Pi lists the job and
not copied back, a hand-off made while home is away waits and settles later, a refusal leaves the row, a copy that
finished meanwhile is never deleted, and which causes are offered the button).
