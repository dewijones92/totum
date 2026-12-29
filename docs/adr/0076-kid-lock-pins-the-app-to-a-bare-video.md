---
title: Kid lock pins the app to a bare full-screen video
kind: adr
status: accepted
updated: 2026-12-26
---

# 76. Kid lock pins the app to a bare full-screen video

- Status: Accepted
- Date: 2026-10-22

## Context

Dewi, 2026-10-22: hand the phone to a child with one video playing and nothing else reachable, and a home-screen icon
that opens straight into it locked (Pimmy Pug). His choice: Android's screen pinning (unpinned with the phone's PIN),
plus Totum's own controls hidden, full screen.

## Decision

- One state, `KidLock` (`container.kidLock`). Locking closes the full player and covers everything with
  `KidLockedStage`: the video alone on black, every touch consumed, back ignored and logged. It reuses the player's
  `FullscreenEffect` for landscape and hidden bars; a second owner of the window's orientation fought it (the full
  player's effect reset it to portrait when it closed).
- `KidLockWindow` (the activity) keeps the screen on and asks Android to pin the app 1.5 s after locking, once the
  screen has turned: Android's own "App is pinned" confirmation closes on rotation. It checks the pin every second;
  when a pin that was on goes away (Android's unpin gesture, which asks for the phone's PIN when "Ask for PIN before
  unpinning" is on), the lock lifts by itself.
- With app pinning off (Android's default) or declined, Totum alone stays locked; after 30 s a message says so and how to
  leave: holding the top-left corner for 3 s unlocks. (Until 25 Dec 2026 it also said how to turn pinning on. Android 12
  and later cut such a message to two lines, so its last sentence, the way out, could be lost; now it comes first. The advice about pinning is
  now on the grown-up's page of the kids' corner only, ADR 285.) That corner does nothing while Android's pin is on.
- While locked the shell's "open the player" does nothing, so rotation, the mini player and shortcut requests cannot
  reopen it underneath.
- Entry points: a 👶 Kid lock tile in the player, and "👶 Add to home screen, locked for a child" on any pin that can
  show a picture (not albums, artists, radios or artist songs); that shortcut plays its pin and locks
  (`totum://pin/<key>?lock=1`, since [ADR 338](0338-other-apps-can-work-with-totum.md) only from Totum's own icon). What plays next is the queue's ordinary next item.

## Kid mode (2026-11-01)

Dewi: *"when it's pinned, I don't want it to skip silences, and I don't want to play it more than 1x speed … I want
it to loop … I want the mode to be obvious … not permanently overlaid … no play controls … brightness slider, but the
volume … by the keys on the side."* He chose: loop what the icon started; a tap shows the badge and brightness.

- While locked (`KidMode`, `KidRules`): speed is held at 1× and silence skipping off, whatever a show's own settings
  say, and both come back on unlock (applied with `setSpeedForNow` and `setSkipSilenceForNow`, which never write the
  saved speed or skip-silence choice, so a process death while locked cannot turn 1x into the person's chosen talk
  speed; amended 2026-11-06); auto-play is on and Explore off; the repeat is the playing item's queue group
  when it has one (a playlist, channel or album the icon started) and the item itself otherwise, so nothing else from
  the queue plays.
- A tap shows "👶 Kid mode" and a brightness slider (the window's brightness, cleared on unlock) for 3 s; nothing
  else is drawn over the video; volume is the side keys only. An ongoing "👶 Kid mode is on" notification.
- Checked on totum-api35: lock by broadcast, pinned, speed and skip held, the tap badge and slider over the video.

## Amended 2026-11-07

The kid *rules* above (1x, no silence skipping, auto-play, the loop, no Explore) also apply while Kid TV is on, with the
phone unlocked: they read `KidLock.modeOn`, while the stage, the pin and the shell's back handling read `locked`
([ADR 148](0148-kid-tv-is-kid-mode-on-the-tv-and-a-pinned-playlist.md)).

## Consequences

- Verified on totum-api35: tile and broadcast lock, landscape, back ignored, the corner unlock with pinning off, and
  with pinning on Android's confirmation, PINNED, then an unpin lifting the lock and returning to portrait.
  `KidLockScreenTest` (tile → stage, player closed), `KidLockTest`. A debug broadcast `DEBUG_KID_LOCK` drives it.
- Not tested on Dewi's phone: whether his launcher accepts the locked shortcut, and whether pinning asks for his PIN
  (a system setting).

## Amended 2026-12-25

An alarm that rang under the lock could be heard and not stopped, because Android refuses every other task while the app is pinned. Its ring screen
and Exsurge's takeover now open inside the pinned task ([ADR 286](0286-what-rings-opens-inside-the-app-that-is-pinned.md)). `KidLockWindow` asks for the pin once
for each time it is locked, not each time the screen comes back to the front.

## Amended 2026-12-25, the games

The lock is over a video or over the kids' games (`LockedOver`, [ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md)). The pin, the way out and Back are
the same. The rules for what plays now follow `KidLock.playsForKids` (a locked video, or Kid TV), not `modeOn`.

## Amended 2026-12-26

Over a video, the unmarked corner that left the lock when Android had not pinned the app is gone. A touch shows an open padlock,
and a 3-second hold on it leaves ([ADR 298](0298-an-icon-unlocks-and-nothing-lies-over-a-locked-picture-at-rest.md)). Pinned there is no icon. The badge and the brightness slider stay for 4
seconds after the last touch, not 3.
