---
title: A far Totum TV plays its own queue from the Pi
kind: todo
status: open — step 1 is being built; the gate and the Pi's part run, and no phone can let a TV in yet
area: casting/pi
priority: high
requested: 2026-12-29
updated: 2026-12-30
---

# A far Totum TV plays its own queue from the Pi

Dewi, 29 Dec 2026: a TV that is not at home gets a queue of its own on the Pi and fetches from it by itself, so the tablet can be off.
The decisions are in [ADR 332](../adr/0332-a-totum-tv-away-from-home-plays-its-own-queue-from-the-pi.md).

1. **Sound from the Pi with the tablet off**
   - ✅ The gate: a TV's own token, which opens only its own calls and streams.
   - ✅ The Pi: `/tv/<id>/…`, the TV as a target, patience for a line that drops.
   - ✅ Mine or a visit, on the gate and the Pi: a visit ends by itself after 24 hours, or 6 quiet ones.
   - ✅ The same for today's pairing without the Pi, on the phone and on the TV: the question with two answers, the end, the TV that clears
     itself, and "👋 Forget everything here" on the TV ([ADR 353](../adr/0353-a-visited-tv-forgets-the-phone-by-itself.md)).
   - ⏳ Totum TV: the home line beside the phone's session, and more sound kept in hand.
   - ⏳ Handing address and token from the phone to the TV, sealed.
   - ⏳ The phone: one row for the TV, also away from home; the TVs that were let in as rows of "📱 My devices" (ADR 341), with "Stay longer" and
     "Sign out"; one reminder when the phone has left and a visit is still open. "My TV" and letting a TV in are hidden while the kid lock is on.
2. ⏳ The next song handed over early, so a line that drops between two songs is not heard.
3. Films straight from home, with a limit measured on the line. Until then the phone sends them, and with no phone there the TV plays
   the film's sound and says why.
4. Later: photos, and a receiver that is not ours.

## On the Pi

- ✅ `totum-auth` was updated on 30 Dec 2026, after a backup of its data and Dewi's yes. A made-up TV could open its own door and
  nothing else, and was refused everywhere once it was removed. `totum-fetch` updated itself, and nginx needed no change.
