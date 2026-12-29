---
title: The kids' story ends with a festival made of what the child did, and the next ride differs
kind: adr
status: accepted
updated: 2026-12-28
---

# 318. The kids' story ends with a festival made of what the child did, and the next ride differs

- Status: Accepted (the full game was asked for by Dewi on 28 Dec 2026; the design is Claude's). No child has played it yet.
- Date: 2026-12-28
- Builds on: [ADR 316](0316-the-kids-corner-is-one-story-that-gives-the-rainbow-its-colours-back.md), [ADR 317](0317-each-chapter-of-the-kids-story-is-a-world-with-its-own-map.md)

## Context

Three of the six colours of the rainbow had a world. The story had no end yet, and the things to do were mostly carrying, wiping and touching. Music, listening, drawing, patterns, mixing and feelings were missing.

## Decision

### Three more worlds, twelve more things to do

| World | Stop | What the hand or the ear does |
|---|---|---|
| 🎸 The music meadow (green) | 🎹 Rainbow piano | touch the key that is shown, note by note; then five notes of one's own |
| | 🎸 Guitar | stroke across the strings and count the strums |
| | 🥁 Echoing drums | listen to a beat and play it back |
| | 🔔 Who sounds like this? | hear a hidden sound and choose the instrument |
| 🐳 The sea and the sky (blue) | 🐟 Hungry whales | as many fish as a whale asks for |
| | ⛵ The way of the boat | draw along a dotted line |
| | ✈️ Plane and rings | steer up and down; a ring waits until the plane is there |
| | ⭐ Joining the stars | numbers in their order, and a picture appears |
| 🏮 The night market (purple) | 🍎 Fruit stall | so many of this fruit |
| | 🏮 Row of lanterns | go on with a pattern of colours |
| | 🎨 Mixing paints | two colours make a third |
| | 😢 Friends and feelings | what helps somebody who is sad, sleepy or hungry |

Each rule is small and in `lib/kids`. What they share on the screen is shared in code too: `Followed` (a finger that is followed: strings, boat, plane, rainbow, fireworks), `Struck` (what sounds the moment it is touched), `Offering` and
`Serves` (goods on the bench that never run out), `Beads` (how far a tune or a beat is).

### Nothing here can be done too late or wrongly

- A ring and a whale wait. No stop measures time.
- Every key and every drum sounds, also one that was not asked for: it is music, not a mistake. Another beat plays the pattern again from its start, and nothing that was done is lost. Whoever asks to hear it again begins it again too, and that is no slip.
- The train over the rainbow counts as over when the finger is nearly at the end (93 %), so a finger that is lifted a little early does not miss the finale.
- Another instrument lets itself be heard, and then the hidden one comes again, so the two can be compared.

### What the game does by itself waits for the voice

A word and the sound before it have no fixed length: a Mandarin word can be twice as long as the English one, and the family records its own. So the next hidden sound, a beat that comes again, the next word of a scene and the end of a place do not come after a
fixed time alone. `KidsVoice.sounding` says whether anything still sounds or waits, `settles` waits for its end and a breath more, and after 10 seconds the game goes on whatever the voice says. A child's own touch is answered at once, also in the middle of a word.

### Music that is made is kept, and the tune is silent there

The five own notes are kept with the journey (`Voyage.melody`), play in the album and carry the fireworks. A stop that makes its own music has no tune under it (`makesItsOwnMusic`): two musics at once would hide both. Who has no own tune yet hears a small one of ours.

### The festival is the end

When the rainbow is whole the train drives over it (🌈), and a guest from each world gets on. Then the child lights six fireworks (🎆) in the evening sky. Each plays the next note of the own tune. Everything that was made stands beneath: the child's own cake, the castle,
the dinosaur, the guitar, the whale. The last closing scene says *well done*. The festival has two places and no colour of its own.

### And then a new round that differs

The rainbow stays whole. Now gold stars come onto its bands as the train goes on, so there is again something to see growing. When a world closes once more, a light runs along its colour, which stays full. The worlds are in snow on the second ride, in the evening on the third, in the rain with a rainbow on the fourth, and then in the sun again.
Tunes to play, ways of the boat, pictures in the stars, what hatches and who visits change with the ride; counts, patterns and colours are drawn anew each time.
In the worlds it does not snow or rain, the land only looks like it: falling flakes over a moving stop would cost pictures on a weak tablet.

## What follows from it

- Twenty-six stops with their own movement or thought, in seven chapters. One test plays them all, from the first start to the finale and into the next ride.
- Tests hear: the echo and the hidden sound are found from what the voice was given to play, as a child finds them.
- The instruments are made on the device like the tunes, so the sounds of the new worlds add nothing to the app's size.

## Alternatives not taken

- **Notes that fall and must be hit in time**, and rings that fly past. They make a clock, and with it a way to lose.
- **A free piano without a tune to follow.** A child who does not know what to do first needs one key that glows; the free part comes right after.
- **A finale with something new to earn.** The end shows what is there already.
