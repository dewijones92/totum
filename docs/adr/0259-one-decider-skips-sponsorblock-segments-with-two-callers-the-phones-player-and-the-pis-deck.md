---
title: One decider skips SponsorBlock segments, with two callers, the phone's player and the Pi's deck
in_short: What decides which SponsorBlock segments are skipped, on the phone and on a TV
kind: adr
status: accepted
updated: 2026-12-24
---

# 259. One decider skips SponsorBlock segments, with two callers: the phone's player and the Pi's deck

- Status: Accepted
- Date: 2026-12-24
- Related: [ADR 16](0016-downloads-keep-sponsor-segments.md) (segments are skipped live, never cut),
  [ADR 57](0057-rewind-on-resume-and-per-show-intro-outro.md) (a show's own intro and outro),
  [ADR 156](0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md) (one casting brain),
  [ADR 247](0247-a-seek-sent-before-a-receiver-can-take-it-is-held-until-it-can-and-a-refused-seek-is-not-kept-as-the-place.md)
  (held and refused seeks)
- Source: Dewi's report that SponsorBlock never works on the TV or the soundbar. The shape is Claude's call.

## Context

CLAUDE.md said segments are skipped "only in `Media3PlaybackController`'s position ticker". That was true when the phone played
everything. A target plays from the Pi, with no phone in the path, so nothing skipped there. The Pi did have a segment source, but
it was built with no categories, so it always answered "none".

## Decision

- **`SegmentSkipDecider` stays the one decider** (`:core:domain`), and it has two callers: the phone's position ticker and the
  deck's `DeckSkips`. A third way to play adds a caller, never a second rule.
- **The deck looks segments up when an item starts**, by the video id in its address. Files held at home are never resolved, so
  waiting for the resolver would miss them.
- **It only watches when there is something to skip.** An item with no segments costs one look-up and no polling. With segments,
  the deck reads the place every 5 s, coming down to 0.5 s as the next one nears. The deck's own 5 s watch is unchanged.
- **After a seek the old place is not believed** for up to 15 s, unless the receiver reaches the new one first. A Chromecast says
  the old position for a second or more, which would otherwise seek again and again. The same segment end is also asked for only
  once until the place leaves the segment.
- **Seeking back into a segment skips it again**, as on the phone. An item that is loading, paused or live is left alone.
- **The longer of the listed and the reported length is used**, because a speaker that cuts silences reports the shorter, cut one.
  Places are the item's own time on both kinds of target.
- **The phone's categories travel as `TargetQueueRequest.skipCategories`**, optional. Absent means the phone did not say, and the
  Pi uses the app's defaults; an empty list means every category is off. The Pi keeps the last answer with the queue.
- **The Pi's segments and its last skip come back as `TargetState.skips`**, optional. The phone draws them on the seek bar and in
  the item's facts exactly as it does its own, because they arrive in the same `PlaybackState.skipSegments`.

| | New Pi | Old Pi |
|---|---|---|
| **New phone** | skips the phone's categories, marks on the bar | ignores the field: no skips, no marks |
| **Old phone** | skips the default categories, no marks | as before |

## Consequences

- **The Pi must be updated** before anything skips on a target.
- A category changed in Settings reaches the Pi with the next queue sent to it, not at once.
- A show's own intro and outro (ADR 57) are still skipped only on the phone.
- A look-up that fails is not tried again until the item starts again. The log says so.
- Both sides log each segment's start, end and category, once per item: `sponsorblock` on the Pi, `targets` on the phone.
  `FirstUses.SEGMENT_SKIPPED_ON_A_DEVICE` records the first skip on a target.
- Tests: `TargetDeckSkipsTest`, `TargetStateWireTest`, `TargetsRepositoryTest`, `TargetPlaybackStateTest`, `SkipSegmentTest`,
  `StoredSkipSegmentsTest`. **Not verified** on the real TV or soundbar.
