---
title: Other apps can work with Totum
kind: feature
status: built
area: app
updated: 2026-12-29
---

# 🔌 Other apps can work with Totum

Decision: [ADR 338](../adr/0338-other-apps-can-work-with-totum.md). What can be asked, with examples to copy:
[Totum for other apps](../for-other-apps.md).

## What it does

- **Settings → 🔌 For other apps**: three switches (start timers: on at first; steer Totum: off; tell others about timers: off), which app
  asked for what lately, with the reason under a call that was refused, and the list of everything that can be asked.
- An assistant or an automation app starts a timer; it says "🔌 Asked for by …" in the notification and on the clock's page.
- Links open a page or fill it in. They never start anything.
- A request that is refused says why on the screen, unless it came by a wrong way or too often. Those are only logged.

## Where it lives

| What | Where |
|---|---|
| The table | `app/…/doors/AppDoor.kt` |
| Where Android delivers | `OtherAppsActivity` and its aliases in the manifest |
| Whether a knock is answered | `DoorKeeper` |
| What was sent, read and checked | `Letter`, `AppDoor.read`, `Knock` |
| What is done | `DoorActs`, `DoorSteering` |
| The switches, and what others are told | `DoorSwitches`, `AndroidDoorPorts` |
| The page | `ui/settings/ForOtherAppsScreen.kt` |

Logged under `doors`. A report has `doors.switches`, `doors.lately` and `doors.dropped`. The switches stay on this phone: they are in no
backup.

## Tests

`TheManifestHasTheseDoorsTest` (the table, the manifest and the page for others agree), `DoorKeeperTest`, `ReadLetterTest`,
`DoorSwitchesTest`, `TimerNewsTest`, and on a device `WhatAKnockDoesTest`, `WhatOtherAppsMayDoIsShownTest` and `OnlyTotumsOwnIconsStartSomethingTest`.

Not checked: a real assistant, a real automation app, and what "play from search" finds on live YouTube.
