---
title: 📖 A book with many chapters can start late since Media3 1.11.1
kind: todo
status: open
priority: medium
area: playback
updated: 2026-12-25
---

# 📖 A book with many chapters can start late since Media3 1.11.1

An MP4 book (`.m4b`, `.m4a`) can carry a list of chapter titles. Media3 1.11.1 reads every title before the first sound, and
opens the file again for each title that does not lie next to the last one. We show none of those titles.

**Measured** on the CI emulator (API 35) on 25 December 2026, with generated books of about 2.5 MB and 12 chapters, and 100 ms
added to each open (`HowManyOpensAChapterListCostsTest`). "Through our own sources" is our cache and ranges in front.

| Book | Opens, 1.10.1 | Opens, 1.11.1 | First sound through our own sources, 1.10.1 | the same, 1.11.1 |
|---|---|---|---|---|
| no chapter list | 1 | 1 | 823 ms | 465 ms |
| titles side by side | 1 | 2 | 476 ms | 633 ms |
| titles spread through the file | 1 | **14** | 481 ms | **2,109 ms** |

Through our own sources each number of opens is one higher (two higher for the spread-out book on 1.11.1), because the length is
asked for first, once for each book and not for each chapter. The opens were the same in every run. The times are one run
each on two emulators, and the first book of a run also pays for starting the player, so trust the opens and not small
differences in time.

**An estimate, not measured:** a book of 40 spread-out chapters on a line where each open takes 100 to 300 ms would be silent
for 4 to 12 s longer. How common spread-out titles are in real books is not known.

**The cure to try.** Wrap `Mp4Extractor` in our own extractor chain (`totumExtractors()`) and hide the chapter reference
(`chap` inside `tref`) while the header is read, so that Media3 never sees a chapter list. An issue for Media3 goes with it.

**Why it waits.** It is playback, and Dewi is away until mid-January 2027 and cannot check it on the phone.

**What brings it forward:** a phone report with slow book starts. Look for these lines, for a book:

- `latency: first sound for <id> …ms after play(); the whole session opened N stream(s) in that time` (`StartLatency`). One or a
  few is normal; about as many as the book has chapters is this. N is the session's, so a read-ahead of the next item or a
  play on a device in the same moment counts too.
- `cache: through the cache from <byte>: …` (`PlaybackCache`) shows where the file was opened, but only once in 5 s for each
  item, and `cache.opens` counts the whole session.

**The same bump, a fragmented MP4 with no index (`sidx`).** With jumps refused, as by our SABR source, 1.10.1 took 1 open and
0.2 s to a sound. 1.11.1 takes 5 opens and 1.1 s, and by the code it lands past the first fragment's header, so the first moment
is probably lost. YouTube is taken to send the index, because the lengths fit; no `sidx` box itself has been read. Nothing to
change for it now.
