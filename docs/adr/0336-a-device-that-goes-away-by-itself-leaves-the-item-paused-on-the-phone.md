---
title: A device that goes away by itself leaves the item paused on the phone
kind: adr
status: accepted
updated: 2026-12-29
---

# 336. A device that goes away by itself leaves the item paused on the phone

- Status: Accepted
- Date: 2026-12-29 (asked for by Dewi; the details are Claude's)

## Context

Dewi played from the phone in a laptop's browser, disconnected there, and it went on in silence. Two things were wrong.

- **A closed page was never missed.** It said goodbye and nobody listened. The phone adds the time since the page's last report to the place it
  gave, so the item "played" on without an end: its place was saved, time was counted as listened to, segments were skipped.
- **A TV that went away started the phone's speaker.** A lost nearby device, a closed Totum TV and a Cast session that ended on the TV all gave
  the item back to the phone, still playing.

## Decision

**When a device goes away by itself, the item waits on the phone, paused, at the last place that was really heard.** By itself: the page is closed,
the laptop sleeps, the Wi-Fi is gone, the TV's app is closed, the TV is off, the cast was ended there. Whoever chooses the phone in Totum
still hears it go on, and a move from one device to another is no loss.

- **One way back.** `PlaybackService.wentAway`, for a page, a nearby device, a Totum TV and Google Cast. It loads the item for the phone without starting
  it, saves the place over any that was counted on since, and tells it in passing: "⏸️ Paused here. Disconnected: <device>".
- **One watcher.** The phone's page uses `ScreenListeners`, as the Pi's browsers and Totum TV do (`PageWatch`).
- **Gone** is a goodbye that is not taken back within 6 s, or 30 s without a call. A page that is fetched again says goodbye too. On a slow link
  (400 ms, half a megabit) it was back in 0.7 s, and in 3.6 s when the browser had kept nothing: too long for the 1.5 s that the others use. A hidden tab, a locked screen or a phone with its screen off says no goodbye, and its waiting call
  goes on.
- **The place** (`PagePlace`): the last report, and what ran since then, but not past the goodbye, not past the length, and never more than 5 s. After
  30 s of silence it is the last report itself. While a page is silent for more than 5 s, or has said goodbye, the player does not count as playing, so
  nothing is saved, counted or skipped.
- **A song that needs its other file here** (the singer was taken away while the TV played, ADR 322) is loaded again by itself, and stays
  paused too.
- **"⏏️ Disconnect" on the page** does the same at once, while a video plays there. The page stays open and offers "▶️ Watch here".
- **Google Cast** says "ending" only when the session is ended from Totum or its dialog (`CastLink`). A link that breaks for a moment
  pauses the item here. When it is back, the TV is asked what it has. If it still plays, it plays on there. If it has the same item, its own
  place counts, because the TV may have played on for a minute. An item that was started on the phone meanwhile keeps the phone's place, also when it
  is paused again (`OnlyWaitsHere`). An answer that comes after another device was chosen is dropped (`LinkIsBack`).
  A link that is back when another device already has the item is let go, and the TV plays on: it would else count as chosen, and choosing that TV
  later would do nothing. The end of that session moves nothing to the phone (`anotherDeviceHas`), so the other device plays on undisturbed.
- **Play that is pressed here at once counts.** The session tells of the loss before the player says that it is paused, so for up to 2 s the app shows
  the item as waiting (`WaitsHere`). Play ends that. Whoever connects after a loss knows of it too, but the place is saved only once (`GoneDevices`).
- **A page that comes back** finds the item paused on the phone and offers "▶️ Watch here".

### An item that is over there is sent anew (added the same day)

The other way round, a device played and the phone did not know it. A song had ended on a DLNA device and was played again half an hour later. The
phone sent a jump to 0 and "play". The device played the song again; the phone had stopped asking after the first end, showed "buffering" at 0
for ever, and never heard the second end.

- **An item that is over on a device is sent anew** when it is asked for again: by play, a jump or ⏮. It starts at the place that was asked for. While it is
  paused, a jump only sets the place, and play sends it, so nothing blinks up on the TV. A jump in an item that still plays stays a plain jump.
- **One rule for asking.** While an item is on a device, does not wait on the phone and is not over, the device is asked how far it is.
  `CastControlBridge.followLocked` applies it after every change. Nothing else starts or ends the asking (`DevicePoll`).
- **A device that fetches and is not heard** for 20 s is written in the log, then once a minute while it lasts (`UnheardFetches`). The fetches come
  by another way than the answers, so the line is also there when nobody asks the device.

| Sibling | Had it the fault? |
|---|---|
| DLNA and Kodi, from the phone | Yes: it played unseen, and its second end was not heard |
| AirPlay, from the phone | Worse: a jump and "play" did nothing after the end, and the phone showed "buffering". The same cure |
| Totum TV, from the phone | Yes: a second end of the same load is never told. The same cure |
| Repeat one | No: it sets the item anew |
| "Mark as unplayed" after the end | Yes, by the same jump. The same cure |
| The PC screen page | No: it reports by itself |
| The Pi's players | No: the end hands the item back, so playing it again is a new start |
| Google Cast from the phone | Not the same way: Google's own library tells of changes and nothing is asked. What play does there after an end was not tried |

**An item that was over does not wait here.** When its device goes away after the end, nothing is told and no place is saved, so what was played stays
played. The phone still hears of it (`WentAway.wasOver`), because the item must not start here either. The player of a nearby device keeps "over" when the
link is lost; for Google Cast, whose receiver has no item left by then, `CastHandoff` remembers it. When its receiver goes away in the last 5 s of an item, that counts as its end, as it does for the queue.

### A queue that stays because auto-play next is off says so (added the same day)

The same song had ended with auto-play next off, so nothing followed. Only the log said why.

- **One line with a button**: "⏹️ Auto-play next is off, so the queue stays here", and "Turn on and go on". It stands in the card of the device that plays, or
  in a strip of its own in the player and the small player. The button turns the setting on and does what the end would have done.
- **Only when that is the reason** (`staysOnlyForAutoPlay`): not when a sleep timer or repeat one is why it stopped, and not when nothing would follow. A shuffled
  repeat counts only when it has something to start: a group, the queue, or a related video when Explore is on. It asks
  `NextLine`, which the notification uses too. It goes when something else plays or the setting is turned on.
- **Under the kid lock the queue always goes on.** After unlocking, the chosen setting counts again, so the queue can stop where it went on before. The
  line says that too.
- **Something else chosen while Explore looks for a related video** is not stepped over: the end that started the search is then past.
- An item that would not play at all has its own message, so it has no such line. Neither has a device that plays its own queue.

## Not chosen

- **Going on aloud on the phone.** It may be in a pocket or in another room.
- **"Buffering" for a silent page.** The watch on stalls would then go on to the next item.
- **Pausing at the goodbye itself.** Every reload would stop the film.

## Consequences

- After a laptop falls asleep without a goodbye the phone waits 30 s before it says so. The item goes back by those seconds, not forward.
- For Google Cast the place is the one the framework gives. Until it notices that the link is lost it counts on.
- A TV that went on to the next item of its queue while the link was broken is given back the item that waits here, at the phone's place.
- The Pi's own targets already hold their place and do not go on (`TargetDeck.lostLocked`); nothing changed there.
- `ScreenSession.wentAway` has no default: whoever adds a kind of device must say what happens when it is lost.
- In the log for an item that is played again: `nearby: a jump to 0ms sends the item anew`; for a device that is not heard: `nearby: the device
  fetched … bytes more and nothing was heard from it for …ms`, with what the phone thinks. Google Cast and the page have no such line.
- In the log: `… went away by itself: its page was closed [last report 60000ms, 1400ms ago, playing=true]; … waits here, paused, at 60400ms`.

## How it is tested

`APageThatGoesAwayTest`, `CastLinkTest`, `WaitsHereTest`, `GoneDevicesTest` and `TimeMappedCastPlayerTest` on the JVM; `ADeviceThatGoesAwayPausesHereTest` with the real service, a stand-in page and a stand-in Totum TV;
`AnItemThatIsOverIsFollowedAgainTest` plays an item twice over the real bridge and the real DLNA code against a made-up renderer, and
tries every order of three commands out of sixteen; `UnheardFetchesTest` has the log line. `AutoAdvancerTest`, `NextLineTest`, `QueueStaysLineTest` and `AutoAdvanceLoopTest` have the queue that stays. `page-goodbye-check.py` closes and reloads the real page in a real browser and measures how long it is away. A Chromecast was not tried, and
no test ends the link that is back; `AfterTheMoveTest` has the rule that this moves nothing.
