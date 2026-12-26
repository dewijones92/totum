---
title: The copy in your hand comes first, and says so
kind: adr
status: accepted
updated: 2026-12-26
---

# 292. The copy in your hand comes first, and says so

- Status: Accepted
- Date: 2026-12-26
- Amends: [ADR 209](0209-every-row-and-the-item-page-say-where-copies-are-and-what-they-are.md) and
  [ADR 278](0278-everything-you-can-play-says-where-it-is-kept.md) (the words for a copy, and which one stands out)
- Source: Dewi, finding #355, 26 Dec 2026: a film was saved on the device and on the Pi, and they thought it was only on the Pi.
  "Can you fix inconsistencies like this and other consistencies within the app?" The words are the coordinator's and Claude's,
  while Dewi is away.

## Context

The card said two lines. The device's own copy was grey and began with a picture and "Video", with no word for "here". The Pi's
line said "On the Pi" in the accent colour. The one line with words for a place, and with colour, was the wrong one.

The same fact also had other words elsewhere: "ready offline", "Downloaded", "On phone", "On the phone", "can only be streamed",
"can't be downloaded", "Streaming". On a tablet every one of them said "phone". A film 1040 lines high was called "1040p", and a
size was counted in units of 1024 with the names of units of 1000, so Android and Totum gave one file two sizes.

## Decision

**The copy on the device in your hand is said first, stands out, and says "On this phone" or "On this tablet".**

| What the app knows | Words (a tablet says "tablet") | Look |
|---|---|---|
| a copy here | `📱 On this phone · Video · 1080p · 1.96 GB` | the place bold, in the accent colour; the rest grey |
| a copy here and one on the Pi | that line, then `🏠 Also on the Pi` | the second line all grey |
| the same, but the Pi's is another form or height | `🏠 Also on the Pi · 720p` | names only what differs |
| only on the Pi, and the app knows it | `🏠 Only on the Pi · Video · 1.8 GB` | the place bold, in the text colour |
| on the Pi, and a copy is on its way here, or the downloads were not read yet | `🏠 On the Pi · …` | the same |
| a folder or series in Jellyfin | `🏠 On the Pi` | the same |
| not saved | `🌐 Not saved` | grey |
| can never be saved | `☁️ Online only` | grey |
| the Pi did not answer, nothing remembered | `❔ Not on this phone, maybe on the Pi` | grey |

- **Colour is never the only sign.** The order, the bold place and the words "On this", "Also" and "Only" say it without colour. Small labels
  are bold in the theme, so `KeptText` draws the rest of the line lighter.
- **"Only" is a claim, so it needs proof.** `nothingHere` is true when the list of downloads has been read and none is on its way.
- **"plays offline"** is said on the item page and in Details, not on cards and rows.
- **The pictures mean one thing each here.** 📱 is a copy here, 🏠 the Pi, 📥 fetching from the Pi, ✅ done or played. 📱 is also the
  sign for a Short, which is a [todo](../todos/the-phone-sign-also-means-a-short.md).
- The queue's line, playlists, Downloads, the filter, the episode picker, trip mode, the Pi's section and the notifications use the same words.

`copyLines` (`ui/common/CopyLine.kt`) turns the answer of `keptWhere` into these lines, and `KeptLines` draws them. `keptWhere` itself did not change.

### One word for the device

The texts say "phone", once, in `res/values`. **The build writes the tablet's texts from them** (`TabletTexts` in
`app/build.gradle.kts`), with "tablet" for "phone", into `values-sw600dp`. The other way was a `{device}` mark filled in at each use.
One forgotten use would show the mark to a person; with written texts every `getString` is right by itself.

- One text is left alone, because it names a file: `google_setup_body`. The build fails when it no longer says "phone", so the list
  cannot go stale. Two more were on it, `send_to_phone` and `send_picker_none`, until the pages for sending to another device said
  "device" (26 Dec 2026, with [ADR 296](0296-the-same-playlists-on-every-device-through-the-pi.md)).
- The few sentences code makes itself ask `DeviceWord` (`:lib:common`), which the app sets from the same texts. Logs and reports keep
  "phone", so searches in old and new ones find the same lines.
- **Its limit is a split screen.** Android chooses by the space the app has. Half of a 1280 dp wide tablet still says "tablet"; a third of it
  is as narrow as a phone and says "phone".

- **The page a computer opens to be a screen says it too.** `ScreenLink` writes `DeviceWord` into the page it serves (`data-device`), and every
  sentence of the page takes the word from there. The page the Pi serves can belong to either, so it says "phone". So does its link
  "🔀 Switch phone", which can lead to another one.

### A size is the number Android says

`formatBytes` counts by 1000, as Android's own Settings do. **A limit shown and a limit kept are the same number**, so three limits moved
with it. Each is about 5% smaller, or 7% for a gigabyte:

| Limit | Before | Now |
|---|---|---|
| mobile data, "500 MB" | 524 million bytes | 500 million |
| automatic downloads pause when less is free, "2 GB" | 2,147 million | 2,000 million, so downloads run 147 MB further |
| clean-up offers a group, "500 MB" | 524 million | 500 million |

**A line never ends between the number and its unit.** `sizeText` (`:core:domain`) puts a no-break space there, for `formatBytes` and for the few
sizes that are made elsewhere. A text in `res/values` with a size in it has the same space (`\u00A0`), and `ASizeIsNeverPartedFromItsUnitTest`
finds one without.

### A height is a name people know

A cinema film in 1080p has fewer lines than 1080, because its black bars are cut away. `pictureHeightName` (`:core:domain`) says the
usual name when the height is at most 5% below it, so 1040 is "1080p". It never says a name more than 5% higher than what the file
is: 804 stays "804p". Knowing the width would settle that one, and is a [todo](../todos/a-wide-films-quality-name-needs-its-width.md).

## Consequences

- A card with a copy here and one on the Pi is as tall as before at phone size. One with a copy only here can be a line taller, because
  its words are longer.
- A new text that says "phone" says "tablet" on a tablet without any work. One that means another phone goes on the list.
- `ATabletIsNeverCalledAPhoneTest` reads every text at both sizes. `TheCopyInYourHandComesFirstTest` shows Carry on, and
  `ItemCopiesTest` pins the lines.
