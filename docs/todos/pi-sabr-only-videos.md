---
title: 🏠 The Pi cannot play or download YouTube videos that are only offered over SABR
kind: todo
area: pi/video
priority: medium
status: open 2026-11-28 (found in the real-device run of that day; not built; the log line it needs first is in, 2026-12-25)
updated: 2026-12-25
---

# 🏠 The Pi cannot play or download YouTube videos that are only offered over SABR

The phone can resolve and stream a signed-in YouTube video that YouTube offers **only over SABR**; the Pi's `totum serve` cannot.
When YouTube's SABR-only experiment strips the direct URLs from the signed-in TV answer, the Pi resolves nothing from that
answer and falls back to yt-dlp's HLS, which is then cast through Totum's HLS relay
([ADR 156](../adr/0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md), the 2026-11-28 amendment, `HlsRelay`). That works
but it is the slower, lower-quality, yt-dlp-shaped route, and a video that yt-dlp cannot fetch either is simply lost to the Pi.

## What the code does today

- The phone wires SABR into its resolver and its downloads: `sabr = AndroidSabrRoute` (`app/.../di/AppContainer.kt:1244`, the
  download routes) and `sabrEnabled = { appPreferences.settings.value.sabrPlayback }` (`AppContainer.kt:1296`, the `VideoResolver`).
- The Pi builds the same two pieces without it: `sabr = SabrRoute.NONE` for the download strategy
  (`cli/.../serve/HomeDownloads.kt:170`) and no `sabrEnabled` for the `VideoResolver` it builds in `resolverFor`
  (`HomeDownloads.kt:175-190`), so `VideoResolver`'s default `{ false }` (`core/video/.../VideoResolver.kt:65`) holds and
  `overSabr` returns null at its first line.
- With the account's TV answer stripped of direct URLs, `SignedInTvPlayer` logs
  `<id> as <client> -> OK but nothing fetchable: <why>; no signed-in answer` and returns null, which is the line seen on the Pi
  as `as downgraded TV -> OK but nothing fetchable`. The resolve then drops to yt-dlp.

## What a fix would take

Not built; this is the shape, to be refined before any code.

1. **A Pi `SabrRoute` for downloads.** `AndroidSabrRoute` copies a `SabrStream` to a file, and gets its stream from `sabrStreamFor` in
   `:core:playback`, which is Media3 and `@UnstableApi`. The reader itself (`SabrStream`) lives in `:lib:sabr`. The Pi's `:cli`
   does not depend on `:core:playback`, so the route would be a small JVM implementation over `:lib:sabr` that the phone and the Pi
   share, with `AndroidSabrRoute` reduced to the Android-only part (one seam, not a second copy of the copy loop).
2. **`sabrEnabled` on the Pi's resolver**, from a Pi setting, not the phone's `sabrPlayback` preference. Its own default has to be
   decided on evidence, because `overSabr` is off the ordinary path for a reason: a resume position is a seek and SABR cannot seek
   yet ([sabr-cannot-seek](sabr-cannot-seek.md)), and a stalled SABR session is remembered and extracted instead.
3. **How the Pi's cast reads a SABR stream.** A cast item the Pi resolves over SABR has no plain URL for the relay or the stream
   server to fetch, so either the download route is used (fetch to disk, then cast the file, which the Pi already does for home
   copies) or the stream server needs a SABR source. The first is the small one.
4. **Politeness.** SABR requests are YouTube requests and take the same one gate as everything else
   ([polite-youtube-client](../features/polite-youtube-client.md)); the Pi's `Politeness` is already attached to its engine and
   client builder, and the SABR route has to be given it too.
5. **The Pi's dry run on real videos** that are SABR-only today, signed in through the phone's hand-over, before any default is set.

## What the log says (built 2026-12-25)

The Pi's line did not say **why** the signed-in answer had no URLs. Two causes looked the same and want opposite fixes, so the line now
names which it was, with counts, and never a link, a token or a title. Nothing more is asked of YouTube: it reads the answer already here.

| The line says | What happened | What it asks for |
|---|---|---|
| `SABR only, YouTube sent no links` | the formats came with no `url` and no `signatureCipher`, and there is a SABR address | a SABR route, this item |
| `links came, but none could be solved` | formats had a `url` or a `signatureCipher`, and the signature or the `n` was not solved | a solver fix (ADR 189); a SABR route would only hide it |
| `YouTube sent no links and no SABR address` | nothing Totum could use either way | neither |
| `the answer listed no formats` | an answer that says OK and is empty | neither |

- The line: `[resolve] <id> as downgraded TV -> OK but nothing fetchable: <why> (formats= withUrl= ciphered= unreadableCiphers= withN=
  noLink= sabrAddress= sabrConfig= liveManifest=)`. The two lines of the anonymous and the embedded player end with the same words, after
  `[as ANDROID: …]` or `[as EMBEDDED: …]`. All of them count the answer as it came, before solving.
- When links came, the `solved x/y signature(s)` and `solved x/y n parameter(s)` lines just before it say which step failed.
- It is one function, `StreamingData.whyNothingFetchable` in `:core:video`, so the phone says it too. Tests: `SignedInTvPlayerTest`.

**Next:** read these lines in a report from the Pi, and count which of the first two it is, before anything above is built.

## Not decided

- Whether the Pi should ever stream over SABR (a long item cannot seek, a resume is a restart) or only use it to download.
- Whether yt-dlp's HLS through the relay is good enough that this stays low priority: the 2026-11-28 relay is only proved against a
  fake upstream, and a real SABR-only video through it is not yet seen.
