---
title: The speech-aware settings go, and Even out stays as it is
kind: adr
status: accepted
updated: 2026-12-29
---

# 335. The speech-aware settings go, and Even out stays as it is

- Status: Accepted. Supersedes [ADR 115](0115-the-boost-can-listen-for-speech.md). [ADR 35](0035-even-out-rides-the-level.md) and
  [ADR 112](0112-the-boost-is-at-full-loudness-at-once.md) stand.
- Date: 2026-12-29

## Context

[ADR 115](0115-the-boost-can-listen-for-speech.md) put two ways of boosting by the speech detector into Settings, to be tried: 📏 Measure
speech only and 🗣️ Lift speech only. Dewi uses **Even out**, mainly to hear podcasts in which people speak quietly, and wants nothing to
tune. Asked whether the two may go, Dewi said yes (2026-12-29).

Dewi also asked for a much better boost. One was built and measured. It did not pass, and is not in the app: see below.

## Decision

**The section 🗣️ Speech-aware boost is gone from Settings, and Off, Auto and Even out work as before.** What was stored is read like this:

| Stored | Becomes |
|---|---|
| Auto with Measure or Lift speech only | Even out, once. It is logged, and the old value is taken away |
| Even out with one of them | Even out |
| Off with one of them | Off |
| No boost chosen | still none chosen |
| A backup made earlier | read the same way; a boost chosen on this phone still wins |

Even out is the nearest to both: it brings a quiet voice up right after loud music, which is what they were for.

The speech detector stays, because Skip silences uses it.

## The better boost that was tried, and why it is not here

Even out knows only what it has already heard. When a loud voice follows a quiet one, it meets the first words with the gain of the
quiet voice, and the limiter has to press them down. The idea was to hold the sound back for a moment and look ahead.

**The limits were set before the results.** Each is against today's Even out in the same scene. The scenes were made from
public-domain readers: two people 10 to 28 dB apart, quick turns, short answers, a mumbled voice, an echoing room, hiss, a street, music.

### 1. A new engine that looked half a second ahead failed its exam

It was frozen, and judged once on four readers nothing had been tuned on, in 60 scenes.

| | Limit | Result |
|---|---|---|
| Clearness in street noise | no scene more than .005 below today | ✅ better in all 60 |
| Clearness without noise | no scene more than .010 below today | ❌ 4 scenes below, worst -.020 |
| Pauses over 1 dB louder | at most 5 of 60 | ❌ 8 |
| Pauses over 2 dB louder | none | ❌ 5, worst +6.8 dB |
| A loud person's first 0.2 s | at most 10 dB under their later level | ✅ worst -5.7 dB |
| True peak | under -1 dBTP | ✅ -1.08 dBTP |

It took soft sounds (the end of a word, a breath, music under the talk) for a quiet person, and raised the pause after them.

### 2. Four cures for the pauses failed too

They were measured on the older recordings: six, by five readers, 90 scenes. The question of the quiet person was added before that run.

| | Limit | Failed engine | Top gain 30 dB | Soft sounds rise 12 dB | 6 dB | Not at all |
|---|---|---|---|---|---|---|
| Pauses over 1 dB louder, of 90 | 7 | 13 | 3 | 2 | 2 | 2 |
| Worst pause | +2 dB | +3.6 | +2.6 | +2.2 | +2.2 | +1.6 |
| Clearness in street noise, worst | -.005 | -.030 | -.030 | -.030 | -.033 | -.035 |
| Quiet person after a loud one, first 0.2 s, average | -1 dB | -3.8 | -3.7 | -4.5 | -6.1 | -7.3 |

**Quiet pauses and quick first words pull against each other.** For a moment the soft end of a word and the first sound of a quiet
person have the same level, so a rule that holds one back holds back the other. Looking up to 2 s ahead did not end that, in a
calculation on the same traces.

### 3. Today's Even out, 0.3 s earlier, failed on the pauses only

The last round, on the same 90 scenes. What each version does and what passes were written down before the run.

| | Limit | New limiter only | 0.3 s earlier | (a) Only down earlier | (b) Earlier, held in a pause |
|---|---|---|---|---|---|
| Pauses over 1 dB louder, of 90 | 7 | 0 | ❌ 23 | ❌ 20 | ❌ 23 |
| Pauses over 2 dB louder | 0 | 0 | ❌ 11 | 0 | ❌ 8 |
| Worst pause | +2 dB | +0.6 | ❌ +4.3 | +2.0 | ❌ +3.5 |
| Clearness in street noise, worst / middle | -.005 | -.004 / +.005 | +.001 / +.029 | .000 / +.027 | +.001 / +.030 |
| Clearness without noise, worst | -.010 | -.003 | -.004 | -.003 | -.003 |
| Loud person's first 0.2 s, worst | -10 dB | ❌ -29.3 | -4.6 | ❌ -28.7 | -4.6 |
| Quiet person, first 0.2 s, average | -1 dB | +0.1 | +1.2 | -0.3 | +0.7 |
| Quiet person, 0.2 to 0.6 s, average | -1 dB | 0.0 | +0.6 | +0.3 | +0.5 |
| True peak, highest | -1 dBTP | -1.09 | -1.12 | -1.15 | -1.12 |

Today's Even out itself has -29.4 dB for the loud person's first 0.2 s, in one mumbled recording whose first words it brings up late.
All of these used the new limiter, which looks at the true peak. **The new limiter alone is not here either:** it was to come in only if it
was better in every question. It keeps the true peak under -1 dBTP, where today's goes up to +0.79. But the pauses came out 0.4 dB louder
(middle), and it pressed by more than 3 dB in 19 % of the time against 15 %.

There were no more rounds: each new try on the same recordings fits them a little better and says less about others.

### For whoever tries again

- **Start from (a).** It keeps nearly all the clearness in street noise. What is missing is its pauses: 20 scenes over 1 dB where 7 may be.
- **Holding the sound back does not part it from the picture.** The player's clock counts the samples that come out. With 0.54 s held,
  claps were heard at most 21 ms off at 1x and 2x, and a start or seek was heard 4 to 24 ms later, on an emulator. A real phone, the Pi
  and a TV were not tried.
- **A weakness of the question about the quiet person:** where today's boost starts them too loud, the average counts that as good.
- **Taking noise out** was left out on purpose: see [the todo](../todos/noise-taken-out-of-quiet-talk.md).

## Consequences

- One section fewer in Settings. Who had one of the two on has one speech detector less running.
- The boost's line in a report no longer says anything about speech. A stored choice that was changed says so once:
  `boost: the speech-aware boosts are gone: "LIFT" was stored, the boost was AUTO and is EVEN_OUT`.
- What Even out does badly stays: the first words of a loud person after a quiet one can sound squashed.
