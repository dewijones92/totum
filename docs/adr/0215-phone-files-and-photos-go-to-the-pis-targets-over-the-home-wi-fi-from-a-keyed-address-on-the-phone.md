---
title: Phone files and photos go to the Pi's targets over the home Wi-Fi, fetched from a keyed address on the phone
kind: adr
status: accepted
updated: 2026-12-24
---

# 215. Phone files and photos go to the Pi's targets over the home Wi-Fi, fetched from a keyed address on the phone

- Status: Accepted
- Date: 2026-12-04
- Builds on: [ADR 176](0176-on-this-phone-is-a-source-behind-the-one-player.md) (phone files are items behind the one
  player; "never sent to the Pi" is what this changes), [ADR 182](0182-a-friends-chromecast-fetches-home-items-from-the-home-server-by-a-session-link.md)
  (`HomeLanProbe`, keys logged as six characters), [ADR 158](0158-targets-end-of-batch-fixes.md) and
  [ADR 174](0174-dlna-and-airplay-are-more-controls-behind-the-one-cast-player.md) (no new wire enum values), [ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md)
  and [ADR 169](0169-play-on-is-a-choice-that-remembers-the-last-device.md) (one destination seam)

## Context

Dewi, 2026-12-04, approved "home Wi-Fi only": videos, music and photos on the phone (Google Photos copies included) should
play on the Pi's Bluetooth speakers, Chromecast and DLNA/Kodi TVs, AirPlay and browser targets through the same Play, Play on…
and queue paths as YouTube and podcast items. ADR 176 refused them because the Pi cannot read a file only the phone holds.
No uploads: the phone serves, the Pi fetches. (Amended 2026-12-12, [ADR 244](0244-a-search-says-where-it-searches-from-a-picked-file-is-a-phone-file-and-a-phone-file-can-be-copied-to-the-pi.md):
that is the rule for playing a phone file on a target. Dewi then asked, in his words, "if I add audio files to Totum I have an option to
move them to the Raspberry Pi so I can play them on other devices with our app", and **Copy to the Pi** now uses the existing upload path.)

## Decision

### One place rewrites a phone item, at the queue call

`TargetsRepository.queue` is the choke point for a redirected play, Play on…, Send to…, Play next on a device and the photo
viewer. Before it calls the Pi it runs `PhoneFiles.share` over the request: each item that is a file on the phone (an id of
`phone:…` with a `LocalVideo` or `Podcast` `localPath`) is swapped for the same item whose handle is
`PlayHandle.Podcast(localPath = <the file>, audioUrl = <the keyed address>)` and whose `mediaUrl` is that address. **The Pi needs
no new code to play a song or a video**: `soundOf` already returns a `Podcast` handle's `audioUrl`, `SoundFiles` treats only
`file:///sounds/…` as a Pi file so the phone path is ignored, and the item id is unchanged so the picture rule still decides
(a rewritten phone video keeps its picture on a TV; a song has none). Keeping `localPath` lets the phone read its own file back
when a queue comes back from the Pi, and makes a second rewrite idempotent.

### The phone serves a keyed route

`CastStreamServer` gains `shareMedia(file)`, a keyed `/p/<token>/media.<ext>` route next to the existing picture route, served
by the same `LocalRanges` (so a TV or speaker can seek). `SharedPictures` is generalised to `SharedFiles` with a `Sharing` kind
rather than a second registry. The key is in the **path**, never `?token=`: the Pi's `ApiKeys` matches `Token=` and the
Chromecast player refuses an address carrying a key. The same file shared twice gets the same address.

- **Expiry:** a link lives 6 hours after its last use (the ADR 182 link precedent); every request renews it.
- **Limits:** 512 media links (least recently used evicted), 16 picture links as before; only file types a TV or speaker can
  play are served, anything else is a 404. (The folders they are shared from, and the
  types: [ADR 276](0276-each-media-controller-gets-the-commands-it-has-a-button-for-and-a-phone-file-is-shared-by-its-folder-and-its-type.md).)
- **Alive while used:** the phone holds its wake and Wi-Fi locks while a target fetches a shared file, and releases them after
  10 minutes with no request (and not while a cast session is open); the next request takes them again.
- **Bug fixed on the way:** `sharePicture` advertised the constant default port, not the port the server bound when the default
  was taken; every address the server hands out now comes from the bound port (`boundBase()`).

### The at-home test is the stronger one

`HomeLanProbe.onHomeLan()` (ADR 182), not `atHome = homeServerAnswered && onUnmeteredNetwork`: the latter is true on a café
Wi-Fi where the Pi is reachable through the VPN, and a phone there cannot be fetched from. `false` refuses with the one string
**"📱 Only while this phone is on your home Wi-Fi"**, used everywhere (the Send to… strip, the Play on… fallback, the photo
viewer). `null` (no Pi address learned yet) is allowed and logged: refusing would stop a first play for no evidence. A file the
phone could not share gives "📱 That file could not be shared from this phone". A refused play falls back to the phone with the
reason said, as every refused target play does; Play on… already hides Pi devices away from home, which is kept.

### Photos are an item the deck understands, with no new wire value

A photo has no `PlayableItem` today, so `PhoneMediaEntry.toStillOrNull(pictureFile)` makes one (`phone:photo:<key>`, the 1920 px
JPEG the screen page already makes) and `PlayableItem.isStill` marks it. It crosses as the same `Podcast` handle, so old phones
decode it; the Pi decides "still" from the id, as it decides "picture". `Picture` is YES for a phone photo as for a phone video.

- **TV and Chromecast:** `PlayRequest.still` skips the manifest and loads the keyed address as `image/jpeg` through the
  existing `play_media` helper.
- **Browser targets:** the existing `showPictureCommand`, with a `direct` flag so the page fetches the phone's address rather
  than its own origin's.
- **Speakers:** refused in the deck's `playableHere` with a logged and shown reason ("a photo needs a screen, and this is a
  speaker"); the rest of a mixed queue plays.
- **DLNA/Kodi/AirPlay:** refused with "this kind of screen cannot show a photo from Totum yet" (`CastControl.showsStills`, false
  unless a control says it can). Left as a question for Dewi.
- **Dwell:** a photo queued with another item gives way after 10 s (`StillPictures.DWELL_MS`, checked by the deck's 5 s watch,
  so 10 to 15 s); the last or only photo stays until Stop. A photo is never called stalled.
- **The viewer:** "Show on a screen" lists picture-capable Pi targets next to the phone's own screen page; picking one calls
  `playOnly` and waits for the start like Play on… does.

## Consequences

- A queue the Pi saved holds a keyed address; after 6 idle hours it 404s and the item fails on its own like a dead stream.
- Nothing is cached on the Pi, so a play away from home stops, with one clear line.
- Away from home or with the phone asleep and the locks released, a Pi play of a phone file can fail; the strip says why.

## Not proven

On a real device: a Chromecast or browser showing an image, a Pi fetching over the LAN, wake-lock behaviour after a long pause
with the screen off, the home-VPN relay base for a media address, and the Media3 custom-command round trip for `shareMedia`.
