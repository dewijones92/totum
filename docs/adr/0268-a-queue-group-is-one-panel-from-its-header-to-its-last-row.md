---
title: A queue group is one panel, from its header to its last row on screen
kind: adr
status: accepted
updated: 2026-12-24
---

# 268. A queue group is one panel, from its header to its last row on screen

- Status: Accepted
- Date: 2026-12-24
- Related: [ADR 63](0063-the-queue-says-whose-each-run-is.md) (whose each run is; its tinted header is now the top of the panel),
  [ADR 108](0108-consistent-everywhere-and-its-recorded-exceptions.md) (one look everywhere),
  [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (no work per tick)
- Source: Dewi, 24 Dec 2026, from the phone: *"is this a bit confusing? I think this song is in the group but it doesn't look
  like it"*. The design is Claude's call.

## Context

A folded group still shows its playing song (since 31 Oct 2026). The song was drawn under the group's header as an ordinary card on
the plain background, exactly like a song in no group, and the next group's header came straight after it. One grey line,
"📂 In …, collapsed above", was the only sign. An open group had the same fault in a milder form: only its header said anything, so
nothing showed where the group ended.

## Decision

1. **A group is one panel.** A tinted shape with a bar down its start edge runs from the header to the group's last row on screen,
   rounded at both ends, with a gap before the next group. The group that holds the playing song is `primaryContainer` with a
   `primary` bar; every other group is `surfaceContainerHigh` with an `outline` bar. The song cards look as they do everywhere else.
2. **Songs in no group have no panel.** "➕ Added by you" is plain text on the plain background, so the end of a panel is the end of
   the group. It lost the square orange band it had while one of its songs played: "▶️" and "🔊 Playing now" still say so.
3. **A folded group's playing song is inside the panel**, straight under the header, labelled "▶️ Now playing from this group".
4. **"🙈 N items hidden" is counted from the rows that are drawn**: the group's songs minus the ones on screen.
5. **One rule and one look.** `groupPlaces` (`GroupPlaces.kt`) says for each drawn row which group it is in and whether it is the
   first or last of its run. `Modifier.groupPanel` (`QueueGroupPanel.kt`) draws that. The phone's queue, a device's queue and Up
   next in the player all use both.
6. **A row with no header above it says its group itself.** A filtered row, in the queue or in Up next, has the line "📂 In
   <group>". TalkBack hears "In the group <group>" on every other row of a group.
7. **The panel is only painted.** A row is the same height whatever its place, so a drag cannot make the list jump. A lifted row
   leaves the panel until it is dropped. A run that has no header during a drag gets rounded ends of its own.

## Consequences

- A group in several runs is several panels, each with its header, as before. When it holds the playing song, all of them are orange,
  because the colour says "this group is playing".
- Up next shows group headings, which it did not before. Its panels are never orange: the playing song is not in that list.
- A group header is 8 dp taller.
- Other lists are not affected: a playlist, a group page's "new since you looked" and Library folders have sections, not queue
  groups, and nothing in them plays "from the group".
- Log: `the queue draws N group panel(s), N group(s) folded; what is playing is in <group id>, which hides N`, once per change and
  never during a drag.
