---
title: Numbers that stay true when accounts, banks and messages go missing
status: accepted
date: 2026-12-24
updated: 2026-12-24
---

# 0012 · Numbers that stay true

## Context

A read of the whole app found places where a number was quietly wrong: the same Trading 212 account counted twice, a
closed account kept at its last balance for ever, a weekly report finished before the weekend had settled, a date that
was a day out in summer. Others were messages: an alert for moving your own money, and messages lost while Matrix was
down. The rules below are what now holds everywhere.

## Decision

**A day is a London day.** `londonDay` and `londonDayOf` (`packages/shared/src/day.ts`) are the only way to turn a time
into a day, on the server and in the browser. A plain day from a bank is taken as it is. Rows are keyed by the provider's
id, never by the date, so one stored under the old date keeps it and is not stored twice. The nightly database copy
keeps its UTC name and hour.

**One account, one connection.** A connector with `oneConnectionPerAccount` (Trading 212) whose first sync finds an
account another connection already has hands its key to that connection. The same bank with a different login is a
different matter: see [ADR 0010](0010-open-banking-through-enable-banking.md).

**Nothing stored is merged or removed to repair a number.** Copies an older version stored stay. The newer one's source
turns amber (`counted-twice`) and says to set one of the two to 🚫 Not counted.

**An account that is not in a good sync stops counting.** `accounts.missing_since` is set when a sync succeeded, had no
warning, and did not list the account. While it is set the account is out of net worth, markets, debt and the idle-cash
nudge, and its source is amber (`account-missing`). Its history stays, and it counts again by itself when it is listed
again. A failed sync, or one with a warning, never sets it. 🚫 Not counted ends the warning. A pot deleted in Monzo is
known to be empty, so it is recorded as zero instead.

**One answer to "does this count?"**: `leftOutReason` in `packages/shared/src/net-worth.ts`, for net worth and for the
weekly report's markets and debt. Whether an uncounted account's spending counts is open: see the
[backlog](../todos/_index.md).

**A balance is never dated ahead.** The server and the form refuse a typed one after today. One already stored is kept and
ignored until its day comes, so an account with no other balance shows none until then. A bank that dates a balance ahead has it filed under today.

**A large payment waits a day before it is told.** The check runs after all syncs on what was stored a day ago, so the
other half of a transfer has had four syncs to arrive. The cost: a real large payment is told a day later.

**A message is written down before it is sent.** Weekly and large-transaction messages go through `Outbox`, are tried on
every tick and leave it once delivered. The key doubles as the Matrix transaction id, so a repeat is dropped by the server.

**A red source means broken.** Monzo refuses every read until the sign-in is approved in its app. For a day after a sign-in
that is amber (`awaiting-approval`) and sends nothing.

## Going back

Two schema changes, both additive: a nullable column on `accounts` and an index on `transactions`. The version before
reads the database as it is, and counts a missing account again. Messages still in the outbox are not sent by it, and
large payments it told may be told once more if this version returns.

## Consequences

Net worth can now fall, or rise, because an account left or came back, not only because money moved. The health bar says
so each time.
