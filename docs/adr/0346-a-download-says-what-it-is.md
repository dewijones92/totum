---
title: A download says what it is, in the same words everywhere
kind: adr
status: accepted
updated: 2026-12-29
---

# 346. A download says what it is, in the same words everywhere

- Status: Accepted (29 Dec 2026; Dewi asked for the format and far more detail, the choices are Claude's). Tested with made-up downloads.
  Not tried on a phone.
- Date: 2026-12-29
- Extends: [ADR 345](0345-a-sound-only-download-never-fetches-a-film-by-itself.md) (which file came, and why),
  [ADR 104](0104-downloads-in-three-sections-and-a-notification-per-download.md) (the Downloads page),
  [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (no UI work per tick), [ADR 65](0065-the-player-says-everything-about-the-item.md) (facts about an item)

## Context

The Downloads page said how far a download was and nothing about what it was. A film of 1.05 GB fetched for its sound looked like any other row. Since
ADR 345 the app knows which file comes, by which route and why, but only the log said so.

## Decision

**One type, `DownloadFacts` in `:core:domain`, holds what is known about a download besides its state**: who asked, when it began and ended, which file
came by which route, how fast it goes, which try this is and what stopped the last one, and whether it may use mobile data. **A fact nobody told is
null and is not shown.** Until the file is known the row says what was asked for, in those words and with the height, and the details say that the file is
not known yet.

**`DownloadFactsBook` keeps them**, in the download manager, so the phone and the Pi do it alike. The facts that outlive a restart are in one small
file beside the downloads, `download-facts.json`: not in Room, because losing them loses nothing but words. It holds the newest 1,000. Deleting or
cancelling a download takes its facts along. The speed is measured over the last ten seconds and is never written down; the time left is told only
once the speed has been steady for five seconds. When nothing comes for five seconds, the speed goes.

**Nobody waits for that file.** The manager is built on the main thread, and a tap on a row starts a download there. So what is told is known in memory at
once, and the file is read and written beside it: at most one write a second, always of the newest state, and never two at the same time. What is told
before the file has been read wins over the file. **A process that dies loses the last second of it.** That is accepted, as only words are lost.

**The words are in one place** (`ToldDownload`, `DownloadFactsText.kt`), used by every page, by the notification and by the item page:

| Where | What |
|---|---|
| ⬇️ In progress, waiting, trying again, ❌ Failed, 🏠 On the Pi | the format on the row, `🎧 Sound only · Opus 128 kbit/s` or `🎬 Film · 1080p · H.264`, and under it `18 MB of 41 MB · 2.1 MB/s · about 11 s left`; **ℹ️ Details** opens the rest |
| 📱 On this phone | the file it is (`🎛️ Opus, 128 kbit/s, webm`), and the rest under Details in the row's menu |
| The top of the page | how many run, wait and failed, how much is still to come, the space left, and the mobile data used today |
| The notification | the same main facts, in full when it is opened out |
| Details in the menu of any row (the queue too), and the facts on the player's page | the same lines; the player's page has the file and its route |

The details offer **🎬 Fetch it anyway** when only a film was to be had (ADR 345), and **📋 Copy** takes all of them as text, with the title as the spoiler
shield shows it.

**A running row has ℹ️ as an icon under its ✕**, at the end of the facts, so that it needs no line of its own and the title keeps its width. A row with a
line of buttons has it there, as a word.

**The reason under Failed is plainer than in ADR 345**: `There was only the whole film, 1.05 GB. Only its sound was wanted (at most 97 MB), so the film was
not fetched.` It does not say that you asked, because only what the app fetches by itself is ever stopped. Rows that failed before keep the old words, and
are still known by them.

**Not drawn for every byte.** The manager writes progress at most once a second, a row reads only its own facts, and a test counts that news of one
download draws one line.

**A screen reader hears when it is ready, not the seconds left.** `ready at about 14:05` is said once, and again only when the estimate moved by more
than a minute.

**The Pi tells its facts with each job** (`HomeJob.facts`, all optional). An older Pi leaves them out and an older phone passes over them. A word this
version does not know is read as "not known".

**The state dump has them too**, through the same redactor as everything else in it.

## Looked at, and left out

- Which device asked for a download on the Pi. The Pi does not know: a job says nothing about who sent it, and nothing new is collected for this.
- The network rule of a download on the Pi: it has one network.
- A percentage for each of a film's two files. The size told is that of both together, and the time left waits until that is so.

## Not known

- How steady the speed looks on a real phone.
