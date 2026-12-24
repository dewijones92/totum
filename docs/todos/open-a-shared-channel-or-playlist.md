---
title: Open a shared channel or playlist link on its page
kind: todo
status: open 2026-12-24
area: app
updated: 2026-12-24
---

# Open a shared channel or playlist link on its page

Sharing a YouTube channel (`/@name`, `/channel/UC…`) or an ordinary playlist (`/playlist?list=PL…`) to Totum used to do nothing and say
nothing. Since [ADR 274](../adr/0274-a-found-thing-is-said-in-full-and-text-is-read-as-the-characters-it-was-sent-as.md) it says
"⚠️ Totum can't open that kind of link yet". This is the feature that would make the message unnecessary.

## Outline

1. **`SharedLink.kt`** already picks out a video and an album (`sharedWatchUrl`, `sharedAlbumPlaylistId`). Add a channel (id or handle) and a
   playlist id beside them, as one sealed answer rather than a third nullable.
2. **`MainActivity.handleShareIntent`** opens the page the app already has: the channel page and the playlist page, in the way the album
   page is opened now. A handle needs one look-up through the gate, shown on the progress strip.
3. **A video link that also names a playlist** (`watch?v=…&list=PL…`) plays the video, as now. Ask Dewi whether it should also offer the list.
4. **The same replay rules** (`shareArrival`) and the same check for kid mode as the other links.
5. **Other sites** still get the message.
