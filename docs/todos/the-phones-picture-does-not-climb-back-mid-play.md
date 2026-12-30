---
title: A picture lowered for the link does not climb back while it plays on the phone
kind: todo
status: open
priority: medium
updated: 2026-12-28
---

# 🐢 A picture lowered for the link does not climb back while it plays on the phone

A two-hour film lowered by one bad minute stays low to its end. [ADR 314](../adr/0314-the-picture-follows-what-the-link-carries.md)
lets the picture go back up only at the next start, because on the phone another picture means a new start of the stream, with a
short wait. The PC screen page does climb: it changes picture without one.

- The rule is there: `ScreenPictureJudge` goes up after a calm minute with a full buffer and waits longer after a wrong try.
- What is missing is a change without a wait (several pictures in one source for the player), or a moment when the wait is not
  noticed, such as a seek or a return from a pause.
- Until then, picking the quality by hand brings it back.
