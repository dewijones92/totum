---
title: The Pi does not skip the intro or outro that is set for a show
kind: todo
status: open
area: pi
priority: medium
updated: 2026-12-29
---

# The Pi does not skip the intro or outro that is set for a show

The start and end that are set for one show are skipped by the phone, also on a TV that the phone sends to. When the Pi plays, only the segments of
SponsorBlock are skipped (`DeckSkips`). Read in the code on 29 December 2026: nothing in the Pi's part knows them.

**To do:** send them with the queue, as the kinds of segments are, and give them to the one decider (`SegmentSkipDecider`,
[ADR 259](../adr/0259-one-decider-skips-sponsorblock-segments-with-two-callers-the-phones-player-and-the-pis-deck.md)) together with the segments. An older Pi must take a queue that has them.
