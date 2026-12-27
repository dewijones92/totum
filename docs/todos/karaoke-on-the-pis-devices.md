---
title: Karaoke on the Pi's devices
kind: todo
status: open
area: karaoke/pi
priority: medium
updated: 2026-12-26
---

# Karaoke on the Pi's devices

The phone refuses to send a karaoke song to the Pi and says so (`PhoneFiles.noKaraokeYet`), because the Pi cannot look a song up.

To do, as a change of its own: the phone looks the song up and sends the addresses of the moment with the id. When the page has moved and the Pi gets a 404,
the Pi says so and the phone sends it again. A Pi of an older version must refuse the song, not play something else. The addresses stay out of the
Pi's logs and reports.
