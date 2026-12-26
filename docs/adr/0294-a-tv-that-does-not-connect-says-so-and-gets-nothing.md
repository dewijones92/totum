---
title: A TV that does not connect says so, and nothing starts until it is connected
kind: adr
status: accepted
updated: 2026-12-26
---

# 294. A TV that does not connect says so, and nothing starts until it is connected

- Status: Accepted (26 Dec 2026; the choices are Claude's while Dewi is away). Tested against a stand-in for Google's callbacks. No real TV has
  been tried.
- Date: 2026-12-26
- Extends: [ADR 179](0179-a-silent-cast-moves-to-the-next-codec-and-an-unmeasured-tv-gets-h264-first.md) (a cast that says nothing),
  [ADR 201](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) (the nearby list),
  [ADR 148](0148-kid-tv-is-kid-mode-on-the-tv-and-a-pinned-playlist.md) (Kid TV)

## Context

Found in two phone reports: a TV refused every try, eight of eight, each 55 to 240 ms after the session began to start. The app wrote it in the
log and told nobody. Only a Cast framework that said *nothing* for 5 s got a message. An item chosen for that TV began to play on the phone,
because the nearby list played it without waiting for the TV.

## Decision

**One class knows how a start ended: `CastStarts`.** It holds no Google types. `CastTarget` tells it what the framework says; everybody else
asks it. A start ends as connected, as a problem (failed, said nothing, not there, not picked up again), or as left for another TV.

- **A failed start is said at once,** with the TV's name and **Try again**, whichever way it was begun: the nearby list, the Cast button, the
  system's own picker. Kid TV has its own place to say it, so there it is said once, and now at once instead of after 20 s.
- It is kept until a screen of the app can show it, for two minutes at most, and said once. `CastStarts` keeps it until then,
  because it is taken back when the TV connects after all. From there the `Teller` tells it as a failure
  ([ADR 291](0291-a-message-is-told-where-every-word-of-it-can-be-read.md)): nothing that went well cuts it short, and under a sheet it
  waits for the page.
- **From the second failure in a row it also says what may help:** unplug the TV for a few seconds, plug it in, wait two minutes. That is
  Google's advice, in fewer words, for a TV that is found but cannot be connected to
  ([Chromecast help](https://support.google.com/chromecast/answer/3249268)). It is no promise.
- **An old cast that cannot be picked up again** is said only if Totum was casting since it was opened. Otherwise it is only logged.

**With a TV chosen, nothing starts until the TV is connected.** `DeviceSends` (`ChromecastSends` until ADR 303) waits up to 20 s, shown in the progress strip with Cancel.

- If it fails, what was loaded, the queue and the chosen device stay as they were. **Try again** sends the same item.
- Cancel, or another device, also lets go of the route, so that the TV does not connect a moment later and take over.
- Two fast taps on the same TV are one try. Another item for that TV takes the first one's place.
- A TV that connects after the 20 s is connected, but the item is not sent by itself.
- When something was loaded on the phone, it moves to the TV first and the chosen item follows, as Kid TV has always done
  (`settleCastHandOver`, now shared). That takes 1.5 s, and 20 s more at most.
- **A newer choice wins,** from the tap until the item plays, so while the TV connects and while the loaded item moves over. Another item for
  that TV takes the place of the first. Something played in the ordinary way means that the item is dropped; so does a home device chosen
  under **Play on…**, which then also stays chosen. The TV may stay connected. The queue going on by itself is no choice
  (`PlayReason.wentOnByItself`). A home device can be the chosen one already, so not the device is compared but the choices are counted
  (`TargetsRepository.devicePicks`): each pick of one, and each play that it takes.
- **"This phone" is a newer choice too,** and stands for Cancel: while the TV connects the route is let go and nothing is said; while the loaded
  item moves over only the chosen item is dropped. It is taken from the tap (`TargetsRepository.choosePhone`, for the picker, the queue's chip
  and the item menu), because the selected device does not change when it was the phone already. The TV that takes over deselects the home
  device with `select(null)`, which is no tap.
- **A TV that is gone after the hand-over gets nothing, and neither does the phone.** The connected TV's name is noted when it arrives, and the
  item plays only if the same name is still connected; a stop, a TV that drops out and another TV all drop it. The name in the list is not
  used for this, because the session's own can differ. For the same reason a connected TV is known by both names (`CastStarts.isOn`), or a
  second item for it would wait for a TV that is there already, and Kid TV would leave kid mode while its playlist plays. Kid TV also keeps
  the session's name, the only one that is known after the app was restarted. What is dropped here is only logged ([todo](../todos/a-tv-that-drops-out-during-the-hand-over-loses-the-item.md)).
- A route that is still chosen with no session is let go before it is chosen again (`selectAfresh`). That is the case of ADR 179, where the
  framework says nothing: Android ignores a second choice of the same route. The Retry there did it already; now every way in does. The failures
  in the two reports were not this case: each later choice did begin a new session.

**The code 2278 has no name.** Google's own library calls 2250 to 2299 a socket error (`CastStatusCodes`, `CastReasonCodes.CAST_SOCKET_ERROR`),
so the log now says that and no more. No public page explains 2278.

**What a later report can show:** the time from choosing to failing and from the session's start to failing, how many failed in a row and how
long ago the last was, whether a later try worked, Google's reason, and what the route says about itself (state, model, version, on the local
network or not).

## Consequences

- Why that TV refuses is still not known. The app says so honestly and loses nothing; it does not cure it.
- Media3 1.11.1 keeps the dead session after a failed start ([androidx/media #3580](https://github.com/androidx/media/issues/3580)). That waits
  for the library's own update.
- Choosing a TV while a device of the home server is selected leaves that device selected until the TV is connected.
