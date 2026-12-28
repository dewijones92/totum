---
title: A short karaoke title stays readable in a report
kind: todo
status: open
area: karaoke/reports
priority: medium
updated: 2026-12-26
---

# A short karaoke title stays readable in a report

The shared redactor takes the titles and credits of karaoke songs out of what leaves the phone
([ADR 305](../adr/0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md)), but it passes over secrets of fewer than 6 characters:
taking such short words out everywhere would damage ordinary text. The address of the page and the ids of the songs are always long enough.

To do, right after the first part of karaoke: one rule in one place that leaves whole karaoke entries out by their id, for what Ask is given of
the app, for reports and for state dumps alike.
