---
title: Hand-off and outbox follow-ups (ADR 228)
kind: todo
status: open 2026-12-08
area: downloads/home
priority: low
requested: 2026-12-08
updated: 2026-12-08
---

# Hand-off and outbox follow-ups

Wave E built "last heard", the send-home outbox and the "Download at home instead" offer
([ADR 228](../adr/0228-when-the-phone-and-the-pi-cannot-reach-each-other.md)). Left open on purpose, each a product choice:

- **Offer or automatic.** The hand-off is an offer. Making it automatic (a phone download that fails for a non-permanent
  cause goes home by itself) spends the Pi's disk and a YouTube call without a tap.
- **A pausing retry.** ADR 212 says a bad network pauses a download and never fails it, so a retry row does not offer the
  hand-off. Offering it there too is a one-line change to `RetryRow`.
- **Members-only and age-gated.** Excluded as `PERMANENT`. The Pi holds a signed-in account of its own once handed over, so
  it might succeed where the phone cannot; unproven, so not offered.
- **Run on a phone and the real Pi.** Nothing here has been run on a device: the outbox drain after a real signal loss, the
  hand-off settling and the stale rows need one pass on `totum-api35` and the Pi.
