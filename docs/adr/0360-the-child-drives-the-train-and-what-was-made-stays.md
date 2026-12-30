---
title: The child drives the train, and what was made stays to play with
kind: adr
status: accepted
updated: 2026-12-30
---

# 360. The child drives the train, and what was made stays to play with

- Status: Accepted (part of the full game Dewi asked for on 28 Dec 2026; the design is Claude's). No child has played it.
- Date: 2026-12-30
- Builds on: [ADR 316](0316-the-kids-corner-is-one-story-that-gives-the-rainbow-its-colours-back.md) (the story), [ADR 317](0317-each-chapter-of-the-kids-story-is-a-world-with-its-own-map.md) (its worlds) and [ADR 329](0329-the-kids-games-wait-for-a-small-hand-and-show-what-they-mean.md) (the hand and the ring).

## Context

The train is the thread of the whole story, and the child never drove it: it slid over the map for a second and a half. And whatever a child made was gone three seconds after the last piece. The castle, the dinosaur, the clean train: one look, and the map was back. Making something was a task to finish, not something to have.

## Decision

### 🚂 A real ride to each new place

A touch on the next place, or on 🚂 when a place is done, begins a ride through the world the train is going to. The train is large and seen from the side. The child is at the window of the engine, Mango in the first wagon, and what was made earlier on the wagons behind.

| What the child does | What the train does |
|---|---|
| Touches anywhere | A push: it goes faster for a while |
| Leaves a finger, or the whole hand, on the glass | It keeps going, at about a third of a screen each second. More fingers change nothing |
| Nothing | It rolls on slowly by itself |

It never races, never falls over and never goes back. The rules are in `Drive` (`:lib:kids`), without a screen.

On the way it meets three things out of six:

| | What it is | What a touch does |
|---|---|---|
| 😴 A sleeper | An animal asleep on the track. The train stops | A toot wakes it, it hops aside |
| 🚏 A halt | A friend on a platform, beside the flag of the language that is on. The friend says hello in it | The friend gets on, and its word is said |
| 🌉 A lake | A bridge, and a swimmer below | It leaps |
| 🕳️ A tunnel | It is dark, and lights grow as the train passes | |
| 🐦 A flock | They sit on the track and fly up in front of the train, or earlier at a touch | |
| 💦 A puddle | It splashes | |

- **Only a sleeper and a friend are waited for.** The hand shows what to do and Mango does it for a child who only looks, as everywhere else.
- **Never the same three in the same order.** `Ride` lists all orders in which two stopping things are not neighbours (80 for three things, 28 for two) and goes through them in steps, so that two rides after one another do not begin alike. A halt after a tunnel lies further on, or the friend would wait inside it. Who is met changes too, and each world has its own animals.
- **A way that was driven before is shorter**: two things and not three.
- **It is no test.** Nothing on the way is right or wrong, nothing is counted, and no size of [ADR 352](0352-the-kids-story-grows-with-the-child.md) moves. The words are said and not asked: whoever sleeps, waits, swims or flies up is named once, after the sound and never over another word, and the label keeps the last name.
- **Leaving it out**: a small round picture of the place, top right beside 🏠, goes straight there. So does a second touch on the place on the map while the train still rolls. Neither blinks nor moves.
- **The way to the party stays a flight.** The aeroplane is a ride already.
- **The time of a visit** runs on during a ride. The good night comes when the train has arrived, never on the way, and the place waits for the next visit.
- **Without animations** nothing rolls: each touch goes on to the next thing. A screen reader has one button that drives to it.

### 🏰 What was made stays to play with

When a place is done, everything in it answers a touch, and nothing is asked any more: bones hop, the dinosaur stomps, the castle has friends behind its windows, the train crosses the bridge again and blows bubbles when it is clean, boats splash, the piano, the guitar and the drums play what one likes, more fireworks go up.

🚂 appears in the corner about three seconds after the last piece. It is the child who ends a place:

| Quiet for | What happens |
|---|---|
| 8 seconds | The hand points at 🚂, with the ring round it |
| 10 seconds more | It points once again |
| 8 seconds more | The train leaves by itself, to the map |

Every touch starts this anew, so a child who plays is never taken away, and one who only looks has about half a minute and sees the hand twice first. A touch on 🚂 leads into the next ride. When the time of the visit is over the place closes as it did before.

What was made is kept the moment it is done, not when the train leaves. 🏠, an empty battery or a closed app lose nothing.

The hand points at 🚂 at the other places that wait for it as well: the icing, the fruit and the dance at the party. There it waits 20 seconds, because the hand shows how to decorate first.

One seam: `rememberWayOn` keeps, waits and leaves, `Toys` makes a made thing answer, and `OnWithTheTrain` draws 🚂 and its hand. No place has a rule of its own.

## How smooth it is

On a ride the whole landscape moves for as long as it lasts, so it was measured on CI's emulator against the flight of the story, which
moves as well. The limit was set before: the slowest tenth of the pictures may take 1.25 times what the flight takes, and at most 5 in 100 more may be late (over 34 ms).

| | The flight | The rides | Within the limit |
|---|---|---|---|
| What the app's own thread draws for one picture, slowest tenth | 0.65 to 0.71 ms | 0.62 to 0.76 ms | yes |
| Late pictures | 18 to 20 in 100 | 67 to 75 in 100 | **no** |

The emulator has no graphics chip, so its processor paints every point of every layer. How many pictures are late on a real tablet is not known, and
these numbers do not say. The first reports from real devices decide.

So the picture makes itself simpler where it has to. `Pace` already decides whether a device is too slow for rain and snow ([ADR 289](0289-the-train-arrives-in-the-meadow-and-every-visit-differs.md)): 40 late
pictures in 100 over a stretch of 90. The same check now looks at a ride as well. There is one answer, `keepsUp`, for both, so a device that was too slow for
the rain also gets the simpler ride, and the other way round.

- **What is left out:** the far hills and the trees behind stand still, each painted once and kept as a picture. The near ground, the flowers, the
  train and everything that is met still move.
- **When:** only while the train stands, at the start of a ride or at a sleeper or a friend. The hills stay exactly where they are, so nothing jumps.
- **For how long:** until the kids' corner is closed. It never switches back during a visit.
- **What a report says:** `kids.pictures.ride` has the late share of the rides, and `kids.pictures.simpler` is there only when the picture was made simpler, with where that was.

## What was not chosen

- **Steering, points or a speed that must be right.** A child would have to be good at it, and the ride is what lies between two tasks.
- **A ride that waits until somebody pushes.** A child who looks out of the window would be stuck.
- **A button to leave the ride out at the bottom of the screen**, where a hand rests.
- **Keeping a place open for ever.** Most children need to see that the story goes on, and a tablet that is left alone must go quiet.

## Consequences

- A chapter takes longer: about 20 seconds for a ride with a finger on the glass and 45 without a touch.
- The landscape is `Scenery` of the four games, with a longer way. There is no second one.
- Later: [an island where everything that was made is kept](../todos/an-island-with-everything-the-child-made.md), and [a landscape that answers a touch](../todos/the-landscape-answers-a-touch.md).
