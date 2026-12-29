---
title: Each chapter of the kids' story is a world with its own map, and most new things to do are a sorting or a rubbing
kind: adr
status: accepted
updated: 2026-12-29
---

# 317. Each chapter of the kids' story is a world with its own map, and most new things to do are a sorting or a rubbing

- Status: Accepted (the full game was asked for by Dewi on 28 Dec 2026; the design is Claude's). No child has played it yet.
- Date: 2026-12-28
- Builds on: [ADR 316](0316-the-kids-corner-is-one-story-that-gives-the-rainbow-its-colours-back.md)

## Context

ADR 316 planned six chapters and built the first. The next two, the dinosaur valley and the castle by the harbour, bring eight new things to do. One map with thirteen places does not fit an upright
phone: a place must stay at least 64 dp wide. And eight screens written one by one would be eight places where the signs, the levels, the leaving and the sounds can differ.

## Decision

### A world is a page

The map shows one chapter at a time: its four places and the four games. All worlds share one geometry (`MapPlan`), so a child who knows one map knows them all; the ground, the sky, the hills, the landmark and what swims there
are the chapter's own (`ChapterLand`). A round sign with the picture of the next or the earlier world leads there. A world that is not reached yet has no sign: nothing says "not for you".
The sign glows when the train is in that world, so there is always exactly one thing that asks. After a closing scene the map turns to the next world by itself.

The rainbow is over every map, so how far the story is can be seen everywhere. The album has a page for each world and turns with the same signs.

### Two rules for eight things to do

| Rule | Plain meaning | Used by |
|---|---|---|
| `Sorting` | pieces wait on a bench; each belongs to a place; some must go in order; some belong nowhere | join the bones, feed the dinosaurs, the bridge of shapes, the boats by colour, the castle of blocks |
| `Rubbing` | several spots; each is done when a finger has moved over it far enough | dig for bones, warm the eggs, wash the train |

Each has one screen part (`Puzzling`, `Rubs`) with the signs, the help, the words and the way for a screen reader in it. A stop only says what its pieces are and draws its scene. A piece can be carried or touched: a touch
sends it where it belongs, so a hand that cannot drag yet is not left out. What does not fit goes back softly and the word that is asked for is said again. Nothing is wrong and nothing is counted against anybody.

### What is done there

| 🦕 The valley (orange) | | 🏰 The harbour (yellow) | |
|---|---|---|---|
| 🦴 Dig | rub the sand away and count the bones | 🌉 Bridge | shapes into their gaps, then the train goes across |
| 💀 Join | parts of a skeleton onto its shadow, then it dances | ⛵ Boats | each to the buoy of its colour |
| 🥕 Feed | the food that is **said**; at the first levels it is shown too | 🧼 Wash | rub the mud off the train |
| 🥚 Egg | stroke the eggs until somebody hatches | 🏰 Tower | blocks from big to small, and a flag on top |

Feeding is by the word and not by size, as ADR 316 had it: it is the one game here in which a word is understood by ear, and sizes are practised at the pumpkins and the tower. This closes the idea
[🦕 Feed the dinosaur](../todos/feed-the-dinosaur.md).

### The levels steer them

Each stop takes its size from the level of the game that practises the same thing, in the language that is spoken: counting for digging, washing and the tower; finding for feeding, shapes and colours; pairs for the skeleton. Three pieces at the
first level, up to five or six. (This paragraph is replaced by [ADR 352](0352-the-kids-story-grows-with-the-child.md): each kind of movement has a size of its own, which moves with how the places went.)

### Old journeys

A train that waited at the start of a second birthday ride goes on to the valley, because its first world is done. A train that a grown-up put somewhere stays there (`placed`). A ride is now the round through all worlds. A journey that counted birthdays begins at the first round again, so its new worlds come without snow and gold stars at first; how often the
pumpkins were fetched is counted for itself (`patches`), so the visitors still change.

The four treasures that used to come with a second birthday now come from dig, feed, boats and, since [ADR 318](0318-the-kids-story-ends-with-a-festival-made-of-what-the-child-did-and-the-next-ride-differs.md), guitar. Whoever has them keeps them.

## What follows from it

- A new thing to do is a rule in `lib/kids` (often a `Sorting`), a screen part, a `StopLook` and a line in `Stop`. A new world is a line in `Chapter` and a `ChapterLook`.
- The bones, the shapes, the boats and the bridge are our own drawings, tens of kilobytes together. The other new pictures come from the set the corner uses already.
- 26 new words, among them those for the chapters to come, so that the voices are made once.

## Alternatives not taken

- **One long map that scrolls.** A finger that scrolls and a finger that carries are one movement for a young child.
- **A grey sign for a world that is not reached.** It invites and refuses.
- **Points for the new stops.** They would need a way to do badly.
