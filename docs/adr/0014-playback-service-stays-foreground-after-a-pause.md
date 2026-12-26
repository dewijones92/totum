---
title: The playback service stays in the foreground for two hours after playback stops
kind: adr
status: accepted
updated: 2026-12-25
---

# 14. The playback service stays in the foreground for two hours after playback stops

- Status: Accepted
- Date: 2026-10-07; amended 2026-12-25 (Media3 1.11.1 had stopped asking us)

## Context

Two reports from Dewi's Pixel 7 on 0.1.573: "audio jury suddenly stopped?" and "[gilda groves] weirdly
stopped??". Both times a downloaded file was playing in Listen mode, and the audio output went unfed for
17 s and 10 s ("the output ran dry … since it was last fed") until he pressed play again. Android's log
shows a frozen process: "Spurious audio timestamp (system clock mismatch)", and
`onTrimMemory(TRIM_MEMORY_BACKGROUND)` delivered while playing (Android refuses that level for a
foreground process: "Unable to set a background trim level on a foreground process").

The chain: Media3 leaves the foreground 10 minutes after playback stops (`DEFAULT_FOREGROUND_SERVICE_
TIMEOUT_MS`). Dewi paused for 30 minutes, resumed, and at the next item change Media3 had to start the
foreground service again from the background, which Android refused (`ForegroundServiceStartNotAllowed
Exception … mAllowStartForeground false`). With no foreground service the process was cached and frozen.
It had been hidden since early October by Exsurge's banner service, a second foreground service that kept
the process alive; Dewi turned Exsurge off at 07:38 that morning.

## Decision

The playback service stays in the foreground for **two hours** after playback stops, so a resume or an
item change after a long pause never has to start a foreground service from the background.

`setForegroundServiceTimeoutMs` cannot do it: Media3 1.10.1 clamps it to 600 000 ms (measured on the
emulator: a 2-hour setting still dropped the foreground at exactly 10 minutes). Instead the service
overrides `onUpdateNotificationAsync` (until 25 December `onUpdateNotification`, see the amendment), which Media3's own
timeout goes through, and keeps
`startInForegroundRequired` true while `ForegroundHold` says so (an item is loaded, the player is not
stopped, and it played within two hours); a `triggerNotificationUpdate()` scheduled for the end of the
two hours lets it go. Every memory trim is logged from the service with whether it
wants to play and whether it is in the foreground; a background-level trim while it wants to play is a
warning and counts `playback.trimWhilePlaying`. Every play/pause logs the foreground state.

### Amendment, 25 December 2026: the hold did nothing from Media3 1.11.1 on

Up to 1.10.1 the default `onUpdateNotification(session, startInForegroundRequired)` posted the notification itself, with the value
we passed to `super`. In 1.11.1 it only notes that it was called (`defaultMethodCalled = true`, never reset), and its caller,
`onUpdateNotificationAsync`, posts afterwards with **Media3's own** value. So from our move to 1.11.1 (24 December, `v0.1.1597`):

- the two hours were gone: the service left the foreground 10 minutes after a pause, while the log still said it was kept;
- a card we had declined was posted all the same ([ADR 188](0188-the-selected-device-is-a-second-media-session-for-the-lock-screen-and-notification.md)).

Every update Media3 asks for (a player event, `triggerNotificationUpdate`, its own 10-minute limit, either session) goes through
`onUpdateNotificationAsync`, on the main thread, so that is the one method overridden now; Media3 says an app must not override both.
Its future completes when the notification is up. A declined card returns a finished one: Media3 waits for the answer only on
Android 12 and 12L, below our minSdk.

"Keeping the service in the foreground" is now logged only when Android shows the service there; when it was asked for and is not so,
the log says that as a warning and counts `playback.notInForeground`.

**Before a Media3 bump** (`media3` in `gradle/libs.versions.toml`): `APausedServiceStaysInTheForegroundTest` and
`RemoteTargetSessionTest.aPlayingPhoneItemKeepsItsCardAndTheIdleDeviceStepsAside` must pass. They ask the real service whether Media3
still obeys us, which the unit tests of our own rule cannot see. What else of ours to run and read against the new version is one
page: [before a Media3 bump](../how-to/media3-bump.md).

## Consequences

- The media notification stays (non-dismissable) for up to two hours after a pause, instead of 10 minutes.
- A report can now say whether the service was in the foreground when playback stopped.
- Not covered: artwork that arrives late is posted by Media3 without asking us (`MediaNotificationManager.onNotificationUpdated`, the
  same in 1.10.1), with its own foreground value. The picture of the item that was playing is kept, so this needs a change of item more
  than 10 minutes into a pause.
- When Android refuses that start, Media3 1.11.1 catches the refusal itself and tells only a `MediaSessionService.Listener`. Ours
  (`ForegroundRefusals`, set in `PlaybackService.onCreate`) logs `Android refused to start the playback service in the foreground`
  with how often, whether it wants to play and whether it is in the foreground, and counts `playback.foregroundStartRefused`. Media3
  calls it for every refused start, not only a late one. Our own catch around the late update never ran any more and is gone.
- Not covered: a resume more than two hours after a pause, from the background, through a path Android
  does not exempt. The logging above is what will show whether that happens.
