---
title: One queue page and one set of edits, for the phone and every device
kind: adr
status: accepted
updated: 2026-12-24
---

# 260. One queue page and one set of edits, for the phone and every device

- Status: Accepted
- Date: 2026-12-24
- Extends: [ADR 108](0108-consistent-everywhere-and-its-recorded-exceptions.md), [ADR 128](0128-undo-already-queued-and-not-for-me-share-the-queue-entry-seam.md) (undo), [ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md) (a queue per device), [ADR 229](0229-one-player-for-every-destination-the-device-is-a-colour-and-a-line.md) (one player), [ADR 239](0239-queue-positions-are-gapped-a-pi-deck-has-a-revision-and-a-target-whose-source-keeps-failing-stops.md) (a deck's revision)
- Supersedes in part: [ADR 180](0180-the-selected-device-owns-the-dock-bar-and-the-remote-page-is-a-card-over-its-list.md) (the remote page's own list), ADR 229's "only Jump on a device", and the device actions of [ADR 233](0233-put-in-order-numbers-rows-one-two-three-and-places-them-after-what-is-playing.md) and [ADR 243](0243-queue-placement-put-the-playing-item-after-a-row-play-next-moves-what-is-queued-a-row-tap-asks-and-a-device-queue-opens-on-what-is-playing.md)

## Context

Dewi, 24 Dec 2026: *"I want the queue to have exactly the same functionality, moving items, groups etc, working exactly the
same but just a different colour. That means deleting lots of code."*

A device's deck on the Pi already held the phone's `QueueSnapshot`. Only the operations and the screen existed twice, and the
device's copies lacked dragging, move to an end, Play instead, shuffle, clear, sort, filter, select, folding groups and undo.

A real device queue held more than 6,000 entries, and every POST answer carried all of them uncompressed. One took 10.8 s.

## Decision

### One set of edits

- `QueueEdit` in `:core:data` is a serializable sealed type, one case per change, and `QueueSnapshot.applying(edit)` is the only
  way to make one. The phone's `PlaybackQueue` and the Pi's `TargetDeck` both call it. A shuffle carries its seed, so both ends
  get the same order. Items are named by id, never by row number.
- A sort is worked out on the phone and sent as an order (`SetOrder`).
- One table of cases (`QueueEditCases`) is run against the phone's queue and against a deck.

### One page

- `QueuePage(surface)` is the queue screen. A `QueueSurface` gives it the snapshot, what is playing, the progress and an
  `EditableQueue`. There is one surface for the phone and one for a device. A device's page is drawn in the device's colour, with
  its status card and heading as the first item of the list.
- A drag is a preview on the page. It becomes one edit when the finger lifts, on the phone too.
- The player's Up next builds its controls in one place (`queueControls`) for both.

### A device answers at once

- An edit to a device is laid over what the Pi last said (`EditOverlay`) and shown at once, then sent. Edits to one device are
  sent one at a time, in order. A poll that was already on its way does not undo what is shown. A refusal takes it back and says why.
- When an edit changes what plays, the preview also drops the old item's SponsorBlock segments and subtitle note (ADR 259), so they
  are never drawn on the next item. The Pi's answer brings the new ones.
- `TargetAction.EDIT` carries the edit. The item the phone saw playing is sent with every edit, for the log. The Pi refuses (409)
  on a mismatch only when the edit is relative to the playing item (`needsTheSamePlaying`).
- `TargetAction.UNDO` names the revision its edit made, and is accepted only while the deck is still at that revision. Undoing one
  removed row is different: the row is put back in its place (`PutBack`) whatever happened since, as on the phone.

### Sizes

- Both POST routes take the same `have=<revision>@<device>` as `GET /targets`. A deck whose entries are unchanged is answered
  without them, and the phone fills them in from what it holds.
- An answer of 8 KB or more is gzipped when the client accepts it.
- An item is in a deck once, as in the phone's queue. A handed-over list with repeats keeps the first.

### Old and new together

| Phone | Pi | What happens |
|---|---|---|
| new | old (`queueEdits` 0) | A change of order goes as `RESTORE_ORDER`, a removal as `REMOVE`, Clear as `REMOVE` with a stop. Play instead, Shuffle and play and Shuffle together cannot be done, and a tap says "⚠️ The home server needs updating for this". A removed row cannot be put back, so its message has no Undo |
| old | new | The older actions stay and are turned into the same `QueueEdit`. No new value was added to an answer's enums. No `have` means the full list |

The controls are not greyed out for an older Pi: the page stays the same, and a tap says what is needed. It is a state that lasts
until the next deploy.

## What stays different

Recorded in [ADR 108](0108-consistent-everywhere-and-its-recorded-exceptions.md): the phone-only tools, and what clearing or
removing the playing item does.

## Logged

- Phone: `dewidebug <edit> on <device>: shown at once, now sending [size at edits waiting piVersion]`, then `sent as <action>:
  done | refused … after Nms [revision at sameOrderAsShown]`. A drag logs how many moves became one edit.
- Pi: each edit with its sizes, revision and what the deck did next, each refusal with its reason, each undo made or refused.

## Consequences

- A new queue feature is a `QueueEdit` case and a control on `QueuePage`, and both the phone and every device have it.
- **The Pi must be deployed** before a device takes every edit. Until then the table above applies.
- Nothing here has run against the real Pi, a TV or a speaker.
- Tests: `QueueEditTest` (`:core:data`), `EveryEditOnThePhoneTest`, `DeviceQueueEditsTest`, `TappingADevicesRowTest` (`:app`),
  `TargetDeckEditTest`, `TargetRoutesTest` (`:cli`); instrumented `OneQueuePageEverywhereTest` (each check on the phone's queue and
  on a device's), `DeviceQueueEdgesTest`, `UpNextEditsOneQueueTest`.
