---
title: Each half-heard item of a queue starts at the phone's place on a device
kind: adr
status: accepted
updated: 2026-12-25
---

# 284. Each half-heard item of a queue starts at the phone's place on a device

- Status: Accepted (Dewi, 25 Dec 2026: "Yes, carry those on from my place too with clear GUI info"). Not seen on a device.
- Date: 2026-12-25
- Extends and narrows: [ADR 283](0283-a-place-reached-on-a-device-comes-back-to-the-phone.md) (its row 10)

## Context

Two podcasts sent to a speaker, the second one half heard on the phone: the first went on from the phone's place, the second started over.
`TargetQueueRequest` carried one place, the one of the item it starts with, and `TargetDeck` began every other item at 0. On the phone itself
the second one goes on where it was.

## Decision

**A queue tells the device a place for each half-heard item, and one place in the deck decides where an item starts.**

### Which items

| Item | A later one starts |
|---|---|
| Podcast, audiobook, video, YouTube video, Jellyfin item; half heard | at the phone's place |
| Not played, finished, nearly finished, under 5 seconds | at 0 |
| Music, live, a looped sound, a photo | at 0, whatever was sent |

What is reported to YouTube and Jellyfin does not change. A later YouTube video is never reported at a place before the one it started at.

### How a place gets there

| Way | What goes along |
|---|---|
| Play, a group, "Send to…", Add, Play next | a place for each half-heard item (`places`, by item id). For one that waits in the phone's player, the waiting place, by the rule of ADR 283 |
| Add to a device with nothing on it | it starts at once, at its place |
| Shuffle, "resume as usual" | as above |
| Shuffle at random or from the top | nothing for an item with a start of its own, also when it plays first: its start travels as `startAtMs` alone, so it is not called "your place" |
| "Play next" on a row that is on the device already | nothing: it is a move, and the device keeps what it has |
| A later item sent again | the phone's place wins, unless it is the same as last time and the device has one of its own: then the device's |
| A later item sent again without the place it had | it starts at 0, also when it broke off on the device |
| Any item that was finished, or marked as not played, on the phone since it was last sent | a 0: the device forgets where it broke off, also when another queue came in between or it never had a place. See below |
| The item it starts with, sent again | the phone's place, also when it is the same as last time: the person pressed play where the phone shows it. Only a sound that broke off goes on where it broke ([ADR 282](0282-a-sound-that-broke-off-is-asked-for-the-rest-and-is-not-called-finished.md)) |
| A treat, a photo | none |
| The Pi starts again | the places come back with the deck's own file |
| Removed, then undone | its place comes back too |

`places` left out means "says nothing", as from an older phone. Empty means "nothing has a place". A 0 means "from the start, whatever
you still hold" (amended 2026-12-25).

**When the phone says 0.** Finished is the phone's mark, or nearly at its end (`isNearlyFinished`: the last 15 seconds, or the last tenth of a
short one). The phone compares its own state, not what the YouTube account says, with its note of the last send (`PlaceBook.startsOver`), because the
note holds only its own. A video finished on the account alone goes with nothing:

| At the last send | Now | What goes along |
|---|---|---|
| not played, or half heard | finished, also when marked by hand | 0 |
| finished | still finished | nothing. It may have been heard again on the device and have broken off there, and that place must hold |
| anything | marked as not played since, and not heard again | 0, until a device has answered a send |
| not known: never sent from this phone, or not among the 500 notes | finished | nothing |

A place that waits from a device, and any place of the phone's own, goes before a 0. The 0 only ends the place of a break. What the
YouTube account knows is still asked for the item a send starts with.

### Where the device starts an item

The same for every start: after an end or a failure, Next, Previous, a tap, "Play instead", a group shuffled and played, the playing item
removed, the item before passed over, and Play on a device at rest. `TargetDeck.startPointFor` takes the first that there is: where a
sound broke off, the place asked for, the place held for the item (`StartPlaces`), 0.

| Case | Start |
|---|---|
| The first time | the place that was sent |
| Left at 14:00 on the device, then come back to | 14:00, also for an item sent without a place |
| Heard to its end, a repeat, a loop | 0: an end removes the place |
| Failed before anything was heard, also a video shorter than ten minutes | the place it was to start at; after five more tries without a sound, 0 ([ADR 282](0282-a-sound-that-broke-off-is-asked-for-the-rest-and-is-not-called-finished.md)) |
| Previous, or a tap, on the item that IS playing | 0, it starts over |

### Which place wins on the phone

The Pi's row now says where the device began the item (`beganFromMs`), and where and when it last **began or went on after a pause**
(`wentOnFromMs`, `wentOnAtMs`). **N** is the phone's place at the send, **P** its place now, **D** the device's.

