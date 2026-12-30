---
title: The train arrives in the meadow, and every visit to the kids' corner is a little different
kind: adr
status: accepted
updated: 2026-12-26
---

# 289. The train arrives in the meadow, and every visit to the kids' corner is a little different

- Status: Accepted (26 Dec 2026). The idea and the design are Claude's; the coordinating agent chose it for Dewi, who had asked for the corner to be
  "very visually appealing" (decision 115). No child has played it.
- Date: 2026-12-26
- Amends: [ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md) (how a round ends, and which language comes first)

## Context

A full train drove off the screen and the four games were back. Where it went was never shown. And every visit began the same: sun, and Mandarin first,
because the languages always took turns from the first one.

## Decision

### The train arrives somewhere

When a round is full, the train stands for a second and the pictures fade away, while the last word is heard. Then the land rolls past it: a river with a red
bridge, and a hill with a tunnel. Inside the hill the place becomes the meadow. There the passengers hop off, one after another.

- **The train is the star of its journey.** The view goes close to the engine, so that the driver's window is large, and the rails lie higher up. A child therefore
  does not see every wagon all the time. At the bridge the view draws back, and all of them are there. In the meadow it shows the engine and three wagons.
- **The passengers stand large in the meadow**, in two rows. Those from wagons further back come hopping in from the side. When the games come back everybody steps
  into one smaller row above the train, 64 dp or more each. After a round with many wagons the first screen shows the engine and three as well, so the train is as large as ever.

- **A touch on one of them says its word again**, in the language of its round.
- **Never a collection.** At most six stand there, and fewer where six would be smaller than 64 dp each: the newest stay, the oldest make room, and turning the phone upright shows fewer as well; they are back when it is turned again. Nothing counts them,
  nothing is saved or logged, and all are gone when the games close. Whoever finds no room stays on the train.
- **Eight seconds from the last touch at most**: 1.4 standing and fading, 4.9 rolling, 1.7 hopping. **A touch anywhere ends it at once**, with everybody in the meadow
  and the four games back. The grown-up's corner lies above it and works during it; it is the one spot whose touch does not skip. Only a new press counts: a finger
  that was on the screen before the train left does not end the journey, nor does lifting it, nor another tap on the last picture.
- **With animations switched off in Android there is no journey.** The passengers are simply in the meadow. The journey reads that setting itself.
  Compose was seen to keep the speed the app had started with, so that the train was there after 0.4 seconds once animations had been switched on again.
  Known limit: rain, snow, clouds, the train and its passengers go by the setting, but a card that hops or turns and the pictures fading away go by
  Compose, and are at once until Totum is started again.
- **After *Count with me* everybody gets off too**, up to six, and each says its own number: five ducks in the meadow say one to five. So the railway wagons (🚃), for
  which there is no word, have something to say as well. (An earlier design let one duck off, and no wagon; a train that had just been filled with five then
  arrived with one.)

### Every visit differs a little

- **The first language is picked at random** among those that are switched on, and then they take turns in their order as before. Nothing about it is
  stored. (ADR 285 had each visit start with the first language that is on.)
- **The weather is picked once a visit**: sun, light rain with a rainbow, snow on the trees with snowmen along the journey, or evening. When the phone is dark it is night, and rain and snow
  are at night too. The small worlds on the game tiles stay as they were, so that each tile still looks like itself.
- **Now and then something passes** far off: a butterfly, an aeroplane, a helicopter, a flying dragon, a whale. Ten seconds, then at least fourteen without. Only on the first screen and on the journey, never during a round, and
  below the strip where the name, the house and the language are.
- **It stays calm.** Nothing flashes, no thunder, a raindrop needs three to four seconds from top to bottom. With animations switched off rain and snow do not
  fall at all.
- **Nothing lies over what can be touched.** Rain, snow and whoever passes are painted into the landscape, behind the cards. A picture stands on its own card and a word on
  its own light label, so no weather changes how either looks. A test reads the contrast of the label over every colour of every place, weather and light.

### How it is made

One landscape, not a film: the layers that were there already move sideways at different speeds (`Travel`), so the far hills go slower than the
flowers. All pictures were in the app already. While the train is inside the hill the scenery is exchanged, and the journey ends exactly where the chooser's own
scenery stands, so nothing jumps. The positions are read while drawing only (ADR 61).

### A phone that cannot keep up

The phone itself says how long each picture took (Android's `FrameMetrics`). `Pace` keeps two numbers for the first screen, the journey and a round: how many
of a hundred pictures were late (over 34 ms), and the longest. They go into a report as `kids.pictures.*`. They are shares on purpose: a count of pictures
would tell how long a child played, and nothing here may (ADR 285).

When 40 of 100 pictures were late over a stretch of 90 while it rained or snowed, it stops falling for the rest of that visit. The clouds and the white land stay.
[ADR 360](0360-the-child-drives-the-train-and-what-was-made-stays.md) lets the same check make a ride simpler.

Measured on CI's emulator, which has no graphics chip, so painting there says nothing about a phone. What the app's own thread needs for one picture can be
compared (middle value, and what 90 of 100 stay under):

| | The four games | The journey | The meadow |
|---|---|---|---|
| ☀️ Sun | 3.1 / 7.6 ms | 3.4 / 15.5 ms | 4.5 / 14.0 ms |
| 🌧️ Rain, twice | 4.0 / 13.4 and 4.2 / 14.1 ms | 3.2 / 8.9 and 2.7 / 9.4 ms | 4.2 / 11.7 and 3.6 / 22.7 ms |
| ❄️ Snow | 2.5 / 8.1 ms | 2.7 / 11.6 ms | 2.5 / 7.0 ms |

In that run the journey and the rain cost no more than the first screen. In two other runs one of two equal rainy visits had bursts of slow pictures (90 of 100
under 54 and 60 ms, the other visit 21 and 19): they come and go without a change here, and why is not known. Whether it runs smoothly on a weak phone nobody has seen yet; `Pace` is there to tell.

### An alarm on the way

It rings over the journey, can be stopped, and the games are back afterwards, still locked. Measured there with six alarms each, from the moment Android could
give one at the earliest until the app had it: 7 to 20 ms with the games still, 180 to 370 ms with everything moving. A message to the app's own thread waited 0.42 s
at most. (Android gives no app an alarm less than five seconds after it was set. A test that asks for one sooner sees it "late".)

## Alternatives not taken

- **A sound for the train**: waits until somebody can listen to it.
- **The passengers kept between visits**: that is a collection, which asks a child to come back for more.
- **Weather by the real sky**: needs the internet and a place.
- **Weather on the game tiles**: a snowy tile would no longer look like the game a child knows.
