---
title: A label says who talks and what is a clip, and who says so
kind: adr
status: accepted
updated: 2026-12-29
---

# 343. A label says who talks and what is a clip, and who says so

- Status: Accepted
- Date: 2026-12-29 (the choices are Claude's)

## Context

The owner likes to listen to several people talking, and wants to see which items are that, and which are clips cut from a longer one.
Neither YouTube nor most feeds say so in a field. A wrong label is worse than none: it hides something, or promises a talk that is a
monologue.

## Decision

**A label is an answer with its source**, `YOU`, `SHOW` or `DESCRIPTION`, the strongest first. Each source keeps its own answer (table
`item_labels`, schema 34), so what a person sets hides the others and "Let Totum decide" brings them back. A person can also say it for a
whole channel or show; an item set by itself goes before that. Nobody's silence is turned into an answer: a row then says nothing, and
the item page says "❔ Cannot tell". `LabelBook` is the one place that learns labels and gives them out.

**The rules ask nobody.** `LabelJudge` reads the words that came with an answer Totum fetched anyway: a followed feed, a video that was
looked up to play, the watch page asked for a missing date. Labels stay in the phone's database; a report gets numbers, the log says
what a person set but not on which item or show, and the state dump after a report has none of them. What a person set is in the backup too (`Backup.labels`), as nothing could bring it back.
Music, audiobooks and karaoke have no labels.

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

## Considered

- **A small model on the phone.** GLiClass small was right for 26 in 100, took 1.6 s a text and 559 MB. Jeff needs a graphics card. Neither
  is used.
- **Two hosts named in the feed or in the text**: a feed names both every week, also when one is on holiday.
- **The number of people**: wrong 3 times in 11, so it is not said.

## Consequences

- A change of a rule raises `LabelJudge.RULES`, which is part of the feeds' `PARSE_GENERATION`: every feed is then read in full once.
- A clip does not say of what, and "Play the full one" is not offered: the words do not say it well enough. Comparing the videos themselves could.
- The filters say "known": "👥 Only known conversations" leaves out what nobody can tell, "✂️ Hide known clips" keeps it.
