---
title: The kids' games climb six levels, answer clearly and put the child in the scene
kind: adr
status: accepted
updated: 2026-12-27
---

# 307. The kids' games climb six levels, answer clearly and put the child in the scene

- Status: Accepted (Dewi, 27 Dec 2026: asked for more levels and educational depth, clearer right/wrong feedback, warm carrot-and-stick dynamics, and the child's own picture riding the train, flying the plane and joining the journey). No child has played it yet.
- Date: 2026-12-27
- Amends: [ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md),
  [ADR 290](0290-the-driver-of-the-train-stays-on-this-phone.md),
  [ADR 295](0295-one-long-journey-carries-what-the-child-made.md),
  [ADR 300](0300-mango-the-otter-is-the-mascot-of-the-kids-corner.md),
  [ADR 306](0306-the-kids-games-remember-on-this-device-how-it-goes.md)

## Context

Four levels topped out quickly for a four-year-old, misses felt too similar to right taps, nothing celebrated clean first-try runs on the vehicles, and the child's own face appeared only on the game chooser and the games' locomotive.

## Decision

### Six educational levels in one `Ladder`

`Step` grows cleanly from four steps to six (`FIRST` through `SIXTH`) across all four games without adding any new audio or image blobs:

| Level | Where is…? | Count with me | Pairs | Tap and hear |
|---|---|---|---|---|
| 1 | 2 cards | 3 | 2 pairs | 2 new words (8 to open) |
| 2 | 3 cards | 3 to 5 | 3 pairs | 3 new words (10 to open) |
| 3 | 4 cards | 4 to 7 | 4 pairs | 4 new words (10 to open) |
| 4 | 4 cards of one kind | 5 to 10 | 5 pairs | 5 new words (10 to open) |
| 5 | 5 cards of one kind | two groups, 4 to 8 | 6 pairs | 6 new words (12 to open) |
| 6 | 6 cards of one kind | two groups, 6 to 10 | 6 pairs of one kind | 6 new words |

- **Two-group counting (Levels 5–6)** deals two distinct items (`thing` + `secondThing`, split cleanly with at least 2 in each group and distinct card tints) so a child practises counting-on and combining two groups up to ten in Mandarin, Welsh and English.
- **Same-kind discrimination** extends *Where is…?* to 5 and 6 cards of one category (preferring sets large enough to stay pure) and brings same-category memory matching to Level 6 of *Pairs*.
- Low screens still cap *Pairs* at 4 pairs (`stepThatFits` clamps across all six steps).

### Clear right and wrong feedback

- **Right tap**: bright green ✓ badge (`KidsRight`), green border glow, golden star burst, cheerful ascending synthesized chime (`Noise.CHIME`, 6 dB quieter than words) before the spoken word, and Mango cheering (peeking in on upright phones too).
- **Wrong tap**: warm red-amber ✕ badge (`KidsTryAgain`), soft horizontal wobble, gentle dimming of tried wrong cards so choices narrow, soft wooden double-tap (`Noise.NUDGE`) before the spoken cue, and Mango tilting curiously (peeking in on upright phones too).
- **Gentle hint after two misses**: on a *Where is…?* question with two or more misses, the right card glows with a pulsing golden halo (`HintHalo`) so the child learns the match without frustration.

### Warm carrot and gentle stick (on-device only)

- **In-round streak stars (`RoundStreak`, `StreakStars`)**: a text-free row of 5 golden stars in graded games (*Where is…?*, *Count with me*, *Pairs*). Each first-try right answer lights a star; 3+ in a row shimmers warmly. Any miss breaks the current streak and gently dims and wobbles the star bar.
- **Vehicle visual rewards (`Reward`, `Rewards`)**: clean graded rounds and climbing levels unlock four permanent on-device visual upgrades drawn on the train and aeroplane (`STAR_TRAIL` golden stars in steam/sky, `FESTIVE_BUNTING` colourful flags on wagons, `GOLDEN_WHEEL` golden rims and star emblem, `RAINBOW_STEAM` rainbow puffs and sky contrail).
- **Anti-brute-force**: random tapping breaks streaks and never earns vehicle rewards; two shaky rounds in a row (`stumbles >= 2`) gently step a game down one level (never removing earned pennants or rewards).
- Everything stays strictly on-device in `Progress` (no backup, no report, no log), and `StartAgain.OfEverything` resets it cleanly.

### The child's own face across the whole corner

Reusing the **one** `LocalDriver` / `TheDriver.kt` seam (`drawDriverFace`, `FaceInARing`, `DriverInWindow`, `DriverAtTheParty`):

- **Train**: larger, brighter locomotive cab window (with a golden rim once rewards are unlocked) in every game, journey and evening.
- **Map**: looking out of the moving engine cab (never mirrored when turning), in the flying map plane, and in the plane stop bubble.
- **Aeroplane (`FlightStop`)**: seated prominently in the front window right behind Mango the pilot, with animal friends in the remaining windows.
- **Stops & Party**: driving the tractor cab in the pumpkin patch, peeking through the kitchen window in the bakery, and bouncing/dancing as a guest at the birthday party table beside Mango and the cake.
- `KeepOutOfReports()` continues to shield every screen whenever a driver is set.

## Alternatives not taken

- **Numeric scores, countdowns or negative buzzers**: still unsuited to a 3–4 year old; clear visual/gentle-audio indicators and visual vehicle upgrades motivate without pressure.
- **Second photo storage or copy per scene**: every scene reads `LocalDriver` through `TheDriver.kt`, keeping privacy and rendering in one place.
