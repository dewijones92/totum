---
title: The train arrives in the meadow, and every visit to the kids' corner is a little different
kind: adr
status: accepted
updated: 2026-12-26
---

# 289. The train arrives in the meadow, and every visit to the kids' corner is a little different

- Status: Accepted (26 Dec 2026). The idea and the design are Claude's; the coordinating agent chose it for Dewi, who is away and had asked for the corner to be
  "very visually appealing" (decision 115). No child has played it.
- Date: 2026-12-26
- Amends: [ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md) (how a round ends, and which language comes first)

## Context

A full train drove off the screen and the four games were back. Where it went was never shown. And every visit began the same: sun, and Mandarin first,
because the languages always took turns from the first one.

## Decision

### The train arrives somewhere

When a round is full, the train stands for two seconds, so the last word can be heard. Then the land rolls past it: a river with a red bridge, and a hill
with a tunnel. Inside the hill the place becomes the meadow. There the passengers hop off and stand behind the train, under the four games.

- **A touch on one of them says its word again**, in the language of its round.
- **Never a collection.** At most six stand there, and fewer where six would be smaller than 64 dp each: the newest stay, the oldest make room. Nothing counts them,
  nothing is saved or logged, and all are gone when the games close. Whoever finds no room stays on the train.
- **Eight seconds from the last touch at most**: two standing, five rolling, one hopping. **A touch anywhere ends it at once**, with everybody in the meadow
  and the four games back. The grown-up's corner lies above it and works during it; it is the one spot whose touch does not skip.
- **With animations switched off in Android there is no journey.** The passengers are simply in the meadow.
- After *Count with me* one of the animals gets off, not ten. Railway wagons were counted (🚃) for which there is no word, so nobody gets off then.

### Every visit differs a little

- **The first language is picked at random** among those that are switched on, and then they take turns in their order as before. Nothing about it is
  stored. (ADR 285 had each visit start with the first language that is on.)
- **The weather is picked once a visit**: sun, light rain with a rainbow, snow with a snowman, or evening. When the phone is dark it is night, and rain and snow
  are at night too. The small worlds on the game tiles stay as they were, so that each tile still looks like itself.
- **Now and then something passes** far off: a butterfly, an aeroplane, a helicopter, a flying dragon, a whale. Ten seconds, then at least fourteen without.
- **It stays calm.** Nothing flashes, no thunder, a raindrop needs three to four seconds from top to bottom. With animations switched off rain and snow do not
  fall at all.
- **Nothing lies over what can be touched.** Rain, snow and whoever passes are painted into the landscape, behind the cards. A picture stands on its own card and a word on
  its own light label, so no weather changes how either looks. A test reads the contrast of the label over every colour of every place, weather and light.

### How it is made

One landscape, not a film: the layers that were there already move sideways at different speeds (`Travel`), so the far hills go slower than the
flowers. All pictures were in the app already. While the train is inside the hill the scenery is exchanged, and the journey ends exactly where the chooser's own
scenery stands, so nothing jumps. The positions are read while drawing only (ADR 61).

MEASURED_HERE

## Alternatives not taken

- **A sound for the train**: waits until somebody can listen to it.
- **The passengers kept between visits**: that is a collection, which asks a child to come back for more.
- **Weather by the real sky**: needs the internet and a place.
- **Weather on the game tiles**: a snowy tile would no longer look like the game a child knows.
