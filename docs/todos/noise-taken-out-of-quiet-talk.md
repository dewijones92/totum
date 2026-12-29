---
title: Noise taken out of quiet talk
kind: todo
area: playback
priority: low
status: open 2026-12-29
updated: 2026-12-29
---

# Noise taken out of quiet talk

When a quiet recording comes up loud, its hiss comes up with it. A small trained network of the RNNoise kind could take the hiss out.

Left out of [ADR 335](../adr/0335-the-speech-aware-settings-go-and-even-out-stays.md) on purpose:

- **What it would bring:** quieter pauses and less hiss under quiet talk. I expect it to please the ear more than
  to make the words clearer; that is not measured.
- **What it would cost:** a new native library for every kind of phone and for the Pi, or the same network written out in Kotlin; more
  work for the processor all the time; and a new way to go wrong, because it can eat the ends of words, laughter and music.

Worth another look if Dewi says that hiss bothers them with Even out on.
