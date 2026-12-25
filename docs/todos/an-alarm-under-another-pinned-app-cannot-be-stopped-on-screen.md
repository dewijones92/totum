---
title: 📌 An alarm that rings while another app is pinned cannot be stopped on the screen
kind: todo
area: side-quest
priority: medium
status: open
updated: 2026-12-25
---

# 📌 An alarm that rings while another app is pinned cannot be stopped on the screen

When Totum itself is pinned, the ring screen opens inside the pinned task ([ADR 286](../adr/0286-what-rings-opens-inside-the-app-that-is-pinned.md)).
When **another** app is pinned, that cannot be done: Android lets nobody else open a screen in its task, and shows no notification, no shade
and no icon while an app is pinned. So the alarm sounds, says its line and vibrates, and nothing on the screen stops it.

**It does not end by itself.** The tone loops, and `DailyAlarmMachine` keeps a sounding alarm ringing at every tick. The way out is to leave
the pin (hold Back and Overview, or swipe up and hold; then the phone’s PIN, if the person asked for that): the notification with Dismiss
and Snooze is then there.

**What could be done.** Each one changes how an alarm behaves, so it waits for Dewi:

- a volume key or a press of the power button snoozes, as clock apps do. A key reaches the app in front, not us, but
  the change of the volume and the screen going off can be noticed by the service;
- the alarm turns into a snooze by itself after some minutes, for everybody or only while another app is pinned;
- a small window over other apps, for a person who gave Totum that right (Exsurge asks for it). Whether Android shows it over a pinned app
  has not been tried.
