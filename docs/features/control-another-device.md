---
title: Control another device from the phone
kind: feature
status: first part built 2026-12-29 (tests on GitHub; not yet tried on two real devices)
area: playback
updated: 2026-12-29
---

# 📲 Control another device from the phone

[ADR 344](../adr/0344-a-phone-controls-a-device-of-the-family.md). A phone picks a tablet or another phone in **Play on…**, sees its queue and
changes what plays there, from any network, also while that device plays on a TV.

## How it begins and ends

1. On the device that is to be controlled: Settings, Home server, **📲 Let a phone control this device**, **👋 Let a phone ask**.
2. On the phone: **📱 My devices**, that device, **🎮 Control it from this phone**, **Ask**. The device shows six digits, and the phone types them.
3. Either side ends it: **🛑 Stop being controlled** there, **🛑 Stop controlling it** on the phone. A sign-out of either device ends it too.

One phone controls a device. A second one that types the number takes the place of the first. Once a phone has agreed no other can ask,
until somebody taps **Let a phone ask** again.

After a wrong number the same number still counts, for three tries in all. **🛑 Stop controlling it** counts on the phone at once, also when the
device cannot be told.

## What the phone can do

- See the queue and what plays: play, pause, next, previous, jump to an item, move within it, add, play next, reorder, remove, and put a
  removed row back.
- Send anything to it that this phone can play, with the same buttons as for any device in Play on….
- A photo cannot be shown there, so the photo viewer does not offer it.
- Not yet: volume, undo of other changes, repeat, the sleep timer.

## What it says

| When | Words on the phone |
|---|---|
| Totum is closed there, or it has no internet | 😴 Asleep, open Totum there. Last seen 5 minutes ago |
| A game is open there and the sound would come from the device | 🎮 A game is open there. What you choose is put next, and does not start by itself |
| Play, next or previous while a game is open there | 🎮 A game is open there, so this was not done |
| No answer came to an order, for example because the device had just lost its connection | 🤷 No answer came, so it is not known whether it was done |
| It plays on a TV or a speaker | 📺 It plays on … |
| It is set to play on a device of the home server, which has a queue of its own | 📤 New plays there go to …, with a button to that queue |
| A file that only it has | 📁 Only on that device |
| Another phone took this one's place | 🔒 It does not take orders from this phone any more, with the way to ask again on its page in My devices |

The controlled device shows **📱 What plays here can be changed by …** all the time, under the top of every tab and in Settings. It says each
change there and then (⏸️ Paused by …), also over a full-screen film and under the kid lock. In a kids' game nothing is shown. After the
game it says one thing only: the last start, pause, skip or choice that changed what plays, for example on the TV.

## What is different from a TV in Play on…

- **It is chosen for a while only.** Ten minutes after the last order or the last look at its queue or player, plays go to this phone again. A
  restart forgets it too, and it is in no backup.
- **What was not delivered is not played on this phone.** The phone says why.
- **What is played there is not in this phone's history.**

## The kid lock

The page with the number and the button that ends it are in Settings, behind the lock, and both also refuse while the lock is on. An order
works while the device is locked and never unlocks it.

## When it can be reached

While Totum is in front there or something plays, and for ten minutes after that. A device that is just lying there asks nothing.

## Older versions

- **An older Totum on the device to control** has no such page and does not listen: the phone says that it does not answer. One from before
  My devices has not told who it is, and its page on the phone says ⬆️.
- **A newer or older pair of Totums** that both know this: what one does not understand it refuses as a whole, with "⬆️ Totum needs an update
  there".
- **An older phone** shows nothing of it, and nothing on it changes.
- **An older home server** does not know the letters. Pairing says that the device does not answer, and nothing else is touched.

## How it is built

- `:core:data` `data/family` has both sides without Android: `FamilyPhone`, `FamilyTargets` (puts the devices among the home server's),
  `FamilyTablet`, `ControlledDevice` (the rules). `:core:cast` has the seal and the pairing, `totum serve` passes the letters on.
- In the app, `family`: `FamilyControl` holds it all; `ControlledQueue` is this device's own queue and player for it; `ControlledHere` decides when
  it listens; `ToldFromAfar` decides when a change is told; `FamilyEnds` lets go of who is signed
  out; `PrefsAdopted` keeps the agreements in `totum_family`, which is in no backup, report or state dump. The names go to `PrivateDeviceWords`, so the redactor knows them.
- What Play on… does differently is in `TargetsRepository` and `ChosenForAWhile`.
