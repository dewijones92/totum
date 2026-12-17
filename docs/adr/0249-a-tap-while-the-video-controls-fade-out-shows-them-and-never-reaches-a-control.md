---
title: A tap while the video controls fade out shows them, and never reaches a control
kind: adr
status: accepted
updated: 2026-12-17
---

# 249. A tap while the video controls fade out shows them, and never reaches a control

- Status: Accepted
- Date: 2026-12-17
- Related: ADR 245 (the other "it went back to the start" cause found the same day, a resume rewind landing at 0;
  written on its own branch); [ADR 164](0164-casting-fixes-from-the-diagnostics-of-7-to-11-november.md)
  (`SeekSteps`, the skip buttons, which this change and the seek logging leave alone)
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

- A gesture whose first touch goes down while the controls are hiding is consumed in the `Initial` pass, so no control
  sees it, and **the down itself shows the controls** (`controlsVisible = true`, a show, never a toggle), which is what
  the touch was for; the rest of that gesture, its moves and its up, is swallowed too. Acting on the down, not the up,
  matters for a slow press: a first version waited for the up to decide tap or drag, but the overlay leaves composition
  when its fade ends, so a press held past the fade never saw its up and the controls never came back. Showing on the
  down keeps the overlay composed (the fade-out turns back into a fade-in), so the gate is still there to swallow the
  up. A drag that starts in the window therefore shows the controls too.
- A gesture that starts while the controls are shown goes to them as before, **fading in included**: the opposite edge
  needs nothing, since a touch on a control that is appearing is a touch on a shown control. A drag on the seek bar
  that began while they were shown is not cut off if the auto-hide fires during it.
- Each swallowed touch is logged under `[player]` when it goes down: `dewidebug video controls: a touch went down while
  the controls were fading out, so they are shown again at once and the rest of that touch is swallowed (not the seek
  bar, not a button, not a drag over the picture) [swallowedSoFar=1]`. It can happen only within the fade, so it is
  rare; each gesture is one line with a running count, never a line per frame.
- The decision is one pure function, `controlsInput(shownAtDown)`, returning `Taken` or `ShowAndSwallow`.

**Why consume and show, rather than let the touch fall through:** Compose has no public way to make a composed
subtree invisible to hit testing. Consuming in the `Initial` pass stops the overlay's children, and the stage's own
handlers see a consumed touch too, so the gate shows the controls itself. It sets them shown rather than calling the
stage's toggle, so it can never hide them. The repo's `cornerHold` modifier already consumes in the `Initial` pass the
same way.

**This changes behaviour**: a tap on a fading control used to operate it.

## Consequences

- During a fade-out a drag over the picture is swallowed too (and shows the controls): full screen, the brightness and
  volume slide; windowed, the swipe down to minimise the player (`rememberStageDragDismiss`, whose handle wraps the
  stage in `FullPlayer.kt`, sees the consumed down and does not start). Both work again once the controls are shown or
  gone. Accepted: the window is short, and a drag that started while the controls were shown or after they were gone is
  unaffected.
- The seek logging of this branch covers every seek to a place the player screen asks for (`SeekAsk`), **not the skip
  buttons**: ⏪ 10 s and ⏩ 30 s go to `PhonePlayerActions.seekBackward`/`seekForward` (Media3's own relative
  `seekBack`/`seekForward`) and, on a target, to `TargetPlayerActions.seekBy`. Routing them through `SeekAsk`, which
  carries an absolute place, would turn the phone's relative seek into an absolute one, a change of behaviour nobody
  asked for, so they stay outside it and the docs say so.
- A seek-bar line with `controlsShown=false` should now come only from a drag that began while the controls were shown.
  Another one would mean this gate let a touch through.
- Tests: `:app` `FadingControlsInputTest` (3, JVM: the decision and the log line) and the instrumented
  `ControlsFadingOutTakeNoTouchTest` (3) on the real `VideoStageWithControls` with a paused clock. A tap on the seek bar
  part way through the fade-out records no seek and the controls are still there afterwards; red by reasoning against
  the code before this ADR, where the Slider took the tap (a seek) and the fade finished (the seek bar gone). A slow
  press on the seek bar that goes down part way through the fade-out and lifts 2 s later finds the controls shown while
  it is still held, and records no seek; red by reasoning against the first version of this gate, which decided on the
  up, so the overlay had left composition by then. The fade-in edge still seeks. Not run by the builder.
- The trigger is **inferred**: report 20261213T181955 predates the seek logging, so it cannot say which control asked
  for its seek to 49 441 ms; a tap on the fading seek bar is the likely case, not a proven one. The first report from a
  build with this change that shows a `[player]` swallowed-touch line, or a `[seek]` line naming its source, settles it.
