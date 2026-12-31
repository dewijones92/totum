---
title: Totum TV
kind: feature
area: cast
status: in progress — both halves and receiving from other apps are written; no real TV has been tried
updated: 2026-12-30
---

# Totum TV

A small app for an Android TV that plays what Totum on the phone sends it, and what other apps send over DLNA. Why it is made this way, and what somebody on the same
Wi-Fi could still do: [ADR 297](../adr/0297-totum-tv-is-a-small-app-that-follows-the-phones-screen-link.md) for the phone,
[ADR 315](../adr/0315-totum-tv-plays-what-other-apps-send-over-dlna-once-somebody-allowed-it.md) for other apps.

## Putting it on a TV

The TV needs Android 7 or newer. Its app is one file, always at the same address, in the release called
[`tv`](https://github.com/dewijones92/totum/releases/tag/tv):

`https://github.com/dewijones92/totum/releases/download/tv/totum-tv.apk`

**Once, on the TV:**

1. 📥 Open that address in a browser or a downloader app on the TV, or bring the file on a USB stick. Android asks whether that app may
   install unknown apps: allow it, and install.
2. 📺 Open **Totum TV**. It says "Ready for your phone".

**Once, on the phone** (with the newest Totum, on the same Wi-Fi):

3. 📱 Tap the Cast button, and choose the TV. It stands first, as "Totum TV · asks for a PIN once".
4. 🔐 Type the PIN the TV shows, and press **🏠 My TV** or **👋 Just visiting**.
5. ✅ The TV asks "May Totum TV open by itself?" Choose **Open that page**, and turn on Totum TV there (Android calls it "Display over
   other apps"). Android 9 and older do not ask. Some TVs have no such page: then open Totum TV on the TV before you send something.

**From then on** it opens by itself when you send something, also after the TV was switched off and on. Nobody has to open it again.
**A newer one** is installed the same way, over the old one. The pairing stays. The phone says so when the TV's is too old.

If it does not come by itself, open Totum TV on the TV and send it again. No real TV has been tried yet: see "Not proven" below.

## On somebody else's TV

Press **👋 Just visiting** when you type the PIN ([ADR 353](../adr/0353-a-visited-tv-forgets-the-phone-by-itself.md)).

- **It ends by itself:** 24 hours after it began, or after 6 hours without use. What plays then stops, and waits on the phone at its place. The TV
  has no name and no key of the phone any more, and the phone forgets the TV. After that it asks for a PIN again. Playing and pressing something is use; a paused film is not.
- **With "Always ready" off** on that TV, the phone's name goes only when Totum TV is next opened there. Its key opens nothing before that either.
- **Leaving earlier:** on the TV, **⚙️ Settings**, **👋 Forget everything here**, twice.
- **A TV paired before this was asked** is asked about when you next choose it: "Whose TV is it?" "Not now" plays as before. Until somebody answers, nothing
  changes and nothing is forgotten. Was the TV off when you answered? It hears the answer when you next send it something, and a visit begins then.
- **Changing the answer:** forget the phone in the TV's settings, and pair again.

## Playing from home, with the phone off

The home server keeps this TV's queue, and the TV fetches from it by itself ([ADR 332](../adr/0332-a-totum-tv-away-from-home-plays-its-own-queue-from-the-pi.md)).

1. 📱 Right after the PIN the phone asks "🏡 Let … play from home?" Later it is a button in the TV's row. The phone has to be signed in to the home server.
2. 🏡 In the TV's row, choose **From home** or **From this phone**. A tap on the row takes the way used last, and says which that is.
3. 😴 Now the phone can go away or be switched off: the TV goes on with its queue.

- **Only the sound for now.** Before a film plays, the phone says so and offers to send all of it from the phone. For what only goes into the queue, or was started from a
  notification or a tile, it does not ask: a message says it.
- **The remote** works as always, and Back twice pauses the queue at home. Pause works at once, also while the home server is silent.
- **A phone that sends something** takes over. What came from home waits at its place.
- **Another app that wants to play** is asked about over a paused song from home. "Not now" brings the song back.
- **A TV that lost its power** in a song: the queue waits at home at the last place it heard. Press play on the phone.
- **It ends** for a visit by itself, as above, and for your own TV with "Sign out" in 📱 My devices, or by forgetting the phone on the TV.
- **No connection between phone and TV:** some guest networks keep devices apart. The phone says so when it sees that. A TV can then not be let in.

## Sending from another app

1. 📺 Open Totum TV once after installing it. From then on it is ready by itself.
2. 📱 On the same Wi-Fi, open the other app and tap its cast button, or in Windows choose "Cast to device" for a film or a song. The app has
   to speak **DLNA** (also called UPnP). Choose the TV: it has the name that Totum TV shows.
3. 🙋 The first time, the TV asks "… wants to play on this TV". "Not now" is chosen: press **down** once for **Allow**, then
   OK. If another app is open on the TV, open Totum TV within two minutes to see the question. After that it is not asked again for that device.

| From | Does it work? |
|---|---|
| Totum on a phone | Yes, with its own link and a PIN once. It comes first, whatever else wants to play. |
| An app that speaks DLNA, on Android, an iPhone or a computer | Made for it, but not tried with other people's apps yet. |
| Windows, "Cast to device" | The same. |
| The Google Cast button | **No, and it cannot be built.** The app checks for a certificate that only Google gives to makers. |
| AirPlay on an iPhone or a Mac | **No.** Apple's devices want a secret handshake. Totum TV does not say that it can. Use an app that speaks DLNA. |

- **What plays:** films and sound that this TV or Totum TV has a decoder for, also live lists (HLS) and DASH. Totum TV tells the other app
  exactly which. If only the picture or only the sound can be played, that half plays, and the TV says what is missing. Not yet: photos, and an album without gaps ([todo](../todos/totum-tv-receives-more-from-other-apps.md)).
- **What does not play says why**, on the TV: no decoder, protected, a photo, not at a web address, or it could not be fetched.
- **The remote:** OK pauses and plays, left goes back 10 s, right goes on 30 s, Back twice stops.
- **While a Totum phone has the TV**, other apps are told that it is taken. When one comes, what another app plays ends.
- **"Not now"**, Back, or two minutes without an answer: nothing plays, and that device is not asked about again for two minutes.
- **Settings** (the button on the waiting screen) switches all of this off, and forgets each allowed device by itself.
- An allowed device is known by its address on the network. One that gets a new address is asked about again.

## On the TV

- **Waiting:** the TV's name and three steps, that other apps can send too, and whether it plays from home as well. It also says when there is no network, when Android does not let it use the local network,
  when it cannot announce itself after three tries (it goes on trying), and, in place of the steps, when the phone was lost. One button
  opens the settings.
- **Settings:** "Always ready", "Other apps may send to this TV", "👋 Forget everything here", and forgetting each paired phone (with when its visit ends) and each allowed device. What takes
  something away asks for a second press.
- **Buttons:** the chosen one is filled, has a light ring and is larger; the others are only outlined. One is chosen as soon as the
  screen shows (`TvButton`).
- **Pairing:** the phone's name and a PIN of six digits, for two minutes. Back refuses.
- **Playing:** the picture, or the title in the middle when there is only sound. The words go away five seconds after the last
  button while it plays, and stay while it loads, is paused or has failed. The screen stays on only while something plays.
- **A song comes with its picture** where it has one: Totum TV counts as a screen (ADR 302), so the phone sends the picture unless Listen
  was pressed there or it is on mobile data.
- **The remote:** OK pauses and plays, left and right go back and forward, the next and previous buttons move the phone's queue, Back
  twice stops. Each asks the phone.

## What plays, and who decodes it

Totum TV gets the original file and plays it itself ([ADR 324](../adr/0324-totum-tv-decodes-for-itself-and-says-what-it-can-and-cannot-play.md)).

| | In this order |
|---|---|
| **Sound** | passed on to a soundbar that takes it, the TV's own decoder, Totum TV's own (Dolby Digital and Digital Plus, TrueHD, DTS, ALAC, FLAC, Opus and more) |
| **Picture** | the TV's hardware, Android's software. Totum TV brings none of its own |

- **A decoder that gives up**, or shows no picture for eight seconds, is followed by the next one, from the same place.
- **What the TV cannot play** it tells the phone exactly, so that the phone can send it another way. The phone goes through its ways one by one,
  as for every device ([ADR 323](../adr/0323-nothing-is-refused-while-a-way-is-left.md)). A sound that is not on the TV's list comes converted
  at once. Only when nothing else is left, the TV plays the half that it can, and both screens say what is missing.
- **Too slow:** when a third of the frames are missed for six seconds, the TV says so to the phone and on the screen, and plays on.
- YouTube comes as before: picture and sound apart, packed by the phone.

## Ready without being open

- **Another app or a screensaver over it** pauses what plays, and play on the phone brings it back. Home and standby end it.
- From the first time Totum TV is opened, a small service keeps the TV findable: while another app is open, after an update, and from the
  moment the TV starts. It runs while a phone is paired or other apps may send. "Always ready" in the settings turns it off after a second
  press, and on again with one.
- **It says that it is here** in two ways: over mDNS for a Totum phone, and over SSDP for other apps, at the start, every five minutes, and
  when the network comes back.
- **It opens by itself**, and wakes the TV, when a paired phone or an allowed device plays something. A device that nobody allowed never
  puts anything over another app. Not when a phone only connects or sends something paused.
  No sound is heard before it is on the screen. From Android 10 Android wants "Display over other apps" for this; Totum TV asks once.
- **Where it may not open**, the phone hears that Totum TV is not on the screen, and nothing plays.
- **The screen goes back** to what was there when the phone lets go, or half a minute after the end, if it opened by itself. While the
  phone still looks up the next item, it stays, whatever made the queue go on: an end, a refusal, a stall, a press. If anybody has
  used the remote in Totum TV since, it is theirs and stays.
- The player is there only while something is sent, and ten seconds after.
- **Not proven on a real TV:** waking it from standby (many switch their Wi-Fi off then), and makers that stop such services to save
  memory or power. If a TV does not come by itself, open Totum TV on it first.

## What the phone hears

Each second and at each change: the load it belongs to, the position, playing, loading, ended, the TV's volume, or why it failed
(`TvFailure`: no decoder for the picture or the sound, a decoder that gave up, the phone did not answer, it had no such file, the
connection broke off in the middle, a file that cannot be read, not from the phone, not on the screen, other).
What was stopped is not sent again, and a TV with nothing loaded yet is not shown as paused.

Both sides then say what went wrong, why, and what helps, in the same words: "This TV cannot show this picture. It has no decoder for
HEVC 2160p. Play it on the phone, or on another device."

## On the phone

- **Once in the list:** the phone also finds the TV over DLNA, knows that it is the same one, and shows only Totum's own link.
- **Finding it:** Totum TV stands first in the Cast list when it is ready on a TV in the same Wi-Fi. A very long name is cut there
  (58 bytes, a limit of the network), between two characters. "Totum TV · asks for a PIN once"
  means this phone is not paired with it yet. What was chosen for it waits while the PIN is typed. Cancel lets go of both.
- **Not found?** A paired TV stays in the list, last, and says what to do. A tap tries it at its last address, where
  it has to prove first that it is the same TV.
- **Pairing:** type the PIN the TV shows. A TV that forgot the phone is forgotten by the phone too, and the next tap asks again. The
  secret is kept with the other credentials: never in a backup and never in a report.
- **Playing:** as on any device chosen from the list. The TV gets the phone's own copy of the stream, never a link of the home server.
- **The place is kept** when the TV is let go, closed or lost, and when it is chosen again. A TV that was given up as lost (30 s of
  silence) goes back to waiting when it is heard again; its remote no longer reaches the phone.
- **What is happening** is on the one card over the player
  ([ADR 303](../adr/0303-one-card-says-what-is-happening-while-something-is-sent.md)):
  the way ("Totum TV (Totum's own app on the TV)"), the steps, what is sent, and what the TV says it can play.
- **When it fails** the card says the same reason as the TV, and what helps: "❌ It does not play on TV", and below it "This format cannot
  be played by TV. The answer was: “it has no decoder for HEVC 2160p. Play it on this phone, or on another device”."
- **Phone and TV update apart.** An older one still plays, or the phone says which of the two to update.
- **With the home VPN carrying the local network** the TV cannot reach the phone, and the phone says to turn it off.

## In a report

`[tv-receiver]`: `"<name>" is here [codecs=… height=…]`, each load, and why a TV did not come. `tv=` in the line about found devices
counts the Totum TVs.

`[tv-player]`, on the TV itself: which decoder has the picture and which the sound, whether the sound is passed on, each decoder that gave up and
what came after it, what of a load cannot be played, and how many frames were missed. `[tv-receiver]` there: `this TV says it plays …`.

On the TV itself, `[tv-dlna]`: what it lists, on which network it can be found, each device that sent something, whether it was allowed, and why
a call was refused. Addresses and titles of what is sent are not logged.

## Not built yet

- A TV away from home that plays its own queue from the Pi with the tablet off. The Pi's side is written and not used yet
  ([ADR 332](../adr/0332-a-totum-tv-away-from-home-plays-its-own-queue-from-the-pi.md)).
- More from other apps: photos, and albums without gaps ([todo](../todos/totum-tv-receives-more-from-other-apps.md)).
- Photos, and the album picture with a song: [the next pull request](../todos/totum-tv-photos-and-album-pictures.md).
- The phone converting what the TV says it cannot play (ADR 323).
- Subtitles, and an update check on the TV.
- On the TV's screen a tablet is still called "the phone". On the tablet itself every text says "tablet".
