---
title: When a browser page cannot play an item sent by the Pi, its own reason is not on the card
kind: todo
status: open 2026-12-26
area: casting
priority: low
updated: 2026-12-26
---

# When a browser page cannot play an item sent by the Pi, its own reason is not on the card

Found by reading, not seen. A page tells the Pi why it cannot play an item ("cannot play this kind of file (shaka 4032)"), and
`ScreenControl` keeps that as `CastControl.whyFailed`. The deck does not ask for it: `DeckSending.failed` gets `TargetPlayer.failure`, and
`ChromecastPlayer` fills that only when the source cannot be reached. So the card
([ADR 303](../adr/0303-one-card-says-what-is-happening-while-something-is-sent.md)) says only that it stopped with an error. On the phone a
Totum TV's reason does reach the card.

Cure:

1. `TargetPlayer` gets the typed reason (`WhyItFailed`) beside `failure`, and `ChromecastPlayer` hands on what its control says.
   `failure` itself stays as it is, because the deck decides with it whether the source is to blame.
2. `FirstReachableControl` hands on `whyFailed` of the control in use. Today it does not.
3. `PageFailure.Kind` names its `Reason`, as `TvFailure.Kind` does.

Tests: `CastBrainTest`, a page that reports `cannot-play:FORMAT`, and the card has the reason and the words; `CastDevicesTest` for the second.
