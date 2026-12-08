---
title: Wave E robustness pack: the newest reply wins, state files are replaced whole, a deck's lock is not held across a lookup, a start that throws is a visible problem, and the crash-log server's tests run in CI
kind: adr
status: accepted
updated: 2026-12-08
---

# 225. Wave E robustness pack

- Status: Accepted (JVM-proved; none of it seen on a real TV or the real Pi)
- Date: 2026-12-08
- Amends: [ADR 213](0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md)
  (its two "Not done" items, `decoders.json` and the deck lock held across stream lookups, are done here, and
  `startGuarded` now covers every start)

## Context

A scout's list of robustness faults in the phone's targets code and the Pi server (8 Dec 2026), each checked against the
code before it was taken up. Six items; each has its section below.

## 1. The newest request wins, in the phone's list of targets

`TargetsRepository.refresh` set the list on every `Ok` with no check, so a slow `GET /targets` that was sent first and
answered last overwrote a newer reading. The same hole sat between a poll and a command: a poll sent before a Pause, answered
after the Pause's own answer, put the old "playing" back for up to two seconds.

- **`RequestOrder` (`app/.../targets/RequestOrder.kt`) numbers every request when it is sent** (`issue()`), a poll, a queue
  request and a control alike, and admits a reply only if no reply to a newer request has been applied first. Two rules:
  a whole-list read is dropped when a newer whole-list read has already been applied (a dropped failed read counts as no
  failure and a dropped good read as no success, so a stale failure cannot raise "home devices unreachable"), and
  a target's state is kept as it is when a reply to a newer request for that target has already been applied (a poll keeps
  the newer command answer for that target and takes the rest; a command answer older than an applied one is not shown).
- The caller still gets its own answer back (a queue request's `HomeAnswer` is the Pi's reply, used by `settle`); only what
  the list shows is guarded.
- Sequence is the order requests were SENT from this phone, not the order the Pi handled them, so a reply that is dropped for
  being older is replaced by the next poll two seconds later at the latest.
- Logs, `dewidebug`, `[targets]`: `read #N (why) answered after a newer read had already been applied, so it is dropped`,
  `read #N (why): keeping <id> as it is ...` and `<id>: an answer to request #N arrived after a newer one for it ...`, each
  with the played/starting/at values of both sides.
- `PhoneFileSharing.prepared` moved the phone-file preparation out of `TargetsRepository` into `PhoneFileSharing.kt`, because
  the class was at detekt's `LargeClass` limit; behaviour is unchanged.

## 2. State files on the Pi are replaced whole

`HomeDownloads` wrote `decoders.json` with `File.writeText` and `YouTubeOwnership` wrote `youtube-owner.json` the same way, so
a crash mid-write left a half file. Both now use `writeTextReplacing` (`:lib:common`, ADR 213). The owner record uses
`durable = true`, because a missing or unreadable owner file lets another phone claim the Pi's YouTube sign-in. Every other
`writeText` under `cli/src/main` was read and left: `AskServer` (`--out` for a one-off report), `AskStateCheck` (a developer
tool's output), `SubtitleSidecars` (a derived sidecar that is rebuilt), `WebOsPairing` (a short-lived marker) and
`OwnerOnlyFile` (already a staged file moved over the target, `rw-------`); `UsageLog` and `PlayJournalKeeper` append.
