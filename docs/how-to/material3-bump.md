---
title: Before a Material3 bump, what changed last time and what of ours to read against it
kind: reference
updated: 2026-12-25
---

# Before a Material3 bump

Material3 comes with the Compose BOM (`androidxComposeBom` in `gradle/libs.versions.toml`). Written after the move from 1.4.0
to 1.5.0 (BOM 2026.12.00), by reading both source jars. Changed defaults compile without a word, so compare the sources
(`material3-android-<version>-sources.jar` on Google's Maven) for the parts below, and look at the pictures the tests take.

| Ours | 1.4.0 to 1.5.0 | What we did |
|---|---|---|
| `TimePickDialog`, `QuickAlarmScreen` (`TimeInput`) | ⚠️ a typed 25 stays in the field, in red, while `hour` keeps the last valid value; an emptied field counts as 0 | `PickedTime` takes only a time the screen shows |
| `TimeInput` | after two hour digits it moves to the minutes, in 24 h too | nothing |
| the one `Scaffold`, in `AppShell` | ⚠️ a bar that is there but empty takes the inset away with it, top and bottom | `ShellBanners` is never lower than the status bar; the bottom bar is never empty |
| every `ModalBottomSheet` | a sheet with no state of its own has a half-way stop; the keyboard is left to the default insets; no opening animation after a rotation | every sheet passes `skipPartiallyExpanded = true` |
| every `AlertDialog` | buttons that wrap have no gap between their 48 dp touch areas; TalkBack reads confirm before cancel | nothing |
| the six `Slider`s | the thumb narrows on a press too; up and down no longer move it; PageUp and PageDown are swapped | nothing |
| the snackbar's ✕ | a tooltip on a long press | nothing |

**Read, with no visible change expected:** colours, type and shapes, tabs, buttons, icon buttons, FAB, list items, cards,
badges, dividers, switch, radio, checkbox, segmented buttons, progress, pull to refresh, chips, menus, date picker, text fields
(their layout was rewritten with the same paddings, so look there first if a field looks wrong).

**Not used by us:** Material3's search bar, top app bar, navigation bar, tooltip and swipe to dismiss.
