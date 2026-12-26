---
title: An item that waits while a PIN is typed is not on the card, and Cancel does not reach it
kind: todo
status: done 2026-12-26, with Totum TV
priority: medium
updated: 2026-12-26
---

# An item that waits while a PIN is typed is not on the card, and Cancel does not reach it

An item chosen for a device that asks for a PIN waited in `NearbyDeviceController` until the PIN was right. Only then did it go to
`DeviceSends`, which holds every other waiting item ([ADR 303](../adr/0303-one-card-says-what-is-happening-while-something-is-sent.md)).
So the progress strip showed nothing meanwhile, its Cancel was not there, and something newer that was played did not win.

Done for a Totum TV and AirPlay alike:

- The item waits in `DeviceSends` from the tap on. Its road (`NearbyRoad`) asks for the PIN first (`PinPairing`), and then connects. The
  strip shows the wait, and its Cancel, Cancel in the dialog and any newer choice let go of the item and close the dialog.
- **Try again** on a TV that forgot this phone asks for the PIN first, and then sends the same item.
- A PIN waits for a person, so nothing runs out while it is asked for.

**Not built: a step "waiting for the PIN" on the card.** There is a card only once a device is connected: until then the one that was
connected before plays on, and the card is about that one. So nobody would see the step while it waits. The dialog has the PIN, the strip
has the wait.

Tests: `AnItemForASlowTvTest` (6 for the PIN), `ChromecastSendsTest` (the queue going on by itself), `NearbyDeviceControllerTest`.
