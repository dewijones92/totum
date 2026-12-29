---
title: ⏩ Going on with a long torrent film, past the sound that the Pi has made
kind: todo
status: open
priority: medium
area: torrents/playback
updated: 2026-12-25
---

# ⏩ Going on with a long torrent film, past the sound that the Pi has made

Found by reading on 25 December 2026, not tried on a phone. It was so before
[ADR 287](../adr/0287-a-films-sound-that-runs-out-of-room-on-the-pi-goes-on-from-the-film.md) as well.

The Pi makes the sound of a film from its beginning, and a playlist that is still being made is only as long as what is made so far. Three
things follow when you listen to a torrent's film:

- **A start from a place that is not made yet**, such as 1 hour 40 the next day, waits for it. After 20 seconds `StallWatchdog` sees a place
  beyond the length it knows, takes the item for finished and goes to the next one. When the room is full before that place, the sound
  never gets there, and the phone does not change to the whole film, because no playlist stood still.
- **In the last 15 seconds of what was made** the film is saved as finished. The next save, from the whole film, puts that right. An app
  that is closed in between leaves it finished.
- **The length saved** from an open playlist is the length of what was made so far.

**To do, with a real phone at hand (it touches the rescue of a stuck play):** ask for a start beyond the end of an open playlist from the whole film,
and give the playlist the film's own length.
