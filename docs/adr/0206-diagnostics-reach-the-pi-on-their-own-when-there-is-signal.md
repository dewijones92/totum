---
title: Diagnostics reach the Pi on their own when there is signal
kind: adr
status: accepted
updated: 2026-12-04
---

# 206. Diagnostics reach the Pi on their own when there is signal

- Status: Accepted
- Date: 2026-12-04
- Builds on: [ADR 159](0159-a-crash-screen-and-a-state-dump-for-every-report.md) (a state dump linked to every report),
  [ADR 146](0146-gpl-3-and-reports-go-to-the-pi-only-when-signed-in.md) (reports go to the Pi only when signed in),
  [ADR 190](0190-hold-the-top-right-corner-to-send-a-report-and-a-report-never-blocks-the-next.md) (one report path),
  [ADR 43](0043-every-state-string-starts-with-an-emoji.md), [ADR 108](0108-consistent-everywhere-and-its-recorded-exceptions.md)
- Reports: Dewi's, 3 Dec 2026, 19:08 to 19:32 on a train; a report made at 09:35 that day reached the Pi at 19:08

## Context

Dewi, 4 Dec 2026: *"I was on a train with really bad internet and I kept trying to send you diagnostics but it kept failing
... I would like them to eventually get to you, either via some sort of retry mechanism or they're sent in a batch when
there's internet ... I don't want them to be just lost."*

Nothing was lost: a report stays on the phone until the sink accepts it. But six piled up (9.3 MB) and all arrived together at
21:20, and the report made at 09:35 arrived 9.5 hours later. The log shows why:

1. **Nothing retried by itself.** A retry happened only at the next launch or the next tap. The Settings message said the
   report "stays on the phone and retries", and the toast said "will retry", but nothing scheduled that retry.
2. **A report went as plain JSON, 1.4 to 1.7 MB each**, and every one timed out on the weak link
   (`SocketTimeoutException`, `UnknownHostException`).
3. **A state dump was rebuilt on every attempt** (`state dump built in 28600ms`, about 1.5 MB gzipped) for a report already
   accepted earlier, and it went BEFORE the newer reports, so 30 s of CPU and 1.5 MB of upload blocked the queue each time. Five
   failed attempts (most of them made offline) gave the state up for good.
4. **A report was stored twice.** The 10:53:21 report is on the Pi as `20261203T105346-d5f06481` and
   `20261203T105606-1e599528`, byte-identical (1,707,789 bytes each): the first post was accepted, the reply was lost, and the
   phone posted it again.

## Decision

