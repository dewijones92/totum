---
title: The kids' games remember on this device how it goes, and a visit can end with an evening
kind: adr
status: accepted
updated: 2026-12-26
---

# 306. The kids' games remember on this device how it goes, and a visit can end with an evening

- Status: Accepted (Dewi, 26 Dec 2026: "Would be good if the kids section admin bit has level view and level reset etc etc."; the design is Claude's). No child has played it.
- Date: 2026-12-26
- Changes: [ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md), which kept and counted nothing about how a child plays. On this device, and only there, that is no longer so.

## Context

Every round began at the easiest again. A child who knew all the animals was still asked for one of two pictures, and a grown-up could not see or change any of it.

## Decision

**Four levels for each game, in each language that game is played in.** Pairs has no language, so it has one level. The numbers stand in one table, `Ladder`, and the tests read the same table.

| Level | Where is…? | Count with me | Pairs | Tap and hear |
|---|---|---|---|---|
| 1 | 2 cards | 3 | 2 pairs | 2 new words in a round |
| 2 | 3 cards | 3 to 5 | 3 | 3 |
| 3 | 4 cards | 4 to 7 | 4 | 4 |
| 4 | 4 cards of one kind | 5 to 10 | 6 | 6 |

- **Up** after two easy rounds in a row (three for the first Pairs). Easy is at most one second try, and none at all where touching anything often comes out right.
- **Down** after a round in which more than half needed a second try.
- **Quick at the start**: in the first six rounds one round without a second try is enough, but only where luck rarely gives one. So a device that is new to a child who knows the words catches up fast.
- **Tap and hear** cannot be done wrong, so it goes up by words heard and never goes down by itself.
- A round that changed its language, or that was left, moves nothing.
- Touching everything for fun must not climb. A test plays forty rounds of random touches with fixed seeds.
- A level that needs more than the words that are on uses what there is. No game gets stuck.

**What is kept**: the levels, and for each word whether it was heard and whether the last five searches found it at the first try. No totals, minutes, days in a row or charts. A round tells what happened as an `Effort`; `Progress` decides what follows. It is kept under a driver's key, though there is one driver now.

**It stays on this device.** It has its own file, which is in no backup of Android's or Totum's, no report and no state dump. A log line says that a level moved, never which. A new device begins at the first level, and the page says so. (Since [ADR 352](0352-the-kids-story-grows-with-the-child.md) what a grown-up holds with 📌 is in Totum's own backup; how a child plays still is not.)

**The grown-up's page is six groups**: how it is going, games, languages and words, how long a visit lasts, start again, credits. *How it is going* shows the levels as pennants with − and +, a 📌 to hold one, and the words as facts: "found at the first try 4 of the last 5 times". A word can be heard there, practised more (eight for each language) or left out.

**Start again** is for a game, a language, the journey or everything. It says first what goes and what stays. The words to practise always stay, as a grown-up chose them, and that list has its own way to be emptied.

**A child sees only pennants.** One hangs over a game for every level climbed in any language, up to nine. None is taken down by playing, a game without one shows no empty place, and they are nothing to touch. Mango slides for a new one.

**A visit can end after 10, 20 or 30 minutes.** The default is no limit. The round or the stop is finished first. Then night falls, Mango yawns and sleeps, the engine stands in its shed and the passengers lie under blankets. A touch says "good night" in the language that was played, and Mango sleeps on. Nothing asks the child to go on and no clock is shown.
The way out for the grown-up and an alarm work there as everywhere.

Nobody who speaks these languages has listened to the three clips of "good night" either.

## Alternatives not taken

- **Stars, points or a chart**: they ask for more, and ADR 285 rules them out.
- **One level for all languages**: a child can count to ten in one and meet the numbers in another.
- **Down after any mistake**: a level that jumps about looks broken to the grown-up who watches it.
- **Keeping it in the backup**: how a child plays should not leave the device, and a few rounds bring it back.
- **Closing the games when the time is over**: the child would be in the app, or outside the lock, with nobody there.
- **A clock or a countdown**: a child who cannot read learns only that something is about to be taken away.
