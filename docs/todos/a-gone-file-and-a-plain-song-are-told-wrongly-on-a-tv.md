---
title: A file that is gone and a plain song are told wrongly on a TV
kind: todo
status: done 2026-12-28 (ADRs 201 and 303 amended; not seen on a real TV)
area: casting
priority: low
updated: 2026-12-28
---

# A file that is gone and a plain song are told wrongly on a TV

**Done 2026-12-28** ([ADR 201](../adr/0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) and
[ADR 303](../adr/0303-one-card-says-what-is-happening-while-something-is-sent.md), amended), for DLNA, AirPlay and Kodi devices on the phone. A Chromecast,
the PC screen and the Pi's own devices still find a file that is gone in their own way. What follows is how it was found.

Two things the real-app test (ADR 301) showed on 26 December 2026.

**A file that is gone.** The middle one of three songs was deleted from the phone while the first one played on CastBay. The phone knows after
0.1 s, and the card has the reason. But the queue waits until CastBay gives up by itself: about 21 s of silence. The notice that comes then
blames the TV: "would not play on …: the receiver stopped with an error". A TV that never gives up was not tried.
Kodi gives up after 2 s and calls that a normal stop. So the queue goes on, but the phone says nothing and marks the song as played.
The cure: when the phone knows, the queue goes on at once and the notice says why (Claude's choice, 26 Dec 2026; the rule of ADR 201 stays).
Then measure again, and give the journey "an item that is gone" a time limit and the right sentence.

**A plain song.** The card says that the picture was left out because only the sound was asked for, of a song that never had a picture.
The cure: that sentence only when the item has a picture; a song without one just plays its sound.
