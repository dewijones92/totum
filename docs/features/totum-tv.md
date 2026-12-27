---
title: Totum TV
kind: feature
area: cast
status: in progress — both halves are written; no real TV has been tried
updated: 2026-12-26
---

# Totum TV

A small app for an Android TV that plays what Totum on the phone sends it. Why it is made this way, and what somebody on the same
Wi-Fi could still do: [ADR 297](../adr/0297-totum-tv-is-a-small-app-that-follows-the-phones-screen-link.md).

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
4. 🔐 Type the PIN the TV shows.
5. ✅ The TV asks "May Totum TV open by itself?" Choose **Open that page**, and turn on Totum TV there (Android calls it "Display over
   other apps"). Android 9 and older do not ask. Some TVs have no such page: then open Totum TV on the TV before you send something.

**From then on** it opens by itself when you send something, also after the TV was switched off and on. Nobody has to open it again.
**A newer one** is installed the same way, over the old one. The pairing stays. The phone says so when the TV's is too old.

If it does not come by itself, open Totum TV on the TV and send it again. No real TV has been tried yet: see "Not proven" below.

## On the TV

- **Waiting:** the TV's name and three steps. It also says when there is no network, when Android does not let it use the local network,
  when it cannot announce itself after three tries (it goes on trying), and, in place of the steps, when the phone was lost. A button
  forgets the paired phones, after a second press.
- **Buttons:** the chosen one is filled, has a light ring and is larger; the others are only outlined. One is chosen as soon as the
  screen shows (`TvButton`).
- **Pairing:** the phone's name and a PIN of six digits, for two minutes. Back refuses.
- **Playing:** the picture, or the title in the middle when there is only sound. The words go away five seconds after the last
  button while it plays, and stay while it loads, is paused or has failed. The screen stays on only while something plays.
- **A song comes with its picture** where it has one: Totum TV counts as a screen (ADR 302), so the phone sends the picture unless Listen
  was pressed there or it is on mobile data.
- **The remote:** OK pauses and plays, left and right go back and forward, the next and previous buttons move the phone's queue, Back
  twice stops. Each asks the phone.

## Ready without being open

- **Another app or a screensaver over it** pauses what plays, and play on the phone brings it back. Home and standby end it.
- Once a phone is paired, a small service keeps the TV findable: while another app is open, after an update, and from the moment the TV
  starts. "Always ready for your phone" on the waiting screen turns it off after a second press, and on again with one.
- **It opens by itself**, and wakes the TV, when a paired phone plays something. Not when a phone only connects or sends something paused.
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

## Not built yet

- Photos, and the album picture with a song: [the next pull request](../todos/totum-tv-photos-and-album-pictures.md).
- Sound the TV has no decoder for (Dolby, DTS), and telling the phone more exactly what it plays:
  [Totum TV decodes for itself](../todos/totum-tv-decodes-for-itself.md).
- Subtitles, and an update check on the TV.
- On the TV's screen a tablet is still called "the phone". On the tablet itself every text says "tablet".
