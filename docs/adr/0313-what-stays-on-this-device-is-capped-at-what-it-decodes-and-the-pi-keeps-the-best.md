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
- **The taller copy is still a way left.** When the stream will not play, the copy at home plays after all. That covers a video
  that is gone from YouTube (nothing resolves, so the player never starts and no recovery runs) and a stream that recovery gives
  up on. From then on it is a copy at home like any other: replayed after a fault, then given up on, so it cannot loop. The next
  time the person plays the item, the stream is asked for first again.
- **What counts as the height is the shorter side**, so an upright 1080 × 1920 video is 1080p here too.
- **A film or podcast that comes in one size is never capped**: there is no smaller copy to fetch.
- **A failure can show two buttons.** A TV that is on, or a smaller copy, comes first and 🎧 Listen beside it. A sleeping TV
  comes after 🎧 Listen.

## Consequences

- A 4K file that is already on a tablet stays there until its "⬇️ Get a 1080p copy" is tapped.
- "Best" for the Pi may now be a bigger file than before when a tablet asked for it.
- When a video is gone from YouTube, the taller copy at home is still taken: a download with the notice that says so, a play with
  the Pi named as where it comes from. If this device cannot show it, the message says so and offers what there is, a TV or
  🎧 Listen.
- **Limit:** a height stored before this change stays as it is, on the Pi and on the phone, so an older upright 1080 × 1920 copy
  at home still counts as 1920. It is streamed instead, and played from home when the stream is refused.
- The log says why: `its stream will not play, so the copy at home plays` when the taller one stands in, `effectiveCap=` on
  the selector line, `tooTall=` when a copy at home is offered, and both buttons of a refusal.

Tests: `ABestDownloadIsTheBestThisDeviceDecodesTest`, `HomeCopyRespectsDeviceReachTest`, `PlayRouteTest`,
`ATallerCopyAtHomeIsTheLastWayLeftTest`, `VideoHeightProbeTest`, `RefusalButtonsTest`, `WayOutTest`, `WhereThisPhonesQueuePlaysTest`.
