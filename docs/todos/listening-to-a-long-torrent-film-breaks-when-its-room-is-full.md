---
title: 🎧 Listening to a long torrent film breaks when the room for its sound is full
kind: todo
status: open
priority: medium
area: torrents/playback
updated: 2026-12-25
---

# 🎧 Listening to a long torrent film breaks when the room for its sound is full

`server/totum-audio/server.py` makes the sound of a torrent's film as six-second pieces in a room of 512 MB in memory, and keeps
them all. Found by reading on 25 December 2026; no report from the phone yet.

## What was measured

On GitHub, the real `server.py` with ffmpeg 8.1.4 from the Pi's own image, a film with 640 kb/s sound, and a room of 64 MB:

- **A full room is no failure to ffmpeg.** It exits 0 and says nothing, also at `-loglevel warning`. It leaves an **empty
  `index.m3u8`** and empty pieces (172 of 300).
- **The service takes that for finished.** It answers 200 with 0 bytes, does not start again, and keeps it until it has been idle
  (3 minutes, or 30 if it was the one played last).
- **It breaks when 512 MB have been made, not heard.** That is about 100 minutes of 640 kb/s sound, packaging included (88 KB a
  second). ffmpeg copies as fast as the torrent arrives, so a quick torrent can break it early in the film.
- With a stand-in ffmpeg that exits 1 when full, the service deletes everything and starts again at each request. The real one did
  not do that.
- **A second ffmpeg can go on where the first stopped:** `-ss <the end> -copyts -start_number N` gave timestamps 27 ms off at the
  join, less than one 32 ms sound frame. Tried once, with a made-up tone.

## What to do

**A. Stop before the room is full, and let the phone go on. Done on 25 December 2026** ([ADR 287](../adr/0287-a-films-sound-that-runs-out-of-room-on-the-pi-goes-on-from-the-film.md)); shown with the
real ffmpeg and on the emulator, not yet on a phone with the Pi. On the Pi: stop ffmpeg at a limit that leaves room for the last
pieces, never delete or restart one that stopped there, and call one finished only if its playlist has its end mark. On the phone:
when the sound-only stream ends early, go on from the same place with the film's own stream, picture off, and say so in words.

**B. The whole film from the sound-only stream. Open.** Near the end of what is made, drop the pieces well behind the listener and go on
with a new ffmpeg; a seek back to a dropped piece makes it again. How the player takes a playlist that stands still and then grows
again is not known; it needs the emulator. Waits for January, when Dewi is home.