**A background drain.** `ReportDrainWorker` (WorkManager, unique work `report-drain`, constraint `CONNECTED` only, so mobile data
counts: Dewi said yes, 4 Dec; exponential back-off from 30 s) runs `DiagnosticsUploader.drain(DrainTrigger.BACKGROUND)`. It is
enqueued when a non-fatal report is written, when a send fails, and when a launch finds no network (a fatal crash's handler only
writes the file, because the process is dying: the launch after it drains, and queues the work if there is no signal). It survives the app
being closed and the phone restarting. It returns `retry()` while anything is left, so WorkManager's back-off keeps trying. A
`NetworkStatus.onlineChanges()` collector in the app process brings a drain forward the moment a validated network returns, so a
long back-off never holds reports back once the signal is back. Every trigger goes through one method, so there is ONE drain:
`launch`, `tap` (Settings, the crash screen, the tile, the corner hold), `background work` and `network came back`. Guards are
unchanged and apply to every trigger: nothing from a test run, the emulator rule on the automatic path, signed in, and the
send-to-home setting (a person's tap bypasses that one; a failed tap schedules no automatic retry while it is off).

**Smaller sends.** A report is gzipped and posted to a new route, `POST /ingest/gz`. Plain JSON at `/ingest` still works.

**Both deploy orders are safe, and the fallback is NOT keyed on a 415.** The old `/ingest` answers `202` to ANY body, so a
gzipped body sent there would have been stored unreadable (`parsed = 0`) and the phone would have deleted its copy. A new
route cannot be mistaken for that: the old sink answers `404` to `/ingest/gz`, and the phone then posts the plain JSON to
`/ingest` and remembers for an hour not to try the gz route. The phone trusts a gz reply only when it is a 2xx that carries a
report id (a login page that answers `200` is not trusted), and it does not follow redirects. The new sink accepts a post with no
key and an old phone's plain post exactly as before. Phone new + sink old, phone old + sink new, both new, both old: all deliver.

**Idempotent posts.** Every post carries `X-Totum-Report-Key` (the pending file's name; `<name>.state` for its state). The sink
remembers each key for 30 days (`post_keys`) and answers a repeat with the id it already gave (`202`, `"duplicate": true`), storing
nothing. A linked state was already idempotent by report id. An old sink ignores the header, and a new sink accepts a post without
one, so the order of deploys does not matter.

**Reports first, newest first; states after.** Every pending report is posted before any state, newest first. A pass whose
reports got no answer at all builds and sends no state (it would only fail too). A timeout on one item does not stop the others.
A pass has a time budget of 8 minutes, then stops and says how many it left. Two states in a row that get no reply end the state
part of a pass.

**A state is built once.** The first state that needs the dump builds it (25 to 30 s at Dewi's scale) and saves the gzipped bytes
to `diagnostics/state-cache.gz` (written to a temp file and renamed). Later attempts, later passes, and the restart of the app
send the saved bytes. It is reused for 3 hours, then built afresh; it is deleted once no pending report is waiting for a state.
This is one shared dump for the reports in a batch, as before, not one copy per report (six copies would be 9 MB of duplicate
bytes on a phone that is already short of both signal and storage).

**Give-up caps count only attempts made with a network.** `MAX_STATE_ATTEMPTS` (5) counts an attempt only when the phone had a
validated network when it failed; an offline attempt is logged as "not counted". A state also expires at 7 days. A report has no
attempt cap: it is deleted only when the sink accepted it, or when the store is full (below).

**Storage caps.** The pending store keeps at most 50 reports, 40 MB of reports and 14 days of them, dropping the oldest first;
every drop is logged with its reason (count, size or age). It never deletes a report the sink accepted late: those were already
deleted on acceptance.

**Per-call time sized to the body.** `SendBudget`: 30 s plus the body at 4 KB/s, between 45 s and 6 min, used as the call, read
and write timeout of each request (a 150 KB gzipped report gets about 67 s, a 1.5 MB state 6 min). The shared client's 20 s read
timeout was the wrong size for a big body on a bad link.

**Visible.** Settings shows "📤 3 reports waiting, will send when there's signal" (wrapping; when nothing will send them by itself
it says so and what to do). When a drain that was not a person's tap delivers, a quiet notification says "✅ 3 reports reached
your Pi". The toast, the Settings row and the crash screen now say what really happens: it retries by itself when automatic
sending is on, and says it stays on the phone until the next hand send when it is off.

## Consequences

- Logs, all `dewidebug`-free `diagnostics` lines: every drain logs its trigger, what was waiting (count, reports, states, KB),
  each item's outcome with its size and how long it took, why a pass stopped, why states were skipped, whether the saved state was
  reused, and the retry it asked for (reason and delay). No report body or token is ever logged.
- Dewi's real scale: a state is about 1.5 MB gzipped and 25 to 30 s to build; with 6 pending reports the first pass sends six
  gzipped reports (about 150 to 300 KB each) before the state is even built, and the state is built once for all six.
- The sink gained `/ingest/gz`, the key table and a README section; **deploy order is any**.
- Instrumented tests after the change (CI run 47346542521 went red on three, 4 Dec 2026): none was a product bug. The
  uploader's log wording moved from "uploading N pending report(s)" to "uploading N item(s)", so
  `EmulatorsDoNotUploadTest` now waits for the sink's own line for the file it wrote (`report <file> kind=`), which only
  a post that was tried can produce and no "suppressed" line can contain. `DiagnosticsNoteBoxTest` waits for the row's
  honest text under a test run ("Saved on the phone", sending by itself being off) and asserts "Report sent" is NOT shown
  while a report is only waiting: "Report sent" appears only when nothing is left on the phone.
- Not covered: WorkManager's real scheduling on a device (the scheduler is a fake in the JVM tests; the unique-work policy is
  not exercised), and a real weak link.
