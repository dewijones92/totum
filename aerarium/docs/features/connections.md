---
title: Connections
status: in progress
updated: 2026-12-24
---

# Connections

`/connections` lists what is connected (disconnect removes its accounts and history) and adds new sources.
Every connector reaches its provider only through `ReadOnlyHttp` (`apps/server/src/http/read-only.ts`), built
with the exact methods, host and paths it may call; anything else throws `ReadOnlyViolation` before a request
leaves the process ([ADR 0002](../adr/0002-read-only-everywhere.md)). Every call is logged with method, path,
status, size and time, never its body.

| Source                        | Status                                     | How                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| ----------------------------- | ------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Trading 212                   | shipped                                    | API key ID + secret (read-only permissions) pasted once, stored encrypted ([ADR 0007](../adr/0007-secrets-encrypted-key-outside-backups.md)). Reads the account value (`/equity/account/summary`) and every page of deposits and withdrawals (`/history/transactions`), every 6 hours. Verified against the live API on 2026-10-31 (one account, balance and deposits parsed).                                                                                                                                                                                                                                                           |
| Enable Banking (Open Banking) | built, waiting for the application key     | Pick a bank from the UK list, approve in the bank's app, come back to Connections; renew with 🔑 Reconnect on the health tile. See [ADR 0010](../adr/0010-open-banking-through-enable-banking.md). Off until `EB_APPLICATION_ID`, `EB_PRIVATE_KEY_FILE` and `EB_REDIRECT_URL` are set.                                                                                                                                                                                                                                                                                                                                                   |
| Monzo                         | built, waiting for Dewi's developer client | Paste the developer client ID and secret once (stored sealed); Connect Monzo; approve in the Monzo app and press "I've approved" within 5 minutes, because Monzo only shares full history in that window. Reads accounts, live pots (as savings) and settled transactions (pending ones wait until they settle); a move into or out of a pot is mirrored onto the pot so it pairs as a transfer, not spending; a refreshed token is saved the moment it arrives; if the approval came after Monzo's 5-minute window the first sync falls back to the last 89 days and says so. Never a pot move itself (no such path on its allow-list). |

**Adding something twice** ([ADR 0012](../adr/0012-numbers-that-stay-true.md)): a new Trading 212 key for an account that is
connected already moves to that connection. A second login at one bank gets its own connection, and an account both
logins see is read once ([ADR 0010](../adr/0010-open-banking-through-enable-banking.md)).

**An account that disappears**: a pot deleted in Monzo is recorded as zero and its last move pairs as a transfer. Any other
account the bank stops listing turns the source amber and leaves net worth until it is listed again.

**A sign-in that fails on the way back** lands on Connections with a sentence saying nothing was changed.

Tests: `apps/server/test/missing-accounts.test.ts`, `apps/server/test/monzo.test.ts` (pots, paging, declined skipped, refresh, 403 message, no writes, sealed client, single-use state), `apps/server/test/enable-banking.test.ts` (JWT, balance choice, paging, booked only, stable ids, consent round trip, renewal, refused states, no payment endpoints), `apps/server/test/trading212.test.ts` (paging, auth, 429 with Retry-After, refused calls, secrets never returned).
