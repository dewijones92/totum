---
title: 🎥 The recorder's window is now and then lost as it opens
kind: todo
area: recorder
priority: high
status: open 2026-12-29 (a cure is written, not yet proven)
updated: 2026-12-29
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

**Not known:** why Android loses the window, and whether a real phone does.

**To do:** draw the options in the activity's own window, so that there is no second one to lose, and count old against new over some
thousand tries. `SendReportActivity` and `RestartClockActivity` are see-through and show a dialog the same way.

`APartOpensLikeItsOwnAppTest.aLinkToAPartWithItsOwnScreenGoesBackToWhereTheLinkWas` can be red because of this. Those two log lines, one
after the other, tell it from anything else.
