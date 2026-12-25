---
title: 📱 On this phone follow-ups
kind: todo
status: open
priority: medium
area: library
updated: 2026-12-25
---

# 📱 On this phone follow-ups

What [ADR 176](../adr/0176-on-this-phone-is-a-source-behind-the-one-player.md) left out and
[ADR 215](../adr/0215-phone-files-and-photos-go-to-the-pis-targets-over-the-home-wi-fi-from-a-keyed-address-on-the-phone.md)
built, with what is still open.

## ✅ Built 2026-12-04 (ADR 215): phone files and photos on the Pi's targets, home Wi-Fi only

The phone serves a keyed `/p/<token>/media.<ext>` address, `TargetsRepository.queue` rewrites a phone item to carry it, the Pi
fetches it; a photo is a still the deck understands (Chromecast and TV as `image/jpeg`, a browser target through `show`,
a speaker refuses). Built and covered by JVM tests only.

## 🧪 Still to prove on real devices (added 2026-12-12, ADR 244)

- **Add files, Open with and Share** (the system picker, the manifest filters, a file in a cloud or app-only folder being refused with its
  reason, the sheet) and **Add files on a playlist page**, on the Pixel.
- **📤 Copy to 🏠 Pi** of a real song and a real film: the strip and notification, the ✅, the room-limit refusal, and the Pi's list showing
  the `home-file:` item; the phone's file untouched.
- Not built: the phone row knowing the Pi has a copy, a copy landing in Jellyfin's music library, a move.

- A phone video and a song on a Chromecast, a Kodi or DLNA TV, a Bluetooth speaker and a browser target, at home, with the
  phone's screen off.
- A photo on a Chromecast and a browser target (a browser page served over https may refuse the phone's http address as mixed
  content: if so the Pi has to relay it).
- The phone staying awake to be fetched: play a long video, pause it for more than 10 minutes with the screen off, resume.
- The Pi's saved queue after 6 idle hours: the keyed address 404s and the item should fail with a clear line.
- The home VPN relay base for a media address (`CastHost.reachableBase` relays only the default port).

## ❓ Open questions for Dewi

- **A photo on DLNA, Kodi or AirPlay.** Refused today ("this kind of screen cannot show a photo from Totum yet"). Kodi can
  show a picture by `Player.Open` of an image and DLNA by a `DIDL-Lite` image item, AirPlay by a photo PUT; each is its own
  control and wants a TV to prove. Which, if any, is worth it?
- **An unknown home-network verdict** (the Pi's address was never learned) is allowed and logged. The alternative is refusing.
- **Expiry and limits** (6 hours after last use, 512 media links, 10 quiet minutes before the locks drop, a 10 s dwell for a
  queued photo).

## Smaller

- Phone items in search results: a new `SearchHit` case matched in each exhaustive `when`.
- Remove a Google Photos copy from the viewer (`ImportedPhoneMedia.remove` exists).
- The first real Google Photos run, after Dewi's Google Cloud client is in a build (steps in
  [phone-media.md](../features/phone-media.md); the consent screen has been in production since 2026-12-04).
- Play queues only the pages loaded; an "add the whole folder" action would need `WholeSource`-style walking.
- "➕ Choose more", with only some photos allowed, does not load the list again: the new ones appear after leaving the page
  (`PhoneBrowse.kt`; found by reading, 24 Dec 2026).
