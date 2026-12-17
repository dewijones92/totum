---
title: A tap while the video controls fade out shows them, and never reaches a control
kind: adr
status: accepted
updated: 2026-12-17
---

# 249. A tap while the video controls fade out shows them, and never reaches a control

- Status: Accepted
- Date: 2026-12-17 (the number follows ADR 248 on another branch; the merger renumbers if it clashes)
- Changes: the video stage's controls overlay (`VideoStage.kt`); the seek logging of this branch's first commit
  (`SeekAsk`) is what can show it in a report
- Source: Dewi decided (relayed by the orchestrator, 2026-12-17) to fix what the seek-logging change found; phone report
  20261213T181955 is the likely case: a seek from 1 099 119 ms to 49 441 ms that the report could attribute only to
  `PhonePlayerActions.seekTo`. That report predates the seek logging, so which control asked is inferred, not shown.

## Context

The video's controls (the scrim, the transport, the seek bar, the buttons) sit in an `AnimatedVisibility` over the
picture. Tapping the picture toggles them, and they hide by themselves 3 s into playback. `AnimatedVisibility` keeps
its content composed until the exit transition ends, and `fadeOut` changes only the drawing alpha, which hit testing
ignores. So for the length of the fade (a few hundred milliseconds) the half-transparent controls still take touches,
ahead of the stage's own toggle underneath. A tap meant to bring the controls back, landing on the seek bar during that
window, seeks to wherever it touched; on a button, it presses the button. This was reasoned from the code and Compose's
behaviour, not seen on a device.

## Decision

**The overlay takes no input once `controlsVisible` is false.** `Modifier.noInputWhileHiding`
(`ui/player/FadingControlsInput.kt`) sits on the overlay's root, inside the `AnimatedVisibility` content, so it exists
only while the overlay is composed (shown, fading in or fading out; once hidden the stage's own tap handles the
picture as before).

- A gesture whose first touch lands while the controls are hiding is consumed in the `Initial` pass, so no control
  sees it. A tap (movement within the touch slop) then calls the same `toggleControls` the stage's tap calls, so the
  controls come back, which is what the tap was for. A drag does nothing.
- A gesture that starts while the controls are shown goes to them as before, **fading in included**: the opposite edge
  needs nothing, since a touch on a control that is appearing is a touch on a shown control. A drag on the seek bar
  that began while they were shown is not cut off if the auto-hide fires during it.
- Each swallowed touch is logged under `[player]`: `dewidebug video controls: a tap landed while the controls were
  fading out, so no control took it (not the seek bar, not a button); the controls are shown again, as a tap on the
  video does [moved=3px swallowedSoFar=1]`. It can happen only within the fade, so it is rare; each gesture is one line
  with a running count, never a line per frame.
- The decision is one pure function, `controlsInput(shownAtTouch, travelPx, slopPx)`, returning `Taken` or
  `Swallowed(TAP|DRAG)`.

**Why consume and toggle, rather than let the touch fall through:** Compose has no public way to make a composed
subtree invisible to hit testing. Consuming in the `Initial` pass stops the overlay's children, and the stage's own
handlers see a consumed touch too, so the gate calls the stage's toggle itself (one lambda, used by both). The repo's
`cornerHold` modifier already consumes in the `Initial` pass the same way.

**This changes behaviour**: a tap on a fading control used to operate it.

## Consequences

- During a fade-out a drag over the picture (the full-screen brightness and volume slide) is swallowed too, and logged
  as a drag; it works again once the fade ends. Accepted: the window is short, and a drag that started while the
  controls were shown or after they were gone is unaffected.
- A seek-bar line with `controlsShown=false` should now come only from a drag that began while the controls were shown.
  Another one would mean this gate let a touch through.
- Tests: `:app` `FadingControlsInputTest` (4, JVM: the decision and the log line) and the instrumented
  `ControlsFadingOutTakeNoTouchTest` (2) on the real `VideoStageWithControls` with a paused clock. A tap on the seek bar
  part way through the fade-out records no seek and the controls are still there afterwards; red by reasoning against
  the old code, where the Slider took the tap (a seek) and the fade finished (the seek bar gone). The fade-in edge still
  seeks. Not run by the builder.
