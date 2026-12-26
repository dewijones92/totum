---
title: Mango the otter is the mascot of the kids' corner, alive and everywhere in it
kind: adr
status: accepted
updated: 2026-12-26
---

# 300. Mango the otter is the mascot of the kids' corner, alive and everywhere in it

- Status: Accepted (Dewi, 26 Dec 2026, asked for a mascot and an adventure; the design is Claude's). No child has met it, and nobody has heard its squeaks or the sounds of things.
- Date: 2026-12-26
- Extends: [ADR 295](0295-one-long-journey-carries-what-the-child-made.md): Mango was only the friend at the end of the journey

## Context

The games had many friends and no face of their own. Mango waited at the last stop as a still picture.

## Decision

**One mascot, one place that decides what it does.** `Mango` in `:lib:kids` holds the mood, the joints and the drawing. A screen tells it what happened (`Happening`) and gives it a pen; it never says what Mango should look like.

- **`Heart`** turns happenings into a mood. Some moods last (listens, thinks, points, dances) and some pass (cheers, is curious, is surprised, slides, giggles). Left alone Mango juggles its pebble, yawns and sleeps. A touch anywhere on the screen wakes it and keeps it awake. What the game does by itself does neither. While it dances, no word and no quiet minute ends the dance; leaving the party does. If it was asleep already when the music began, it sleeps on until a touch. It points to the side where the thing lies, seen from where it stands, and stops when the step is done or the child touches something.
- **There is no sad, cross or waiting mood, on purpose.** When the child picks something else Mango is curious, from the first time on: the round itself says whether a pick was right, something else or neither (`Pick`), so no screen guesses it. That Mango cheers or is curious is not logged, because that would say how a child played. Nothing asks the child to come back: no streak, no reminder, no guilt.
- **`Rig`** gives each joint a spring. The tail and the scarf are the slowest, so they follow late. **`Bones`** makes places on the page of it, and knows what a finger touched.
- **`Pen`** has seven strokes. The app draws with a Compose pen. A test can draw the same Mango into a picture file, so movement can be looked at without a device.
- With less movement set in Android, Mango takes each pose at once and holds it.

**The dressing-up box** (`Wardrobe`): each stop of the journey gives one thing to wear or hold, and Mango puts it on. The box fills over two rides, which is how going further shows. Nothing is ever taken away. It is kept with the journey, so only on this device.

**Mango says the words.** In the games it stands where the dragon of ADR 285 stood, and a touch says the word again. A still picture of Mango, as in the grown-up's list of words, is drawn by the same code.

**Never two of it, and never in the way.** On a wide screen Mango stands in the free corner of every game. On an upright phone there is no free corner, so it peeks in from the edge for a second when something goes right, and is gone. It leaves that corner to the way out whenever Android has not pinned the app. At the party and on the flight it has its own seat, so nothing else on that screen draws it. At the party whoever sits nearer is drawn in front, so its tail covers nobody's face.

**Its voice** is squeaks and giggles made in code (`Squeak`), quieter than the words. The words that teach stay in the clear voices.

**Things have a sound** (`Noise`): the train toots when it leaves, an egg cracks, the oven rings, a piece of fruit and a pumpkin pop into place, a candle is puffed out, a whale splashes. All are made in code, last at most a second and are 6 dB quieter than the words. A sound that goes with a word is played before it by the same player, so no sound lies under a word. They go through `VoiceOfTheGames`, so an alarm or a call silences them too.

## Alternatives not taken

- **Recorded sounds of things**: each needs a licence that allows it and a credit. Animals' voices will need recordings; a toot and a crack do not.
- **An animation library with a designer's file**: one more dependency and a tool nobody here has, for one figure.
- **Pictures or a film for each mood**: it could not look at a finger, wear a hat or go from any pose to any other.
- **A second character as the mascot**: the journey is already about Mango.
