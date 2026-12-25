---
title: A half-heard item that comes second in a queue starts over on a speaker or TV
kind: todo
status: done 2026-12-25 (ADR 284; not seen on a device)
area: casting/pi
priority: medium
updated: 2026-12-25
---

# A half-heard item that comes second in a queue starts over on a speaker or TV

> ✅ **Built on 25 December 2026** ([ADR 284](../adr/0284-each-half-heard-item-of-a-queue-starts-at-the-phones-place-on-a-device.md)), after Dewi's yes. What follows is how it was before.

Send two podcasts to a speaker, the second one half heard on the phone. The first goes on from the phone's place. The second starts from
its beginning. On the phone itself the second one would go on where it was.

`TargetQueueRequest` carries one start place, the one of the item it starts with (`startAtMs`, `startItemId`). `TargetDeck` starts every
other item at 0: the next one after an end, one tapped in the queue, and Next and Previous.

**Found by reading** in the review of [ADR 283](../adr/0283-a-place-reached-on-a-device-comes-back-to-the-phone.md), not reported. That
change only makes sure the phone's place is not lost by it.

## Question for Dewi

- Should every item of a queue sent to a device go on from the phone's place? Recommended: yes for podcasts, audiobooks and videos, as on
  the phone. Never for music. A shuffle has its own random start and stays as it is.

## Outline

1. The request carries a place for each half-heard item. An older Pi ignores it.
2. The deck keeps the places beside its queue and starts an item there. A place the device itself reached later is the newer one.
3. The phone notes those items as told their place (`NotedPlace.begun` is `TOLD`), so that a step back on the device counts again.
4. Tests: a second item after an end, tapped, and after a restart of the Pi; an older Pi; a shuffle; music.
