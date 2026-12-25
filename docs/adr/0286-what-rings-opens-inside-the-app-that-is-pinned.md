---
title: What rings opens inside the app that is pinned
kind: adr
status: accepted
updated: 2026-12-25
---

# 286. What rings opens inside the app that is pinned

- Status: Accepted (the coordinator's yes while Dewi is away: "An alarm must always be heard and be possible to stop"). Not seen on a phone.
- Date: 2026-12-25
- Extends: [ADR 18](0018-daily-alarms.md) (the alarm rings full screen), [ADR 76](0076-kid-lock-pins-the-app-to-a-bare-video.md) (the kid
  lock pins the app)

## Context

The kid lock asks Android to pin Totum. While an app is pinned, Android starts no other task, for anybody. The ring screen had a task of its
own, so an alarm rang and nothing on the screen could stop it. A pin also hides the notification with Dismiss and Snooze, the shade and the icons.

Shown on an Android 15 emulator before anything was changed (one run, the permanent tests below without the cure):

| | Sounds | Ring screen | Way to stop it on the screen |
|---|---|---|---|
| Not pinned, screen on or off | yes | opens | Dismiss works |
| Pinned, screen on or off | yes | refused | none |

Android wrote `Attempted Lock Task Mode violation … RingActivity` and `result code=101`, for the start by the service and for the
notification's full-screen intent alike. The app is told nothing: `startActivity` throws no exception. After the pin was left the ring screen still
did not come within 10 s. An alarm does not end by itself: the tone loops, and `DailyAlarmMachine` keeps a sounding alarm ringing.

## Decision

**A page that comes by itself and makes a sound opens in the pinned task when Totum is the pinned app.** One seam does it, `OverAPin` in the
reminder kit. It knows the screen of ours that is in front, and when Android says that an app is pinned it opens the page from that screen
without a new task. The page then joins the pinned task, which Android allows. The pin stays: it is not lifted for the alarm, because then the
rest of the phone would be open to the child who holds it.

- **The same page, not a second one.** The other way was to draw `RingPage` in `MainActivity`. That would have been a second host with its own
  buttons, its own rules for the lock screen and its own order above the kid lock's stage. It was not needed.
- **Nothing here may keep an alarm quiet.** The sound starts first. Only then is Android asked whether an app is pinned. No answer counts as "not
  pinned", and if anything goes wrong the ring screen is started the ordinary way.
- **`singleTop` instead of `singleTask`** for `RingActivity` and `TakeoverActivity`. With `singleTask` and a task affinity of its own, Android
  always looks for another task, also when the start does not ask for one. Not pinned, both are started with `FLAG_ACTIVITY_NEW_TASK` as
  before, so they still have their own task, and a second alarm still reaches the page that is open (`onNewIntent`).
- **A page that did not come is asked for again** each time a screen of ours comes up while the alarm still rings, so also right after the pin
  is left.
- **Taps.** A child may be tapping fast. In the pinned task, a touch that begins in the first 1.2 seconds is dropped whole (`FirstTouches`), and Back
  does nothing. No touch reaches what is under the page. Not pinned, the first touch counts, as before.
- **Afterwards** the page closes and the video or the game is back, still pinned. The kid lock used to ask Android for the pin each time its
  screen came to the front. It now asks once for each time it is locked, and a pin that was left while the alarm rang ends the lock when the
  screen is back, as it does without an alarm.

- **No page over a lock screen was needed.** The plan allowed `MainActivity` over the lock screen while an alarm rings. Android shows no lock screen
  while an app is pinned, also with a PIN set and the screen off; it locks the phone when the pin is left. So `MainActivity` never shows over
  the lock screen, and nothing else of ours does that did not before. `RingActivity` may, as before.
- **A pin that takes hold while it rings.** Android asks before it pins, so an alarm can come first, in a task of its own, and the pin then
  hides it. While something rings, the page is therefore looked for in the pinned task when a screen of ours comes up, and every second after that:
  nobody knows how long a person takes to answer Android's question.

### Shown with the cure

On an Android 15 emulator, 25 Dec 2026. The app itself, set off by a debug alarm and touched only through the screen, no test driving it:

| | Ring screen | Dismiss | Afterwards |
|---|---|---|---|
| Not pinned | opens | works | as before |
| Pinned, screen on or off | opens inside | works | the app is back, still pinned |
| Pinned, with a PIN, screen off | opens inside | works | the app is back, still pinned; when the pin is left the phone is locked |
| Pinned, with a PIN, the pin left while it rings | stays, over the lock screen | works | the lock screen, nothing of ours on it |
| Not pinned, with a PIN, screen off | over the lock screen | works | the lock screen, as before |
| Pinned, Exsurge's takeover | opens inside | not pressed | |

The kid lock's own pin, with Android's question answered, is shown by the tests (`AnAlarmComesThroughAPinnedAppTest`), not by that walk: there the phone was
still locked from the case before. The first three rows were walked before the page was also looked for
after a pin that takes hold late; the tests were run again after it. No phone was used, and nobody has held one while it rang.

### The others that open by themselves

| What | Sound | While pinned |
|---|---|---|
| Exsurge's takeover | speaks and vibrates | had the same fault, has the same cure |
| The unlock nudge | none | held back while the kid lock is on, as before |
| The morning question, reminders, the ten-minute herald | the channel's, once | notifications only; nothing opens, nothing loops, so nothing to stop |
| Restart clock, quick alarm, the crash page | none | opened by a person |

### Known limits

- **Another app is pinned.** Nothing of ours can be drawn there. The alarm sounds until the pin is left. The ring screen does not come by itself
  then; the notification is in the shade, where Dismiss shows once it is opened out.
- While Android's own question "App is pinned" is open, it lies over the ring screen. The alarm can be stopped once it is answered.
  What to do about it [waits for Dewi](../todos/an-alarm-under-another-pinned-app-cannot-be-stopped-on-screen.md).
- **Go in Exsurge's takeover, while pinned:** the break begins and the page closes, but Android opens no other app. A short message says so.
- Totum is pinned but none of its screens is left, for example after Android closed the process: the ring screen comes when Totum's
  screen does.

### What is logged

Each ring says `pinned=` once it sounds. Then `ringScreen while an app is pinned: … opening it inside ours, from …` or `… no screen of ours is in the
pinned task`, `ringScreen shown inside the pinned task`, a warning when it is not on the screen after 5 s, and
`ringScreen is still needed and … is in front`. Dismiss and Snooze there come from "ring screen inside the pinned task". A report counts
`overAPin.ringScreen.whilePinned`, `.shownInside` and `.notShown`, and the same for `takeover`.
