---
title: A film's sound that runs out of room on the Pi goes on from the film
kind: adr
status: accepted
updated: 2026-12-25
---

# 287. A film's sound that runs out of room on the Pi goes on from the film

- Status: Accepted (the coordinator's yes while Dewi is away). Not yet seen on a phone with the real Pi.
- Date: 2026-12-25
- Extends: [ADR 70](0070-listen-and-watch-follow-the-picture-not-the-pillar.md) (Listen plays a torrent's sound-only stream)

## Context

`server/totum-audio` copies the sound of a torrent's film into pieces of six seconds, all kept in 512 MB of memory. A long film with a large sound
does not fit: 640 kb/s takes 88 KB a second, packaging included, DTS more than twice that. The real ffmpeg does not notice a full room. It exits 0
and leaves an **empty playlist**, and the service took that for a finished sound. It breaks when 512 MB have been made, not heard, so a quick torrent
could break it early in the film. The phone then asked the same address again, up to twelve times, and moved on to the next item with no word.

## Decision

**On the Pi: stop before the room is full, and say so.**

- ffmpeg is stopped at **440 MB for all jobs together** (`ROOM_MB`): about 87 minutes at 640 kb/s, 36 of DTS, and more than 4 hours at 192 kb/s. It
  writes its last piece. The playlist then ends in a line of our own, `#EXT-X-TOTUM-NO-MORE-ROOM`, never in the end mark, which would tell the player
  that the film is over.
- A sound is finished only when ffmpeg ended well **and** its playlist has its end mark. One that ran out is neither failed nor made again, and it is kept
  for a pause as a whole one is.
- **"Heard" has one definition**, `Job.heard`: played within the last 90 seconds, or 5 minutes when the sound is whole. A player asks for an open playlist
  every few seconds; of a whole one it asks for pieces only, and holds up to 4 minutes of them. What is heard is never dropped for another, and the same
  limit says how long another waits.
- **Two films at once: the one listened to first has the room as if it were alone** (`_leader`). It is never held or stopped for a later one. While it is
  still being made, all others together may make **40 MB** (`START_MB`, about 7 minutes at 640 kb/s), because what the first will still need is not
  known. The room is looked at once a second, so 16 MB (`SPARE_MB`) are kept for what they make too much. Once it is made, the second may take all that is left. A film that nobody hears any more is dropped as soon as a heard one needs the room, and the
  second goes on.
- **A film that has to wait is held** (`SIGSTOP`), not ended and started again, so there is no join when it goes on. If the first is heard all the while,
  the second is stopped after the limit above and its playlist says so. That is after 90 seconds at the most once its listener has fetched all there is,
  because the line has to come before the player runs dry. The time it waited before anyone played it does not count.
- **A held ffmpeg does not hear that it must stop** until it goes on, so every stop also sends `SIGCONT`, and `docker stop` stops all of them
  (`stop_all`). When `server.py` itself is killed, the container ends and the kernel ends all in it, held or not.
- **When the torrent's stream closes a connection while its ffmpeg is held**, ffmpeg takes that for an end and writes the end mark. It also says that the
  stream broke off, so the sound counts as cut short and is made again. The end mark is passed on for a whole sound only (`Job.playlist`), so the
  phone never takes the break for the end of the film.
- **The service knows a break only by what ffmpeg says** (`CUT_SHORT`, three sentences), because ffmpeg ends with 0 all the same. A newer ffmpeg may word
  them otherwise, so a pull request that changes the service runs it with the real one of its image, each sentence by itself:
  `server/totum-audio/real_ffmpeg_check.py`.

**On the phone: go on from the film itself.**

- `soundOnlyRanOut` is the one condition: Media3 says that the playlist stands still **and** the playlist has that line. The item goes on at once, from the same
  place, from its whole file, with the picture off. A notification says why, and that it uses more data. The notification, not a toast, because the phone
  is often in a pocket.
- **Once.** For the rest of the session that item plays from its whole file (`fromItsWholeFile`), so nothing goes back to the sound-only stream. When the whole
  file fails too, the usual recovery gives up on it as before.
- **A silence at the place where the sound stops early does not end the film** (`soundOnlyStopsEarly`): the rule for
  silent tails took the last minute of what was made for the last minute of the film.
- **A playlist that only stands still is not enough.** A slow torrent looks the same, and the whole film asks seven times as much of it. That case is as before.
- **An answer that the player cannot read as a playlist, twice,** goes on from the whole file too, instead of a third try at the same address: the
  empty playlist of an older Pi. Nothing else does. For an address of the home server a 403 or 410 counts as expired and is asked for again, and a 502 or
  504 ("not ready", a slow torrent) is an error that recovery does not touch, both as before.

## Old and new together

- **An old phone, a new Pi:** its parser passes over the line (`AnyPlayerReadsAPlaylistThatRanOutTest`). The sound plays to the end of what was made, then the
  old recovery tries again and moves on. Better than before, when the playlist was emptied under it.
- **A new phone, an old Pi:** the empty playlist cannot be read, so after one more try the item goes on from its whole file, with the same words.

## Mobile data

No rule was added. "Audio on mobile data" and the daily limit take a picture away, and here none is showing, so neither stops this. The bytes count in the
daily figure like all others, because the figure is Android's own count for the app.

## What it costs

- About 15 MB a minute instead of 2 from that point on, for a film. An audiobook in one very long file costs the same as before.
- Two people who listen to two films at once: while the Pi still makes the first sound, the second gets 40 MB (7 minutes at 640 kb/s, 25 at 192) and then
  changes to the whole film, also when both would have fitted in the end. A third one at the same time may get no sound, and then the usual error shows.
- In the last 15 seconds of what was made the place is saved as finished, until the whole file plays and saves it again.
- Going on the next day from a place that the sound-only stream does not reach is not covered:
  [todo](../todos/going-on-with-a-long-torrent-film-past-what-the-pi-has-made.md).
- The whole film from the sound-only stream is [a todo for January](../todos/listening-to-a-long-torrent-film-breaks-when-its-room-is-full.md).
