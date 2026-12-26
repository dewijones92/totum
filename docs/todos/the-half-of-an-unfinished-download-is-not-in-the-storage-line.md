---
title: 💾 The half of an unfinished download is not in the storage line
kind: todo
status: open 2026-12-25
priority: low
area: downloads
updated: 2026-12-25
---

# 💾 The half of an unfinished download is not in the storage line

The storage line on the Downloads page adds up the finished downloads, with the parts kept beside them
([ADR 212](../adr/0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md)), and the pictures saved with them. What a
download that is still running, waiting or failed holds is not in it: `.part` files, yt-dlp's `.part` folders and `.parts` folders. That was so before the
parts were kept. Read in the code, not seen on a phone.

**What it costs.** While a long film waits for signal, up to 8 GiB can be taken that the line does not name. Cancelling the download, or dismissing its failed
row, does free it.

**What to do.** Give `DownloadManager` the bytes held by each record that is not finished, and add them to the line as words of their own ("and 1.2 GB
half fetched"), because no finished row under it accounts for them.
