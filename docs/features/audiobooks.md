---
title: Audiobooks
kind: feature
status: shipped
area: search
updated: 2026-12-25
---

# Audiobooks

**Ask (2026-10-31):** "a way to search audiobooks … torrent audiobook sites … similar to the way we do
for torrents". Decisions and reasons: [ADR 105](../adr/0105-audiobooks-are-books-from-the-archive-and-torrents.md).

## What it does

- Search shows one **🎧 Audiobooks** section: free books (LibriVox and the Internet Archive, marked 🆓 Free) and, with a
  home server, audiobook torrents (AudioBook Bay 5 pages, Knaben, The Pirate Bay's Audio Books), ranked together by how
  well the title matches, free and torrent taking turns; 8 at a time with Show more, up to 40 from each source.
  When nothing could be reached, the home server is named only where one was asked (2026-12-25).
- ▶️ on a free book plays it from where you were: every chapter is queued as one group, starting at
  the chapter in progress or the next one you have not finished. Tapping the row opens the book.
- The book's page lists its chapters in order with **▶️ Play the book / Resume at chapter N of M** and
  **⬇️ Download the book** (choose chapters; downloaded ones are already unticked). Tapping a chapter
  plays the book from that chapter. There is no subscribe button.
- An audiobook torrent plays like any torrent (prepared on the home server, through the VPN); its audio
  files queue in chapter order and an `.m4b` book plays as one item.
- A long-press on a free book's row (search, Ask) opens a small menu: **Share** (the title; a book has no single
  address), **🙅 Not for me** (the book, so Ask stops suggesting it) and Details. There is no Star, no queue or download
  entries and no Copy link, because a book is a feed of chapters, not one playable thing (recorded in
  [ADR 108](../adr/0108-consistent-everywhere-and-its-recorded-exceptions.md)); its chapters have the full menu.
- Audiobooks appear only in the 🎧 sections, never among the film torrents. AudioBook Bay results say its seeders are not reported. Book chapters carry no follow mark.
- Book chapters keep your speed, never skip silence (a toggle while one plays is for that chapter
  only), and are never cut short by a quiet ending. Rows wear 🎧 BOOK.

## Seam

`ArchiveBookSearchSource` and `TorrentSearchSource(category = AUDIOBOOKS)` behind `SearchSource`; a
book is a `MediaSource.PodcastFeed` at `archive.org/metadata/<id>`, read by `ArchiveItemParser` in
`DefaultPodcastRepository`; `BookPlayer` (app) starts a book; `MediaContentKind.AUDIOBOOK` tunes it.

## Logs

`[audiobook]` lines: each Internet Archive search (books found, how many LibriVox), a book page opened,
which chapter a book starts at and why ("where you were" or "chosen", finished and started counts), a
book that would not load. `[torrent]` says which indexers an audiobook search asked and how many carry
no audiobook category; `apibay … &cat=102`. `[playback]` says when a chapter plays with skip-silence off.
