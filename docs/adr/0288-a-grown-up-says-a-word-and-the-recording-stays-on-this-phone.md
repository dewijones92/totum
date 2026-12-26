---
title: A grown-up says a word of the kids' corner, and the recording stays on this phone
kind: adr
status: accepted
updated: 2026-12-25
---

# 288. A grown-up says a word of the kids' corner, and the recording stays on this phone

- Status: Accepted (a grown-up's own voice was asked for with the kids' corner; the design is Claude's). Tried with made-up tones only: nobody has
  spoken into it on a real phone.
- Date: 2026-12-25
- Extends: [ADR 285](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md)

## Context

Most of the voices in the games are made by a computer, nobody has listened to them, and *ear* has no English sound. A grown-up can say a word better, in
a voice that the child knows. A recording of a voice is personal.

## Decision

On the grown-up's page each word has a microphone beside ▶️. Press it, say the word, press again. Then ▶️ hear it, ✅ keep it, 🔁 say it again or
✖️ drop it.

- **Nothing is kept before ✅.** Until then the earlier sound stays. The new file is written beside the old one and moved into its place, so there is always the
  old one or the new one. A file left by a crash goes when the page is next opened. While one recording waits for an answer, another word's microphone
  names the word that waits and does not throw it away.
- **A kept recording is what the games say.** It also gives a sound to a word that has none, and to one whose app voice was left out: leaving out is about
  the app's voice. 🗑️ brings back what was there before. A recording that cannot be played leaves the word to the app's voice.
- **It stops by itself** after 4 seconds, and at once for an alarm, a call or another app that takes the sound (also for one spoken prompt) or the microphone, a page left or a
  screen switched off, and the kid lock. Each has its own sentence, and nothing is kept.
- **It stays on the phone.** One small file for each word and language in `noBackupFilesDir`, which Android does not back up. Totum's own backup, a
  report, a state dump, the statistics and the home server get nothing of it. A report has the number of recordings. Log lines say recorded, kept,
  deleted or could not play, never which word. The page says this before the first recording: they are gone when Totum is deleted.
- **The microphone** is a permission that Totum already asks for, for its screen recorder ([ADR 135](0135-totum-records-the-screen-with-voice-face-and-taps.md)).
  The manifest gets no new one. This is a second use of it. It is asked for at the first press; when declined, all the rest works.
- **A child only hears.** The recorder is a package of its own, `ownvoice`, that only the grown-up's page names; a test holds the games to that. While the
  kid lock is on, the recorder refuses to record, keep and delete, and the page plays nothing.
- **The sound rule** (`OwnTake`, in `:lib:kids`): the quiet at both ends goes, and so does a short tap on the glass. The loudness is measured as for the app's clips
  (ITU-R BS.1770) and brought to the same −20, with the same ceiling of −1 dB for the peak, so a recording is never louder than the clips are made to
  be. When there is no word above the sound of the room, it says so and keeps nothing.
- **It plays where the games' clips play: on this phone.** The same player plays both, and it knows no speaker or TV.
- While it records, Totum's own playback on this phone is paused and stays paused, as for the games. Other apps pause and may go on afterwards.

**When the app changes a word**, a recording of the word before is kept but never played for the new one, and the page says so beside it (`words-before.tsv`, 26 Dec 2026).
When only the characters or the reading change, the recording goes on being played.

## Alternatives not taken

- **In the backup**: a voice would then leave the phone. Saving the recordings to a file that the person chooses is a [todo](../todos/save-the-recorded-words-to-a-file.md).
- **A smaller, compressed file**: a wave file of a word is about 100 KB, the sound can be cut and levelled exactly, and all words in all languages would be about 20 MB.
- **Taking the last recording as kept when the next word is started**: then a bad one would replace a good one without anybody having heard it.
