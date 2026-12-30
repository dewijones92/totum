---
title: The time of day follows the phone everywhere
kind: todo
status: open
priority: low
area: ui
updated: 2026-12-30
---

# The time of day follows the phone everywhere

**Decided on 30 December 2026 (the choice is Claude's):** the phone's own 12 or 24-hour setting wins everywhere, except where 24 hours is on
purpose (alarms, Bedtime and Exsurge, and times in logs).

| Place | Today |
|---|---|
| `ClockTime.kt`, the shared one | what the language is used to |
| `PoliteBanner.kt`, `DriveBackupRow.kt`, `AskScreen.kt`, `PhoneUseSection.kt` | always 24 hours |
| `ClockWords.kt`, `TargetWords.kt` | the phone's setting |

**What it needs:** `ClockTime` asks `DateFormat.is24HourFormat`, and the others use it. On 30 December 2026 an open branch was
changing `PoliteBanner.kt`.
