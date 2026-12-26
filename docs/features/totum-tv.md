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

## On the TV

- **Waiting:** the TV's name and three steps. It also says when there is no network, when Android does not let it use the local
  network, and when the phone was lost. A button forgets the paired phones, after a second press.
- **Pairing:** the phone's name and a PIN of six digits, for two minutes. Back refuses.
- **Playing:** the picture, or the title in the middle when there is only sound. The words go away five seconds after the last
  button while it plays, and stay while it loads, is paused or has failed. The screen stays on only while something plays.
- **The remote:** OK pauses and plays, left and right go back and forward, the next and previous buttons move the phone's queue, Back
  twice stops. Each asks the phone.

## What the phone hears

Each second and at each change: the load it belongs to, the position, playing, loading, ended, the TV's volume, or why it failed
(`TvFailure`: the picture, the sound, not reached, not from the phone, not on the screen, other).

## On the phone

- **Finding it:** Totum TV stands first in the Cast list while it is open on a TV in the same Wi-Fi. "Totum TV · asks for a PIN once"
  means this phone is not paired with it yet.
- **Pairing:** type the PIN the TV shows. A TV that forgot the phone is forgotten by the phone too, and the next tap asks again. The
  secret is kept with the other credentials: never in a backup and never in a report.
- **Playing:** as on any device chosen from the list. The TV gets the phone's own copy of the stream, never a link of the home server.
- **The place is kept** when the TV is let go, closed or lost, and when it is chosen again.
- **When it fails** the phone says the TV's reason ("the TV cannot show this picture").
- **Phone and TV update apart.** An older one still plays, or the phone says which of the two to update.
- **With the home VPN carrying the local network** the TV cannot reach the phone, and the phone says to turn it off.

## In a report

`[tv-receiver]`: `"<name>" is here [codecs=… height=…]`, each load, and why a TV did not come. `tv=` in the line about found devices
counts the Totum TVs.

## Not built yet

- Photos, and the album picture with a song: [the next pull request](../todos/totum-tv-photos-and-album-pictures.md).
- Sound the TV has no decoder for (Dolby, DTS), and telling the phone more exactly what it plays:
  [Totum TV decodes for itself](../todos/totum-tv-decodes-for-itself.md).
- Subtitles, an update check on the TV, and receiving while another app is open.
- A paired TV whose Totum TV is closed is not in the list
  ([todo](../todos/totum-tv-found-while-something-else-is-open.md)).
