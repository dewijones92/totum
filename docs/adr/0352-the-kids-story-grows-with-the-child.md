---
title: The kids' story grows with the child, for each kind of movement by itself
kind: adr
status: accepted
updated: 2026-12-29
---

# 352. The kids' story grows with the child, for each kind of movement by itself

- Status: Accepted (part of the full game Dewi asked for on 28 Dec 2026; the design is Claude's). No child has played it.
- Date: 2026-12-29
- Replaces: one line of [ADR 317](0317-each-chapter-of-the-kids-story-is-a-world-with-its-own-map.md), "They do not move a level themselves: a stop has no way to do badly", and where its places take their size from.
- Changes: [ADR 306](0306-the-kids-games-remember-on-this-device-how-it-goes.md) in one point: what a grown-up holds is in Totum's backup. How a child plays still is not.
- Builds on: [ADR 329](0329-the-kids-games-wait-for-a-small-hand-and-show-what-they-mean.md), which says what a miss is.

## Context

19 of the 26 places can be small or large: a castle of three to five floors, a tune of three to eight notes. Until now the size came from the four games. A child who plays only the story meets the smallest of everything for ever, and a child who is good at finding words gets a large castle without ever having carried a block.

A place can go badly after all: Mango does a piece when nobody does, and a wrong piece is a miss.

## Decision

### One size for each kind of movement

`Movement` exists already: touch, carry, wipe, stir, follow a line, listen. Each has one size of six steps (`Step`), and every place that can grow belongs to one of them.

| Movement | Places |
|---|---|
| Carry | bones, feeding, bridge, boats, castle, whales, rings, stall, feelings |
| Touch | piano, stars, lanterns |
| Wipe | digging, washing, guitar |
| Listen | drums, hidden sounds |
| Follow a line | the boat's way |
| Stir | paints |

The other seven places have one size. They tell nothing about a size, so they do not count. Without this rule the bakery alone would move *carry* up before the first castle.

A picture that helps the ear (what the dinosaur wants, which paints are needed) is about the word and not about the hand. It stays with the level of *Where is…?* in the language that is spoken.

### How it moves

| What happened in a place | What follows |
|---|---|
| Finished with nothing done by Mango and at most one miss | One time alone. Two of these in a row: one step up |
| Finished with two misses | Nothing moves, and the two times begin again |
| Mango had to do a piece, or a third miss | One step down, at once, and not more than one for each time a place is played |
| Left in the middle | Nothing more. A step down that came before stays |
| Finished by Mango without a single touch by a hand | Nothing. The times alone are neither counted nor lost |
| Mango did a piece before the first touch, and then somebody played | The same: nothing |

- A piece that rolls back is not a miss (ADR 329).
- Digging, washing, the guitar, the boat's way and the rings have no miss. There only Mango's help leads down.
- A touch on 🏠 or on a flag is not a touch in the place, and ✋ is. With a screen reader on, Android does not show us a finger, so there Mango's help always counts as asked for.
- Before a movement has a size of its own, it starts where the games stand now: *touch* and *wipe* with counting, *carry*, *follow* and *stir* with finding, *listen* with pairs, each from the lowest of the languages that are on. So nothing jumps on the day of the update.

### A place that was begun keeps its size

When a place is entered, its size is written down on the device (`begun`), and it is forgotten when the place is finished. So the size is the same when a language is changed, the tablet is turned, 🏠 is touched or the app is closed and opened again. A step up or down shows in the next place, never in this one. What lies where in it is dealt anew, as today.

Only a grown-up can end that: a size set or held by hand counts from the next time the place is entered.

### A child neither sees nor hears it

No word, number, pennant or sound tells of it, and Mango does the same whether it went up or down. The log says "a size moved by itself", not which and not which way.

### The grown-up's page

*How it is going* gets a card with one row for each movement. It says in plain words what stands there now, such as "✋ Carrying: size 4 of 6, a castle of 4 floors", and whether it moves by itself, has not begun or is held. − and + change it, and 📌 holds it.

**A hold wins over every rule**: nothing moves it, and it also replaces the size of a place already begun.

Starting the journey again forgets the places begun and keeps the sizes. Starting everything again takes sizes and holds away, and says so first.

### Where it is kept

With the levels, in the file that is in no Android backup, no report and no state dump. What is held, and at which size, goes into Totum's own backup beside the other choices of the kids' corner (`kidsheld.v1`), because a grown-up chose it. The levels held in the four games go with it: the same 📌 must not mean two things.

### The night market changes its movements

Four places in a row were "take one from the row and carry it".

- **Lanterns**: all hang on the rope already. Those that go on with the pattern are dark, and one lit lantern of each colour hangs below. Touch the colour that comes next, and the next dark one lights up in it. The rule (`Pattern`) stays.
- **Paints**: two pots are carried to the bowl as before. Then a finger stirs until the third colour is there, one to three turns. With a screen reader a double tap stirs.
- Stall and feelings stay.

A test names the first movement of every place and allows no two neighbours in a chapter to begin alike, except pairs it lists by name: patch and bakery, bones and feeding, bridge and boats, drums and hidden sounds, paints and feelings.

### More to meet

Six tunes instead of three, six star pictures instead of three (new: a rocket, a bell, a leaf) and eight ways for the boat instead of four. The words and pictures are there already. The tunes are our own.

### The largest must fit the smallest screen

The largest size of all 19 places is played to its end by a test on 360 × 640 and 640 × 360 dp, with animations and without. If one does not fit, its layout changes, or it gets smaller on every screen: the story is the same everywhere.

The pictures of that test changed one layout, the castle's. Its loose blocks lay under it, which left each floor 19 dp on the smallest screen and hung the castle in the air. The rule is now one for all loose pieces, `Bench`:

- Things about as high as they are wide lie beside the scene on a board clearly wider than it is high, and below it on any other. They need width.
- Low blocks need height, so they lie beside on every board. The scene has a third of the width there and the whole height, and a loose block is exactly as large as its place.

On the smallest screen each of five floors is only 15 dp narrower than the one below. So a block also has as many windows as the number the child hears for it, and so has its place in the outline: what is hard to see by size can be counted.

The nine other places with loose pieces were worked out for the nearly square board of 640 × 360 dp as well. With the pieces beside it, the scene would be smaller, often by half; only the bones with four pieces missing would be as large as now. So they stay as they were.

## What follows from it

- The rules are pure code in `lib/kids`. Tests play ten rounds of the story as a child who does well, one who struggles, one who changes in the middle, one who touches everything, and one who walked away.
- *Carry* has nine places in a round and *follow* one. So carrying grows up to four steps in a round, and following a line one step in two rounds.
- At many places only every second step can be seen, because a castle has three to five floors and there are six steps.
- An empty room costs nothing. Somebody who touched, went away and left the rest to Mango cannot be told from a child who needed help, and costs one step.

## Alternatives not taken

- **One size for the whole story.** A child who carries well may not follow a line yet.
- **A size for each place.** Each would be met once in a round, so nothing would grow for weeks.
- **Down only when a place is finished.** A child who gives up and leaves would never be helped.
- **Keeping the sizes in the backup as well.** They say how a child plays, and a few rounds bring them back.
- **Telling the child that it grew.** Then there is also a day on which it is told nothing.
