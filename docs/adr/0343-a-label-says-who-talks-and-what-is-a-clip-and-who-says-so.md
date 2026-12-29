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
looked up to play, the watch page asked for a missing date. Labels stay in the phone's database; a log and a report get numbers.
Music, audiobooks and karaoke have no labels.

**A rule reaches a screen only when it is right 95 times in 100 on invented examples written after the rule** by a helper that did not see
the rules. `LabelRulesExamTest` holds every rule to that, and a rule that does not pass stays in the code, counted and silent.

| Rule | Sets C and D, right | Shown |
|---|---|---|
| The feed names a guest (`podcast:person`) | 37 of 37 | yes |
| The title or the first words call it a clip | 28 of 28 | yes |
| The title says that people talk ("in conversation with …") | 8 of 8 | yes |
| The description lists guests, or says "talks to …" | 3 of 3 | no, too few to say |
| A link to the whole one ("Full episode: …") | 25 of 27, then 24 of 26 | no |

What these numbers are and are not:

- There were **two sittings**. Set C came first. The link rule and a rule about two hosts failed it; the second was taken out, the first
  was made stricter with C's mistakes in view, and set D was written after that. The link rule failed again.
- 28 of 28 counts the clip words also where a link stands beside them; that was decided after both sets were seen. Without those it is 12 of 12.
- The examples are invented, and few: 8 of 8 still fits a rule that is right 7 times in 10. A label that turns out wrong is one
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

## Considered

- **A small model on the phone.** GLiClass small was right for 26 in 100, took 1.6 s a text and 559 MB. Jeff needs a graphics card. Neither
  is used.
- **Two hosts named in the feed or in the text**: a feed names both every week, also when one is on holiday.
- **The number of people**: wrong 3 times in 11, so it is not said.

## Consequences

- A change of a rule raises `LabelJudge.RULES`, which is part of the feeds' `PARSE_GENERATION`: every feed is then read in full once.
- "✂️ Clip of <the whole one>" and "Play the full one" wait for a rule that passes.
- The filters say "known": "👥 Only known conversations" leaves out what nobody can tell, "✂️ Hide known clips" keeps it.
