---
title: One long journey carries what the child made from stop to stop
kind: adr
status: accepted
updated: 2026-12-26
---

# 295. One long journey carries what the child made from stop to stop

- Status: Accepted (Dewi, 26 Dec 2026, asked for something bolder; the story and the design are Claude's). No child has played it.
- Date: 2026-12-26
- Amends: [ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md): the first screen is now a map, and the four games are one place on it

## Context

Each of the four games ends after a few minutes and leaves nothing behind. A young child likes to make something, and to see it again.

## Decision

Mango the otter is visiting, and has a birthday soon. We take Mango home, to an island over the sea, and bring the cake. So Mango rides along from the map to the party.

- **The map is the first screen.** Five places: the four games (always open), the pumpkin patch, the bakery, the plane, the party. The next one glows and breathes. A touch rolls
  the engine there. A place that was not reached yet does not open, and the next one wobbles instead.
- **One thing travels, `Luggage`**: the friends who got on, and the cake exactly as the child made it, with every line of icing. Each stop reads it and adds to it.
- **Pumpkin patch**: drive the tractor with a finger to the pumpkin and to two animals. Then a small, a middle and a big pumpkin go onto wagons of three sizes.
- **Bakery**: crack three eggs, stir three times round, push it into the oven, paint with icing, lay fruit on it, put on the candles.
- **The plane** flies by itself for about twenty seconds, with Mango at the front and the friends in its windows, from the castle to the island. A whale says its word when touched.
- **The party**: everybody stands behind the table. A finger wipes the candles out and they are counted. Then all dance.
- **After the party the next ride begins**: other animals, another number of candles from one to five, never the same twice running. The last cake stands on the map as a sticker.

### How it helps without words

- Nothing is wrong and nothing runs out. What is carried to the wrong place rolls back, without a sound.
- After 8 seconds without a touch a hand shows the gesture. After twice, the stop does that one step by itself. The free parts (icing, fruit, dancing) and the plane have a small train to touch, which goes on.
- Everything that is dragged can also be tapped, so TalkBack and small fingers can do it too.
- The languages, the flags, the written words and the dragon are those of [ADR 293](0293-the-kids-games-change-language-at-a-touch-and-show-their-words.md). Each stop is in the next language, unless one was chosen on the map.

### What is kept

The journey is kept on this device after each step of the cake and after each stop, so a child can stop anywhere. It has a file of its own, which is in no backup of ours or of Android and in no state dump. A report says only which stop the train is at.
It holds no name. A passenger is `Passenger.Ours` or `Passenger.Own`, and of an own one only a number; nothing makes an own one yet.
A cake made at the bakery before the train is there waits for it: the train does not move, and when it comes the child goes on with that cake.
A cake is at most 3,000 points of icing and 40 fruits, so that it stays small enough to keep.

### The pictures

The otter, the castle, the island, the temple, the barn, the pumpkin, the plane, the oven and the rest are our own drawings (`tools/kids-pictures/own.py`). None shows a real building or a character of any programme.
Food, animals and people are Fluent Emoji as before.

### The sounds

The words are said by the same voices as before. One that a grown-up switched off is written but not said, also when counting; one that the family recorded is said (`KidsSettings.sounds`, one rule for the games and the journey). **Nobody who speaks the languages has listened to any of it.** There is no music in this part.

## Alternatives not taken

- **The journey as a fifth game among the four**: its stops would be hidden behind one card, and what was made could not be seen from the first screen.
- **A stop that ends after a time**: a child who is painting would be interrupted.
- **Keeping it in the backup**: a half painted cake is worth little on another device, and nothing about how a child plays leaves this one.
