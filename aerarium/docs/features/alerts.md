---
title: Alerts
status: in progress
updated: 2026-12-24
---

# Alerts

Messages go to the Pi's Matrix alerts room (the same room and bot credentials as dot-files' `matrix/notify.sh`,
mounted read-only), or only to the log when `MATRIX_*` is not set.

- **A source breaks or recovers**: after every scheduler tick the health report is compared with the last one
  (kept in settings). A change to or from red sends one message ("🔴 … is broken (reason) <link>",
  "🟢 … is working again"). Amber wobbles and repeated failures send nothing more.
- **A large transaction**: a day after it was stored, any transaction of at least `LARGE_TRANSACTION_MINOR` (default £500)
  that is still not paired as a transfer between your own accounts sends "💷 £X into/out of <account>: <payee> (<date>)".
  The day gives the other bank time to be read ([ADR 0012](../adr/0012-numbers-that-stay-true.md)). One booked more than
  7 days before it was stored (a first sync's backfill) stays quiet. `apps/server/src/notify/large.ts`.
- A message Matrix did not accept is tried again on the next tick rather than marked as sent. Weekly and
  large-transaction messages wait in an outbox kept in settings, so a restart does not lose them
  (`apps/server/src/notify/outbox.ts`); each carries a fixed Matrix transaction id, so it is never shown twice.
- Monzo waiting for its approval in the app is amber for a day, not broken.
- Still to come: new payees taking direct debits, bill rises, card payments abroad (step 8), and the weekly report.

Tests: `apps/server/test/notify.test.ts`, `apps/server/test/hardening.test.ts`, `apps/server/test/monzo.test.ts`.
