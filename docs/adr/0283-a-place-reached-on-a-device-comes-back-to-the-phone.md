---
title: A place reached on a device comes back to the phone
kind: adr
status: accepted
updated: 2026-12-25
---

# 283. A place reached on a device comes back to the phone

- Status: Accepted, once Dewi has said yes to it. Not seen on a device.
- Date: 2026-12-25
- Extends: [ADR 224](0224-the-pi-keeps-the-play-log-and-the-phone-collects-it-into-history.md) (the phone collects what was played),
  [ADR 193](0193-totums-played-state-is-pushed-to-and-repaired-on-the-account.md) (YouTube has its own way back)

## Context

An episode heard for 40 minutes on a speaker, then paused there, started on the phone at the phone's own old place. The phone collected
from the Pi *that* it was played, not how far. No decision said that this was wanted.

## Decision

**The Pi notes places, the phone decides.** The Pi knows how far an item came on a device. Only the phone knows its own place, so only the
phone can say which of the two is right.

### On the Pi

- `DevicePlacesKeeper` keeps one row for each phone and item: place, length, device, finished, time. It is written on a pause, a skip, an
  end, a break, a lost connection, another queue sent to the device, a shutdown, and every 30 s **while something plays and only when the
  place moved by a second**. Nothing is written while nothing plays.
- The file is `home/.totum/targets/places.jsonl`: 500 rows or 30 days, readable by the service only. A row is a line at the end; the file
  is written whole when it has 3,000 lines. It shares `EpochLog` with the play log: a lost file is a new epoch, a number is never reused.
- **The phone that sent the item owns the place;** the last sender wins. Its id is kept beside the queue in the deck's own file (`phones`),
  never in `TargetState`, a log line or a report. A queue saved by an older Pi has no ids, so its items move nobody's place.
- **What takes part:** podcasts, audiobooks, and videos the Pi does not report to YouTube. Not a video it does report (the account brings
  that back), a Jellyfin item (Jellyfin does), music, a live item, a looped sound, or the first 5 seconds.
- **Finished** is believed from a speaker. From a TV, a Chromecast or a browser only when the last place read was nearly the end
  (`isNearlyFinished`), because a cast that breaks can say "finished" at 40 of 60 minutes.

### On the way

The places ride in the answer of `GET /targets/plays`, when the phone asks with `places=<last number>`. So there is no new route and no
new timer, and the same sign-in stands before it. An older Pi ignores the question. An older app does not ask it.

**The phone's id is not proved.** The phone names itself with the id it queues with, in the header `X-Totum-Phone`, so it lands in no address and
no access log. The home token proves that a phone is signed in, not which id it has: the token's own device name is another one, and it
does not reach `totum serve`. So a signed-in phone that knows another's id could read its places. The id is random, and only that phone
and the Pi have it.

### On the phone

`PlacesFromDevices` notes the phone's own place for each item when it sends it. When a device's place arrives, `DevicePlaceRule` decides:

| What is so | What happens |
|---|---|
| Both within 5 seconds | Nothing |
| The item is in the phone's player, playing or paused | It waits, and is decided by the same rule when the player holds another item |
| The Pi had it before this phone first asked | The phone's place stays |
| The phone's place is still what it was when it sent the item | The device's place is taken. **No clock is asked** |
| Both moved | The newer wins, also when it is further back |
| Both moved, and a clock cannot be believed | The phone's place stays |

- **Clocks.** The Pi sends its own "now" with the places, so the phone works with ages and a Pi with a wrong clock does no harm. An age below zero
  or over 31 days, and a phone's time in the future, are "not known".
- **Nothing is thrown away.** The place that did not win is the item's **other place**, one for each item. It stands on the item's page,
  "↩️ Other place: 40:12 on 🔈 Soundbar", and a tap goes there. The place one was at is then the other place. This is what makes a wrong
  choice harmless.
- **Marked as not played** deletes the phone's row, so the phone remembers when that was (200 newest). An older place does not bring it back.
- **Sent again:** the Pi marks the rows it had, because the phone's note is a new one. Those are judged by age only.
- **A Pi with an old copy of its file** is read again from its start, and those places move nothing.
- The player is never changed.

A place taken here is saved like any other, so for a YouTube video this phone's own account hears of it the way it hears of a mark by hand
(ADR 193).

### What is logged

One line for each decision, `dewidebug device-place: <id> taken|kept|waits|same: <why>`, with both places, both ages, and the phone's place when it
was sent. When an item is asked where it resumes and that came from a device, a line says from which. The state block has
`devicePlaces.came` (when places last came, or that this Pi sends none), and counts of what was taken, kept, waiting and failed.

## Known limits

- When the Pi dies, up to 30 s are lost.
- A seek on a paused device is noted only when it plays again.
- When the item is still in the phone's player, pressing play there goes on from the phone's place. The other place is on the item's page.
- The same when play is pressed before the phone has read the Pi.
- When somebody else goes on with an item you queued, that moves your place.
- When the Pi's clock jumps on by a month or more, the rows the phone has not collected are dropped as old.

## Alternatives not taken

- **The furthest place wins.** Going back to hear something again would never hold.
- **Always the device's.** An old evening on the speaker would undo this morning on the phone.
- **Ask each time.** One question for every episode, for a choice that is nearly always clear.
