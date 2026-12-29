---
title: The labels of items long gone stay in the database
kind: todo
status: open
area: labels
priority: low
updated: 2026-12-29
---

# The labels of items long gone stay in the database

`item_labels` ([ADR 343](../adr/0343-a-label-says-who-talks-and-what-is-a-clip-and-who-says-so.md)) keeps a row for each item that a rule or a hand
said something about. Nothing removes the row when the item leaves the feed, the queue and the history. A row is a few words long and only
items with an answer get one, so it grows slowly. All of them are read into memory at the start, though.

**To do:** remove what the show or its own words said about an item that no list, queue, history or download holds any more. What a hand set stays,
and so does "always for this channel or show".
