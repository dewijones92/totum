---
title: The Totum app on a TV shows no captions
kind: todo
status: open
area: casting
priority: medium
updated: 2026-12-29
---

# The Totum app on a TV shows no captions

The app on the TV switches text off for good (`PhoneOnlyPlayer`), and there is no command for it between the phone and the TV. The phone has the
captions and writes them into what it sends. Since [ADR 351](../adr/0351-a-new-choice-is-heard-on-the-tv-at-once.md) the caption button says that the TV cannot do this.

**To do:** a command for the language, like the one for the speed, told only to a TV that says it knows it; the TV switches its text on and draws it. Then
`SendWay.showsCaptions` goes, or asks the TV. An older app on the TV must keep playing. Try it on a TV with a film that has captions in two
languages.
