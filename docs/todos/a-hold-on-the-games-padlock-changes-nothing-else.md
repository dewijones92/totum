---
title: 🔓 A hold on the padlock in the kids' games is not shown to leave the game as it is
kind: todo
area: kids
priority: medium
status: open
updated: 2026-12-26
---

# 🔓 A hold on the padlock in the kids' games is not shown to leave the game as it is

A hold on the padlock in [🧸 the kids' corner](../features/kids-corner.md) unlocks it. The test
`TheWayOutOfTheGamesTest.aTouchPlaysOnAndBringsTheIconAndAHoldOnItOnlyUnlocks` compares the language before and after, and nothing
else. It would stay green if the hold also answered a card or moved the round on. The review of #191 found the gap, and no fault in
the code.

- **Owed:** after a hold on the padlock the cards, the answer and the round are the same as before it, with a touch on a card as the
  proof that the test would see a change.
- Goes in with "words that stay whole", which changes the words of these games anyway.
