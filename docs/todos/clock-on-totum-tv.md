---
title: The big timer on Totum TV
kind: todo
area: side-quest
priority: low
status: open
updated: 2026-12-30
---

# 📺 The big timer on Totum TV

The [clock](../features/clock.md)'s big view on a Totum TV, with the phone or tablet as its controls. The rules are in `:lib:clock`, which is pure
JVM, so the TV can count by itself from one message: what is left, of how much, and its picture. The drawing (`BigDial`) would move to
`:core:android`, which both Android apps share. A pause, its time to go on, and later the steps of a timer belong in that message too.
