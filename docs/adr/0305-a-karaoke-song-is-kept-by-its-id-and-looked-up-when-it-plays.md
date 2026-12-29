---
title: A karaoke song is kept by its id, and looked up when it plays
kind: adr
status: accepted
updated: 2026-12-29
---

# 305. A karaoke song is kept by its id, and looked up when it plays

- Status: Accepted (Dewi asked for karaoke and left the choices to Claude on 26 Dec 2026)
- Date: 2026-12-26
- Extends: [ADR 302](0302-a-screen-gets-the-picture-and-a-speaker-the-sound.md) (sound or picture)

## Context

The owner has a web page of their own with karaoke songs. Each song has finished films with the words in the picture, with and without the
singer, and the same as sound. Totum should play them like anything else: in the queue, on the phone and on a TV.

- The songs are other people's, and the page's address is private. Neither may be in this repository, a test, a log or a report.
- Only the page's list of songs has a fixed address. All other addresses change each time the page is released. A song's id never changes.
- Totum plays music on the phone as sound only. A karaoke song without its picture has no words.

## Decision

**The owner types the page's address in Settings.** Without one, nothing about karaoke is shown and nothing is asked. The address is in a file of
its own that no backup reads. The shared redactor takes it out of everything that leaves the phone, with the ids, titles and credits of every
song read so far, and earlier addresses. That list only grows: the queue and the history name a song long after the page is turned off. Settings says on or off,
never the address, because a picture of the page can be in a report.

**A report, a state dump and Ask read "🎤 a karaoke song" (28 December 2026).** A title can be too short, or too ordinary, to be taken out of text
wherever it stands. So a row about a karaoke song is known by its id where the state is built (`StateScrub`, `ListenRow`), and keeps only how the
song was played. Lines of the log that write a title without quotes, or cut it short, say the same neutral name. In free text the titles and
credits go as `names` of the shared redactor: a long one anywhere, one of fewer than 6 characters only alone in quotes or as `title=`. Ask's
lists get no names to look for, so a band that also has an ordinary video keeps its name there. What stays readable: a short title that a line
of the log writes without quotes and without an id.

**A song is its id: `PlayHandle.Karaoke(song)`.** The queue, the history and a shared playlist hold that and no address. An address that
looks real and leads nowhere would be a trap for every place that reads one. A new case of the sealed type makes each of those places decide:

| Place | What it does |
|---|---|
| The queue | `PlayRoute.KaraokeStream`; the song is looked up at each start, as a video is resolved, and plays as an ordinary stream |
| History | the id is written, whatever address the player held |
| Share | the title alone |
| Saving on the phone | not offered yet |
| The Pi's devices | the Pi looks the song up itself ([ADR 330](0330-the-pi-plays-karaoke-songs-and-keeps-neither-their-names-nor-the-page.md)); an older Pi is not asked, and the song plays on the phone with a sentence. Until 29 December 2026 the Pi refused these songs, because it could not look one up; ADR 330 changed that |
| An older version of Totum | finds nothing to play, not a file called after the song |

**`:core:karaoke` reads the page's format.** A file with a higher `format` is refused with "update Totum". A song, a file or a field that this
version does not know is left out, and the rest works. An address in the page's files is followed only below the page, on its own host.

**One song is one entry.** The film with the singer and the one without are two versions of it, chosen with **🎤 Singer**. The switch keeps the
place and holds for the next songs. A song with one version has no switch.

**`PictureRule` decides about the picture, from the typed fact that the item is karaoke.** On the phone the film opens in every mode. On mobile
data it is the page's sound, unless Watch is the mode, with **Show the picture** as for any item. Listen counts for this song alone and does not
change the phone's mode. A TV and a speaker get what they always get.

**Nothing about the songs is told to a service.** What was sung, starred or marked "not for me" is left out of what an AI is told. No song goes
to the spoiler shield or to the summaries made in the night. What Ask is given of the app passes the neutral name above and the shared
redactor. There is no "Go to artist", because that asks YouTube Music for the name. Radio and Discover start from a song of
YouTube, so they are not offered.

**A newer choice wins over a page that is slow.** An answer that comes after another play has begun starts nothing and says nothing, and
does not put the song in line. A list that comes after the address was changed is dropped.

## Consequences

- Every start asks the page for two small files. Without a connection a song does not start, even if it was heard before.
- A phone file and a karaoke song now both have no address of their own, so "can this be started?" and "can this be saved?" have one answer
  each: `MediaItem.canStart` and `MediaItem.canBeDownloaded`.
- The picture of a song in a list is written as `https://karaoke.totum.invalid/<id>`, as phone media has its own host that leads nowhere, and is
  found through the list of songs when it is drawn. A list read in the last five minutes is used again. When
  the page did not answer, it is not asked again for a picture for 30 seconds; **Try again** asks at once.
- The report's text loses a word that happens to be the title of a song on the page. That is the safe side.
- Not done: slow films and other keys, the words as text in the player, saving a song.
