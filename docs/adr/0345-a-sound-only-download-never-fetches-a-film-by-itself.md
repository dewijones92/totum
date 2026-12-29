---
title: A sound-only download never fetches a film by itself
kind: adr
status: accepted
updated: 2026-12-29
---

# 345. A sound-only download never fetches a film by itself

- Status: Accepted (29 Dec 2026; the choices are Claude's). Tested with made-up sites and players. Not tried on a phone.
- Date: 2026-12-29
- Extends: [ADR 186](0186-one-fetch-per-item-a-playing-stream-is-its-own-download.md) (a playing stream is its own download),
  [ADR 189](0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md) (one contract for every engine),
  [ADR 77](0077-a-download-asks-sound-or-video-and-quality.md) (sound only or the video)

## Context

On 29 Dec 2026 the queue's own sound-only download (0.1.1966) fetched a film of 1.05 GB for a video of 43 minutes, whose sound weighs about
40 MB. Three things had to go wrong together, and each did:

1. **We asked for it.** The selector was `ba[language^=en]/ba/b`. The last step, `b`, is yt-dlp's name for the best film there is. YouTube offered
   yt-dlp no sound by itself that time, so it took the film, as told.
2. **The route that had the sound was never asked.** The app's own signed-in route is asked only when yt-dlp fails, and yt-dlp had not failed.
3. **The copy from the playing stream gave up.** The item was playing, so its download should have been made from the bytes the player fetched
   (ADR 186). It said `the playback cache is not open`. Since 27 Nov the phone's player took its bytes from the cast relay's source, and only the
   player's own source told the copy where the cache is. No shipped code built that one any more. The tests did, so they passed.

Nothing on any screen, and no log line, said which file was coming.

## Decision

**A sound-only download of a video looks for sound in this order:**

1. the copy at home, or the bytes of the stream that plays, as before;
2. yt-dlp: the sound by itself in the wanted language, else any sound by itself, else it **fails** with a reason of its own
   (`NO_SOUND_BY_ITSELF`);
3. the app's own signed-in route, which asks YouTube another way;
4. only when neither has it: the **smallest** film that has sound (144p, 240p, 360p, 480p, else the lowest there is).

`SoundSelector` in `:lib:ytdlp` is the only place that writes such a selector. Preflight refuses any selector, anywhere, that begins with a sound and
goes on to a best film. A site that keeps one file per video still works: step 4 takes that file.

**A brake that knows no selectors** (`SoundBrake`). As soon as the size is known, or as soon as that many bytes are here, it is compared with the most
the sound of that length can weigh (`SoundSize`): 320 kbit/s and 20 MB of room; as much as uncompressed sound when the site itself calls the file
sound; two hours when nobody knows the length. It is one seam in the download manager that every route passes, on the phone and on the Pi, and it is
also put round each route that has another one after it, so a stop goes on to the next.

| | A file far too big |
|---|---|
| The app fetches it by itself | stopped, what came of it deleted, the next route asked. When none has less, nothing is fetched and the row says so, with **🎬 Fetch it anyway** |
| A person tapped Download (also "on Wi-Fi only") | goes on, and they are told once: `🎬 Downloading a film of 1.05 GB, because there is no sound by itself …`; from the Pi: `🎬 Copying the whole film of 1.05 GB from the Pi for its sound …` |
| A podcast's own file | never looked at: it is the only one there is |

**Only a tap on one row is a yes to a film.** 🔁 Try all again, and a group tried again, look once more for the sound and fetch no film. That holds for
every row the app began by itself, also one that failed for another reason first, and also after a restart: the notes file keeps it (`nofilm`), apart
from the network rule, which works as before. A file fetched at home on the Pi follows the same rule: the phone says when a file is one of many
(`jobs/retry?many=true`), and a row there that is only a film says **🎬 Fetch it anyway** too. An older phone or Pi does not know `many`; a group
tried again between those two still counts as a tap on each row.

**A stop deletes only what the stopped route wrote.** A film at home that is stopped leaves the parts yt-dlp kept for the same item, so the next try
goes on from them.

**The copy cannot lose its cache again.** What the copy needs, the cache and a source that fills it (`TeeFill`), now travels with each offer. A stream
cannot be offered without it, so "the cache is not open" is no longer a thing that can be said. The player and the cast relay read through one and
the same source, which is what every phone has done since 27 Nov, and the tests now read through that one too.

**Every download says what it fetches.** Both engines tell the format yt-dlp picked before its first byte, as typed facts (`DownloadEvent.Chosen`,
`FetchedFormat`), pinned by `YtDlpEngineContract`. Each route adds its name (`WhatCame`), and one log line per file says it all:
`fetches 🎧 sound by itself, format 251, webm, …, by the app's own signed-in route [asked for its sound; offered …; passed over: …]`.

## What it costs

- When yt-dlp has no sound by itself, the signed-in route is asked too: one more lookup, through the one gate for YouTube.
- When neither has it, yt-dlp is asked a second time for the smallest film.
- A lossless sound far above 1536 kbit/s would be stopped when the app fetches it by itself. No site we know gives one.

## Looked at, and left alone

- The Pi runs the same code and had the same fault. It now also knows whether a person asked (`byHand`), so the brake works there.
- `LiveHls` asks for `bestaudio/worst`: the worst, for a live stream, and keeps nothing.
- The signed-in route and SABR take a sound or fail; neither ever took a film.
- A film kept at home is copied to the phone for its sound only when a person asked.

## Not known

- Why YouTube offered yt-dlp no sound by itself for that one video. The new log line says next time what was offered.
- Whether the copy from the playing stream works on a real phone. No report has ever shown one.
