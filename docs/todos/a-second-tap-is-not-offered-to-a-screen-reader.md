---
title: A second tap on what is already chosen is not offered to a screen reader
kind: todo
status: open
area: ui
priority: low
updated: 2026-12-26
---

# A second tap on what is already chosen is not offered to a screen reader

Compose tells Android that a tab or a radio button that is already chosen is nothing to press. In four places a second tap
does something, so somebody who uses a screen reader cannot do it. Read in the code; not tried with TalkBack.

| Where | What a second tap does | The other way there |
|---|---|---|
| The tabs at the bottom (`Dock.kt`) | closes Search, Ask and the music pages that lie over the tab | Back closes them, one at a time |
| A channel's tabs (`ChannelScreen.kt`) | loads the list again when it is old or its last load failed | another tab and back, or leaving the channel and coming in again; there is no pull to refresh |
| "This phone" among the device chips on the Queue tab (`TargetChips.kt`) | gives up a TV that is still connecting (ADR 294) | "This phone" in the list of devices on any other tab |
| The flags in the kids' games (`FlagRope.kt`) | says the greeting again | another flag and back |

The chip that opens the list of devices had the same fault and no other way; it is a drop-down now. The other device chips
on the Queue tab stay tabs: a second tap on one of those changes nothing. A filter chip is a check box and is always offered.
