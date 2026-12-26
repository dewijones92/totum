---
title: Everything you can play says where it is kept
kind: adr
status: accepted
updated: 2026-12-26
---

# 278. Everything you can play says where it is kept

- Status: Accepted
- Date: 2026-12-24
- Amended: 2026-12-26 by [ADR 292](0292-the-copy-in-your-hand-comes-first-and-says-so.md): the words for a copy, which copy stands out, one word for the
  device, and `☁️ Online only` for a radio and Discover. The answers of `keptWhere` are unchanged; the words quoted below are the old ones.
- Extends: [ADR 209](0209-every-row-and-the-item-page-say-where-copies-are-and-what-they-are.md) (the words for a copy),
  [ADR 264](0264-a-pin-says-what-its-row-says-and-pins-can-be-rearranged.md) (what a pin's card says)
- Exceptions: recorded in [ADR 108](0108-consistent-everywhere-and-its-recorded-exceptions.md)
- Source: Dewi, 24 Dec 2026, from a phone report: details are missing on some of the pinned icons, "for example where it's
  stored", so "fix these inconsistencies on here and throughout the app". Dewi left the details to the coordinator.

## Context

Side by side in Pinned, a downloaded video said "📱 Video · 720p", and a Jellyfin film, a video that is not saved, an album with
no songs here and a playlist said nothing. Three different reasons looked the same: it is on the Pi, it is nowhere, and the app
does not know.

`itemCopies` knew only two sources: a download on the phone and a finished job on the Pi. A Jellyfin film is on the Pi without a
job, and a file of the phone's own is on the phone without a download. `PinHoldings` had nothing to say for seven of the nine
kinds of pin.

## Decision

**Everywhere the app shows a thing you can play, it says where that thing is kept, in the same words and the same place. It never
leaves you to guess.**

**One answer.** `keptWhere` (`:core:domain`, `KeptWhere.kt`) replaces `itemCopies`. It always answers, and not knowing is an answer:

| Answer | Words |
|---|---|
| a copy on the phone | `📱 Video · 720p · 412 MB` (as before; also `Sound`, `Photo`, `Files`) |
| a copy on the Pi | `🏠 On the Pi · Video · 1.8 GB` (as before) |
| both | both lines |
| on its way | the progress line that was there already |
| not saved | `🌐 Not saved` |
| can never be saved | `☁️ Online only` (as before, now in the same place) |
| a home server is set up, it did not answer, and nothing is remembered | `❔ Not on the phone, maybe on the Pi` |
| the Pi is being asked for the first time in this run, and nothing is remembered | nothing, for that moment |

- A Jellyfin film is always on the Pi. Its height and size are said only when a job on the Pi knows them.
- A file of the phone's own is always on the phone, with its size.
- "Not saved" is quiet: small, in the muted colour. 🌐 already means the web on this app's transfer and "playing from" lines.
- **An answer that names no copy sits beside the small icons**, where the ⬇️ and ⏳ words are, and takes no line of its own. It is on
  most rows of a feed, and a feed must not get longer for it. A copy keeps its own 📱 or 🏠 line under the icons.

**This reverses "stay quiet" for one fact.** An unplayed item that is not saved used to show only its kind, because a label on every
row stops carrying information. Dewi asked for this one: saying nothing had come to mean three things.

**The last list from the Pi is used for saying, never for doing.** `PiKnowledge` (`:core:data`) holds what the Pi last said, also
from an earlier run. `HomeDownloads.knowledge` publishes it beside `jobs`, which stays what the Pi has said in this run and is what
buttons use. A job that was running when the list was saved may have ended since, so it reads as not known. A phone that is signed
out of a Pi it has set up never hears from it, and says "maybe on the Pi" until it does. With no home server set up there is no ❔.

**No ❔ at launch.** The first answer takes a moment. Until it comes, or fails, the remembered list is used; with none, the row says
nothing rather than something that is wrong a second later (`PiKnowledge.Asking`).

**A collection says how much of it is here.** `PinHoldings` answers for every kind of pin, from what is stored. It never makes a
network call to draw a tile.

| Collection | Words |
|---|---|
| a show you follow | `📱 3 of 20 on this phone`, `🏠 2 on the Pi`, `🆕 12 unplayed` |
| a show you do not follow, a shuffle | `📱 2 on this phone`, `🏠 1 on the Pi`, or `🌐 None on this phone` |
| an album, an artist, an artist's songs | `📱 5 songs on this phone`, `🏠 2 on the Pi`, or `🌐 No songs on this phone` |
| an account playlist, liked songs | `📱 5 songs on this phone`, `🏠 2 on the Pi`; when none is known, `❔ Can't tell what's saved` |
| a radio, Discover | `🌐 Streaming`: put together fresh each time, so there is nothing to keep |
| a torrent result that does not say which torrent it is | `❔ Can't tell what's saved` |
| a folder or a series in Jellyfin | `🏠 On the Pi` |

What is in an account playlist is not stored, so its saved songs are found the other way round: a song opened from the playlist carries
the playlist as its source, also once it is saved. One that was saved from somewhere else is missed, which is why it never says "none".

**❔ outside playlists, once.** Some torrent results name no torrent until they are opened, so the app has nothing to look up. It says it
cannot tell, because that is true. The coordinator agreed this as the one exception to "❔ is for an account playlist only".

An artist is found by channel or by any of the names on the song. A song with an album but no album id is counted by the album's title,
so two albums with one title can share such a song. A song that carries no album at all cannot be counted for one.

## Every surface

| Surface | Before | Now |
|---|---|---|
| Pinned, Recently: an item | copies only | always an answer; a Jellyfin film's year |
| Pinned, Recently: a collection | followed show, album with songs here | every kind |
| Carry on | copies only | always an answer; a Jellyfin film's year |
| Rearrange | title and kind | what the card says |
| Kid TV's choices | what the card said | what the card says |
| Treat's choices | the title, on a chip | a row that says what the card says |
| Up next under the player | title, device | maker, answer, played, how far in, device |
| Every list of items (queue, history, playlists, search, feeds, groups, Notifications, Ask, trail, Jellyfin, phone files) | copies only | always an answer |
| Search's Yours | the place twice | the answer once; `🎞️ In Jellyfin` stays |
| Torrent results | "On Pi" and "On Phone and Pi" as chips | the answer; several files are one line, `Files · 3.2 GB`; progress stays a chip |
| Albums, artists, playlists in music and search; an artist's page | nothing | the collection's words |
| Channel playlists, account playlists | nothing | the collection's words |
| Shows and books in search | nothing | the collection's words |
| Jellyfin folders, a series in search | nothing | `🏠 On the Pi` |
| Albums on this phone | `📥 5 songs on the phone` | `📱 5 songs on this phone` |
| Downloads: running, retrying, failed | nothing | the answer; a running one says its progress |
| Clean-up | the size | the copy and its size, and the Pi's copy |
| The item page's About this | copies only | `📦 Kept` and the answer when there is no copy |
| The item menu's Details | nothing | the answer |

**The kind is said once on a card that has it in words.** A pinned card says "🎬 Video" in words, so its small kind picture is gone.
The small download picture went with it: alone on a line, it only repeated the 📱 line under it.
Rows and Carry on have no such words and keep the picture.

**Counted, not logged per row.** `KeptTally` keeps, for each kind of place in the app, the last answer for each thing shown (the last
2,000), and a report carries only the counts: `kept.card = phone=4, pi=2, not saved=3, can't tell=1`. The line `PinHoldings` logged for
each card is gone.

## What keeps it true

- `KeptWhere`, `PinHolding` and `Pin` are sealed, so a new kind does not compile until it has an answer.
- `PinHoldingsTest` fails when a kind of pin has no sample that answers.
- `EveryThingShownSaysWhereItIsKeptTest` reads the screens' source: one that draws a thing's picture without the shared line fails, unless
  it is on the list of agreed exceptions.
- `KeptSideBySideTest` shows a Jellyfin film, an unsaved video, a saved one and an album together, and measures a feed of unsaved videos
  with and without the words: every row is as tall as it was.

## Consequences

- A pinned card and a collection's row are one short line taller. A row in a list is not.
- A list from the Pi can be out of date. The words then describe the last time it answered; a tap still asks for real.
- No work per playback tick (ADR 61): each row reads its own entry, and collections are counted off the main thread, only when what is
  kept changes.
