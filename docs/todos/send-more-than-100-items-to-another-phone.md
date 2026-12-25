---
title: 📲 Send more than 100 items to another phone
kind: todo
status: open
priority: low
area: downloads/home
updated: 2026-12-25
---

# 📲 Send more than 100 items to another phone

Found by reading on 25 December 2026; no report about it.

**Now.** One send carries the first 100 items of a list. Since 25 December 2026 the picker and the closing line say so
([ADR 235](../adr/0235-the-pi-and-phone-say-when-they-drift-and-share-resume-pre-summaries-and-an-inbox.md) section 3).

**Batches of 100 would work without changing how the phones talk.** The Pi refuses more than 100 items in one send but holds 200
sends for each phone (`PhoneInboxStore`). The other phone files every waiting send in one look, with one notification
(`PhoneInboxSync`).

**First this has to be said.** The other phone keeps the newest 500 items (`MAX_NEW_KEPT`, `NewFromPhones.add` in `PhoneInbox.kt`)
and drops the oldest without a word, after telling the Pi that they arrived. Batches would make that easier to reach. So: say it on
the receiving phone first, then send batches, and no more than 500 items in all.
