---
title: A file that is gone and a plain song are told wrongly on a TV
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-26
---

# A file that is gone and a plain song are told wrongly on a TV

Two things the real-app test (ADR 301) showed on 26 December 2026. Both wait for the pull request that sends the original first, because that
moves the lines they are about. They come together in one small pull request after it.

**A file that is gone.** The middle one of three songs was deleted from the phone while the first one played on CastBay. The phone knows after
0.1 s, and the card has the reason. But the queue waits until CastBay gives up by itself: about 21 s of silence. The notice that comes then
blames the TV: "would not play on …: the receiver stopped with an error". A TV that never gives up was not tried.
The cure: when the phone knows, the queue goes on at once and the notice says why (Claude's choice, 26 Dec 2026; the rule of ADR 201 stays).
Then measure again, and give the journey "an item that is gone" a time limit and the right sentence. Until then it asks only that the
queue goes on and that the phone names the song.

**A plain song.** The card says that the picture was left out because only the sound was asked for, of a song that never had a picture.
The cure: that sentence only when the item has a picture; a song without one just plays its sound. Until then the journey "a song plays"
does not read the card's words.
