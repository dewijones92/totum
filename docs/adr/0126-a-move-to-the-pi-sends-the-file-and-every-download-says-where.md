---
title: A move to the Pi sends the file, and every download says what moves where
kind: adr
status: accepted
updated: 2026-12-25
---

# 126. A move to the Pi sends the file, and every download says what moves where

- Status: Accepted
- Date: 2026-11-06
- Amends: [ADR 110](0110-downloads-at-home-the-pi-fetches-with-the-apps-own-code.md) (how a phone copy gets to the Pi;
  the poll interval; the wording of its states)

## Context

Dewi, 2026-11-01 and 2026-11-05: "Downloading at home" and "Delete" are ambiguous; say what is downloading and from
where to where. Report 20261102T132125: "Move to Pi" did not move the phone's file at all. It asked the Pi to download
the item again from the web, then waited two 20 s polls before the app noticed. Both problems sit on seams that had
grown several copies: six places worded a download's state, and the two Pi callers (`HomeJobsClient`, `HttpAskService`)
each carried their own authed-call shell.

## Decision

- **One Pi call shell.** `HomePiCall` (`core/data/home`) owns the signed-in check, the token header, IO and HTTP error
  handling and the Diag lines; `HomeJobsClient` and `HttpAskService` both use it, and so will speakers, Jellyfin and
  the PC screen.
- **One state, one mapper.** A download is a `Transfer` (from, to, phase, percent, reason) in `:core:domain`, with
  places Web, Phone, Pi; `percentOf` is the one percentage. `transferText` in `ui/common` words it for every surface:
  `⬇️ Web → 📱 Phone · 45%`, `⬇️ Web → 🏠 Pi · 45%`, `📥 🏠 Pi → 📱 Phone · 45%`, `📤 📱 Phone → 🏠 Pi · 45%`, `⏳ … ·
  waiting`, `❌ … · failed: why`; at rest `✅ On 🏠 Pi · …` and `✅ On 📱 Phone and 🏠 Pi`. Rows, the Library card,
  torrent chips, the strip, every notification and the home notices use it; a copy that comes from the Pi says so.
  Every delete says where from: Delete from phone / from Pi / from both.
- **A move sends the file.** `PUT /files?id=…&audioOnly=…` on the Pi. The body is one line of JSON (the item) and then
  the file's bytes, so the metadata and the file arrive together and a half-sent upload registers nothing. The Pi
  requires a `Content-Length`, refuses one above its limit (free space less the 20 GB floor, at most 64 GB, announced
  to the phone as `uploadLimitBytes` in the job list so the phone can refuse before sending), streams exactly that many
  bytes to a temp file beside the downloads (`*.incoming.part`, cleared at start-up), renames it into place and records
  it as a finished download, so jobs, serving, filing and deletion treat it like any other. It declines when the Pi is
  already fetching that item or already has the full copy and the file is sound only. The phone shows a
  `📤 📱 Phone → 🏠 Pi` strip row with a real percentage and an ongoing notification, stops sending when the strip row is
  cancelled, and for a move deletes its copy only after the Pi's job list shows the file. The web re-download remains
  only when the phone has no file to send.
- **Poll every 2 s while a job is busy** (was 20 s), and the strip row observes the known state rather than sleeping
  on its own timer.

## Consequences

- The Pi's nginx must let a large body through (checked 2026-11-07: the totum server block has `client_max_body_size 0`,
  so this holds): its `/fetch/` location needs `client_max_body_size` raised (default 1 MB)
  and `proxy_request_buffering off`, as `proxy_buffering off` already is for downloads. Until then an upload ends with the
  phone saying the Pi did not answer.
- A refusal that comes before the body is read (too big, no length) may reach the phone as "didn't answer" rather than
  its reason; the `uploadLimitBytes` pre-check avoids the common case.
- An uploaded torrent or video lands where Pi downloads land, so it is filed into Jellyfin like one (ADR 111).
- Every Pi-bound call that grows from here goes through `HomePiCall`.

Amended 2026-11-13 ([ADR 168](0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md)): Move to Phone, the other direction: copy, verify the same kind and size, then delete at home.

Amended 2026-12-24 ([ADR 262](0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md)): the 2 s poll holds only while the Pi answers. It used to go on without end when the Pi
vanished with a job running, because the last list heard still said "busy".

Amended 2026-12-24 ([ADR 271](0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md)): an answer to that poll no longer runs every health check and hashes
every file. Its size and its pace followed in ADR 279, below.

Amended 2026-12-24, three faults found by writing the owed tests. "Deletes its copy only after the Pi's job list shows the
file" means a copy at least as full: a sound-only copy on the Pi no longer lets a move delete the phone's video, which waits
and says so in the log. If the app was closed during that upload nothing is sending the picture any more, so the move ends
with a message and the phone keeps its video, instead of waiting for ever; the same is said when the Pi lists nothing for it.
Either is said only if the phone still has the file. And a half-sent upload is deleted from the Pi's disk when its connection
breaks, not only at the next start. Each sending has a temp file of its own (`<digest>.<uuid>.incoming.part`): the Pi can take a
minute to notice a broken one, and it must not delete the file its own resend is writing.

Amended 2026-12-25 ([ADR 279](0279-the-phone-names-the-pi-job-list-it-holds-and-is-sent-only-what-changed.md)): every 2 s holds only while a Totum screen is shown; with none it is every 15 s. An answer to a phone
that names the list it holds carries only what changed since.
