---
title: The kids' corner is one story that gives the rainbow its colours back
kind: adr
status: accepted
updated: 2026-12-28
---

# 316. The kids' corner is one story that gives the rainbow its colours back

- Status: Accepted (Dewi, 28 Dec 2026, asked for the corner to become a full game with a beginner's introduction, a story and clear signs of what to do; the design is Claude's). No child has played it yet.
- Date: 2026-12-28
- Amends: [ADR 293](0293-the-kids-games-change-language-at-a-touch-and-show-their-words.md),
  [ADR 295](0295-one-long-journey-carries-what-the-child-made.md),
  [ADR 300](0300-mango-the-otter-is-the-mascot-of-the-kids-corner.md),
  [ADR 306](0306-the-kids-games-remember-on-this-device-how-it-goes.md)

## Context

The corner had four games, a map and one birthday journey. A child who opened it for the first time saw a map with five places and was told nothing. Each stop showed its
movement in its own way, or only after eight seconds. The journey ended and began again with no reason to go on, and nothing stayed of what had been made except the last cake.
There was no music. The corner is for young children, about three, who do not read.

## Decision

### One goal, seen all the time

**The rainbow over the map has lost its colours, and the child and Mango bring them back.** Each part of the story, a chapter, gives back one colour. A colour grows along its
own band as the stops of its chapter are done, so the map says at a glance how far the story is, without a number, a bar or a word. A colour that has come back is never lost: when its chapter closes once
more, it stays full and a light runs along it. A closing scene shows as much of the colour as there really is, also when a grown-up opened the last place by hand.

| | Chapter | Colour | What is done there |
|---|---|---|---|
| 1 | 🎂 The birthday | red | drive a tractor, sizes, bake and paint a cake, fly, count candles |
| 2 | 🦕 The dinosaur valley | orange | dig and brush bones free, join a dinosaur, feed it what is asked for, an egg hatches |
| 3 | 🏰 The castle by the harbour | yellow | build a bridge from shapes, sort boats by colour, wash the train |
| 4 | 🎸 The music meadow | green | piano and guitar by colour, a rhythm, which two sound the same |
| 5 | 🐳 Sea and sky | blue | feed the whales, trace a line, fly through rings |
| 6 | 🏮 The night market | purple | count at a stall, go on with a pattern of lanterns, feelings |

Then the finale, which uses the cake, the dinosaur, the bridge and the band the child made, and a new round that differs. Chapter 1 and everything the others stand on
are built with this ADR; chapters 2 and 3 with [ADR 317](0317-each-chapter-of-the-kids-story-is-a-world-with-its-own-map.md). After the last chapter there is, a new ride begins and every colour stays full.

A chapter is one line in `Chapter`, a `ChapterLook` (title, tune, opening and closing scene) and its `Stop`s. A chapter begins with a short scene in which Mango thinks of what is to
come, and ends with one in which its colour comes back. A touch goes past a scene. The next place opens by playing: never by waiting, paying or being without a mistake.

### The first steps

The first visit begins with four small lessons, one thing at a time, with no text: **touch** (three buds, somebody comes out of each), **wipe** (three clouds off the sky, and the pale
rainbow is behind them), **drag** (two drops of red up to the rainbow) and **listen** (a duck and a train: touch the one that is said). In each Mango does the first one, then it is the
child's turn. The clouds and the drops are the story: whoever has done the lessons knows what the rainbow is and has begun it.

A lesson that is left waits for the next visit, and 🏠 goes to the map at once. It is not asked again in the same visit. A device that had a journey before this version sees the lessons once and
loses nothing: the train, the cake and the stickers are where they were.

### One language of signs

Every game and stop uses the same signs, drawn by one seam (`Helping`, `rememberCue`):

| Sign | Means |
|---|---|
| A warm ring that glows and breathes | this can be touched now |
| A hand that makes the movement, with footsteps on its way | do it like this |
| An arrow over the path on the map | go here next |
| ✓ | this is done |
| ✋ in the corner by Mango, always bottom left | show me again |

Only one thing asks at a time. How early the signs come is one rule, `Guide`, from how often this child has done this **act** (drag eggs, stir, find by ear, …; `Act`):

| | glow | hand | shown | then |
|---|---|---|---|---|
| never done | at once | after 1.2 s | 3 times | it does itself |
| once or twice | at once | after 5 s | 3 times | it does itself |
| three times or more | after 4 s | after 8 s | twice | it does itself |
| two misses, or "show me again" | at once | at once | | |

While a child paints the icing, puts on fruit or greets the whales there is nothing more to learn, so the hand stays away until "show me again" asks for it. Where nothing can be shown, as in the album, ✋ is not there.

What was only shown, and done by itself, does not count as known. The counts are kept with `Progress`: on this device, in no backup, no report and no log.

In *Where is…?* the hand would give the answer away. It shows the right card only for the very first question a child ever meets, after two misses, or when "show me again" is touched twice for the same question. In *Pairs* the same goes for the partner of a card, pair by pair.

### The album

A book on the map with a page for each chapter: twelve things of the birthday, from the animals of three rides to grandma and grandad. A thing not met yet is a pale shape. A thing that was met moves and
says its word at a touch; the cake is the one the child painted. What is in it is worked out from the journey, so a journey from before this version fills it at once. How often the patch was played is kept beside it, so a grown-up who moves the train takes nobody out and adds nobody.

### Tunes

Each chapter has its own soft tune, and so have the map, the four games and the dance at the party. They are our own, written as notes in `Tune` and made into sound on the device, so they add nothing
to the size of the app. They are quieter than every word, step back further while a word is said, and stop for an alarm, a call or another app as the voices do. A grown-up can switch them off. They stop when the screen is left.

### The grown-up's page

A group **🌈 The story and the music**: how far each chapter is, a touch on any place puts the train there, the first steps again, and the switch for the music.

### What a child may never meet

As in ADRs 295 and 306: no losing, no clock, no wait, nothing taken away, nobody sad because nobody came, no text that has to be read. Nothing about the child leaves the device.

## What follows from it

- `Mango` no longer looks in from the edge on an upright phone (ADR 300). It stands bottom left in every game and stop, where "show me again" is: the same place always.
- `Voyage` has three new fields, `lesson`, `told` and `patches`; an older one is read with their defaults. Without `patches`, how many
  patches were played is worked out from the ride, the train and the stickers.
- Every place now has the same frame, so its board is a little lower on an upright phone.

## Alternatives not taken

- **A bar, stars or a percentage for how far the story is.** Young children do not read them. A colour that comes back needs no explaining.
- **Locks on the later places.** A locked thing invites and refuses. A place that is not open yet is pale and says its word.
- **Lessons as a film to watch.** A child learns a movement by making it. Each lesson is playable and at most one thing is shown before the child's turn.
- **Recorded music.** Several megabytes, a licence for each piece, and somebody to choose it. Notes in code can be changed in a review.
- **A setting for how much help there is.** `Guide` does it from what the child has done; a grown-up has "the first steps again" and *Start again*.
