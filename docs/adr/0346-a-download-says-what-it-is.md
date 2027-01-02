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
file beside the downloads, `download-facts.json`: not in Room, because losing them loses nothing but words. It holds the newest 1,000 that have ended,
and all that have not. Deleting or cancelling a download takes its facts along.

**The speed is measured over the last ten seconds, from the first byte on**: the time a site takes to answer, and what was on the disk before, are no part
of it. It is never written down. The time left is told only once five seconds are measured and the newer half of them goes about as fast as the whole, so
one burst promises nothing. When nothing comes for five seconds the speed goes, on every page, in the notification and in what a screen reader says.

**While a new copy is on its way, the older one is still what is there.** Its facts stay inside those of the new one (`copyHeld`), in the file too. So the
finished row tells the older copy, and when the new one fails, is cancelled or is given up, also after a restart, the older facts are back.

**yt-dlp fetches a film as a picture and then its sound, and names each by itself.** The book joins them into one film: the picture's height and codec, the
sound's codec and language, and the size of both. It counts their bytes one after the other, so the size on the row is that of the file that comes now.
Until the sound has begun there is no time left, and the sum on top says "at least". When bytes come by a route that names no file, the file that was
named before is no longer told.

**Nobody waits for that file.** The manager is built on the main thread, and a tap on a row starts a download there. So what is told is known in memory at
once, and the file is read and written beside it: at most one write a second, always of the newest state, and never two at the same time. What is told
before the file has been read wins over the file. **A process that dies loses the last second of it.** That is accepted, as only words are lost.

**The notes the download manager decides by (`download-notes.txt`: cancels, "no film", who asked, the height, new copies under way) are written beside
the caller too, but nothing of them may be lost.** They are read at once when the manager is built, because decisions need them, and a change is known in
memory at once. The writing (`NotesOnDisk`) does not wait and does not join by time: each change is written straight away, one write at a time, and
changes that wait together become one write of the newest state. **Whoever acts on the strength of a note waits until it is on the disk**:

| Who waits | What would go wrong |
|---|---|
| A cancel on the phone, before it deletes the parts and the record and tells it | the queue would fetch the item again |
| A cancel at home, before the Pi is asked to stop | the queue would fetch the item on the phone |
| The start of a fetch, before its record is made and its first byte comes | after a restart a film could come where only the sound was wanted, or mobile data be used; the parts of a new copy would be deleted as nobody's |
| A film asked for while its sound is coming, before the tap is answered | after a restart only the sound would come |
| A fetch started again after the app stopped, before it asks for anything | a download that kills the app each time would never be given up |

**Nobody else waits.** Deleting a download deletes on the strength of the tap, and an old note about it does no harm. A copy that has landed and a
failed new copy are told from memory; a process that dies in the few thousandths of a second before the write loses
that one change. When the disk takes nothing, those who wait go on after the attempt, and it is logged, as before.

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

While the time left is not known, a screen reader is told no time.

**The Pi tells its facts with each job** (`HomeJob.facts`, all optional). An older Pi leaves them out and an older phone passes over them. A word this
version does not know is read as "not known". Without facts the phone does not say what was asked for: the job's own `audioOnly` is only right once
the file is there.

**A torrent and what Jellyfin keeps are never called an episode.** When their facts say whether sound or a film was asked for (or which file came), the row and details tell that kind, requested height, size and source (`🧲 Torrent` / `🎞️ Jellyfin`) instead of staying blank.

**The details belong to the page, not to the row**, so they stay open when the download goes from waiting to running to finished. They close when it is gone.

**A download that is asked for again while its cancel at home is being written is not stopped**: the newest wish counts.
Only a new wish by hand does that. The queue forgets a cancel when the item leaves it, and that is no wish.

**The state dump has them too**, through the same redactor as everything else in it.

## Looked at, and left out

- Which device asked for a download on the Pi. The Pi does not know: a job says nothing about who sent it, and nothing new is collected for this.
- The network rule of a download on the Pi: it has one network.
- One percentage for both files of a film. yt-dlp tells the size of the sound only when it begins.
- What is still to come of a download that waits after a restart. Its state says 0 bytes although a part may be on the disk, so the sum says
  "size not known" and "at least", and does not count the whole again.

## Not known

- How steady the speed looks on a real phone.
