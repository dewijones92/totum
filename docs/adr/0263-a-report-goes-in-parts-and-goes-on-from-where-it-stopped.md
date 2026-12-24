---
title: A report goes in parts and goes on from where it stopped
kind: adr
status: accepted
updated: 2026-12-24
---

# 263. A report goes in parts and goes on from where it stopped

- Status: Accepted
- Date: 2026-12-24
- Builds on: [ADR 206](0206-diagnostics-reach-the-pi-on-their-own-when-there-is-signal.md) (one background drain, keys, `/ingest/gz`),
  [ADR 159](0159-a-crash-screen-and-a-state-dump-for-every-report.md) (a state dump for every report),
  [ADR 90](0090-a-token-per-device-and-none-in-links.md) (the token goes in a header)
- Source: Dewi, 24 Dec 2026: make sure sending diagnostics works with rubbish internet, and that it tries, and tries, and keeps on
  retrying. The details below are Claude's call.

## Context

ADR 206 made the phone retry by itself, but each try started again from the first byte. A report is about 150 KB gzipped and a
state about 1.7 MB, each in one post. On a link that drops every minute or two, a post that needs six minutes never ends, however
often it is tried. Reading the code found five more faults around that one:

1. After 90 s with no answer the person was told "will retry" with **0** reports waiting, which was false both ways.
2. A state was given up after five failures "with a network". A phone on a train has a network and fails five times in an hour.
3. A pass could take 8 minutes and then start a call of up to 6, past the 10 minutes WorkManager allows a worker.
4. WorkManager's own back-off doubles to five hours. The nudge that cuts it short fired only from no network to some network,
   never from a weak link to a good one.
5. One lock was held for the whole pass, so a new report waited behind a state being sent.

## Decision

### An upload may arrive in parts, at the same addresses

`/ingest/gz` and `/ingest/state` take a slice of a body when the post says so in its headers:

| Header | Value |
|---|---|
| `X-Totum-Part` | `<offset>/<total>`, in bytes of the whole gzipped body |
| `X-Totum-Part-Sha256` | the SHA-256 of the whole body, 64 lower-case hex digits; it names the upload |

plus the usual key, report id, state age and token. An empty body asks how much is held. The answer is in `X-Totum-Part-Reply`:

| Reply | Meaning |
|---|---|
| `200`, `have=<n>` | taken, or already held; go on from `n` |
| `409`, `have=<n>` | the slice does not follow what is held, or (`have=0`) the finished body failed its hash; go on from `n` |
| `413`, `have=<n>` | one slice over 8 MiB |
| `503`, `have=<total>` | whole, but its key is being stored by another post; ask again |
| any status, `final` | over; status and body are exactly those of a whole post |

The finished body goes to **the same code a whole post uses**, so keys, unpacking limits, linking and pruning are not written twice.
A repeat of any slice changes nothing. The final reply is remembered for 30 days, because it can be lost too. A state nobody needs
any more is settled at the first question, and a dump already held for one report is linked to the next without its bytes being
sent again. The path is open to the internet, so all of it is bounded: 8 MiB a slice, 8 MiB a report, 32 MiB a state, 16 unfinished
uploads and 64 MiB of them a kind (the longest untouched go first), 48 hours.

### Both deploy orders are safe

An old sink sees a cut-short gzip stream and answers `400`. The phone reads "parts are not taken" **only** from an answer that has
no `X-Totum-Part-Reply`, never from a 401, 429, 5xx or silence. It then sends that body whole at once, remembers for an hour, and
never lets that 400 count as a refusal of the report or the state. An old phone sends no part headers, so nothing changes for it.
Headers the new sink does not accept make the post a whole one, which ends the same way.

### Small bodies and good links are left alone

A body no bigger than the current part size goes in one plain post. The part size starts at 256 KB (64 KB on a link
`NetworkHealth` calls weak), aims at 12 s a part, grows up to four times a step to 4 MiB, halves on a failure and never goes
under 8 KB. A 1.7 MB state on good Wi-Fi takes three requests and no waiting. A post that gets no reply goes on in parts in the
same try.

