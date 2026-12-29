---
title: What stays on this device is capped at what it decodes, and the Pi keeps the best
kind: adr
status: accepted
updated: 2026-12-28
---

# 313. What stays on this device is capped at what it decodes, and the Pi keeps the best

- Status: Accepted
- Date: 2026-12-28
- Amends: [ADR 194](0194-best-means-the-best-this-device-decodes-and-a-failure-says-why-and-offers-a-way-out.md)

## Context

A tablet report of 27 December: a downloaded video would not play, "VP9 at 3840×2160 is beyond this device, which reaches
1080p". Totum knew the way out, a 1080p copy, and showed only 🎧 Listen, because the message had room for one button.

How that 4K file came to be on the tablet is not known. Reading the code found three ways past ADR 194's cap:

1. A height picked by hand, and the copy taken from the Pi, were never compared with what the device decodes.
2. `bestHeight()` asked whether *any* codec reaches a height. The tablet's AVC and HEVC decoders reach 2160p, and YouTube
   publishes neither that tall, so 4K looked fine and VP9 was what came.
3. The signed-in fallback route took the tallest picture, capped only by a height asked for.

The same cap also applied to downloads on the Pi, where the copy is for 4K TVs.

## Decision

- **Every download kept on this device is capped at `bestHeight()`**: the lower of that and the height asked for. It holds on
  all three routes (yt-dlp, the signed-in one, the copy from home).
- **`bestHeight()` counts only what YouTube publishes at a height**: VP9 and AV1 above 1080p, AVC up to it, HEVC never. Where a
  codec has a hardware decoder, its hardware reach counts and not what software might manage.
- **A copy meant for the Pi has no height cap** (`capToDeviceReach = false`). It still avoids the codecs the asking device
  cannot decode (ADR 127).
- **So a copy at home can be taller than this device decodes**, and `routeNow` then streams a smaller one from YouTube. Not when
  only the sound is wanted, not while casting, and not for something that comes in one size.
- **The taller copy is still a way left**, and never takes the place of a better one.
  - A video that is gone from YouTube resolves to nothing, so the player never starts and no recovery runs. Nothing else is left,
    so the copy at home plays at once.
  - When recovery gives up on a stream, the order is: the disk, one height lower on a weak link, SABR near the start, the whole
    file, **the copy at home**, the stream's own sound, the next item. When this device decodes that height nowhere, software
    included (`decodesAtAll`), the copy at home comes after the stream's own sound instead of before it.
  - It counts as a rescue. When the rescues are used up, the copy and the stream's sound are still tried once if they were not.
  - It is replayed once after a fault, also when the server at home does not answer, and then given up on until the item is
    started again. The stream's own sound still comes after it: the stream is looked up again for that, once.
- **The copy at home is always tried with its picture when it is taken this way.** `decodesAtAll` only says where it stands in the
  order, because neither its codec nor, for an older copy, its real height is known beforehand.
- **What this device cannot show then plays as sound**: the sound of the same copy goes on from the same place, by the route
  🎧 Listen takes, with a message that says so and offers a TV. So the queue does not stop there. No recovery hears of this: a
  decoder that fails is a `CouldNotPlay`, and a picture that no decoder takes at all is left out by the player without any
  error, which `PictureDecoderWatch` reports as `PictureLeftOut`. This is now the rule for every item,
  [ADR 327](0327-a-picture-that-fails-here-never-stops-the-queue.md), which also says how long the picture stays off. The next play
  asks for the stream first again.
- **What counts as the height is the shorter side**, so an upright 1080 × 1920 video is 1080p here too.
- **A film or podcast that comes in one size is never capped**: there is no smaller copy to fetch.
- **The way out is no longer hidden behind 🎧 Listen.** For some hours a failure showed two buttons; since ADR 327 the sound goes on by
  itself and the way out is the one button.

## Consequences

- A 4K file that is already on a tablet stays there until its "⬇️ Get a 1080p copy" is tapped.
- "Best" for the Pi may now be a bigger file than before when a tablet asked for it.
- When a video is gone from YouTube, the taller copy at home is still taken: a download with the notice that says so, a play with
  the Pi named as where it comes from.
- **Limit:** a height stored before this change stays as it is, on the Pi and on the phone, so an older upright 1080 × 1920 copy
  at home still counts as 1920. It is streamed instead. When the stream will not play it is played from home with its picture,
  but on a device that decodes no 1920p it is tried after the stream's own sound, so the sound alone can play first.
- The log says why: `the taller copy at home of … is asked for` with its height and `decodesAtAll`, `its stream will
  not play, so the copy at home plays`, `no decoder here takes its picture`, `this device cannot show its picture, so its sound plays`, `effectiveCap=` on
  the selector line, `tooTall=` when a copy at home is offered, and the button of a refusal.

Tests: `ABestDownloadIsTheBestThisDeviceDecodesTest`, `HomeCopyRespectsDeviceReachTest`, `PlayRouteTest`,
`ATallerCopyAtHomeIsTheLastWayLeftTest`, `PictureDecoderWatchTest`, `VideoHeightProbeTest`, `WayOutTest`, `WhereThisPhonesQueuePlaysTest`.
