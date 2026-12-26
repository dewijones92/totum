---
title: Totum TV
kind: feature
area: cast
status: in progress — the TV app is written and has not been compiled or run; the phone's side is not written; no real TV has been tried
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

## Not built yet

- On the phone: finding the TV, its place in the Cast list, typing the PIN, sending, and showing the reason of a failure.
- Photos, subtitles, artwork, an update check on the TV, and receiving while another app is open.
