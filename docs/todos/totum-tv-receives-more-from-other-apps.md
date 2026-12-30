---
title: Totum TV receives more from other apps
kind: todo
area: cast
priority: medium
status: open — films, sound, HLS and DASH over DLNA are built (ADR 315); the rest below is not
updated: 2026-12-28
---

# Totum TV receives more from other apps

Since [ADR 315](../adr/0315-totum-tv-plays-what-other-apps-send-over-dlna-once-somebody-allowed-it.md) Totum TV is a DLNA renderer.
What is left, most useful first:

1. **Try it with other people's apps**, on a real TV: a few Android apps that send over DLNA, one on an iPhone, and "Cast to device" in
   Windows. Write down which of them find it, what each calls itself, and what each does with "loading" while the TV asks.
2. **A row for Totum TV in the receiver matrix** ([ADR 299](../adr/0299-every-casting-change-is-played-to-real-receivers.md)), as one more
   DLNA receiver beside CastBay and Kodi.
3. **Photos**, together with [photos from a Totum phone](totum-tv-photos-and-album-pictures.md): one way to show a picture, for both.
4. **The next item without a gap** (`SetNextAVTransportURI`). Until then an album goes on only if the sending app sends each song.
5. **Subtitles** that the sender names in its description.
6. **A device that gets another address** is asked about again. If that is a nuisance, look for something better than the address that
   DLNA senders really send.

Not to be tried again: Google Cast (a certificate from Google) and AirPlay from an iPhone (Apple's handshake). ADR 315 says why.
