---
title: What was found, missed or shared is said in full, and a feed is read in the encoding it was sent in
kind: adr
status: accepted
updated: 2026-12-29
---

# 274. What was found, missed or shared is said in full, and a feed is read in the encoding it was sent in

- Status: Accepted
- Date: 2026-12-24
- Related: [ADR 149](0149-trip-mode-fills-the-phone-through-the-existing-download-paths.md) (trip mode),
  [ADR 201](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) (`SafeXml`),
  [ADR 240](0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md) (`NoticeKey`)
- Source: six faults found by reading the code (the fourth bug hunt). The seventh, the treat button's timer, is in
  [ADR 196](0196-the-treat-button-puts-a-film-on-the-tv-for-a-while-and-the-pi-ends-it.md). The details are Claude's call.

## Decision

1. **A new-episodes notice is the show's, not the run's.** Its number was its place in that run's list, so the next check's first
   show replaced another show's unread notice, whose episodes were already marked as told. It is now posted as
   `NoticeKey(NoticeKind.NEW_CONTENT, source.id)`. When a show's first notice is still showing, the second covers both lots:
   the count adds up, the newest titles come first, and an episode found twice counts once. What a notice covers is
   kept in the notice itself (`NewContentNotice`, in its extras), so a notice that was swiped away or tapped is simply gone and nothing
   has to be cleaned up. The summary counts everything still showing.
2. **Text is decoded once, then parsed as characters.** A feed was decoded by the HTTP header alone, turned back into UTF-8 bytes and
   parsed by the encoding the document names, so anything not in UTF-8 was garbled. `LabelledText.decode` (`:lib:common`) picks the
   encoding: the byte order mark, then the one the server names, then the one the XML declaration names, then UTF-8. A label
   of UTF-16 or UTF-32 on text that could be read as plain letters to find that label is wrong, so it is read as UTF-8. The
   HTTP text fetcher and the file import both use it. `SafeXml.parse` of a string hands the parser characters, so the label
   no longer matters there, and **what is checked for a DOCTYPE is exactly what is parsed**. The parser features, the entity
   resolver, the NUL check, the prolog scan and the bytes overload (binary plists) are unchanged.
3. **A blank line or a byte order mark before `<?xml` is dropped** before the checks and the parse. The import parser parses the text it
   had already trimmed.
4. **The late trip verdict waits for the saved queue**, up to 30 seconds, as the queue tidy-up does. It was worked out at launch, when the queue
   was still empty, so it wanted nothing and said nothing. A queue that never loads is logged and gives no verdict.
5. **An artist's song list knows when it is partial.** A failed page of the top songs was dropped, and the short list was trusted for a
   day. The failure is carried through, the strip says some were missed, and the kept list is marked `partial`, which makes
   it stale at once: the next shuffle plays it and walks again. A refresh that misses some adds what it found to what was
   held and stays partial. A whole refresh replaces a partial list even when it is shorter.
6. **A shared link Totum cannot open says so:** "⚠️ Totum can't open that kind of link yet. It opens YouTube videos and albums". It covers
   a channel, an ordinary playlist and any other site, shared or opened. (Channels and playlists open since 25 Dec 2026, amended below.)

## Consequences

- A feed that was stored garbled is put right the next time it changes. A server that answers "not modified" sends no text, so an
  unchanged feed keeps its garbled titles until its next episode.
- A notice from before this update has no tag and an old number. It stays until it is swiped or tapped, and nothing replaces it.
- ISO-8859-1 is read as ISO-8859-1. Some publishers mean Windows-1252 by it, and their curly quotes would still be missing. No such feed
  has been seen.
- Artist lists already kept short are not known to be partial, so they last until their day is up.

## Tests

`NewContentNoticeTest`, `NoticeKeyTest` and `ANewEpisodeNoticeKeepsTheOnesBeforeItTest` (instrumented) for 1; `LabelledTextTest`, `SafeXmlTest`,
`OkHttpTextFetcherTest` and `SubscriptionImportParserTest` for 2 and 3; `TripModeTest` for 4; `WalkAllSongsTest` and
`ShuffleAllPlaysAtOnceTest` for 5; `SharedLinkTest` for 6.

## Amendment 2026-12-25: a shared channel or playlist opens its page

The message of point 6 now covers other sites and the kinds of YouTube link that have no page here. The details are Claude's call.

- **One answer for a shared text.** `sharedLinkIn` gives a sealed `SharedLink`: a video, an album, a channel or a playlist. A channel is known by
  `/channel/UC…`, `/@handle`, `/c/…` and `/user/…`; a playlist by `/playlist?list=` with an ordinary list id (`PL`, `UU`, `FL`, `WL`, `LL`, `LM`), on youtube.com
  and music.youtube.com. A made-up mix (`RD…`) has no page and gets the message.
- **A video wins.** A link to a video that also names a playlist plays the video, as before. So does a text with a channel and a video in it. The todo
  asked Dewi whether the list should be offered as well; until there is an answer it is not.
- **A channel you follow opens at once**, once the subscriptions are loaded. When the share itself starts the app they are not, so it is looked up like any
  other, and keeps its own name if that fails. Any other is looked up first, one call to `ChannelRepository` through the YouTube gate, shown on the progress
  strip with Cancel. It gives the page its real name and id. If the look-up fails, the page opens anyway under the name in the link, because the page
  has its own way to try again. A second share cancels a look-up still going.
- **A playlist opens at once**, and its page takes its name from the answer that brings the videos. When YouTube sends none it is called "YouTube playlist". It can
  be pinned once that answer is there, because a pin keeps the name it was made with. One from YouTube Music opens as music.
- **The replay rules are the ones a video has.** A phone locked for a child opens nothing, also when it was locked during the look-up.
- **One place shows the page**: `SharedPages` holds the request, `AnswerSharedPages` in the shell closes the full player and Shorts and hands it to `ShellPages`, which
  now holds the shell's channel and playlist pages together. Since 29 Dec 2026 a shared album goes this way too: it opens over
  whatever was in front, also when the same album is shared twice, it does not open again after picture-in-picture, and a phone
  locked for a child does not open it.

A playlist page needs the YouTube sign-in, as it did from everywhere else. The name was only ever seen in a saved answer for "Liked music"; that an ordinary list
carries it in the same place is not checked. Tests: `SharedLinkTest`, `SharedPagesTest`, `PlaylistPagingTest`, `PlaylistsResponseParserTest`; instrumented
`ASharedLinkOpensItsPageTest` and `ReplayedShareIsIgnoredTest`.
