---
title: The kids' games wait for a small hand, and show what they mean
kind: adr
status: accepted
updated: 2026-12-29
---

# 329. The kids' games wait for a small hand, and show what they mean

- Status: Accepted (the full game was asked for by Dewi on 28 Dec 2026; the design is Claude's). No child has played it yet.
- Date: 2026-12-29
- Builds on: [ADR 316](0316-the-kids-corner-is-one-story-that-gives-the-rainbow-its-colours-back.md) (whose glow this replaces with a ring), [ADR 318](0318-the-kids-story-ends-with-a-festival-made-of-what-the-child-did-and-the-next-ride-differs.md)

## Context

The 26 places were filmed for their first seconds and looked at as a beginner would. Five things got in the way:

- The sign lay over the thing it pointed at. A yellow wash made a red pot orange, in a game about colours.
- The hand came while the word was still being said, and after that nothing was said again, however long a child looked on.
- A piece had to be carried nearly all the way. One let go halfway rolled back and counted as a mistake.
- For its first seconds the flight had one thing to touch: the button that ended it.
- At the castle nothing showed what to build or where. At the wash the word was *soap*, and there was no soap.

## Decision

### The sign is a ring round the thing

`Helping` takes a `Ringed`: what the ring goes round. The ring is as large as that thing, lies outside it and has a dark, a light and a yellow line, so it is seen on any ground. Nothing is laid over the thing. The thing itself swells a little (`swelling`).
With animations off, both stand still. The hand is a share of the board, between 64 and 140 dp.

### The voice and the hand take turns, and Mango asks again, but not for ever

- The hand waits until nothing sounds, and Mango waits until the hand has shown its movement.
- With nobody touching, Mango asks again after 6 seconds of quiet, then after 14 and 28 more, and then goes quiet until somebody touches the screen (`Guide.ASKS_AFTER_MS`). The four games follow the same rule.
- That holds at every step where something is left to do, also at the first steps, at each step of the bakery and while the party dances and 🚂 waits. Where a step asks for no word of its own, Mango says what is being made or looked for: the cake, the rainbow, red, the guest of the next bud.
- An ask is no help: it moves no level and no size. A piece that Mango does after the child has begun still counts as help ([ADR 352](0352-the-kids-story-grows-with-the-child.md)).
- `SoundsInTurn` is the one queue: a word that has begun is said to its end, also when a child acts in the middle of it. The sound of a touch comes at once. Of all that waits only the newest is said.
- It is silent at once when the app leaves the screen, when the evening comes and when the visit ends. A tune or a row of beats is waited for to its end, like a word. Only one sound that lasts over 10 seconds is not (none of ours does), so the hand comes also when the voice hangs.

### Halfway is far enough, when it means one place

`Aim` in `:lib:kids` answers one question: which place does a piece mean that was carried from here and let go there? If the direction clearly means one open place, the piece goes there by itself. If two places are possible, it rolls back, nothing is said and it is no miss.
A wrong place stays wrong, reached or halfway: `Aim` knows only the places and never which one is right.

On a wide screen the bench stands beside the places, and several of them lie almost in one line. There halfway is not clear until one place is left, so a piece has to be carried nearer.
On the way to a far place a piece also passes over a nearer one. If it is let go there while the finger may still have been going farther (`Aim.sure` is false), it is taken only when it belongs there. When it does not, it rolls back and nothing is counted, because nobody can tell which place was meant.

While a piece is on its way by itself (0.4 seconds), another piece or Mango's help can change what is asked. The piece is judged by both moments: if its place has moved, or it fits now and did not when it was let go (or the other way round), it rolls back and nothing is counted. So a floor of the castle never lands where the next one goes, and two right pots thrown one after the other are both poured. A piece let go while another is still on its way is taken when it fits. When it does not, it rolls back and nothing is counted, because what is asked next is not settled yet.

### The flight is something to do

The plane loops the loop at a touch. Three clouds with a face and two whales come by, one after the other, slowest in the middle. They come up and go down inside the board, so none of them is ever under 🚂 or 🏠: a child who reaches for a whale must not end the flight. On an upright screen 🚂 stands higher for that. 🚂 comes halfway through the flight. 🏠 is there all the time, and with a screen reader 🚂 is there from the start.
With animations off the flight used to be over at once. Now it stands still at each of the five things for its share of the time. It ends by itself as before.

### What is being made is shown, and with what

The castle is outlined floor by floor in dark dashes on a light line: a shape, not only a paler colour. Each floor takes the place of its outline. At the wash a soapy sponge lies beside the mud and goes under the finger. Both are our own drawings.

## What follows from it

- `Carried` asks `Landing` for everything that can be carried. A new place says which goals it has, and gets halfway with it.
- A child who drops a piece early gets it placed. That also means a careless push in the right direction counts. In these games that is no harm: nothing is graded there.
- No new spoken words. The two new names, for the plane and a cloud, are for a screen reader.

## Alternatives not taken

- **A brighter wash or a spotlight.** Both change the colours a child is asked for.
- **Asking again for as long as nobody answers.** A tablet that was put down would talk to an empty room.
- **Sending an unclear piece to the right place.** The game would then answer for the child.
- **No way on during the flight.** A grown-up who has to go should not have to wait for it.
