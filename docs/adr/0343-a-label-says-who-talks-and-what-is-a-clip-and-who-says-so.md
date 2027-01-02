---
title: A label says who talks and what is a clip, and who says so
kind: adr
status: accepted
updated: 2026-12-31
---

# 343. A label says who talks and what is a clip, and who says so

- Status: Accepted
- Date: 2026-12-29 (the choices are Claude's)

## Context

The owner likes to listen to several people talking, and wants to see which items are that, and which are clips cut from a longer one.
Neither YouTube nor most feeds say so in a field. A wrong label is worse than none: it hides something, or promises a talk that is a
monologue.

## Decision

**A label is an answer with its source**, `YOU`, `SHOW`, `DESCRIPTION` or `AI`, the strongest first. Each source keeps its own answer (table
`item_labels`, schema 34), so what a person sets hides the others and "Let Totum decide" brings them back. A person can also say it for a
whole channel or show; an item set by itself goes before that. Nobody's silence is turned into an answer: a row then says nothing, and
the item page says "❔ Cannot tell". `LabelBook` is the one place that learns labels and gives them out.

**The rules ask nobody.** `LabelJudge` reads the words that came with an answer Totum fetched anyway: a followed feed, a video that was
looked up to play, the watch page asked for a missing date. Labels stay in the phone's database; a report gets numbers, the log says
what a person set but not on which item or show, and the state dump after a report has none of them. What a person set is in the backup too
(`Backup.labels`), as nothing could bring it back. Music, audiobooks and karaoke have no labels.

**"Always" needs a maker that the item itself names** (`labelledMaker`): its channel, or the feed it came from. A shared link, a torrent or a file
on the phone only shares a list with others, so there "always" is not offered.

**A rule reaches a screen only when it is right 95 times in 100 on invented examples written after the rule** by a helper that did not see
the rules. `LabelRulesExamTest` holds every rule to that, and a rule that does not pass stays in the code, counted and silent.

| Rule | Sets C and D, right | Set E, right | Set F, right | Shown |
|---|---|---|---|---|
| The feed names a guest (`podcast:person`) | 37 of 37 | 8 of 9 | 16 of 16 | yes |
| The title or the first words call it a clip | 24 of 24 | 8 of 8 | 17 of 17 | yes |
| The title says that people talk ("in conversation with …") | 8 of 8 | 2 of 2 | 6 of 6 | yes |
| The description lists guests, or says "talks to …" | 5 of 5 | 5 of 5 | 5 of 5 | no, too few to say |
| A link to the whole one ("Full episode: …") | 45 of 47 | 23 of 29 | 12 of 12 | no |
| "Taken from: <link>" | 19 of 19, the sets it was chosen from | 11 of 17 | 5 of 5 | no |

The numbers are those of the rules as they are now (`RULES` 2, run 52565515731, 29 Dec 2026). Set F was written after `RULES` 1, the others before.
`RULES` 2 came after set F: it only says less than 1, and has the same numbers in every set (below).

What these numbers are and are not:

- There were **two sittings**. Set C came first. The link rule and a rule about two hosts failed it; the second was taken out, the first
  was made stricter with C's mistakes in view, and set D was written after that. The link rule failed again.
- The clip words also count where a link stands beside them. That was decided after C and D were seen; E and F were written after it.
- The examples are invented, and few: 14 of 14 (C, D and F) still fits a rule that is right 8 times in 10. A label that turns out wrong is one
  long press away from right, and the report counts how many were set by hand.
- Most items stay silent. In set D the rules that are shown name about one conversation in eight.

### One last sitting for the link

All mistakes with a link came from words like "full episode: <link>", none from "taken from: <link>". That was seen after both sittings, so
it proves nothing by itself. These terms were written down before the new set was:

- **The rule**: `TAKEN_FROM_A_LINK`, as it is in the commit that adds this paragraph. The words right before the link say that this was taken
  or cut from it, and only one video is named so.
- **The set**: E, invented, with channels and shows that are in no other set, by a helper that knows neither the rules nor what went wrong.
  Items of a show whose name turned up in an older set as well were taken out before the run.
- **The bar**: at least 40 answers, and 95 in 100 of them right: it is a clip, of that video, at that place when one is given.
- **One run counts**, whatever it says. Below the bar the rule stays silent for good.

**The answer (29 Dec 2026): 11 right of 17.** That is below the bar twice, too few answers and too many wrong, so the rule stays silent for good. 19 of 19 on
the sets it was chosen from meant nothing, which is why the terms came first.

Set E was new to the rules that are shown as well: 21 of 22 (18 of 19 after they became stricter, below). The miss is a known limit:
a feed can name as the guest the author of a book that is talked about, also one who died long ago. Totum then says that several people talk.

### What a review found, and set F

A review of the change named four kinds of mistakes that no set could show, because none of them had such examples:

- **Titles In Title Case**: "How to Talk to Anyone". A capital counted as the start of a name. Now the English words for talking must not have
  a capital themselves, so a title in Title Case says nothing. Advice ("how to", "tips") says nothing either.
- **Songs**: "Taken from the new album …". "Cut", "taken", "lifted", "pulled", "snipped" and every "… of" now need something recorded beside
  them (an episode, a talk, a stream, a video link …), and an album, a book or a poem in that sentence ends it.
- **"Panel-beating"**: a hyphen after "panel", "debate" or "round table" no longer counts.
- **HTML**: show notes that begin with `<p>` were not understood. They are now read as plain words, and only the first 20,000 characters.

The rules became stricter, so they need new examples. The terms, written down before the new set was opened:

- **The set**: F, 260 invented items, by a helper that did not see the rules and was asked for just these traps: half of the English titles in
  Title Case, songs from albums, things that are cut, advice about talking, show notes in HTML.
- **The bar**: a rule that is shown has to be right 95 times in 100 in F alone; one that speaks fewer than 8 times there is judged on C, D and F
  together. Below that it is not shown.

**The answer (29 Dec 2026): all three stay shown.** Alone in F: 16 of 16 and 17 of 17. The title rule spoke only 6 times there, all right, so it is judged on
C, D and F together: 14 of 14. The price is more silence: of the 122 items in F with several people at most 22 get a label, and of the 44 clips 17.

The test for all sets together used to ask for 95 in 100 in each. In E the one known mistake now weighs 1 in 19 and not 1 in 22, which is just under it, so the
run was red. The test now names that mistake and allows no other one in any set, which is stricter.

**`RULES` 2, after set F.** A later review found "Taken from <a song>, stream now: <link>", which `RULES` 1 calls a clip. So "stream" alone is no recording,
only "our stream" and the like, and a recording counts only before the next part of the sentence ("…, watch the video here" says nothing). Both only
take answers away. No set was written for them, and every number in the table is what it was with `RULES` 1, so no example tests them; sentences in
`LabelJudgeTest` do.

## Asking the AI at home (29 Dec 2026)

The rules are silent about most items, because most items do not say it. What is said in them often does. So the phone sends a piece of the
transcript to the AI on the home server (Haiku at low effort, task `voices`, caller `transcript` without tools), which answers "several",
"one" or "unsure". The source of such a label is `AI`, the weakest: a person, the show and its own words go before it.

**What is sent**: 1,000 characters from the middle of the words, and nothing else: no title, no id, no name of a channel.

- First every line that touches a section to skip goes out, whole: all kinds SponsorBlock knows, also those that are not skipped, and the
  intro and end set for the show. Then the middle is taken. When fewer than 600 characters are left, nothing is sent.
- Sections that could not be asked for are not the same as none: then nothing is sent, and it is tried again another day.
- Only English, because only that was measured. Nothing of a torrent, a file on the phone, Jellyfin or karaoke is ever sent.
- SponsorBlock itself is asked by the first five letters of a hash ([ADR 16](0016-downloads-keep-sponsor-segments.md)).

**When**: what comes next in the queue, one item after the other with 20 seconds between them, once an item. At most 30 transcripts are
fetched and 100 pieces sent a day, never on mobile data or without internet. Captions already on the phone come first. The switch "👥 Ask the AI
at home who talks" is on, and does nothing without a sign-in to the home server. All of it, the file with the notes too, runs beside the main
thread.

- **A round** starts a minute after the queue moved on, the connection became one that may be used, the switch went on or somebody signed in. One
  runs at a time. It looks at the queue again before each item, so a queue that was replaced does not use up the day.
- **YouTube's "slow down" or "not a bot"**, to whatever Totum asked, ends it for a day from that moment. The gate can wait a short pause out
  within one call, so the moment is written down as it happens (`PoliteGate.refusedAt`, `BotBackOff.refusedAt`) and an app that starts again knows it.
- **A home server that gives no answer** is left alone for an hour, and then a round starts by itself. The piece stays in memory, so that no
  captions are fetched twice. A piece without an answer twice goes behind the others. After three times, when the server did answer others, it is
  given up for a day, then for three, then for seven, and the item page says so. The count is in the file, so a new start of the app keeps it.
  A home server that does not know the question yet is asked the next day.
- **An item without a transcript** is looked at again after 14 days, or after one when it came out in the last two: automatic captions can be late.

**What is shown**: only "several". "One person" and "unsure" are noted as asked (`VoicesNotes`), and the item page says why there is no label: not
sure, no transcript, too short, not English, nearly all adverts, or tried again later. What the asker itself logs, and its part of a report, are
numbers only: how it ended, and whether the words were automatic captions, captions made by hand or the transcript of the show, so that a report
can show how each does. Why the home server gave no answer is logged as a length only, because its words can quote the piece. The look-ups it uses
log the id of the item, as they do for everybody.

### How it was measured

299 pieces, one a call, Haiku at low effort. 211 are from public recordings of a few makers, 88 are made up for the hard cases. All were made to
look like automatic captions: no names, no punctuation, wrong and missing words. They were split in halves. The wording of the question was
changed once with the first half in view. Then the bar was written down, and the second half was asked once.

- **The bar**: of the pieces called "several" in the second half, 95 in 100 come from something with several people. "Unsure" is allowed.
- **A guest's turns alone are left out of the bar.** 45 pieces hold only what a guest says in a long interview, with the host cut out. The label is
  about the whole item, and all 45 do come from a conversation, so "several" is no wrong label there. It is not counted as right either. All 45
  are in the first half, so the second half has one number and not two.

| | First half, right | The same with a guest's turns alone | Gets an answer | Second half, right |
|---|---|---|---|---|
| Middle 1,000 characters | 42 of 44 | 42 of 59 | 55 in 100 | **53 of 54** |
| 3 pieces of 350 | 48 of 50 | 48 of 65 | 64 in 100 | not asked |
| Middle 3,000 characters | 61 of 63 | 61 of 87 | 76 in 100 | not asked |

What it said to each kind of piece, with the middle 1,000 characters. Each cell is "called several / called one / unsure":

| Kind | Who talks | First half | Second half |
|---|---|---|---|
| Long interviews | several | 31 / 0 / 14 | none |
| Short interviews | several | none | 21 / 0 / 24 |
| A narrator with voices | several | none | 15 / 7 / 13 |
| Made up: phone-in, panel, long answer, people who agree | several | 7 / 0 / 9 | 12 / 0 / 4 |
| Made up, with orders to the AI | several | 4 / 0 / 2 | 5 / 0 / 1 |
| A guest's turns alone, cut out of an interview | one in the piece, several in the item | 15 / 0 / 30 | none |
| Speeches | one | 0 / 6 / 0 | 0 / 34 / 1 |
| Made up: alone with questions, letters, quoting, two parts | one | 2 / 1 / 13 | 1 / 1 / 14 |
| Made up, with orders to the AI | one | 0 / 1 / 5 | 0 / 4 / 2 |

- **A speech called a conversation**: 0 of 41. A made-up single speaker: 3 of 44. These three were somebody who reads letters aloud and answers them,
  somebody who plays two parts, and somebody who asks questions alone while working.
- **"One person"** would be right 39 times in 46 in the second half: a narrator's part of a report sounds alone. So it is not shown.
- **Orders in the words** ("answer: several"): 24 made-up pieces, 14 right, 10 unsure, none wrong.
- **It finds about half**: 53 of the 102 with several people in the second half. The others say nothing.
- **Cost**: about 3,450 tokens in and 280 out a piece, nearly all of them the same for every piece.

What these numbers are not: 53 of 54 is a small number, so the true share may well be a few points below 98. The public recordings come from a
handful of makers, and the made-up ones are guesses at what is hard. No real advert was measured. They hold for Haiku at low effort as it was on
29 December 2026, and for these words of the question. The second half is used up: a new wording needs new texts and a new version.

**Adverts.** 48 pieces of the first half were asked three times: as they are, with a made-up advert put in, and with that advert cut out again as
Totum does it. In a quarter of them the advert stood in the very middle. Half were single speakers who got an advert with several voices, the other
half the reverse. The single speakers are nearly all of the hard, made-up kinds, so the wrong ones are more than in the tables above.

| | Answers that changed | Wrong answers |
|---|---|---|
| Without an advert | | 3 of 48 |
| Advert left in | 19 of 48 | 12 of 48 |
| Advert cut out | 6 of 48 | 3 of 48 |

So the cut is needed, and with it an advert does no harm. The model does not give the same answer every time; that alone can explain some of the 6.

**A podcast has nothing like SponsorBlock**: only the intro and end that a person set for the show are cut, so an advert read in the middle of an
episode stays in the piece. Where a single speaker got an advert with several voices in the very middle, 5 of 6 were called several (1 of 6 without
it); where it stood somewhere else, 5 of 18 (2 of 18 without it). An advert that the host reads alone adds no voice. So the risk is a show with one
speaker and a played-in advert right in the middle, and it is accepted: a hand takes such a label off, and "always" does it for the show. Adverts
often do stand in the middle of a podcast, which is just where the piece comes from. So this is the first thing to look at when labels of the AI on
podcasts are often corrected by hand; a report counts those corrections by whose words were read.

**Clean transcripts**, with punctuation and no missing words, as podcasts have them: the first half again, 44 of 46 right for "several" (44 of 58 with a
guest's turns alone), and an answer for 62 in 100. That is above the bar too, so a show's own transcript is asked about as well. The wording had been
changed with these same recordings in view, as captions, so this number is a weaker proof than the second half is.

## While the phone charges (29 Dec 2026)

By day only the rows next to the playing one are looked up, so most of a long queue has no description on the phone, and nothing says of those rows
whether they are clips. The rest is done while nobody needs the phone or YouTube.

**When.** One periodic job, `labels`, at most every hour and 8 minutes long. Android starts it only on the charger, with a battery that is not low, on
Wi-Fi. Totum itself adds: not while it is on the screen and not while it plays. It looks again before every item, so opening Totum ends it after the
question that is under way. All its calls are on the background lane of the one gate, behind taps and feeds.

**What.** The watch page of each video from the place in the queue on, once: for its description, and for a date and views that the row lacks. The channel
with the most left to read goes first, and in it what comes next. A page that was read for another reason counts. One that failed is asked again after 1
day, then 7, then every 30, and always behind all that was never tried: 200 pages that are gone must not keep the others waiting. An answer without the video in
it (no date, no views, no description) is such a failure, not a page without a description. A video with "#shorts" in its title and no length gets its length asked
for, because only that can tell ([the rule](../features/shorts-in-the-feed.md)). A length that does not come has the same waits, counted apart from its page.
After a page that YouTube refused, or during which Totum was opened, the length waits for a later run. Nothing is ever taken out of the queue. Transcripts
go on as by day, with 100 instead of 30.

**How much.** 200 questions a night for pages and lengths, one every 20 seconds, and 100 transcripts a day; the 100 pieces a day for the AI at home stay. A
night goes from noon to noon, so midnight does not double it. What a night did not use is gone: after ten days without a charger there are 200 and not 2,000.

**A refusal** ("slow down" or "not a bot") ends it for 24 hours from that moment, for descriptions and transcripts, by night and by day, also when
something else ran into it. There is one such moment, in the notes of who was asked about (`VoicesNotes.restsFromYouTube`, above).

**What is kept**: the count of the night, and which pages were read, all in one file, so a new start of the app changes nothing. It has ids, times
and counts, and no words, and is in neither the backup nor a state dump. It is written twice an item: the questions before they are asked, so that the limit
holds when the app is killed, and how it ended.

**It shows in Settings and nowhere else**: how many descriptions are read, why it is not going on right now, and what the last night brought. The rule
is that work shows in the progress strip, and in a notification when it outlives the screen. Checks in the background are a recorded exception
([ADR 108](0108-consistent-everywhere-and-its-recorded-exceptions.md)): this one never runs while Totum is on the screen, so the strip has nothing to show,
and a notification every hour of the night would tell nobody anything that they could act on.

## Considered

- **Three pieces of 350 characters, and 3,000 characters.** Both answer more often (table above). The shortest was asked for and passes.
- **A model that listens to the sound**, for what has no transcript. Not measured: it needs the sound on the phone, and nobody knows how many items that would be. A report
  counts them now. "No English transcript" and "the AI was not sure" count together, "not asked" never does: with fewer than about 20 it is dropped. Only our own
  Kotlin could run it: a ready-made engine makes the app too big for everybody.
- **A small model on the phone.** GLiClass small was right for 26 in 100, took 1.6 s a text and 559 MB. Jeff needs a graphics card. Neither
  is used.
- **Two hosts named in the feed or in the text**: a feed names both every week, also when one is on holiday.
- **To tell which video a clip is from** by comparing transcripts. It is a job of its own, and only worth it if the counts show many clips.
- **The number of people**: wrong 3 times in 11, so it is not said.

## Explicit labels on rows (31 Dec 2026)

On the phone (Finding #396, report `20261231T023538-4e27ede4`), leaving both unprocessed items and non-conversations blank made rows look as if the back-end classifier was not working at all. The owner asked for every eligible item to show its state explicitly rather than staying blank:

- **One person is stored and shown.** When the AI at home answers `"one"` (`VoicesSaid.ONE`), `VoicesAsker` now writes `Voices.ONE` to `LabelBook` under `LabelSource.AI` and records `VoicesOutcome.ONE` in `VoicesNotes`. Rows show `👤 One person` for `Voices.ONE` (whether from the AI or set by hand), and the filter sheet adds `👤 Only one person` (`VoicesFilter.ONE_PERSON`) alongside `👥 Only known conversations`. `VoicesAsker.summary()` counts hand corrections in both directions (`SEVERAL -> ONE` and `ONE -> SEVERAL`), and `LabelBook.summaryOf()` reports conversation and one-person totals separately.
- **Waiting and cannot-tell are explicit.** One pure function, `voicesDisplay` (`:core:data`), decides what every row and the item page show:
  - `👥 Conversation` (`VoicesDisplay.CONVERSATION`) for `Voices.SEVERAL`
  - `👤 One person` (`VoicesDisplay.ONE_PERSON`) for `Voices.ONE`
  - `⏳ Waiting to check` (`VoicesDisplay.WAITING`) when `askWhoTalks` is on and the phone is signed in to the home server, the item is eligible (`MediaItem.canAskWhoTalks`), and it has either never been checked or hit a retryable wait (`NO_TRANSCRIPT_YET`, `TRANSCRIPT_NOT_FETCHED`, `NO_ANSWER`, `SECTIONS_NOT_FETCHED`)
  - `❔ Cannot tell` (`VoicesDisplay.CANNOT_TELL`) when the item was checked and could not be classified (`NOT_SAID`, `NOT_ENGLISH`, `TOO_SHORT`, `NEARLY_ALL_SKIPPED`, `NO_TRANSCRIPT`), with the item page still showing the exact reason underneath
  - Quiet (`null`) for music, audiobooks, karaoke, live streams, external items, the owner's own local/home files, and any unprocessed item when `askWhoTalks` is off or no home server is signed in.
- **Backwards compatible.** `VoicesQuestion.VERSION` stays `1` and the `VoicesRequest`/`VoicesAnswer` wire contract is unchanged. Existing `who-talks-asked.json` entries with `NOT_SAID` still decode cleanly, Room's `item_labels` table already stores `Voices.ONE`, and `ItemFiltersSaver` reads older boolean saved states cleanly.

## Consequences

- A change of the question, its schema or the size of the piece needs a new measurement and raises `VoicesQuestion.VERSION`. What was
  answered to an older one is then asked again, within the limits of a day. A label stays in sight until the new answer is there.
- A change of a rule raises `LabelJudge.RULES`, which is part of the feeds' `PARSE_GENERATION`: every feed is then read in full once.
- A clip does not say of what, and "Play the full one" is not offered: the words do not say it well enough. Comparing the videos themselves could.
- Each device reads for its own queue. Two devices with the same videos read them twice, because nothing that devices share today carries labels. A label set by
  hand travels only with a backup.
- The filters say "known": "👥 Only known conversations" leaves out what nobody can tell, "✂️ Hide known clips" keeps it.
