---
title: Extras come when they are wanted, and the app knows their sums
kind: adr
status: accepted
updated: 2026-12-30
---

# 347. Extras come when they are wanted, and the app knows their sums

- Status: Accepted, **not built: waits for a first extra that passes** (29 Dec 2026, simpler since 30 Dec 2026; the choices are Claude's). An extra is a thing of more than
  1 MB that not everybody needs, and it is measured before anything is built for it.
- Date: 2026-12-29

## Context

Some things are too big for everybody's APK: a model for voices, voices for the kids' corner. The owner asked for them to come apart from the app, checked now and then
without a restart.

## Decision

- **An extra is data, never code.**
- **The app itself carries what it knows of each extra**: its id, name, what it gives, version, size, SHA-256 and address. The signature of the APK vouches for all of it, so
  there is no key in a new place and nothing to prove on four versions of Android. A new version of an extra comes with a new version of the app.
- **One page**, in Settings and in the Library: what is here, what is new, how far a download is, and a button to delete.
- **Asked once for each version**: yes, not now, or "always get small ones on Wi-Fi" (under 5 MB, off at first).
- **Swapped safely.** The new one is checked by its sum, has to load and answer a small question right, and only then takes the place of the old one. The old one goes after
  the first real use without a fault. A fault goes back to it.
- Files carry their version in their name in one release called `extras`, and are never overwritten.

## Considered

- **A signed list of extras apart from the app**, in a tiny `extras.apk` without code, signed like the releases and never installed. This was the first choice. It lets an extra
  be newer than the app, but a new version of Totum comes nearly every day, so that buys nothing now. It is for the day when an extra must be newer than the app. It then needs
  a test on an emulator that Android refuses such a file with one changed byte before it is installed, and the phone never takes a list older than the one it has.

## Consequences

- Nothing in the app changes until the first extra.
- An extra that turns out to be bad is taken back with a new version of the app.
