---
title: Mango the otter is the mascot of the kids' corner, alive and everywhere in it
kind: adr
status: accepted
updated: 2026-12-26
---

# 300. Mango the otter is the mascot of the kids' corner, alive and everywhere in it

- Status: Accepted (Dewi, 26 Dec 2026, asked for a mascot and an adventure; the design is Claude's). Not built whole yet, and no child has met it.
- Date: 2026-12-26
- Extends: [ADR 295](0295-one-long-journey-carries-what-the-child-made.md): Mango was only the friend at the end of the journey

## Context

The games had many friends and no face of their own. Mango waited at the last stop as a still picture.

## Decision

**One mascot, one place that decides what it does.** `Mango` in `:lib:kids` holds the mood, the joints and the drawing. A screen tells it what happened (`Happening`) and gives it a pen; it never says what Mango should look like.

- **`Heart`** turns happenings into a mood. Some moods last (listens, thinks, points, dances) and some pass (cheers, is curious, is surprised, slides, giggles). Left alone Mango juggles its pebble, yawns and sleeps. A touch wakes it.
- **There is no sad, cross or waiting mood, on purpose.** When the child picks something else Mango is curious. Nothing asks the child to come back: no streak, no reminder, no guilt.
- **`Rig`** gives each joint a spring. The tail and the scarf are the slowest, so they follow late. **`Bones`** makes places on the page of it, and knows what a finger touched.
- **`Pen`** has seven strokes. The app draws with a Compose pen. A test can draw the same Mango into a picture file, so movement can be looked at without a device.
- With less movement set in Android, Mango takes each pose at once and holds it.

**The dressing-up box** (`Wardrobe`): each stop of the journey gives one thing to wear or hold, and Mango puts it on. The box fills over two rides, which is how going further shows. Nothing is ever taken away. It is kept with the journey, so only on this device.

**Its voice** is squeaks and giggles made in code (`Squeak`), quieter than the words. The words that teach stay in the clear voices.

## Alternatives not taken

- **An animation library with a designer's file**: one more dependency and a tool nobody here has, for one figure.
- **Pictures or a film for each mood**: it could not look at a finger, wear a hat or go from any pose to any other.
- **A second character as the mascot**: the journey is already about Mango.
