---
title: An item that waits while a PIN is typed is not on the card, and Cancel does not reach it
kind: todo
status: open 2026-12-26; goes with whichever of the card and Totum TV comes second on main
priority: medium
updated: 2026-12-26
---

# An item that waits while a PIN is typed is not on the card, and Cancel does not reach it

An item chosen for a device that asks for a PIN waits in `NearbyDeviceController.pendingItemAfterPairing` until the PIN is
right. Only then does it go to `DeviceSends`, which holds every other waiting item ([ADR 303](../adr/0303-one-card-says-what-is-happening-while-something-is-sent.md)).
So during the PIN the progress strip shows nothing, its Cancel is not there, and the card has nothing to say. That is so for
AirPlay today, and Totum TV asks for a PIN too.

Cure:

1. The waiting item moves into `DeviceSends`, as a `Send` whose road first needs a PIN. Then one Cancel lets go of it, and a newer
   choice wins over it, by the rules that are there already.
2. `StepKind` gets a step between `FOUND` and `CONNECTED`, "waiting for the PIN", as one of `OF_THE_DEVICE`. A phone that does
   not know the step yet reads it as `UNKNOWN`, so an older phone is not upset by it.
3. A PIN waits for a person, so that step never "hangs", however long it takes.

Tests: `AnItemForASlowTvTest`, Cancel while the PIN is asked for, then a right PIN: nothing plays. `SendingCardTest`, the card's
sentence and step while it waits.
