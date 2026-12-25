---
title: Health dashboard
status: shipped
updated: 2026-12-24
---

# Health dashboard

See [ADR 0006](../adr/0006-a-health-dashboard-that-shouts.md).

- A tile per connected source (green, amber or red) with its reasons, last good sync, consent expiry,
  **Sync now** and its recent runs; a tile per typed-in balance (amber when older than `MANUAL_STALE_DAYS`,
  default 90); a tile for the app (scheduler heartbeat, version, database size).
- A bar under the header on **every page** while anything needs attention: red and `role="alert"` when
  something is broken (only the broken items listed), amber otherwise. It refreshes every 30 seconds.
- A red bar on every page when the health report itself cannot be fetched, with a retry button.
- Amber, naming the account: one the bank no longer lists (it has stopped counting), one connected twice (counted twice),
  Monzo waiting for its approval in the app, and history cut short by a page limit
  ([ADR 0012](../adr/0012-numbers-that-stay-true.md)).
- Health is computed from the sync-run log on each request (`judgeConnection`, `judgeManual`,
  `judgeScheduler` in `packages/shared/src/health.ts`), never stored as a flag. The one stored fact is
  when an account was first missing from a good sync (`accounts.missing_since`).
- `/healthz` reports the scheduler's last tick for the deploy check.
- A Matrix message when a source breaks or recovers ([Alerts](alerts.md)).
- The Pi's health page (`health.<domain>`) shows a summary tile from `/api/health`, read by the owner's browser
  ([ADR 0011](../adr/0011-the-pi-health-page-may-read-the-health-report.md)).

Tests: `packages/shared/test/health.test.ts`, `apps/server/test/app.test.ts`, `apps/web/test/app.test.tsx`,
`apps/web/test/unreachable.test.tsx`, `apps/server/test/missing-accounts.test.ts`, `e2e/health.spec.ts`.
