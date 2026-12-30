---
title: 🐢 The download of a playing item is only whole when the item is nearly over
kind: todo
status: open, waits for Dewi (it changes how the player reads)
priority: medium
area: downloads/playback
updated: 2026-12-25
---

# 🐢 The download of a playing item is only whole when the item is nearly over

Found on 25 December 2026 from the logs of a slow test and the code ([ADR 186](../adr/0186-one-fetch-per-item-a-playing-stream-is-its-own-download.md),
the amendment of that day). Not seen on a phone.

A YouTube sound that plays is its own download. The player reads the rest of the stream in one open read, the cache locks all of it, and the
download waits behind that lock. The player stays only about 4 to 5 minutes ahead, so an hour's download is whole a few minutes before the end, on any
network. Whoever taps Download for what they are hearing, and then loses the signal, has only those minutes.

**First, a phone report that shows this path runs at all.** Look under `tee` for `downloading it from the bytes its stream already fetched`, then
`its download waits`, `its download goes on after a wait of about … s` and `made its download from the stream's bytes`. Without them there is
nothing to speed up.

**What to do then.** Let the player read a YouTube sound through the cache in pieces of 2 MB instead of one open read. The lock is then as short as a
piece, and the download fills the rest from the far end, as ADR 186 meant, still with one fetch. The network is already asked in ranges of 2 MB below
the cache (`ChunkedDataSource`), so this should add few requests or none. A pause should then no longer need a second fetch after 15 s.

**Why it waits.** It changes the read that every YouTube sound plays through, and somebody has to listen for a stutter on a real phone. Pin first: no gap
between two pieces, a seek, an address that expires between two pieces, the player and the download meeting at the same piece, and
one fetch in every case of `AStreamIsFetchedOnceThoughItIsAlsoDownloadedTest`. It needs a soak.

**Not this:** fetching a second copy beside the stream when somebody taps Download. It is simple, and it breaks "one fetch".
