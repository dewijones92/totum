---
title: Stats
kind: feature
area: library
status: built — awaiting a week of real use on Dewi's phone (play quality and TV time added 2026-12-11, not yet seen on the phone)
updated: 2026-12-26
---

# Stats

Library → **📊 Stats** (ADR 44). Everything is computed when the page opens from the event log
(`files/stats/events-YYYY-MM.jsonl`) and Exsurge's stored outcomes.

| Section | What it shows | Drill-down |
|---|---|---|
| Period | Today, Week (default), Month, Year, All time | — |
| 🎧 Listening | plays and time for everything, music, podcasts, videos; watched vs listened; 🔥 streak and longest | — |
| 📈 Over time | bars per hour (today), day (week, month) or month (year, all time); plays or hours. As many labels as fit, each whole (2026-12-26; before, "03" broke in two on a narrow screen) | tap a bar: its plays. TalkBack reads each bar ("Thursday 24 December, 4 plays") and opens it |
| 🏅 Top | artists, songs, albums, shows, channels, by counted plays then time | tap a row: its plays |
| 🕰️ When you listen | weekday × hour heatmap of time heard; on a narrow screen its squares get narrower, so all 24 hours are there (2026-12-26; before, the last ones were cut off); TalkBack reads one sentence a day | — |
| 🏛️ Exsurge et Disce | summons, obeyed, skipped, missed, snoozes, Just walk, paused, steps, standing, practised, time off | — |
| 📱 Flat-phone nudges | nudged, turned on (within 15 min), not today, ignored | — |
| ⏰ Daily alarms | asked, yes, no, rang, snoozed, stopped, average time to stop (snoozes included) | — |
| 🧭 App use | searches, downloads and MB, pins, shuffles, videos shown | — |
| 📱 Phone use | unlocks, screen time, longest gap, per hour and 7/30-day trends, first apps, unlock nudges (own section, own range; see [phone-use](phone-use.md)) | tap a bar or an app: its unlocks |
| 📶 How plays went | per day over the last 7 days: plays (and how many never started), stalls, time buffering, median time to start, plays at or above the remembered quality (of those that know both heights), time on a weak link. Own range, advisory wording, no score (ADR 234) | — |
| 📺 Time on TVs and cast devices | minutes today and in the last 7 days per TV, Chromecast or phone-cast target; a number only, no limit; counted while the app could see it playing (ADR 234) | — |

A play **counts** once 30 s or half of it has been heard. Recording started on 2026-10-14; Exsurge reaches back
through its saved outcomes.

## Where it lives

- `lib/stats/` — `StatEvent`, `StatsCodec`, `ListenStats.kt`, `Bar.kt`, `SideQuestStats.kt`, `DayQuality.kt`
  (`playQuality`), `TargetMinutes.kt` (`targetTime`) (pure, unit-tested).
- `app/…/stats/` — `StatsLog` (file log), `ListenRecorder` (looks once a second, only while something plays), `DownloadStats.kt`; `PlayStatsRecorder` (started in
  `TotumApplication`) drives `PlayQualityTracker` (one `PlayQuality` per play, recorded when it ends, a never-started
  play included), `LinkWeakTracker` (`NetworkHealth` WEAK spans) and `TargetTimeTracker` (phone cast plus the Pi's TV and
  Chromecast targets, sampled every 15 s). `PlayedPictures` holds the height the launcher chose and the height
  remembered (`VideoPlaybackLauncher.onPictureChosen`).
- Not recorded: a play still going when the process is killed (the listen recorder recovers its own; this does not), and
  TV time on the Pi while the app is closed or away from home. Both are said on the page or here, not hidden.
- Hooks: `ExsurgeController` (`record`), `DailyAlarmController` (`record`), `FlatPhoneNudge`,
  `ExsurgeActionReceiver`, `SearchViewModel`, `Pins.kt`, `ShuffleAll`, `ArtistShuffle`, the album page, the
  Queue's shuffles, the Videos tab's Show videos.
- `app/…/ui/stats/` — `StatsViewModel`, `StatsScreen`, `StatsParts`, `StatsCharts` (`BarChart` serves both the listening and the phone-use bars), `StatsSpoken`.

## Logged

`[stats] listen began: … as MUSIC (queued=true)`, `listen ended (why): … heard Nms of Mms, counts=…`,
`recovered a play cut off …`, `download finished: … bytes`, `stats read N event(s) from F file(s);
unreadable lines: U`, `showing WEEK: …`, `drill into "…": N listen(s)`.

## Tests

`:lib:stats` `ListenStatsTest`, `SideQuestStatsTest`, `PlayQualityStatsTest` (per-day numbers, midnight split, codec
round trip), `TargetTimeStatsTest`; `:app` `ListenRecorderTest` (heard time, pauses, recovery after the process dies,
how a paused play closes, no look while nothing plays),
`StatsViewModelTest` (periods, both drill-downs, the play-quality and TV cards), `PlayQualityTrackerTest`,
`LinkWeakTrackerTest`, `TargetTimeTrackerTest`, `ChoicesSurviveTheNextVideoTest` (the launcher reports played and
remembered heights).

## First-use proof (ADR 234)

Separate from the Stats page: `FirstUses` (`:lib:common`) logs one `first-use` line the first time each wired feature
runs on a real phone and adds it to the next report's state block as `firstUses` (and `firstUses.notSeenYet`). See
`docs/how-to/logging.md`.

**Undo is not a download (2026-12-25, [ADR 280](../adr/0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md)).** A copy that is brought back with Undo is not counted again. Test: `DownloadStatsTest`.
