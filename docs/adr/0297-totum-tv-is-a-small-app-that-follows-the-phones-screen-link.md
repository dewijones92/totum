---
title: Totum TV is a small app that follows the phone's screen link
in_short: What Totum TV is, how it is paired and what it plays
kind: adr
status: accepted
updated: 2026-12-29
---

# 297. Totum TV is a small app that follows the phone's screen link

- Status: Accepted. Nothing here has been tried on a real TV.
- Date: 2026-12-26
- Extended by: [ADR 315](0315-totum-tv-plays-what-other-apps-send-over-dlna-once-somebody-allowed-it.md) (other apps over DLNA; the service also runs
  without a paired phone; "Always ready" and forgetting phones are on a settings page)
- Extended by: [ADR 353](0353-a-visited-tv-forgets-the-phone-by-itself.md) (a pairing is for one's own TV or for a visit, which ends by itself)
- Builds on: [ADR 68](0068-cast-a-stream-the-phone-serves.md) (the phone serves the stream),
  [ADR 119](0119-cast-and-sound-code-shared-with-the-pi.md) (the shared cast code) and the PC screen page's link
- Source: Dewi, 26 Dec 2026: "make Totum also an Android TV app that is like a receiver ... don't repeat all the code, just have an
  Android TV entry point for our app ... make this receiver a key pillar of Totum."

## Context

An ordinary Android TV can refuse Google Cast, and the receivers that other people write each read a stream in their own way. A
receiver of our own can say what the TV decodes, where it is to the second, and why something does not play.

The phone already has a way to drive a player that is not on the phone: the screen link, which the PC screen page and the Pi use. It
has commands with numbers, a long poll, a report each second and buttons that ask the phone. A TV needs the same things.

## Decision

**A second app, `:tv`, speaks the screen link as one more screen. There is no new playback protocol.**

- **One module for what both Android apps share.** `:core:android` holds the theme, the font, the launcher mark and the question
  "how tall a picture can this device decode". `:core:cast` holds everything of the TV that is not Android, in
  `playback.cast.tv`, so its tests run on the JVM with real sockets.
- **Android 7 or newer** (`tvMinSdk`, 24), because `androidx.core` needs it. The phone app stays at 33.
- **The TV's own port** (8766) answers four questions: who are you, pair, give me a number, come here. Local addresses only, eight
  callers at a time, five calls a second each after the first twenty.
- **Pairing is a PIN on the TV, typed on the phone**, once for each phone and TV, proved with SRP-6a. Neither the PIN nor the secret
  crosses the network. Three wrong tries take the PIN away and make everybody wait 30 s, doubling to 10 minutes. The tries are
  counted until a pairing succeeds or a wait is served, so letting a PIN run out gives none back. Nobody can pair while
  something plays.
- **"Come here" is signed** with the pairing's secret, over its method and path and a number that is used once and lasts 30 s. It
  carries a port and no address: the TV goes to whoever called.
- **The TV proves itself first.** The phone asks for that number with a random word of its own, and the TV answers with a proof made
  from the secret. Another device at the TV's old address gets the phone's id and nothing else: no signed call, no stream.
- **A stranger gets the greeting, and a PIN only while Totum TV is on the screen.** The number a phone signs its call with goes to
  paired phones only.
- **The TV's calls to the phone use a key made for that visit**, which opens only hello, poll, state, do and bye, only as this TV,
  and never the queue.
- **It loads only the phone's own streams**: paths under `/c/` or `/p/`, at the address that called. The player's data source refuses
  any other address, a manifest's included, and does not follow a redirect (OkHttp, because Media3's own source always does). It runs
  nothing it is sent and holds no account.
- **What it cannot play is a failure with its reason**, on the TV and in the report to the phone, and never an end. The TV reports the
  kind and the format; one set of words in `:core:cast` (`TvFailure.words`) says on both what went wrong, why, and what helps.
- **The phone stays in charge.** The remote's buttons ask the phone. The TV acts by itself only when the phone does not answer.
- **Nothing plays on unseen.** Home, Back twice and standby end it, and the phone is told. When anything else covers Totum TV (another
  app, a screensaver) it pauses and keeps the phone: ending it would also lose the TV for somebody whose film was paused when the
  screensaver came. "Play" on the phone brings it back. Back goes through `BackHandler`, because an app made for Android 16 or
  later gets no Back key there.

**On the phone, a Totum TV is one more nearby device** ([ADR 201](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md)).

- `TotumTvControl` is one more `CastControl` behind the one nearby player. It and the Pi's browser pages share `ScreenControl` and
  `ScreenListeners`, which moved from the Pi's code to `:core:cast`.
