---
title: Video fullscreen follows rotation; the button locks landscape
kind: adr
status: accepted
updated: 2026-12-29
---

# 9. Video fullscreen follows rotation; the button locks landscape

- Status: Accepted
- Date: 2026-10-05

## Context

Dewi asked for a playing video to enter fullscreen when the phone rotates. Previously, only the
fullscreen button entered that mode, and it always locked landscape. Applying that same lock to
automatic entry would prevent the player observing a return to portrait.

## Decision

Track windowed, manual and rotation-triggered fullscreen as distinct modes. Automatic fullscreen
follows Android's configured orientation and leaves it unlocked; manual entry keeps the existing
landscape lock. The shell opens the same full player when a video is visible in landscape, so
rotation from the mini player reaches the same video surface. Audio and the Shorts reel retain
their existing screens. Explicit Exit/Back remains effective until another rotation or a change in video availability.

## Consequences

Portrait restores the expanded player after automatic entry. Device rotation lock is respected.
The existing fullscreen grace across video resolution/recovery still applies. Mode, entry and
exit are logged so a phone report can explain an unexpected transition.

## Amended 2026-11-27 (a windowed landscape stage leaves room for the details)

- Windowed in landscape on a 16:9 tablet the stage filled the whole viewport and its drag handle consumed every vertical
  drag, so an upward swipe sprang back and the details could not be reached (report 20261123T092003). In landscape the
  windowed stage is now capped at half the window's height (`landscapeStageCap`, picture letterboxed and centred; a
  portrait video's 460dp is capped the same way), and the handle claims **downward drags only**: an upward drag reaches
  the page's scroll. Fullscreen is unchanged. The cap is logged under `[fullscreen]`.

## Amended 2026-12-29 (a page that was asked for is not covered)

- With the phone on its side and a paused Shorts reel open, Ask, a shared album, a music playlist or a channel closed the
  reel, and the full player then opened over the page. A closing reel is not a turned phone: `OpenVideoOnLandscape` now says
  which of the two it was, and after a reel the player opens only when no page took its place (`TabNavigation.anyPageOpen`,
  the one question for every kind of page over a tab, and the shell's own pages). Turning the phone is as it was.
- Downloads and a playlist are shown by the Library itself, so no page says that they are open. The shell therefore notes that something
  asked for took the reel's place (`ReelsPlace`). It answers once, and the next reel starts without it.
