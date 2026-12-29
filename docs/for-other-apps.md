---
title: Totum for other apps
kind: reference
updated: 2026-12-29
---

# 🔌 Totum for other apps

How an automation app, an assistant, a web page or another app of your own can work with Totum, by Android's own ways. Nothing to
install, no key. The app shows the same list under **Settings → 🔌 For other apps**, with the switches and what was asked lately.

## What can be asked

| Knock | What it does | Who may |
|---|---|---|
| `android.intent.action.SET_TIMER` | Starts a timer. `android.intent.extra.alarm.LENGTH` is the length in seconds, 1 to 86400; without it the clock opens so that a person chooses. `…alarm.MESSAGE` is its name. With `…alarm.SKIP_UI` only the notification shows it. | An app with the permission `com.android.alarm.permission.SET_ALARM`, while "Let other apps start timers" is on (it is, at first) |
| `android.intent.action.DISMISS_TIMER` | Quiets timers that have ended and ring. One that still runs is left alone. While the clock is locked it is refused, and the sound goes on. | The same |
| `android.intent.action.SHOW_TIMERS` | Opens the clock | Any app |
| `android.intent.action.SET_ALARM` | Fills in a new alarm from `…alarm.HOUR`, `…alarm.MINUTES`, `…alarm.DAYS` and `…alarm.MESSAGE`. A person saves it, also with `SKIP_UI`. | An app with the same permission |
| `android.intent.action.SHOW_ALARMS` | Opens the alarms | Any app |
| `totum://timer` | Fills a timer in: `totum://timer?length=20m&name=Eggs`. A length is `45s`, `20m`, `1h30m` or a number of seconds. A person starts it. | Any app, any web page |
| `totum://part` | Opens a part of Totum: `totum://part/clock`, `totum://part/stats`. An app cannot start or lock anything with it. | Any app, any web page |
| `totum://search` | Searches: `totum://search?q=slow+piano` | Any app, any web page |
| `totum://subscriptions` | Offers the list of what is followed in Android's share sheet. A person chooses where it goes. | Any app, any web page |
| `android.media.action.MEDIA_PLAY_FROM_SEARCH` | Looks for the words in `query`. With steering on it plays the first video found; without words it goes on playing. With steering off it opens the search. | Any app |
| `com.dewijones92.totum.action.PLAY` | Play | Any app, once "Let other apps steer Totum" is on (it is off at first) |
| `com.dewijones92.totum.action.PAUSE` | Pause | The same |
| `com.dewijones92.totum.action.NEXT` | The next item | The same |
| `com.dewijones92.totum.action.SLEEP_TIMER` | Stops playing after `minutes`, 1 to 240 | The same |
| `com.dewijones92.totum.action.ADD_TO_QUEUE` | Puts a video at the end of the queue. `android.intent.extra.TEXT` holds its YouTube link. | The same |
| `com.dewijones92.totum.action.DOWNLOAD` | Downloads a video, with the choices you made before. The link comes in the same way. | The same |

All but the links are for `startActivity`. Play, pause, next and the sleep timer go to the phone, or to the device that is chosen in
Totum and is playing.

## Examples to copy

From a computer, over `adb`:

```bash
adb shell am start -a android.intent.action.SHOW_TIMERS
adb shell "am start -a android.intent.action.VIEW -d 'totum://timer?length=20m&name=Eggs'"
adb shell am start -a android.intent.action.VIEW -d totum://part/stats
adb shell am start -a com.dewijones92.totum.action.PAUSE
adb shell am start -a com.dewijones92.totum.action.SLEEP_TIMER --ei minutes 30
adb shell "am start -a com.dewijones92.totum.action.ADD_TO_QUEUE --es android.intent.extra.TEXT 'https://www.youtube.com/watch?v=<the id>'"
```

In an automation app, as an action of the kind "send an intent" or "start an activity":

| Field | A timer of 20 minutes | Pause |
|---|---|---|
| Action | `android.intent.action.SET_TIMER` | `com.dewijones92.totum.action.PAUSE` |
| Package | `com.dewijones92.totum` | `com.dewijones92.totum` |
| Extras | `android.intent.extra.alarm.LENGTH` = `1200` (a whole number), `android.intent.extra.alarm.SKIP_UI` = `true` | none |
| Target | Activity | Activity |

In an app of your own:

```kotlin
startActivity(
    Intent(AlarmClock.ACTION_SET_TIMER)
        .setPackage("com.dewijones92.totum")
        .putExtra(AlarmClock.EXTRA_LENGTH, 20 * 60)
        .putExtra(AlarmClock.EXTRA_MESSAGE, "Eggs")
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true),
)
```

It needs `<uses-permission android:name="com.android.alarm.permission.SET_ALARM" />` in its manifest. Leave the package out and Android
asks which app to use.

## What Totum tells other apps

With "Tell other apps about timers" on (it is off at first) Totum sends a broadcast:

| Broadcast | When | Holds |
|---|---|---|
| `com.dewijones92.totum.event.TIMER_STARTED` | A timer starts | `seconds`, its length |
| `com.dewijones92.totum.event.TIMER_ENDED` | A timer ends, or is deleted before its time | `seconds`, and `early` = `true` when it was deleted |

Never the name of a timer. Android delivers these only to an app that is running and listening, not to one that has them in its
manifest. What plays is told by Android's own media controls, which every automation app can read already.

## The rules

- At most 10 calls a minute of a kind and 30 in all. What comes on top is dropped and counted. Calls that Totum does not know, or that
  are sent to the wrong place in it, have a limit of 3 a minute of their own.
- A value out of range is refused, and Totum says so on the screen. A name is cut at 60 letters, to one line.
- The kid lock shuts everything. The clock's own padlock refuses to start, fill in or quiet a timer.
- Totum says which app did something, when Android names it.
- **Never, by any of these ways:** deleting, settings, signing in or out, reports, addresses of a home server, the history, or anything
  personal. An alarm that rings cannot be silenced from outside.