- Connecting makes a key for the visit, signs "come here", and counts as connected only when the TV has said hello after that call.
- The PIN dialog is the one AirPlay uses.
- It is sent only what the phone serves (`playsOnlyFromThePhone`), so a home server's public link is not used.
- It stands first in the list, and is never merged away because the Pi knows a device at the same address.

**Phone and TV may have different versions**, because they update apart.

- Each says which version it speaks and the oldest one it still understands (`TvWire.VERSION`, `OLDEST_UNDERSTOOD`). The phone looks
  before it pairs or calls. When they are too far apart it says which of the two to update, and asks nothing else.
- Something new that the other may ignore does not change the number: an unknown field or command is passed over, and an unknown
  failure is still a failure. The number goes up only when an old app would do the wrong thing.
- The messages of a version are written down in `core/cast/src/test/resources/totum-tv/version-N.txt`, the PIN handshake and the
  signature included. A test plays an older phone and an older TV from them against today's code, for every version still understood. A
  written version is never edited, only left behind by raising `OLDEST_UNDERSTOOD`.

**The phone app's release never waits for the TV app's.**

- The phone's APK is built first. The TV's is built after it in the same signing step, in at most eight minutes, and a failure there
  is a warning.
- It is built only when something it is made of has changed since the published one (`tools/ci/tv-app-made-of.sh`, whose answer is
  kept beside the APK). In doubt it is built.
- An APK that is not signed with Totum's key is dropped, not published.
- It goes to one release called `tv`, whose file is replaced. A second APK in the phone's releases would make Obtainium choose.
- Its device tests run in `tv.yml`, because every job of `ci.yml` holds up the phone's release. A pull request that changes the TV app,
  what it plays with (`:core:android`, the code of `:core:cast`) or a library version gets two jobs, Android TV 8.1 and 16. Once a week
  9, 12 and 14 run too. In the two weeks before 26 Dec 2026 that was about one pull request in nine; every module it is built from
  would have been one in three.
- What they still share: the pull request gate compiles, lints and tests every module, so a TV app that does not compile stops a
  merge, for the phone app too.

## What somebody listening on the same Wi-Fi could still do

The link is plain HTTP, as every cast is. They could:

- see what is played, and copy the stream while it is sent;
- copy the key of this visit from a call, and until the next visit read the phone's commands to this TV, press its buttons (play,
  pause, seek, next, previous) and send false reports;
- see that a TV called Totum is there, and put a PIN on its screen, or use up the tries and make pairing wait.

They could not pair without seeing the TV, make the TV come to them, make a copied call work again, open the queue, or get the secret.
Somebody who can also change the traffic on the way could replace the stream itself.

## Consequences

- Totum TV has to be opened once on the TV, to pair. From then on a foreground service (`connectedDevice`, which Android 15 still lets
  start at boot) keeps its port open day and night, with a notification that stays. Dewi asked for it on 26 Dec 2026.
- From Android 10 an app may open itself over another only with "Display over other apps". Totum TV asks once. Android does not say when
  it refuses, so the app looks whether it got on the screen, and tells the phone if not.
- A test inside the app cannot show that: Android gives an app under test the right to open itself. `ATvIsReadyWithoutBeingOpenTest`
  drives the plain app over adb, on Android 9, 12, 14 and 16.
- **Not proven**, because an emulator cannot show it: that a real TV wakes from standby and still hears the phone there (many switch
  their Wi-Fi off), and that every maker leaves the service alone (some stop services in the background to save memory or power).
  Where it does not work, opening Totum TV on the TV by hand does.
- Not in this version: photos and album pictures ([first after it](../todos/totum-tv-photos-and-album-pictures.md); today's messages can
  carry them without a new version), subtitles, and an update check on the TV.
- A phone whose home VPN carries the local network cannot send to it yet, and says so.
- `CastControl.load` and the receivers of other people are unchanged. Totum TV keeps the one contract of every way to a TV
  (`CastControlContract`, ADR 201), and so does `ScreenControl`, the class it shares with the browser pages of the Pi.
- An item for a Totum TV waits in `DeviceSends`, as for every device
  ([ADR 303](0303-one-card-says-what-is-happening-while-something-is-sent.md)), and from the tap on: `PinPairing` asks for the PIN while the item waits, for AirPlay too. Cancel, or anything newer, closes the dialog.
- It tells the card what every device does, and two things more. What it can play is said by the TV itself. Why it failed has a kind that
  picks the card's sentence (`WhyItFailed.reason`), and the TV's own words with what helps. The short notice that the queue goes on
  shows only the reason, because the item is past then.
