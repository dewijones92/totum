---
title: Extras come when they are wanted, and their list is signed with the key of the app
kind: adr
status: accepted
updated: 2026-12-29
---

# 347. Extras come when they are wanted, and their list is signed with the key of the app

- Status: Accepted, **not built yet** (29 Dec 2026; the choices are Claude's). It is built with the first thing of more than 1 MB that not everybody needs.
- Date: 2026-12-29

## Context

Some things are too big for everybody's APK, or change more often than the app: a model for voices, voices for the kids' corner. The owner asked for them to come
apart from the app, checked now and then without a restart.

## Decision

- **An extra is data, never code**: an id, a name, what it gives, a version, a size, a SHA-256, and the versions of the app it fits.
- **One page**, in Settings and in the Library: what is here, what is new, how far a download is, and a button to delete.
- **Asked once for each version**: yes, not now, or "always get small ones on Wi-Fi" (under 5 MB, off at first).
- **Swapped safely.** The new one is checked by its sum, has to load and answer a small question right, and only then takes the place of the old one. The old one goes after
  the first real use without a fault. A fault goes back to it.
- **The list of extras is ours and nobody else's.** It travels in a tiny `extras.apk` without code, signed like the releases and never installed. The phone compares its signer
  with its own, as it does with an update, so there is no new secret. The phone never takes a list that is older than the one it has.
- **First a test on an emulator** that Android refuses such a file with one changed byte before it is installed. If it does not, the sums are fixed in the app instead, and a
  new extra then needs a new version of the app.
- Files carry their version in their name in one release called `extras`, and are never overwritten.

## Consequences

- Nothing in the app changes until the first extra.
