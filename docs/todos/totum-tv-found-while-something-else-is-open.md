---
title: Totum TV is found, and opens, while something else is on the TV
kind: todo
area: cast
priority: medium
status: open — not decided; for the second pull request of Totum TV (ADR 297)
updated: 2026-12-26
---

# Totum TV is found, and opens, while something else is on the TV

Today Totum TV has to be opened on the TV. Home stops it. Two separate things are missing, and each has a price. The Android facts
below are from its documentation as remembered on 2026-12-26: check each on a TV emulator before building.

## 1. Being found: a foreground service

A service that announces the TV and keeps its port open while another app is on the screen.

- **It costs** a notification that stays, a permission for the kind of service, and memory all the time on a TV that may have
  1 to 2 GB. It also leaves a port open day and night, where today it is open only while Totum TV is on the screen.
- **After the TV is switched on** it needs a start at boot. Android 15 no longer lets a media playback service start there, so the
  kind would have to be `connectedDevice`.
- **Makers stop such services** on some TVs, so the phone must still say plainly when the TV is not there.

## 2. Opening over another app

- **Android 7 to 9:** an app may open its own screen from the background. Nothing more is needed.
- **Android 10 and newer:** it needs "Display over other apps", asked for once. Some TVs have no page for that in their settings, and
  then only a computer with `adb` can give it. The same permission lets an app draw over everything, which is a lot to ask.
- **Without it:** a notification that somebody has to open. Many TVs show notifications badly or not at all.

## 3. The cheap half: the phone remembers

The phone knows the TVs it is paired with. It could list one that is closed, last in the list, with "Open Totum TV on it first". That
costs nothing on the TV, and tells somebody why the TV is not there. It needs the TV's name kept beside the secret.

## Suggested order

0. The phone lists the paired TVs that are closed (3).

1. Learn the Android version of the TV. Up to Android 9 the service alone does everything.
2. Build the service, off until it is switched on in Totum TV ("Let phones find this TV all the time").
3. Ask for the permission only on Android 10 and newer, and only after a phone has called in vain.