| # | What is so | Result |
|---|---|---|
| D1 | The device began at a place, the phone did not move | D is taken, also when wound back |
| D2 | The phone went past N before the device last began or went on, from a place behind P, and D is behind P | **P stays** |
| D3 | As D2, but D is past P | the newer wins |
| D4 | As D2, and the phone has heard it to its end | the mark stays, unless the device ends it too |
| D5 | The phone went back | the newer wins |
| D6 | D was taken, then the device is wound back | D1, as N is then the place that was taken |
| D7 | The device was told a place but began at 0, because a seek was refused | it counts as begun at its start, so P stays until D is past it |

A place the device began at makes the item "told", also when it came along as a later one. With 0, or with no word from an older Pi, the
phone's own note decides, as before.

**This narrows row 10 of ADR 283**, for the first item of a queue too. Sent at 12:00, paused on the speaker at 13:00, heard to 30:00 on the
phone, and gone on with on the speaker the next day, from 13:00 to 15:00: row 10 took the phone back to 15:00, because the speaker was
last. But the speaker had gone on from a place the phone had left behind. Now 30:00 stays.

- **When the phone's save is newer than that start**, row 10 is as it was. So winding back while it plays still wins.
- **A pause during which the phone did not move** changes nothing: D1 decides. A phone call does not matter.
- **When it cannot be known** (no such word from the Pi, or a clock that cannot be believed), P stays if D is behind it.
- The place that loses is the item's other place in every row, one tap away.

### What the person sees

- **A row that will start at a place** says "▶️ Starts at 12:00", and "▶️ Starts at 14:00" once the device has its own.
- **What plays on the device** says for as long as it plays "▶️ Carried on from 12:00, your place on this phone". Another phone's queue: "the
  place on Kitchen phone". A place the device reached itself: "where it was left here". It is a line and not a message, because the item may
  start hours later, with the app closed. It stands on the device's queue page and in its player.
- **The playing row says it too, in the same words,** where "▶️ Starts at 12:00" stood before its turn. When the playing row is
  not on the first screen, the page opens scrolled to it, and then the line above the rows is off the screen. Otherwise the words are there twice.
- **Beside it "⏮️ From the start"**, the seek to 0 that there was already. It asks nothing, as that seek does not.

### Sizes and versions

- Places are beside the entries (`TargetState.startsAt`), never in `TargetEntry`: a change there makes the phone fetch the whole list again.
- 7,000 items with 300 half heard add about 18 KB to a request of about 4.2 MB (reckoned from a typical row, not measured).
- **Known cost:** `startsAt` goes with every `GET /targets`, also when the entries are left out as unchanged. That is every 2 s while a
  device's page is open. With 300 half heard it is about 18 KB each time before gzip (reckoned, not measured), about 32 MB an hour. The reply is
  gzipped when the phone accepts that.
- `StartPlaces` is also changed outside the deck's lock, when a read of the state finds that a seek was refused, so each change of it is
  synchronized.
- An older Pi ignores `places` and starts later items at 0. An older phone sends none, and later items start at 0 as before. An older Pi
  still reads a deck file with places in it.
- An older Pi that knows `places` reads a 0 as no place, as before, so it may still start where the sound broke off.
- The phone keeps 500 notes of a send. Half-heard items are kept first.

### Privacy and logs

The places go only to the owner's own Pi, in the request that carries the queue. They are logged with the item's id, never with a title: the
deck's "playing" line names a carried item by its id. The lines are `came with … place(s)`, `begins at` and `goes on at` with what was sent and
held, `the device never went there`, and in `dewidebug device-place` the two new facts `wentOnFrom` and `wentOnAge`.

## Known limits

- A DLNA or Kodi device is told to seek once it plays, so the beginning may be heard for a moment.
- A device that never goes to its place is only known as such after 2 minutes. Until then the line says that it carried on.
- After the Pi started again, an item that goes on from a pause has no "Carried on" line.
- Two phones with the same name are both called "this phone".
- The random starts of later items in a shuffle [do not reach the device](../todos/random-starts-of-later-items-do-not-reach-a-device.md).
- An item that was finished before the last send, broke off on the device when it was heard again, and was then finished on the phone once
  more, can start where it broke off when the phone never took the device's place, as with a YouTube video. The same goes when the answer to
  the send with the 0 was lost and the Pi never had it. "⏮️ From the start" is beside it.

## Alternatives not taken

- **A place in each entry.** Simpler to read, but the whole queue would be sent again at every change of a place.
- **The furthest place wins** in D2. Going back to hear something again would never hold.
- **Always the phone's place** when a device comes back to an item. Two rows would then behave differently for no visible reason.
