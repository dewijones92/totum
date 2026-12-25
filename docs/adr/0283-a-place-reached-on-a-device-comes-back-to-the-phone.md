---
title: A place reached on a device comes back to the phone
kind: adr
status: accepted
updated: 2026-12-25
---

# 283. A place reached on a device comes back to the phone

- Status: Accepted (Dewi, 25 Dec 2026: "Yes but clear info on the GUI also"). Not seen on a device.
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

`PlacesFromDevices` notes the phone's own place for each item when it sends it. When a device's place arrives, `DevicePlaceRule` decides.

**P** is the phone's place now, **N** is P as noted at the last send, **D** is the device's place that arrives, and **W** is a device's place that
arrived earlier and still waits, because the item is in the phone's player. The note also says how the device began the item:

- **told**: at the phone's place, because the send named one.
- **chosen**: the person picked it when sending, but the phone had no place to send, for example because the item was heard to its end.
- **later**: it came along in a queue, and began at its start.

The first row that fits decides. The tests carry the same numbers.

| # | What is so | What happens |
|---|---|---|
| 1 | D and P are within 5 seconds | Nothing |
| 2 | D is from before this phone first asked | P stays |
| 3 | Later or chosen, D is not at its end and is behind P | P stays |
| 4 | Later, D is not at its end, P is heard to the end | P stays |
| 5 | Chosen, D is not at its end, P is heard to the end | No answer of its own: row 4 does not hold, so rows 6 to 10 decide |
| 6 | Later or chosen, D is behind a W from before the last send | W stays, and goes on waiting |
| 7 | The item is in the phone's player, playing, paused or lined up as the next one | D waits, in place of W. The same rule decides when play is pressed, when the item is started again, or when the player holds another item |
| 8 | The phone did not move since the send, and the item was not marked as not played | D is taken. **No clock is asked** |
| 9 | D is older than the last send, but P was the same at both sends | As row 8 |
| 10 | The phone moved, or the item was marked as not played | The newer wins, also when it is further back. When a clock cannot be believed, P stays. Narrowed by [ADR 284](0284-each-half-heard-item-of-a-queue-starts-at-the-phones-place-on-a-device.md): P stays too when the device went on from a place the phone had passed, and is still behind P |
| 11 | There is no note for the item | It counts as later, and whether the phone moved is not known, so row 10 decides |
| 12 | The answer to a send was lost, so the Pi may have taken the queue | The send is noted like any other. Only a clear no from the Pi (a 4xx) leaves no note. When the item was marked as not played stays known until a send is answered, because the Pi may not have taken this one |

In every row the loser is the item's other place. In rows 1, 3 and 4 a place from a device that began at the start does not replace an other
place that is further on, unless both are from the same send: then the device was wound back, and the newer one is kept.

- **Heard again on purpose.** An item heard to its end and chosen again on a device ends as if it had been replayed on the phone. The phone's own
  way is used: `PlaybackProgressStore.save`, which leaves the mark for the first 5 seconds and makes the item "in progress" from then on.
- **Did the phone move before the last send?** The note carries it (`movedBefore`): yes once P differed from the note before it, and it stays yes
  until a device's place is taken. A first note does not know, and then a place older than it goes to row 10.
- **Clocks.** The Pi sends its own "now" with the places, so the phone works with ages and a Pi with a wrong clock does no harm. An age below zero
  or over 31 days, and a phone's time in the future, are "not known".
- **Nothing is thrown away.** The place that did not win is the item's **other place**, one for each item. It stands on the item's page,
  "↩️ Other place: 40:12 on 🔈 Soundbar", and a tap goes there. The place one was at is then the other place. This is what makes a wrong
  choice harmless.
- **Marked as not played** deletes the phone's row, so the phone remembers when that was (200 newest). An older place does not bring it back.
- **Sent again** (rows 9 and 10): the Pi marks the rows it had, because the phone's note is a new one. A place the phone has collected already
  and that still waits is marked by the phone itself, because the Pi does not send that row a second time.
- **Later items of a queue** begin at the phone's place too since [ADR 284](0284-each-half-heard-item-of-a-queue-starts-at-the-phones-place-on-a-device.md), and then count as told. A later item
  with no place on the phone begins at 0.
- **A Pi with an old copy of its file** is read again from its start, and those places move nothing.
- Reading places never moves the player. Only pressing play does, as below.

**When play is pressed.** An item sent from the phone's player is only paused there, so it stays loaded and its place waits. This is the
commonest way to use a speaker: phone, speaker, phone.

- **Play on the paused item** (the button, the notification, a headset): on a resume after 3 s or more the player already asks
  `watchedFurtherElsewhereMs`, for YouTube's account. `DevicePlacesProgressStore` answers it first from the waiting place, by the same rule.
  The phone's side of the question is where it was paused and when, not what is saved: the small step back on a resume may just have saved
  a newer time. If the device's place is taken, the account is not asked, so there is one jump at most. If not, the account is asked as before.
- **Starting the item again** (a tap on its row): the waiting place is settled before the start reads where to begin, unless the phone is
  playing that item. The other reader of that place is the next item, just before it is lined up behind the one that plays: a place that
  waits is settled then. One that comes after that waits, because the player has its start already. Sending an item to a device settles nothing.
