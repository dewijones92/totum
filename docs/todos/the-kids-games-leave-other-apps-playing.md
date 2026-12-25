---
title: 🔈 Another app goes on playing under the kids' games
kind: todo
area: kids
priority: low
status: open
updated: 2026-12-25
---

# 🔈 Another app goes on playing under the kids' games

Starting the kids' corner ([ADR 285](../adr/0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md)) pauses what Totum plays on
this phone. Music from another app goes on, and the words are said over it. The grown-up's page says so: "Pause other apps yourself first."

**What could be done.** Ask Android for the sound (audio focus) when the games start and give it back when they close. Other apps then pause by themselves.

**What to look at first.** It is new sound behaviour beside the alarms, so it needs a test of its own: an alarm over the games is as loud as before, and the
games ask for nothing while it rings. What Totum plays on a speaker or a TV must go on.
