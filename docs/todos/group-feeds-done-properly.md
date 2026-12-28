---
title: Group feeds done properly — date order, new marker, notifications, a Library tile
kind: todo
area: video
priority: high
status: built 2026-10-29 (ADRs 94, 95, 96), awaiting Dewi on the phone
updated: 2026-10-29
---

# Group feeds done properly

**Ask (Dewi, 2026-10-29):** *"[Backpacker Bix] and the related channel [Carry On Cod] and related channel Bold and
Bancroft [Bare and Buoyant]. I want a way to see those all in just one list … sorted by date … make it clear once I
go into the app … there's new ones … notifications if there's new ones … make sure the date ordering works correctly
… scroll down to … 40 items … cross-check with browser tests"*; then *"I know we did something in July … check how
good it is."*

**What the July groups actually did (checked 2026-10-29 on totum-api35, the real `groupFeed.itemsFor` against the
three channels' RSS):** all 60 items had `publishedAt = null`, so the newest-first sort did nothing and the list was
Backpacker Bix's 20, then Carry On Cod's 20, then Bare and Buoyant's 20 (Carry On Cod's newest, truly #1, sat at
#21). Each member gives one page (20) and no more. No new marker, no notifications.

**His answers (AskUserQuestion, 2026-10-29):**
- **Where:** a Library tile per group ("🎒 Travel · 3 new") opening the list directly (not behind Show videos), and the
  Videos chip stays.
- **New marker:** "N new" on the tile and chip; 🆕 on every item newer than the last visit, with a "New since you last
  looked" divider; opening the list clears the count.
- **Notifications:** one per new video, tapping opens it; checked about hourly on any network, through the polite gate.
- **Shorts and live:** everything, in date order.

**Ground truth for the check:** each channel's RSS (`/feeds/videos.xml?channel_id=`) gives exact publish times for its
newest 15 (Shorts and live included); merged, those are exact down to the point where the busiest channel's 15th
falls off (2026-06-14, item 31, on 2026-10-29).

**Done:** dates [ADR 94](../adr/0094-a-groups-dates-come-from-the-feed-then-each-videos-own-day.md); new marker, notifications, Library tile and page, CRUD [ADR 95](../adr/0095-groups-say-whats-new-and-live-in-the-library.md).
Watched marks on a group's rows (Dewi's "I watched some of these in Chrome"): each channel is asked as the account,
[ADR 96](../adr/0096-a-group-asks-the-account-how-far-each-video-was-watched.md).
