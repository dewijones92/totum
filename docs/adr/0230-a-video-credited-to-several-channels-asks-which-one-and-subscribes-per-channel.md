---
title: A video credited to several channels asks which one, and subscribes per channel
kind: adr
status: accepted
updated: 2026-12-11
---

# 230. A video credited to several channels asks which one, and subscribes per channel

- Status: Accepted
- Date: 2026-12-11 (wave E, pack K2)

## Context

Phone report 20261210T070542-1431a264 (Dewi, 10 Dec 2026): Go to channel on a video opened a page titled "The Daily Show and 2
more", with one Subscribe for all of them.

Cause, read in the code and the live responses:

- A YouTube collaboration's byline is one string. The item keeps it as `author`, and its `sourceUrl` is the FIRST channel. The
  locator (`MediaItem.statedChannel()`) built a `VideoChannel` from that URL and **titled it with the whole byline**, so the page
  and its Subscribe button were named for three channels and acted on one.
- The byline cannot name the others: in the feed and search responses the "and 2 more" part carries a `showDialogCommand`
  (a `listViewModel` of the credited channels), **not** a `browseEndpoint`. Totum never kept any of it, so no later screen knew
  there was more than one channel.
- The WEB `next` (watch page) response does name them. For a collaboration `videoSecondaryInfoRenderer.owner.videoOwnerRenderer`
  carries the same `listViewModel.listItems[].listItemViewModel` with each channel's `browseEndpoint.browseId` and name; for an
  ordinary video it carries one `browseEndpoint`. Both shapes were read from live public responses on 2026-12-11 and are the
  fixtures `next_collaboration_owner.json` and `next_single_owner.json`.

## Decision

- **Ask the watch page, lazily, once per video.** `YouTubeChannelCredits` (`:lib:innertube`, one `next` call through the
  existing `InnerTubeClient`, so through the one YouTube gate) reads every credited channel with its own `UC…` id.
  `ChannelCredits` (`:core:data`) turns that into `VideoChannel` sources and keeps successes for the session. A failure is not
  cached and is logged under `[nav]`.
- **One rule decides when to ask**: `MediaItem.mayCreditSeveralChannels()` (`:core:domain`): a video (not music), with something
  to follow, whose byline contains " and ". "A and B" cannot be told from a name like "Tom and Jerry", so such a title costs one
  lookup, which then finds one channel and goes on as before. Nothing else asks, so an ordinary row costs nothing.
- **One chooser for every way in.** `ChannelChooser` (`:app`, `ui/common`) is the only thing that asks. Its question
  (`ChannelChoiceAsk`, hosted in `ShellOverlays` beside the download and placement questions) lists each channel with whether
  you subscribe to it. It serves two purposes: `GO` (open that channel's page) and `FOLLOW` (subscribe to or leave that
  channel). The lookup shows in the progress strip ("🔎 Finding the channels of …") and a second tap while it runs is ignored.
- **Go to channel** has one seam, `MediaItemActions.goToSource`, which every screen's row, the item page, the player's menu,
  Search, Videos, Podcasts and Ask already used, and "add to a group" uses too. It asks the chooser first: a pick opens THAT
  channel, a dismissal opens nothing, and anything else (one channel, the lookup failing, nothing showing questions) falls
  through to the old route unchanged.
- **Subscribe is per channel.** On a row whose byline may credit several channels the follow mark's tap opens the same chooser
  in `FOLLOW` mode; each row is its own action ("➕ Subscribe to X" or "➖ Unsubscribe from X") applied through
  `SourceFollowing.set`, with the existing failure toasts. Where the lookup cannot answer, the mark acts as it did.

## Consequences

- A collaboration's channel page is titled with the channel the viewer chose, and its Subscribe is that channel's.
- The mark's pill still shows ONE state, judged from the first channel id (or the byline name). On a multi-channel row it is
  a hint, and the question is where the true per-channel state is shown. Not changed: making the pill say "2 of 3".
- The credited channels are not stored on `MediaItem` (a Room schema bump through queue, history, downloads and playlists). The
  cost is one watch-page request per tapped collaboration per session; the alternative is for a later change if the lookups show
  up as a problem in the report trail (`[nav]` lines name the video, the byline and what the page credited).
- Music is deliberately left to `ArtistCredits`, which does the same job for artists through the YouTube Music catalogue.

## Tests

`TheWatchPageNamesEveryChannelOfACollaborationTest` (parser, two live fixtures), `MayCreditSeveralChannelsTest`,
`ChannelCreditsTest`, `GoToChannelAsksWhichChannelTest` (written first, seen red: "went to the byline's channel page ...
instead of the one picked" and "a dismissed question still opened [The Daily Show and 2 more]"),
`FollowMarkOnACollaborationAsksWhichTest`.
