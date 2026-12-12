---
title: Diagnostics and gate follow-ups (wave F, pack F2)
kind: todo
status: open 2026-12-11 (ADR 238 built and unit-tested; not seen on a phone)
area: diagnostics/network
priority: low
updated: 2026-12-12
---

# Diagnostics and gate follow-ups

What ADR 238 left on purpose, each with what would settle it.

- **The freshen can never finish in its budget (Dewi's call).** 1,634 feeds at 2 a second is about 14 minutes; the budget is
  8 minutes, and the field run ended with 670 channels still stale. ADR 238 only moved the sweep to the background lane; the
  cadence (on open, every 2 h) and the budget were not touched. Choices: slice the sweep (check the 250 stalest each run), a
  longer `maxAge` than 6 h, or a longer budget on charger and Wi-Fi. No clear default, so not built.
- **Does the sweep slow down on two slots?** The background lane holds at most half the four slots, so the sweep now has two.
  It keeps 2 a second only while a feed answers in under a second. Read the next report: the freshen's own line
  (`channel freshen (...): ... stale before=N after=M`) against an earlier one, and the gate's summary line.
- **The group page load is still on the normal lane.** `GroupFeed.refresh` / `ChannelSourceItems` run when the user opens a
  group, with a loading strip on the screen, so someone is waiting. The ideas pass listed them with the unattended checks; only
  the unattended check (`GroupNews.check`, the hourly worker and app open) moved. If a page load turns out to starve a tap, give
  it the same lane (it would then be capped at two slots).
- **Other hand-written "same as last time" checks.** `TargetsRepository.lastSummary`, `AlarmBoardService.lastLogged` and
  `JudgedNetworkHealth.lastLogged` do by hand what `LogOnChange` now does in one call. Moving them is a tidy-up, not a
  fix; left so this change touched only what the field showed.
- **The busy bar and the ten older background callers.** `Busy` now ignores the background lane for every caller, not only the
  channel check. If anything that used to flash the bar (an album-year look-up, a length back-fill) is missed on a phone, the
  place to look is `Busy.begin`; the activity snapshot still says how many background calls were in flight.
- **A ring line per tag at a glance.** The `log-ring` line counts drops since the app started. A per-tag "lines kept now" count
  in the state block would say how full each tag is without reading the trail; not built (the trail itself answers it).
