---
title: An attempt that moved bytes should start the retry ladder again
kind: todo
status: done 2026-12-25 (ADR 212 amended; not seen on a phone)
area: downloads
priority: low
updated: 2026-12-25
---

# An attempt that moved bytes should start the retry ladder again

> **Built 2026-12-25, [ADR 212](../adr/0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md) amended.** It takes at least 1 MiB more than any attempt before, and a 429 does not count. Not seen on a phone.

After a network failure `DownloadRetryLoop` waits 15 s, 1, 4, 15 and then 30 minutes. `AttemptTally` counts the failures of the whole
run and never goes back, also when an attempt fetched 100 MB before it failed. So a big download on a link that drops now and then
ends up moving once every half hour.

It matters less since 2026-12-25: yt-dlp now ends an attempt only after three tries without a new byte
([ADR 212](../adr/0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md), amended), so an attempt on a
link that still moves is not ended.

**To do:** when an attempt ends with more bytes kept than the one before, count from the first step again. The restart rule
(`FruitlessRestarts`) already works that way. A test: fail, move bytes, fail, and the next wait is 15 s.
