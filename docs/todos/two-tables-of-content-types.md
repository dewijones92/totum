---
title: Two tables say what kind of file an address is
kind: todo
status: open
priority: medium
area: casting
updated: 2026-12-30
---

# Two tables say what kind of file an address is

`contentTypeOf` in `ChromecastPlayer.kt` (also used by the Pi's `StreamRelay`) and `SharedFiles.typeOf` with `OriginalCasts.typeByName`
in `:core:cast` answer the same question. The Pi's table is shorter. Found on 30 December 2026 by reading the code.

| Ending | The Pi, to a Chromecast | The phone |
|---|---|---|
| `flac` | `audio/mpeg` | `audio/flac` |
| `wav` | `audio/mpeg` | `audio/wav` |
| `m4b` | `audio/mpeg` | `audio/mp4` |
| `aac` | `audio/mp4` | `audio/aac` |
| `mov` | `video/mp4` | `video/quicktime` |
| `avi` | `video/mp4` | `video/x-msvideo` |
| `ts` | `video/mp4` | `video/mp2t` |
| `ogg`, `opus`, `mp3`, `m4a`, `mkv` | the same | the same |
| `webm` with sound only | `audio/webm` | `video/webm`, then `audio/webm` where the caller knows it has no picture |
| no ending that is known | by whether there is a picture | nothing, and the caller chooses |
| `mime=` in the address | believed everywhere | believed on YouTube's addresses only |

(With a picture, the Pi says `video/mp4` for every ending it does not know.)

**It might be noticed:** a FLAC, WAV or M4B sent from the Pi to a Chromecast may be refused. Not tried on a device.

**What it needs:** one public table in `:core:cast`, and a look at every receiver in the matrix
([ADR 299](../adr/0299-every-casting-change-is-played-to-real-receivers.md)), because a true name can make a TV refuse what a wrong one let through.
