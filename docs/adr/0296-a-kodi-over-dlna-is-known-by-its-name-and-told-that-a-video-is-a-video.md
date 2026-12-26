---
title: A Kodi reached over DLNA is known by its model name, told that a video is a video, and believed only when it has opened it
kind: adr
status: accepted
updated: 2026-12-26
---

# 296. A Kodi reached over DLNA is known by its model name and told that a video is a video

- Status: Accepted (26 Dec 2026; the shape is Claude's and the coordinating agent's while Dewi is away)
- Date: 2026-12-26
- Amends: [ADR 205](0205-kodi-gets-vp9-and-av1-pictures-over-its-hls-by-cutting-them-like-h264-and-hevc.md) (it said that Kodi's DLNA renderer
  cannot be told apart) and [ADR 175](0175-dlna-airplay-and-kodi-carry-the-picture-over-the-one-stream-servers-hls.md) (every item is described as music)

## Context

A phone can cast by itself to a Kodi nearby, and does it over DLNA. A real Kodi 21.3, driven in CI by the app's own code, showed what came of it:

- **Every video was sound only.** Totum described everything as a music track and as `audio/mpegurl`. Kodi picks its music or its video player from exactly these two.
- **The kept place was lost.** Kodi says `PLAYING` before it has opened anything, and drops a seek that comes then. It also drops a seek while it is paused.
- **It says `PLAYING` even when it refused the item.** The class for video with `audio/mpegurl` plays nothing, and the answer is still `PLAYING`.
- **A YouTube video had no picture on a Kodi with a new ffmpeg**, which refuses a segment whose address does not end like a film's. Its picture's address was `video`.

## Decision

All of it is for a DLNA renderer whose description has the model name `Kodi`. Any other renderer gets what it got.

- **A video is described as one**: class `object.item.videoItem` and `application/vnd.apple.mpegurl`. A song stays a music track. The stream server knows which it is
  (`CastStreamServer.sendsPicture`), because it alone knows whether it could read the picture. If the home server makes the stream, or the picture could not be read
  yet, the app's own answer counts: it is a video, and the person did not choose to listen.
- **`CastFormat.HLS_KODI_DLNA`** is `HLS_FFMPEG` with one difference: the address of a picture given by range ends in `.mp4`. The old address answers too.
  A home server is asked for `HLS_FFMPEG`, the name that older ones know.
- **What Kodi can show is one list**, `CastScreen.kodi`, for both ways to a Kodi. Over DLNA H.264 comes first where there is a choice.
- **`PLAYING` counts only when Kodi has opened our item**: its `TrackURI` is the address that was sent, and it has a length or a place. The kept place is sent then.
- **A seek while Kodi is paused is held**, shown at once, and sent when it plays again.

`tools/ci/real-kodi.sh` runs `RealKodiTest` against a real Kodi from Ubuntu's packages, in CI, when `core/cast` or the test's own files change. It judges by Kodi's own
remote API: the picture's codec and a time that moves. It is not a required check, because most pull requests do not run it.

## What stays as it was, or unknown

- **The Pi's own "Kodi over DLNA" target** uses the same `DlnaControl`. It gets the kept place, the held seek and the longer list, but it does not say whether it sends a
  picture, so everything is still a music track there. The home Kodi's own way (`KodiControl`) is as it was.
- **When the home server makes the stream** (a film of its own, away from home), the picture's address has no ending. Kodi 21.3 for Android is built with ffmpeg 6.0.1, whose source has no such check. A newer Kodi may refuse it.
- **Not tried:** Kodi for Android, a real TV, and whether a weak one keeps up with 4K HEVC, VP9 or AV1. See [the todo](../todos/kodi-over-dlna-on-a-real-tv.md).
- **Other DLNA renderers** still hear that a film is a music track. Nothing was measured on one, so nothing was changed.