- **Sent to a device again while a place waits:** when the rule would take that place, the device starts there. Nothing is written on the
  phone, so a device's place is never noted as the phone's own on the way out. When the rule keeps the phone's place, that is the start. A
  random start from a shuffle wins over both. "Send to…" on the queue page asks the same, unless the phone is playing the item: then it is
  sent from where the phone is.
- **Where the phone let go.** A speaker can take a while to start, and the phone plays on until it does. `SendToTarget` notes the place again
  once it has paused. Else those seconds would count as "the phone moved", and saving that old place again later would win.
- **Play never waits long.** While places are being taken in, a start waits 0.3 s at most, then begins at the phone's place. A store that
  fails does the same.
- **The message names the device**, see below. A jump from the account still says "watched elsewhere".

Chosen, not left over:

- **A moment of the old place can be heard** before the jump, as with the account's. Without it the player itself would have to change.
- **A resume only jumps forward.** A device wound back to before the phone's place leaves it, and the other place is on the item's page. A tap
  on the row does take it.
- **An item the device heard to its end** goes on from the phone's place when play is pressed on it: whoever presses play wants to hear it.

A place taken here is saved like any other, so for a YouTube video this phone's own account hears of it the way it hears of a mark by hand
(ADR 193).

### What the person sees

Dewi's condition. A person can tell without a report where an item starts, where that place came from, and how to get the old one back.

- **One message for each start or jump at a device's place**: "▶️ Carried on from 40:12, reached on 🔈 Soundbar". Play on a paused item, a tap, the
  next item of the queue and "Send to…" all say it. When the item plays on another device, that one is named too: "▶️ Carried on from 40:12 on
  📺 LG TV, reached on 🔈 Soundbar". The queue announces a fresh start and the first question for its place uses that up (`StartsFromDevices`), so
  lining up the next item says nothing and no start says it twice. A random start or an explicit one asks no place, so it is no such start.
- **Its button goes back**: "↩️ 12:00 instead". The device's place is then the other place, and it keeps the device's name. Without another place there
  is no button. When the item has made way for another one, the button does nothing. On a device the button moves that device.
- **In large text** (1.5 and up) the button of a message stands under its words. Beside them it left room for two letters a line, and the
  name of the device was cut off. `MessageBar` does this for every message with a button in the app.
- **The item's page** says "📍 Your place: 40:12, reached on 🔈 Soundbar" above the other place, until the phone is more than 5 seconds away from it.
- **The paused player**, small and full, says before the press what Play will do: "▶️ Play goes on from 40:12, reached on 🔈 Soundbar". It asks the
  same `DevicePlaceRule` (`playGoesOnFrom`). When the rule would not take the place, within 3 seconds of the pause, or
  when the item was moved while paused (`MovedWhilePaused`), it says nothing, because then Play stays where it is.
- **Rows**: the badge "🔈 Played on Soundbar" becomes "🔈 Reached 40:12 on Soundbar" while the row's place is the device's. One badge, not two: it
  is already in every list and names the device. What plays, starts or is paused on a device now is still said first.

The notification and the lock screen do not say before the press what Play will do.

### What is logged

One line for each decision, `dewidebug device-place: <id> taken|kept|waits|same: <why>`, with both places, both ages, the phone's place when it
was sent, how the device began it, whether the phone had moved before, and the place that waits. When an item is asked where it resumes and that came from a device, a line says from which. The state block has
`devicePlaces.came` (when places last came, or that this Pi sends none), and counts of what was taken, kept, waiting and failed.
Each message has a line, `saying so`, with the place, the device and the phone's own place, and so has its button, `asked back to the phone's`.
A jump on a resume has its own line, `carries on at`, with both places and both ages, and its own count, `devicePlaces.carriedOn`. The
account's jumps are logged under `yt-sync` and not in that count. `devicePlaces.busy` counts the starts that did not wait any longer.

## Known limits

- An item moved while paused and then sent to a device goes on from the phone's place when play is pressed, because the player asks nobody after
  such a move. The device's place is its other place, and a tap on the row takes it.
- An item sent to a device again loses "reached on" on its row and page until a place comes back.
- When a send started on a device and its button is used, the other place is the phone's own once more, because there is one for each item.
- Talk that starts after a long pause steps back 2 to 20 s as always, and the message names the place that was reached.
- When the Pi dies, up to 30 s are lost.
- A seek on a paused device is noted only when it plays again.
- When play is pressed before the phone has read the Pi, it goes on from the phone's place. The other place is on the item's page.
- When somebody else goes on with an item you queued, that moves your place.
- An item that was told its place, or that the phone took a place for, and is then started over on the device counts as gone back there.
- An item that came along in a queue and is then tapped in the device's own queue still counts as "later". One heard to its end keeps its mark
  until the device is at its end too, and the place reached is the other place.
- The phone keeps the 500 newest notes. An item without one that the phone never played stays not played, and the place reached is the other
  place.
- When the phone has lost its note of an item (it keeps the 500 newest) and sends that item twice, a place from before counts as older than the
  last send only, not as unknown.
- When the Pi's clock jumps on by a month or more, the rows the phone has not collected are dropped as old.

## Alternatives not taken

- **The furthest place wins.** Going back to hear something again would never hold.
- **Always the device's.** An old evening on the speaker would undo this morning on the phone.
- **Ask each time.** One question for every episode, for a choice that is nearly always clear.
