---
title: A far Totum TV plays its own queue from the Pi
kind: todo
status: open — step 1 is being built; the gate is written, nothing is deployed
area: casting/pi
priority: high
requested: 2026-12-29
updated: 2026-12-29
---

# A far Totum TV plays its own queue from the Pi

Dewi, 29 Dec 2026: a TV that is not at home gets a queue of its own on the Pi and fetches from it by itself, so the tablet can be off.
The decisions are in [ADR 332](../adr/0332-a-totum-tv-away-from-home-plays-its-own-queue-from-the-pi.md).

1. **Sound from the Pi with the tablet off**
   - ✅ The gate: a TV's own token, which opens only its own calls and streams.
   - ⏳ The Pi: `/tv/<id>/…`, the TV as a target, patience for a line that drops.
   - ⏳ Totum TV: the home line beside the phone's session, and more sound kept in hand.
   - ⏳ Handing address and token from the phone to the TV, sealed.
   - ⏳ The phone: one row for the TV, also away from home; the TVs that were let in, and taking one back.
2. ⏳ The next song handed over early, so a line that drops between two songs is not heard.
3. Films straight from home, with a limit measured on the line. Until then the phone sends them, and with no phone there the TV plays
   the film's sound and says why.
4. Later: photos, and a receiver that is not ours.

## To do on the Pi, after asking Dewi

- Look at nginx's `/fetch/` and `/auth/` locations: the read timeout is longer than the long poll, buffering is off, `Range` and POST pass,
  and the gate is given `$request_uri`.
- Back up `/var/lib/totum-auth`, then update and restart `totum-auth`. `totum-fetch` updates itself.
