---
title: Every player control declares its fullscreen placement and shares one controls seam
kind: adr
status: accepted
updated: 2026-12-27
---

# 311. Every player control declares its fullscreen placement and shares one controls seam

- Status: Accepted (Dewi asked on 27 Dec 2026 for Skip silences and the other player controls to be reachable in fullscreen, with type safety to keep the two surfaces in sync)
- Date: 2026-12-27
- Related: [ADR 62](0062-the-quick-controls-sit-under-the-title.md) (quick strip controls), [ADR 229](0229-one-player-for-every-destination-the-device-is-a-colour-and-a-line.md) (one player for every destination), [ADR 249](0249-a-tap-while-the-video-controls-fade-out-shows-them-and-never-reaches-a-control.md) (fading video controls), [ADR 251](0251-a-long-press-on-the-fullscreen-picture-locks-the-brightness-and-volume-swipes-until-switched-off.md) and [ADR 261](0261-a-5-second-hold-switches-the-brightness-and-volume-swipes-off-and-on.md) (padlock and swipes switch)

## Context

The fullscreen video overlay only offered transport, seek bar, speed, audio track, subtitles, quality, the padlock, the swipes switch and Exit fullscreen. Every control sitting below the video on the windowed player — including **Skip silences**, volume boost, Listen/Watch, karaoke singer, sleep timer, repeat, auto-play next, fast start, save moment, play trail, kid lock, chapters, like/dislike/watch later, screen/cast and More options — disappeared as soon as the video went fullscreen.

Because windowed and fullscreen rendered separate hand-picked lists, every new player control added to the windowed page silently drifted out of fullscreen.

## Decision

1. **One sealed `PlayerControl` hierarchy (`ui/player/PlayerControls.kt`) owns every control on the player.** Each entry declares its `FullscreenPlacement` (`OverlayBar`, `ControlsSheetHeader`, `ControlsSheet(group)`, `OverlayAndSheet(group)`, or `WindowedOnly(reason)`) and its `isAvailable(PlayerControlAvailability)` rule at compile time. Adding a new control without choosing its fullscreen placement and availability is a compile error.
2. **Only `StageControl.DISMISS` is `WindowedOnly`**, because fullscreen intentionally exits back to the player via `Exit fullscreen` rather than closing the player. Every playback, sound, picture, caption, tool, chapter, cast and action control is reachable in fullscreen.
3. **One shared bundle (`PlayerSurfaceControls`) and one exhaustive renderer (`RenderPlayerControl` in `ui/player/PlayerControlTiles.kt`) drive both surfaces.** `PlayerQuickStrip`, `SecondaryControls` and `FullscreenControlsSheet` all render from the same `PlayerControl` entries and invoke the exact same state and callbacks.
4. **Fullscreen stays uncluttered via a Controls side panel over the stage (`FullscreenControlsSheet`).** A single `Controls` (`Tune`) icon button sits in the fullscreen overlay top-right bar beside speed, audio track, subtitles and quality. Tapping it opens a scrollable, grouped side panel inside the same immersive window (avoiding system-bar flicker from a separate dialog window), organised into:
   - **Sound & speed**: Speed, Skip silences, Volume boost, Audio track, Listen/Watch, Karaoke singer
   - **Picture & subtitles**: Quality, Subtitles
   - **Playback & tools**: Sleep timer, Repeat, Auto-play next, Fast start, Save moment, Play trail, Kid lock
   - **Chapters**: tappable chapter list
   - **Actions**: Like / Dislike / Watch Later, More options (with Play on screen and Cast in the panel header)
   Empty sections are hidden automatically.
   The panel is drawn beside the stage, not inside it: the stage is one clickable, and Compose folds everything inside a clickable into it, so a screen reader would read the panel's words as part of the picture (found by the first CI run).
5. **Overlay and lock interactions stay safe:**
   - While the controls panel is open, overlay auto-hide is paused, vertical drags scroll the panel rather than firing brightness/volume swipes, and 3-second hold-to-lock does not fire.
   - Pressing Back closes the panel before exiting fullscreen.
   - Engaging the screen padlock closes the panel immediately and prevents reopening while locked.

## Consequences

- Any future control added to `PlayerControl` must declare both its `FullscreenPlacement` and its rendering branch in `RenderPlayerControl`, and is guarded by `PlayerControlsParityTest`.
- Toggling Skip silences (or any other control) from fullscreen calls the exact same handler and updates the exact same state as the windowed player.
- Verified by JVM unit tests (`PlayerControlsParityTest`) and Compose instrumented tests (`FullscreenControlsParityTest`, with screenshots `fullscreen-controls-sheet`, `fullscreen-skip-silence-on` and `fullscreen-controls-sheet-large-font`); CI runs the instrumented suite on the emulator.
