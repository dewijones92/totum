---
title: The player says everything about the item
in_short: Where the facts about an item come from (About this), for every kind of item
kind: adr
status: accepted
updated: 2026-12-04
---

# 65. The player says everything about the item

- Status: Accepted
- Date: 2026-10-16

## Context

Dewi: "I want the … player page in an elegant way to display everything about the item being played", and, a general
rule, "not just limited to videos, but to any item". He had seen facts on a channel's list (date, views) that the player
did not show, and found the Details tab empty: signed in, the TV player response carries no description.

## Decision

- An "ℹ️ About this" card tops the Details tab: one label and value per fact, built by the pure `itemFacts` (`ItemFacts.kt`)
  from the playing `MediaItem` (`LocalPlayingItem`), the playback state and the disk. Facts: published (long date and
  how long ago), length, views, by, publisher, album, kind, members-only, chapters, subtitles, skip segments, the copy
  on disk and its size, and the source. A fact the item does not know is left out, never shown as "unknown".
- The description comes from the watch page when the player response has none. Two routes, one parser
  (`WatchNextParser.description`, which reads the TV page's `descriptionBodyText` and the WEB page's
  `attributedDescription`, preferring the playing video's `videoSecondaryInfoRenderer`): the anonymous WEB `/next`
  that the Related tab already fetches carries it for a YouTube video (none when that request fails, and only for the
  video it was fetched for, never a podcast playing after it)
  (`RelatedResult.description`, shown by the Details tab), and the account's `/next` is asked only for a row with no
  title. The first version used only the second route, which a titled row (every feed and channel row) never takes, so
  Details stayed empty for most plays; the batch review caught it.
- A channel page stamps its own channel on the items it lists (`MediaItem.listedOn`), because YouTube's channel grid
  omits the channel on every row; so a video played from a channel page knows whose it is, and its follow mark is
  right (it said ❔ unknown on the page of a channel Dewi follows).
- The report carries a `playing.facts` line.

## Consequences

- Tests: `ItemFactsTest`, `TheWatchPageDescribesATvPlayTest`, `AnAutoCaptionIsNamedOnceTest` (an auto caption is no
  longer labelled "(auto-generated) (auto-generated)"), `AVideoOnAChannelPageIsThatChannelsTest`.
- A channel page logs how many of its items arrived without their channel.

## Amended 2026-10-22: the watch page dates the video

Report 20261017T054713 ("I should be able to see the date published of the [archie] video"): neither the queued row nor
the signed-in TV answer carried a date (`published=-` on both), so "About this" had none. The watch page the player
already fetches for the description does (`videoPrimaryInfoRenderer.dateText`, e.g. "Oct 15, 2026", read from a real
response; `videoDescriptionHeaderRenderer.publishDate` as the fallback). `WatchNextParser.publishedOn` reads it,
prefixes such as "Premiered" and "Streamed live on" included (`TheWatchPageDatesTheVideoTest`), and the card uses it
only when nothing else knows the date (`ItemFactsTest`).

## Amended 2026-11-27: one read of the page gives the description, the date and the views

`WatchNextParser.description` and `.publishedOn` were two more walks of the same watch-page body (three parses in
`RelatedVideosParser`). They are now one: `WatchNextParser.facts(body)` returns the description, the day, YouTube's
relative wording and the view count together (`RelatedResult` carries all four), and the card's views and date come from
the playing item, which now has views whichever way it was resolved. A date that is only a day reads "Today",
"Yesterday" or in whole days ("5 days ago"), never hours. See [ADR 192](0192-one-watch-page-parse-fills-views-everywhere.md).

## Amended 2026-12-04: copies are one fact per place

The single "copy on disk" fact (`ItemFact.Offline`) became `ItemFact.Copy`, one per place a copy lives (📱 phone, 🏠 Pi),
each saying sound or video, the height when it was measured, and the size; `itemFacts` takes the Pi's `HomeJob` for it.
The same `itemCopies` also feeds every row's status line. See
[ADR 209](0209-every-row-and-the-item-page-say-where-copies-are-and-what-they-are.md).
