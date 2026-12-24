---
title: The mini player shows every mode that is on
kind: todo
status: built; tests written in part
batch: A (2026-11)
priority: high
updated: 2026-12-24
---

# The mini player shows every mode that is on

> **Status correction (2026-12-12).** This said "tests written" and the index said "tests to follow". `ActiveModesTest` and
> `ActiveModesRowTest` exist, but the "Tests written 2026-11-14" section below still lists `activeModesFor`, the quiet-hours chip
> tap, the `PlaybackContext` bundle round trip and the notification on a device as owed. It is "in part".

Dewi 2026-11-06 (after the repeat-one album bug): one small row on the mini player lists what is quietly on —
🔂 repeat one, 🔀 shuffle, 🧭 Explore, ⏩ speed, 👶 kid lock, 🔕 quiet hours — and the notification shows 🔂 when
repeat one is on. `MiniPlayerBar.kt:50` already shows Explore and Listen; show the effective repeat
(`AppContainer.repeatNow`), not only the stored one.

## Built (2026-11-06)

See [active-modes](../features/active-modes.md) and [ADR 125](../adr/0125-active-modes-are-one-flow.md). Skip silences were left out (a deliberate choice, visible in the quick strip, off by default), and the sleep timer was added.

## Tests written 2026-11-14

`ActiveModesTest` (`activeModesOf` per input, the fixed order, Explore hidden under the kid lock, the speed tolerance, the diagnostic names), instrumented `ActiveModesRowTest` (no row when nothing is on or there is no source, a chip per mode, the row following the flow, a tap opening the player). Owed: `activeModesFor` against fakes (it takes the whole `AppContainer`), the quiet-hours chip tap, the `PlaybackContext` bundle round trip (needs a `Bundle`), and the notification flipping within a second on a device.

## Test status check (2026-12-24)

Left without a test on purpose: `activeModesFor` only joins flows into `activeModesOf` (tested), and faking the whole `AppContainer` for it would test the fake.
