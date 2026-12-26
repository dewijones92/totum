---
title: Starting an album or group switches Repeat one off
kind: todo
status: built; tests written
batch: A (2026-11)
priority: high
updated: 2026-12-26
---

# Starting an album or group switches Repeat one off

> **Status correction (2026-12-12).** This said "tests written" and the index said "tests owed". `RepeatOneRuleTest` and
> `StartingAGroupEndsRepeatOneTest` exist, but the "Tests written 2026-11-14" section below still lists album and artist shuffle
> end to end from their view models as owed. It is "in part".

Report 20261106T084701 (Pixel 4a): an album shuffle played its first track four times; Repeat "This one" was on from
before (`AutoAdvancer.kt:84`). Nothing resets repeat on play-all/shuffle. Decided: starting a play-all or shuffle of an
album, channel, playlist or group switches "This one" off and says so; repeat-the-queue stays. Entry points:
`PlaybackQueue.playAll`, `ShuffleAll`, `ArtistShuffle`, `MusicAlbumViewModel`. Add the repeat mode to the diagnostics
state block.

## Built 2026-11-06 (code first; tests owed)

`RepeatOneRule` and `QueueNotice` (`app/…/queue/RepeatOneRule.kt`), the rule inside `PlaybackQueue.playAll` for a run of
a group started by you, the message in `ui/common/TellQueueNotices.kt`, and ADR 27's amendment. Shorts-reel re-binds
(`byYou = false`, brought in by the sweep below) and the kid lock were left alone. The diagnostics state block already carried both `settings.repeatMode`
and `playback.repeatNow`, so nothing was added there; the rule logs each decision under `[queue]`.

Tests owed (testing stretch) *(written in part 2026-11-14: see "Tests written 2026-11-14" below for what is done and what is still owed)*: `RepeatOneRuleTest` (ONE becomes OFF and says so; other modes and kid lock untouched);
`PlaybackQueueTest`: `playAll` with a group and `byYou` switches it off and emits the notice, with no group or
`byYou = false` does not (red against the old queue, where repeat stayed ONE); album and artist shuffle end to end.

Consistency sweep 2026-11-06 (Dewi's decision): the Shorts reel is a run too. `PlaybackQueue.playAll` has its own
`endsRepeatOne` flag (defaulting to `byYou`), so the reel, which stays "not by you" for the listen offers, still
switches "This one" off and says so when it opens; it does so once per opening, not each time more shorts load, so
choosing repeat-one while watching the reel is respected. Tests owed *(written in part 2026-11-14: see "Tests written 2026-11-14" below for what is done and what is still owed)*: `playAll` with `byYou = false, endsRepeatOne = true`
switches it off and emits the notice.

## Tests written 2026-11-14

`RepeatOneRuleTest` and `StartingAGroupEndsRepeatOneTest` (through the real `PlaybackQueue`: a group started by you switches it off and says which one; no group, a run the app starts, `endsRepeatOne = false`, the kid lock and every other mode leave it alone; the Shorts reel opts in on its own). Owed: album and artist shuffle end to end from their view models.

## Tests written 2026-12-24

`ShufflingMusicEndsRepeatOneTest`: shuffling and playing an album from its page and shuffling all of an artist's songs from theirs
switch it off and say so; an album put at the end of the queue leaves it on. Nothing is owed.
