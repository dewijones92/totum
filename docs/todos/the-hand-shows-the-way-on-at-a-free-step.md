---
title: 👆 The hand shows 🚂 when a cake is only looked at
kind: todo
area: kids
priority: low
status: open
updated: 2026-12-29
---

# 👆 The hand shows 🚂 when a cake is only looked at

In the bakery of [🧸 the kids' corner](../features/kids-corner.md) the icing and the fruit are free: a child decorates for as long as it likes, and 🚂 ends the step.
Mango does not do these two steps for the child, and stops asking after the third time ([ADR 329](../adr/0329-the-kids-games-wait-for-a-small-hand-and-show-what-they-mean.md)).
🚂 is on the screen all the time, but the hand only ever shows how to paint or to put fruit on. So a child who has finished, or does not want to decorate, is not shown the way on.

Wanted: after Mango's first ask at a free step, the hand points at 🚂. The same would help at the party, where 🚂 waits while everybody dances.

What it needs: the hand is drawn on the board of a step (`Helping`), and 🚂 lies outside that board (`StopScreen`). The hand needs a way to point at something beside the board first.
