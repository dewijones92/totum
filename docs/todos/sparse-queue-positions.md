---
title: A mid-queue insert or removal still rewrites every later row's position
kind: todo
status: open
area: queue/persistence
updated: 2026-12-08
---

# A mid-queue insert or removal still rewrites every later row's position

Found while making queue saves write only what changed ([ADR 226](../adr/0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md)).

`queue_items.position` is dense (`0..n-1`) and the table must stay identical to what the old whole-queue write produced, so
a removal or insert at index `i` of a 6,000-row queue writes one delete (or insert) plus one position-only `UPDATE` for each
of the rows after `i`. The common operations (cursor advance, append, remove the last row, a save that changed nothing, one
text edit) now write 0 to 2 rows; a Play next near the front, or a remove from the top, writes up to the whole queue, one
column per row, in one transaction.

What would remove it: gapped positions (steps of 1,024, renumbered only when a gap runs out), so an insert or removal
touches one row. It changes what `queue_items.position` means, so every reader of the table (`load`, the backup, the
migrations in `docs/how-to/room-schema.md`) must agree, and the "identical table" proof moves from equal rows to equal order.
Not built: no schema change, but a change of the column's meaning is a decision for Dewi, and the cases that matter at his
scale are already cheap. Worth measuring first: how often a front-of-queue insert or removal happens in a real week.
