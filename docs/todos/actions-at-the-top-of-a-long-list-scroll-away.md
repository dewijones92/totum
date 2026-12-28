---
title: Actions at the top of a long list scroll away
kind: todo
status: open
priority: medium
area: ui
updated: 2026-12-28
---

# Actions at the top of a long list scroll away

In the queue, the heading of a group stays while you scroll through it (ADR 325). These lists were read in the code on 28 December for the
same fault: something you need is only at the top, and it is a row of the list, so it scrolls away with it.

| List | What is only at the top | Cure |
|---|---|---|
| Downloads, an open group of files (`DownloadGroupCard`) | close the group, cancel or retry all its files | hold the card like a queue heading. It needs a short form (it is tall, with a progress bar and two buttons), an end to the hold where single files follow a group, and the place kept on closing it |
| Downloads (`DownloadsListHeader`, `failedActions`) | the section chips, sort, filter; Retry all and Clear failed | the page's own header, with `scrollsAway()` |
| A playlist from the account (`PlaylistScreen`) | download, play and shuffle, sort, filter | the same |
| Music and films on this phone (`PhoneMediaList`) | search, sort, folder | the same |
| An album, all songs by an artist (`MusicAlbumScreen`, `SeeAllScreens`) | play, shuffle, save, download | the same |
| New from phones | Dismiss all | the same |
| Videos and Podcasts | which feed or group is shown, the strip of channels and shows; the title row is not affected | the same, if it is worth the height |
| A podcast (`PodcastFeedScreen`) | the media filter chips, and a book's own buttons; the title row is not affected | the same |
| The episode picker | all, none, sort, filter | the same, inside the sheet |

**No fault:** history (one list, no headings by day; its actions are in the header that comes back on scrolling up), your own playlists, a
channel, the long ones, films on the home server, notifications, all subscriptions. The headings in search only name a section, but the sort
and filter of its torrents are a row at the top. A group of channels has dividers with nothing to tap. The kids' pages have headings that open
and close short sections. The queue of a TV or the Pi is the queue page itself, so it has the cure.

**Also:** Up next in the full player shows groups, and a row's menu there has no "Group: <name>" yet.

**How:** `scrollsAway()` for actions of the whole list, which is there and small per page. A held heading only for a group inside a list,
through one shared piece once Downloads needs it too (`OverTheRows` and `QueuePlace` are the start of it).
