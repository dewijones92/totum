---
title: 🌅 The morning digest marks titles as told that Haiku never saw
kind: todo
status: done 2026-12-25
priority: medium
area: ai
updated: 2026-12-25
---

# 🌅 The morning digest marks titles as told that Haiku never saw

**Done 2026-12-25.** The Pi passes on every title it gets, with a count made in code. The dry runs are in
[ADR 143](../adr/0143-for-you-and-the-morning-digest-are-one-morning-job.md). Not seen in a real morning yet.

Found by reading on 24 December 2026; no report about it.

**What happens.** The phone sends up to 40 titles of a group (`MAX_TITLES` in `core/data/morning/MorningRun.kt`, as
[ADR 143](../adr/0143-for-you-and-the-morning-digest-are-one-morning-job.md) says). The Pi puts only the first 8 in the prompt
(`MAX_TITLES` in `cli/.../serve/tasks/MorningPrompts.kt`). The phone then marks all 40 as told. In a group with more than 8 new
videos, the rest are never mentioned and nothing says so.

**Why it was not fixed with the rest of [ADR 280](../adr/0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md).**
The clear fix is to let the Pi pass on all 40, which changes what an AI is asked. That needs dry runs with the real model first.
Sending only 8 from the phone would keep the rest for the next morning, but a busy group would fall further behind every day.

**The dry runs it needs** (Haiku, every answer read, runs recorded in ADR 143): one group with 9, 20 and 40 titles; four groups with one
of them at 40; titles hidden by the spoiler shield among them; long titles; titles in another script. Check that there are still
two short lines, that each names something given, and that a small group is not drowned by a big one.
