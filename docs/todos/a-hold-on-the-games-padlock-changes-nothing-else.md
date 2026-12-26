---
title: 🔓 A hold on the padlock in the kids' games is not shown to leave the game as it is
kind: todo
area: kids
priority: medium
status: done 2026-12-26
updated: 2026-12-26
---

# 🔓 A hold on the padlock in the kids' games is not shown to leave the game as it is

A hold on the padlock in [🧸 the kids' corner](../features/kids-corner.md) unlocks it. The test
`TheWayOutOfTheGamesTest.aTouchPlaysOnAndBringsTheIconAndAHoldOnItOnlyUnlocks` compared the language before and after, and nothing
else. It would stay green if the hold also answered a card or moved the round on. The review of #191 found the gap, and no fault in
the code.

**Done:** `aHoldOnTheIconAnswersNoCardAndLeavesTheRoundWhereItIs` holds the padlock in a round of "Where is…?" and compares the language,
the cards with their words, and everything the games said, for every answer says something. Then it answers a card, and asks that both
change, so the comparison is known to see an answer.
