---
title: 📋 Other devices' queues match the phone's
kind: todo
area: queue/casting
priority: medium
status: built 2026-12-24 (ADR 260; the Pi must be deployed; not seen on a real device)
updated: 2026-12-24
---

# 📋 Other devices' queues match the phone's

Dewi's request (3 Dec 2026, and again on 24 Dec): the queue of a TV, a speaker, a browser or a Jellyfin app does what the phone's
own queue does, in the same way, so the Queue tab is one habit whichever device is selected.

**Built 24 Dec 2026** by [ADR 260](../adr/0260-one-queue-page-and-one-set-of-edits-for-the-phone-and-every-device.md): the device's separate page is
gone and the phone's page shows both. Every gap this item listed is closed: drag, move to top or bottom, Play instead, shuffle,
clear all, sort, filter, select several, undo on remove, and the full group header. The differences kept on purpose are in
[ADR 108](../adr/0108-consistent-everywhere-and-its-recorded-exceptions.md).

The questions this item asked, answered: the phone works out a sort and sends the order, and every other change is one edit the Pi
applies itself; every kind of device gets every edit.

**Still owed:** deploy the Pi, then try it on a real TV and speaker.
