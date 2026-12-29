---
title: Karaoke on the Pi's devices
kind: todo
status: done 2026-12-29 (ADR 330; not tried on the real Pi, a real TV or with the real page)
area: karaoke/pi
priority: medium
updated: 2026-12-29
---

# Karaoke on the Pi's devices

The phone refused to send a karaoke song to the Pi and said so (`PhoneFiles.noKaraokeYet`), because the Pi could not look a song up.

Done as [ADR 330](../adr/0330-the-pi-plays-karaoke-songs-and-keeps-neither-their-names-nor-the-page.md). The first plan was that the phone sends the
addresses of the moment. Now the phone sends the page's address and the Pi looks the song up itself at each start. So a song later in the queue still
plays after a new release of the page, and nobody has to send it again after a 404.
