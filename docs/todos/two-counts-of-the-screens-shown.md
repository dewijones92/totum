---
title: 👀 Two places count whether a Totum screen is shown
kind: todo
status: open
priority: low
area: platform
updated: 2026-12-25
---

# 👀 Two places count whether a Totum screen is shown

Found in the review of the pull request for
[ADR 279](../adr/0279-the-phone-names-the-pi-job-list-it-holds-and-is-sent-only-what-changed.md), 25 December 2026.

`ScreensShown` (`app/src/main/java/com/dewijones92/totum/ScreensShown.kt`) is meant to be the one count of started activities, and it has a
test. `ForegroundTrail`, a private class in `phonemedia/GooglePhotosKeepAliveService.kt`, keeps a second count while a Google
Photos pick runs, only to log whether the app is in front. It has no test, and it starts at 1 because it is registered while a screen is
already shown.

**What to do.** Give the keep-alive the app's `ScreensShown` and let it collect `shown` for as long as a pick runs, with the
same log lines ("the app came to the front…", "the app went to the background…"). Then delete `ForegroundTrail`.

**One difference to decide on.** `ForegroundTrail` logs every activity that starts; `shown` changes only when the first one starts or the
last one stops. For reading a report the second is enough.
