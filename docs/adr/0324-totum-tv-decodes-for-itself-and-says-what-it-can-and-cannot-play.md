---
title: Totum TV decodes for itself, and says what it can and cannot play
kind: adr
status: accepted
updated: 2026-12-28
---

# 324. Totum TV decodes for itself, and says what it can and cannot play

- Status: Accepted, being built. So far only the words below are in the code: nothing fills them in or acts on them yet.
- Date: 2026-12-28
- Extends: [ADR 297](0297-totum-tv-is-a-small-app-that-follows-the-phones-screen-link.md) (the link between phone and TV),
  [ADR 304](0304-a-tv-that-plays-files-is-given-the-original.md) (the original first)
- Source: Dewi, 26 Dec 2026: Totum TV gets the original and decodes it itself. 28 Dec 2026: "I never want it to not play".
  The plan is in [the todo](../todos/totum-tv-decodes-for-itself.md).

## Context

The phone packs everything for a Totum TV as it does for any receiver, because it does not know what that TV can decode. When something
does not play, the TV says so in words for people, from which the phone cannot tell what to convert.

## Decision: the words both sides share

They are `CanPlay` and `CannotPlay` in `:core:cast`, package `…cast.control`, so that any receiver can use them. The examples are pinned in
`totum-tv/version-1.txt`.

### `plays`: what the TV can play, in its hello

```json
{"picture":[{"kind":"video/hevc","by":"hardware","height":2160,"fps":60,"bits":10}],
 "sound":[{"kind":"audio/eac3","by":"passed-on","channels":8}],
 "hdr":["hdr10","hlg"]}
```

- `kind` is the type as Android and Media3 name it. `by` is `passed-on`, `hardware`, `software` or `other`.
- One entry is one set of limits that hold together. A kind may be there more than once.
- **A limit that is not there is not known**, so it is no limit. **A list that is not there was not said. A kind that is missing from a
  list that is there cannot be decoded.** `CanPlay.picture(…)` and `.sound(…)` answer `Yes(by)`, `No` or `Nothing` (not said).
- `hdr` is what the screen shows. Ten-bit decoding is `bits`.

### `cannot`: what does not play of this load, in each report

```json
[{"part":"picture","why":"too-slow","kind":"video/hevc","codecs":"hvc1.2.4.L120.B0","height":1080,"fps":24,"bits":10,"hdr":"hdr10"}]
```

- `part` is `picture`, `sound` or `file`. `why` is `no-decoder`, `too-much` (a decoder, but not for this size), `stopped`, `too-slow`,
  `unreadable` or `other`. Both parts can be there, so that the phone converts once and only what needs it.
- It is there only when converting can help. A failure without it, such as a TV that could not reach the phone, is not cured by converting.
- With an error beside it, the load has failed. Without one, the rest is playing.

### `"anyway":true` on a load: play what you can

The phone has nothing left to try, or somebody wants it so. The TV then plays the part that it can, also a picture that is too slow, and says
the rest in `cannot`. It fails only when nothing is left to play. In the code: `CastLoad.playWhatYouCan`.

## Old and new together

The version stays 1. Every word is an extra that the other side may pass over.

- **An older phone** goes on with `codecs`, `height` and the error in words, which do not change.
- **An older TV** says no `plays` (`canPlay` is null) and no `cannot`, and passes `anyway` over.
- **A later one of either** may use words nobody knows yet. An unknown `by` or `why` reads as `other`, an unknown `hdr` as not said, and an entry
  that makes no sense is left out. What is missing from a list that lost an entry is not known, and a list of which nothing is understood was
  not said, never "none".
- The hello is one line, and a phone reads at most 16 KB of it. A list over 12 KB is not sent, so that the TV can always connect.

## Consequences

- The phone can choose before it sends, and convert only the part that needs it after a refusal.
- What to do with these words on the phone is ADR 323's.
