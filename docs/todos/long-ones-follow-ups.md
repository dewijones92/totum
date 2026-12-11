---
title: Long ones follow-ups
kind: todo
area: library
priority: medium
status: open 2026-11-20
updated: 2026-12-11
---

# 🧘 Long ones follow-ups

Built in [ADR 185](../adr/0185-long-ones-are-built-from-what-is-cached-and-fill-in-lengths-lazily.md); feature doc
[long-ones](../features/long-ones.md).

- [x] **Keep the channel table fresh without the Subscriptions page** (2026-12-11, wave E pack K3, after Dewi's "the newest is 3
  weeks old"). The app-open path and the 2-hourly job refill the stale channels (unmetered, 8-minute budget, a cut-short check
  keeps what it finished); the page says how many are still older than 6 hours. Dewi's call still open: whether the page's own
  refresh should also fetch (a full check is ~13 minutes), and whether a channel's second newest upload should count (the table
  keeps one upload per channel). Check `newestInPool=` in the next report.
- [ ] **Two vetoable calls**, both recommendations in the ADR: podcasts are included under the same per-source cap; the page does
  not obey ADR 19's dopamine-fast gate. Either is a one-line change.
- [ ] **Check on the phone:** the emulator on the real account answered every ask (32 in 11.5 s); the phone's home IP is the one
  YouTube bot-blocked in October, so see whether `lengthCheck` reports "unknown" there (`[longones]` lines, `polite.botRefusals`).
- [ ] **An instrumented test of the tile and page** over a fake container with a stubbed `LongOnes`.
- [x] **No ended live streams, nothing over 4 hours unless a podcast** (Dewi, 2026-11-27, after a 9-hour ATP practice stream
  appeared): done, see the 2026-11-27 amendment of ADR 185. Check on the phone that the ATP stream is gone from the page and that
  `[longones]` lines show `liveStreams=` and `tooLong=` moving.
