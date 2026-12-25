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
| The item is in the phone's player, playing or paused | It waits, and is decided by the same rule when play is pressed, when the item is started again, or when the player holds another item |
| The Pi had it before this phone first asked | The phone's place stays |
| The device began the item at its start, not at the phone's place, and is not past that place yet | The phone's place stays |
| The phone's place is still what it was when it sent the item | The device's place is taken. **No clock is asked** |
| Both moved | The newer wins, also when it is further back |
| Both moved, and a clock cannot be believed | The phone's place stays |

- **Clocks.** The Pi sends its own "now" with the places, so the phone works with ages and a Pi with a wrong clock does no harm. An age below zero
  or over 31 days, and a phone's time in the future, are "not known".
- **Nothing is thrown away.** The place that did not win is the item's **other place**, one for each item. It stands on the item's page,
  "↩️ Other place: 40:12 on 🔈 Soundbar", and a tap goes there. The place one was at is then the other place. This is what makes a wrong
  choice harmless.
- **Marked as not played** deletes the phone's row, so the phone remembers when that was (200 newest). An older place does not bring it back.
- **Sent again:** the Pi marks the rows it had, because the phone's note is a new one. Those are judged by age only. A place the phone has
  collected already and that still waits is marked by the phone itself, because the Pi does not send that row a second time.
- **Later items of a queue.** A queue tells the device one place, the one of the item it starts with. Every other item begins there at 0, also
  one that is half heard on the phone. So the phone notes which item was told its place. The place of another one counts only once it is past
  the phone's, or at the item's end. Until then it is the other place. Starting later items at the phone's place would change what a device
  plays, and [waits for Dewi](../todos/a-half-heard-later-item-starts-over-on-a-device.md).
- **A Pi with an old copy of its file** is read again from its start, and those places move nothing.
- Reading places never moves the player. Only pressing play does, as below.

**When play is pressed.** An item sent from the phone's player is only paused there, so it stays loaded and its place waits. This is the
commonest way to use a speaker: phone, speaker, phone.

- **Play on the paused item** (the button, the notification, a headset): on a resume after 3 s or more the player already asks
  `watchedFurtherElsewhereMs`, for YouTube's account. `DevicePlacesProgressStore` answers it first from the waiting place, by the same rule.
  The phone's side of the question is where it was paused and when, not what is saved: the small step back on a resume may just have saved
  a newer time. If the device's place is taken, the account is not asked, so there is one jump at most. If not, the account is asked as before.
- **Starting the item again** (a tap on its row): the waiting place is settled before the start reads where to begin, unless the phone is
  playing that item. The other reader of that place is the next item lined up behind the one that plays. It is never the item in the
  player, so it gets what the next read of the Pi would have decided anyway. Sending an item to a device settles nothing.
- **Sent to a device again while a place waits:** when the rule would take that place, the device starts there. Nothing is written on the
  phone, so a device's place is never noted as the phone's own on the way out. When the rule keeps the phone's place, that is the start. A
  random start from a shuffle wins over both. "Send to…" on the queue page asks the same, unless the phone is playing the item: then it is
  sent from where the phone is.
- **Where the phone let go.** A speaker can take a while to start, and the phone plays on until it does. `SendToTarget` notes the place again
  once it has paused. Else those seconds would count as "the phone moved", and saving that old place again later would win.
- **Play never waits long.** While places are being taken in, a start waits 0.3 s at most, then begins at the phone's place. A store that
  fails does the same.
- **The message names the device**: "▶️ Carried on from 40:12, reached on 🔈 Soundbar". A jump from the account still says "watched elsewhere".

Chosen, not left over:

- **A moment of the old place can be heard** before the jump, as with the account's. Without it the player itself would have to change.
- **A resume only jumps forward.** A device wound back to before the phone's place leaves it, and the other place is on the item's page. A tap
  on the row does take it.
- **An item the device heard to its end** goes on from the phone's place when play is pressed on it: whoever presses play wants to hear it.

A place taken here is saved like any other, so for a YouTube video this phone's own account hears of it the way it hears of a mark by hand
(ADR 193).

### What is logged

One line for each decision, `dewidebug device-place: <id> taken|kept|waits|same: <why>`, with both places, both ages, and the phone's place when it
was sent. When an item is asked where it resumes and that came from a device, a line says from which. The state block has
`devicePlaces.came` (when places last came, or that this Pi sends none), and counts of what was taken, kept, waiting and failed.
A jump on a resume has its own line, `carries on at`, with both places and both ages, and its own count, `devicePlaces.carriedOn`. The
account's jumps are logged under `yt-sync` and not in that count. `devicePlaces.busy` counts the starts that did not wait any longer.

## Known limits

- When the Pi dies, up to 30 s are lost.
- A seek on a paused device is noted only when it plays again.
- When play is pressed before the phone has read the Pi, it goes on from the phone's place. The other place is on the item's page.
- When somebody else goes on with an item you queued, that moves your place.
- An item that was told its place, or that the phone took a place for, and is then started over on the device counts as gone back there.
- When the Pi's clock jumps on by a month or more, the rows the phone has not collected are dropped as old.

## Alternatives not taken

- **The furthest place wins.** Going back to hear something again would never hold.
- **Always the device's.** An old evening on the speaker would undo this morning on the phone.
- **Ask each time.** One question for every episode, for a choice that is nearly always clear.