### The parts keep to what nginx allows

The three report paths share **one** nginx `limit_req` zone per client address: 10 requests a minute, `nodelay`, a burst of 20 on
`/ingest` and `/ingest/gz` and of 5 on `/ingest/state`. The PC screen's announce uses the same zone. Over the limit is a bare `503`
with no `Retry-After`. Bodies are capped at 8 MB on the report paths and 32 MB on the state path, and nginx holds a body until
it is whole, so a part that is cut off never reaches the sink. So:

- `PartPacer`: four requests at once, then one every 7 s. Parts of a slow upload take 12 s anyway, so this rarely waits.
- The question costs a request, so it is asked only after a restart or a lost reply. Otherwise a part's own reply says it.
- A `503` or `429` is a wait (12 s, or `Retry-After` between 1 s and 60 s), then the same part again. It is not a failure, not a
  reason to shrink, and not "parts are not taken".

nginx needed no change.

### It goes on after a restart

`part-sent.tsv` keeps how far each upload got, for the words on screen and so the phone knows to ask; the sink's answer is the one
that counts. The saved state is not rebuilt at three hours while it is part-sent (its parts would be worth nothing); the 24-hour
sweep still ends it.

### A bad link is never a reason to give up

Only a dump the phone could not **gather** counts towards the state's five attempts. No reply, a timeout, 429 and 5xx never do. The
seven-day expiry, the store's caps and a real refusal (4xx about the content) stay.

### A pass ends in time, and the waits stop growing at 15 minutes

Every call is allowed at most what is left of the 8-minute pass, a part at most 60 s, and the time is checked between parts.
`BackgroundDrain.next` decides the next pass: 30 s, doubling to **15 minutes**, and back to 30 s after a pass that got anything
across. The worker queues it itself with a delay and `APPEND_OR_REPLACE` (`KEEP` would drop it while this worker holds the unique
name; `REPLACE` would cancel the worker that asks) and falls back to `Result.retry()` if that fails. The nudge now also fires
from weak to good.

A pass WorkManager **stops**, as it does when the network goes, never reaches that line. The work then comes back by WorkManager's
own back-off, which counts such a stop as an attempt. So that back-off is **linear** from 30 s, not exponential: it is counted from
when the work was queued, so after a journey full of drops the next pass is due about at once instead of hours later.

### The person hears about their own report

"Report sent" is said as soon as **that** report is accepted; its state follows in the same drain. Reports and states have a lock
each, so a new report does not wait for a state, and a state in parts lets waiting reports go between two of them. If there is no
answer after 90 s the words are "waiting", with the true reason, and "sent" follows when it lands. Somebody already told it will
retry gets the usual delivery notice when another pass delivers it, also a pass that a tap on another report started: that tap's
answer is about its own report only. Only a tap that sends everything gives no notice, because its answer covers every report. A
part-sent item says how far it is ("📤 1 report waiting, 60% sent") in Settings and in the progress strip.

## Consequences

- Each upload in parts logs one line: size, where it went on from, parts landed and failed, waits, part sizes used, time, and why it
  ended. The state block has `reports.waiting` and `reports.partSent`.
- The phone reads the time allowed for a call from the pass, so a big whole post to an **old** sink on a slow link can be cut
  short by the end of a pass, as before.
- A state answered with 401 or 403 is still given up, as before ADR 263.
- Tests: `ReportPartsTest` and `ReportsGetThroughABadLinkTest` run the phone's real code against `SinkStandIn`, which behaves like
  the sink and applies nginx's limits on a test clock; `PartPiecesTest`, `ReportDrainTest`, `ReportSubmitterTest`; the sink's
  `test_parts.py`. The stand-in and the sink are two pieces of code: the real pair has met only when both are deployed.
- Not covered: WorkManager's own scheduling, and a real weak link.
