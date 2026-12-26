---
title: The kids' games change language at a touch, and show their words
kind: adr
status: accepted
updated: 2026-12-26
---

# 293. The kids' games change language at a touch, and show their words

- Status: Accepted (Dewi, 26 Dec 2026, asked to switch the languages and to see the words; the design is Claude's). No child has played it.
- Date: 2026-12-26
- Amends: [ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md): "no reading" is now "no reading *needed*", and a round
  can change its language

## Context

The languages took turns by themselves, one to a round. Nobody in the games could choose, and hearing one thing in two languages meant waiting for
it to come up again. The words were only heard, although a child of three likes to see what a word looks like long before reading it.

## Decision

### The language, by its flag

- **On the first screen the flags hang on a rope**: each language that is on, and a rainbow for all of them in turn, which is where a visit starts. The chosen
  one is larger and has a golden edge. A touch says hello in that language; the rainbow says it in each. With one language on there is no rope.
- **In a round, a touch on the large flag changes this same round**: the same pictures in the same places and the same passengers. The question of "Where is…?",
  or else the last word that was said, is said again in the new language. If nothing was said yet, it says hello. A hello that the grown-up left out is not said.
- It goes to the next language that can say **every** word of the round. So that there nearly always is one, a round takes its words from those that all the languages
  that are on can say, as long as eight different pictures are left; numbers are not limited that way.
- **Where there is room, each other language has its own flag** beside or beneath the large one (from 600 dp wide and 500 dp high), and it goes straight there. On a
  phone there is only the large flag, with a turning arrow on its corner. A flag stands there only if its language can say the round.
- With a language chosen, the choice goes along with it. Under the rainbow only this round changes, and the turns go on from there.
- The choice holds until the games close and is not saved. The grown-up's page decides which languages there are.
- `Visit` holds the round and the choice, and is the one place that changes either.

### The words

- **A name tag lies along the lower edge of each card**, in the language of the round, and the picture stands above it: the tag never covers it, not even while it
  grows, because it grows downwards into the gap between the cards. No card is smaller for it; above two lines of Mandarin the picture is a little. **It is golden only as
  long as the voice says its word**, so that the eye learns which letters are that sound. A tag is as wide as its word, and a long word gets smaller letters: nothing is cut off.
- Beside the dragon stands the word it asks for, and only that one is golden while it asks: the card with the answer stays plain, or a child would touch the golden one
  without listening. Once that card was touched, it turns golden too. When counting, a number is written once it is counted. A pair card shows its word only face up.
  A friend in the meadow shows it while it speaks.
- **Mandarin** is written with the locale `zh-Hant-TW`, so that a phone draws the characters the way Taiwan writes them. Beneath them stands the reading: pinyin,
  ㄅㄆㄇ or nothing, chosen on the grown-up's page. ㄅㄆㄇ is made from the pinyin by a small table (`Zhuyin`); a test holds eighteen words against how they are
  written, and every word must give one syllable for each character.
- One switch on the grown-up's page turns all written words off. They are on by default.
- Nothing asks a child to read. Every game is played by ear and picture as before.

### Grandma and grandad as the family says it

Families say different words, above all in Mandarin and Welsh. The grown-up's page offers pairs: 奶奶 · 爺爺, 外婆 · 外公 or 阿嬤 · 阿公, and *mam-gu* · *tad-cu* or *nain* · *taid*. The
first of each is what it was and stays the default. The chosen pair is written and said everywhere (`words-instead.tsv`, `KidsSettings.words`). Each word has its
own sound and its own recording. A word without a sound is not in the games until somebody records it. That is so for 阿嬤 ([ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md)).
The page says it beneath the choice, before the pair is picked, with the microphone beside it.

### A large tablet held sideways

From 900 dp wide and 500 dp high the side with the flag and the dragon is wider and the pictures have the rest. A card may be 340 dp instead
of 260, and on every screen a quarter wider than it is high where there is room. On a screen lower than 500 dp the flags stand in two rows beside the four games instead of above them.

## Alternatives not taken

- **A row of all flags in every round**: more to touch by accident, and it would take room from the pictures.
- **The word below the card**: every card would be smaller, and on a small phone too small.
- **All three languages on one card**: a child of three hears one word for one thing at a time ([ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md)).
- **ㄅㄆㄇ typed by hand for each word**: a second table that could disagree with the pinyin.
