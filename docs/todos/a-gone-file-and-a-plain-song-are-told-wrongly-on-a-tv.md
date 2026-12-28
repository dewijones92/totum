---
title: A file that is gone and a plain song are told wrongly on a TV
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-28
---

# A file that is gone and a plain song are told wrongly on a TV

Two things the real-app test (ADR 301) showed on 26 December 2026. They come together in one small pull request, the next one after that test.

**A file that is gone.** The middle one of three songs was deleted from the phone while the first one played on CastBay. The phone knows after
0.1 s, and the card has the reason. But the queue waits until CastBay gives up by itself: about 21 s of silence. The notice that comes then
blames the TV: "would not play on …: the receiver stopped with an error". A TV that never gives up was not tried.
Kodi gives up after 2 s and calls that a normal stop. So the queue goes on, but the phone says nothing and marks the song as played.
The cure: when the phone knows, the queue goes on at once and the notice says why (Claude's choice, 26 Dec 2026; the rule of ADR 201 stays).
Then measure again, and give the journey "an item that is gone" a time limit and the right sentence. Until then it asks only that the
queue goes on.

**A plain song.** The card says that the picture was left out because only the sound was asked for, of a song that never had a picture.
The cure: that sentence only when the item has a picture; a song without one just plays its sound. Until then the journey "a song plays"
does not read the card's words.
