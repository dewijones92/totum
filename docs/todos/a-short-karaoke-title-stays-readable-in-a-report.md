---
title: A short karaoke title stays readable in a report
kind: todo
status: done
area: karaoke/reports
priority: medium
updated: 2026-12-28
---

# A short karaoke title stays readable in a report

The shared redactor takes the titles and credits of karaoke songs out of what leaves the phone
([ADR 305](../adr/0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md)), but it passes over secrets of fewer than 6 characters:
taking such short words out everywhere would damage ordinary text. The address of the page and the ids of the songs are always long enough.

There was a second reason: the credits were secrets for Ask too, so a band vanished from the rows of its ordinary videos as well.

**Done on 28 December 2026**, right after the first part of karaoke. A row about a karaoke song is known by its id and says "🎤 a karaoke song", for
Ask and for state dumps, and so do the lines of the log. Free text (events, notes) still loses the names; a short one only alone in quotes or as
`title=`, so an ordinary text with the same word stays whole. Two things stay as they are: a short title that a line of the log writes without
quotes and without an id, and in a state dump a long credit is taken out of ordinary rows too.
