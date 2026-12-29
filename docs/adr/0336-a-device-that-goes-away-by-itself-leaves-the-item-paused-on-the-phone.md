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
  place counts, because the TV may have played on for a minute. An item that was started on the phone meanwhile keeps the phone's place.
- **A page that comes back** finds the item paused on the phone and offers "▶️ Watch here".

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
- In the log: `… went away by itself: its page was closed [last report 60000ms, 1400ms ago, playing=true]; … waits here, paused, at 60400ms`.

## How it is tested

`APageThatGoesAwayTest`, `CastLinkTest` and `TimeMappedCastPlayerTest` on the JVM; `ADeviceThatGoesAwayPausesHereTest` with the real service, a stand-in page and a stand-in Totum TV;
`page-goodbye-check.py` closes and reloads the real page in a real browser and measures how long it is away. A Chromecast was not tried.
