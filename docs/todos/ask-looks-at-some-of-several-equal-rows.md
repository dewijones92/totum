---
title: Ask can look at some of several equal rows
kind: todo
status: open
area: ask
priority: low
updated: 2026-12-29
---

# Ask can look at some of several equal rows

Seen in the dry runs of [ADR 113](../adr/0113-an-ai-service-on-the-pi-and-health-the-pi-judges.md) with an invented state file. Asked for the three biggest
downloads where five have the same size, `ask-state` twice looked at only three of the five at low effort, though it did say that five are equal. It also
said beside a right total that no item was partly heard, while two were (once at medium, twice at low).

**To do:** a clearer way to ask `jq`, not more effort (it is low for everyone): a "biggest" or "first few" question gets the whole count and all rows that
are equal to the last one, and a sentence about what is partly heard needs a query of its own. Then the same questions three times each.
