---
title: Who talks, and what is a clip
kind: feature
status: shipped
area: both
updated: 2026-12-31
---

# Who talks, and what is a clip

A row says "👥 Conversation" when several people talk with each other, "👤 One person" when one person speaks alone, "⏳ Waiting to check" when the AI at home is on and signed in and has not checked an eligible item yet, "❔ Cannot tell" when the AI checked and could not classify it, and "✂️ Clip" when it is cut from something longer. Music, audiobooks, karaoke, live streams, the owner's own files, and items when the home AI switch is off stay quiet. [ADR 343](../adr/0343-a-label-says-who-talks-and-what-is-a-clip-and-who-says-so.md)
has the rules, their marks and why some of them are silent.

- **On the page of what is playing**, under the facts: both answers and who says so ("📡 The show names a guest", "📝 Its own words say so",
  "✋ You said so", "🤖 The AI at home read a piece of what is said"), "⏳ Waiting to check" when an eligible item is still waiting for the AI at home, or "❔ Cannot tell" with the reason when the AI was asked.
- **To set it yourself**: hold a row → "🏷️ Set the label…". What you set goes before the rest. "🤖 Let Totum decide" takes it back. After that
  "🔁 Always for …" gives the same label to everything from that channel or show, says which one, and tapping it again ends that. It is not
  offered where the item does not say its channel or show, such as a torrent or a shared link that was not looked up yet.
- **To filter a list**: the sheet for sorting has "👥 Only known conversations", "👤 Only one person" and "✂️ Hide known clips", all off at first. They change what a
  list shows, never what plays.
- **Where it comes from**: followed feeds each time they are read, and videos when they are looked up. No request is made for these.
- **From the AI at home**: Settings → "👥 Ask the AI at home who talks", on. When the phone is signed in to the home server, Haiku reads about
  1,000 characters from the middle of the transcript of what comes next in the queue, and says whether several people talk or one person speaks alone. It never gets the
  parts SponsorBlock marks, the title, or anything of your own files. At most 30 transcripts and 100 pieces a day, and not on mobile data.
  It rests for a day after YouTube said "slow down", and for an hour when the home server gives no answer. Both "several" and "one" are shown.
- **While it charges**: Settings → "🏷️ Work out labels while it charges", on. On the charger, on Wi-Fi and while nobody uses Totum, it reads the
  descriptions of up to 200 videos of the queue a night, the biggest channels first, and up to 100 transcripts. "#shorts" videos get their length, so
  that the short ones count as shorts. The switch says how far it is, why it waits, and what the last night brought.
- **In a report**: `queue.labels`, numbers only. It also says how many items of the queue have their sound on the phone and no sure answer, and why. The log says what a hand set, but not on which item or show, and the state dump that
  follows a report leaves the labels of the backup out.
- **In a backup**: what a hand set. A restore adds it, and what the phone it goes to already says itself stays.

## Not yet

- The search has the labels on its rows but no filter for them.
- "Clip of <the whole one>", with a way to open that.
- Videos that are only in a feed, not in the queue, have no description on the phone, so only a hand can label them.

## Known limits

- Two devices with the same videos each read them.
- A phone that holds its battery at 80% may tell Android "not charging" while it is plugged in. Whether the job runs then is not known; Settings
  would show an old "Last time".
