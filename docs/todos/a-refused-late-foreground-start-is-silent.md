---
title: 🔕 A foreground start that Android refuses late is not logged
kind: todo
area: playback
priority: low
status: done 2026-12-25 (ADR 14)
updated: 2026-12-25
---

# 🔕 A foreground start that Android refuses late is not logged

> **Done 2026-12-25, [ADR 14](../adr/0014-playback-service-stays-foreground-after-a-pause.md).** Logged and counted by `ForegroundRefusals`; the dead catch and its test are gone.
> Media3 calls the listener for every refused start, not only a late one, so an ordinary refusal can now have two lines. Not seen on a phone.

When a notification's picture arrives late, Media3 posts the notification again, and that can need a foreground start. Android may
refuse it from the background. Until Media3 1.11.1 the refusal reached us: `RefusalTolerantNotificationProvider` caught it and logged a
warning. Since 1.11.1 Media3 catches it first (`MediaNotificationManager.onNotificationUpdated`) and tells only a
`MediaSessionService.Listener`. `PlaybackService` sets none, so:

- the catch in `RefusalTolerantNotificationProvider` never runs;
- a phone report does not show the refusal.

A refusal on the ordinary path is logged ([ADR 14](../adr/0014-playback-service-stays-foreground-after-a-pause.md), amended 2026-12-25).

**To do:** call `setListener` in `PlaybackService.onCreate`, log the refusal there with a count, and take the dead catch out with its
test, `ARefusedForegroundStartDoesNotCrashTest`.
