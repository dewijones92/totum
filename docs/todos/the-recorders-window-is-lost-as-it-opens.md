---
title: 🎥 The recorder's window is now and then lost as it opens
kind: todo
area: recorder
priority: high
status: done 2026-12-30 (ADR 135 amended; not seen on a real phone)
updated: 2026-12-30
---

# 🎥 The recorder's window is now and then lost as it opens

`RecorderActivity` is see-through and shows its options in a dialog, which is a window of its own. Now and then Android loses that window
while the activity opens. Nothing is on the screen then, and no touch and no Back gets through until the person goes Home. Opened again after that it came
up once and once not. It is older than
the parts of Totum (ADR 342), whose tests found it.

**What the phone's log says** (Android 15, emulator): `Focus entering … RecorderActivity`, 13 to 66 ms later
`Focus leaving … RecorderActivity, reason=NO_WINDOW`, and the focus does not come back. The input system no longer knows the dialog's window,
while the window manager still calls it shown and drawn. The activity's own window is there all the time.

**How often**

| Run | Opened | Lost |
|---|---|---|
| [52625495285](https://github.com/dewijones92/totum/actions/runs/52625495285), a new process each round | 40 | 2 |
| [52631922188](https://github.com/dewijones92/totum/actions/runs/52631922188), many in one process | 640 | 2 |

**What it is not.** Not a Back pressed too early, and not the way in: it was lost from a link with Totum's page moved to the back, and from
one without. From the icon it was not lost in 160 tries, which is too few to say that it cannot be.

**The cure** (ADR 135, amendment of 30 December): the options are drawn in the activity's own window, so there is no second one to lose.
Reports and the clock's restart, which were made the same way, too. Counted side by side in one
[run](https://github.com/dewijones92/totum/actions/runs/52641939945), 872 openings each way, half of them beside busy processors: the second window was lost
6 times, the own window never. Straight after the HOME key it was 2 of 233 and 0 of 300.

**Still not known:** why Android loses the window, and whether a real phone does. Totum now logs it itself (`dialog-page`), so a report from a
phone shows it: `RecorderActivity has the focus: true` is missing after `options opened from`, or a `false` follows at once and no `true`
comes after it. Android's own two lines (`Focus entering`, then `reason=NO_WINDOW`) are in no report, because an app reads only its own log;
they are in `adb logcat -b all`.
