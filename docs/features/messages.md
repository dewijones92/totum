---
title: Messages that can be read to the end
kind: feature
status: built, not seen on a phone
area: ui
updated: 2026-12-26
---

# Messages that can be read to the end

"✅ Copied", "🗑️ Removed · Undo", "❌ Couldn't play “…”: why": what the app tells in passing is on a bar at the bottom of the
page, with every word, for as long as it takes to read. Where no page of Totum is open it is a toast. The rules and their
reasons: [ADR 289](../adr/0289-a-message-is-told-where-every-word-of-it-can-be-read.md).

| Where | What does it |
|---|---|
| Telling something | `rememberTelling()` on a page, `context.teller` elsewhere: `wentWell`, `failed`, `offer` with a button |
| Who is shown, where and for how long | `MessageBoard`, `WaitingLine` (`tell/`) |
| The bar | `MessageBar` (`ui/common/TheMessage.kt`); the shell hosts one, `MessagesHere` is for a window of its own |
| Room for the controls of a full screen | `KeepMessagesAbove` |

In a report from a phone, lines with the tag `tell` say what kind of message was shown, how long after it was told, and
why it ended: its time was up, it gave way, it was covered, put away by hand, or was a toast. The words are not in them.

Tests: "Messages that can be read" in [the tests index](../tests/_index.md).
