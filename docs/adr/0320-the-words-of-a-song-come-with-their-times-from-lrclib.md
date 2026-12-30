---
title: The words of a song come with their times from LRCLIB
kind: adr
status: accepted
updated: 2026-12-28
---

# 320. The words of a song come with their times from LRCLIB

- Status: Accepted (Dewi asked for karaoke and left the choices to Claude on 26 Dec 2026)
- Date: 2026-12-28
- Extends: [ADR 60](0060-a-transcript-tab.md) (lines that follow), [ADR 305](0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md)

## Context

To sing along to any song, its words have to follow it. Totum showed YouTube Music's text, which has no times, and only for songs of YouTube.
LRCLIB is a free, open collection of words with a time for each line. It needs no account. Anybody can add to it, so a song can have several
sets of words, for recordings of other lengths, and some are wrong.

## Decision

**Timed words first, then YouTube Music's text, then any text.** They are asked for when a person taps **Show lyrics**, never before.

**LRCLIB is told the title and the first artist of the song, and nothing else about it**: no length, no id, no other artist, because it only
finds a song that has every name it is given. "(Official Video)" and the like are taken
off the title first. The same question is asked once, one question is asked at a time, and after "too often" nothing is asked for as long as it
says (60 seconds when it does not say, an hour at most).

**LRCLIB is told who asks** (Dewi, 29 December 2026): `Totum v<version> (https://github.com/dewijones92/totum)` as `User-Agent`, because
[its documentation](https://lrclib.net/docs.md) requires a name, a version and a link of every client. Nothing about the phone or the person
goes along. Only these requests say so; feeds, YouTube, the karaoke page and the home server are asked as before. A client with a name may ask
more often, and Totum does not make use of that.

**The length decides which words fit.** Only the same song by the same artist counts.

| The nearest length is | Then |
|---|---|
| at most 3 s away | those words are shown |
| at most 10 s away, or a length is not known | Totum asks which one fits; after "🚫 None of these" they are only offered, in every recording of the song |
| further away | they are only offered: under "🔀 Wrong words?", or under the text without times or "No lyrics were found" |

**A person has the last word.** "🔀 Wrong words?" offers the others, and two buttons move the words by 0.1 s. These choices, and "🚫 None of these",
are remembered for the song, in every version of it: a small file on the phone holds the song's name, LRCLIB's number and the nudge.

**The words are other people's.** They are kept in the cache of this device only, at most 300 answers, and are in no log and no backup. The log names
neither the song nor LRCLIB's number, which anybody can look up. A page that is not an answer, such as a hotel's sign-in page, is not kept.
"Words and times: LRCLIB" stands under them.

**Nobody but the page is asked about a song of the owner's karaoke page.** It is private, and its words are on the page
([ADR 321](0321-the-words-fill-the-screen-and-a-colour-goes-along-with-the-singing.md)).

**One list of lines that follow**, `LinesThatFollow`, for the transcript and for a song. It tells a screen reader which line is current, which
the transcript did not do before.

## Consequences

- A song with no artist is not looked for: a title alone finds other songs.
- Songs, on the phone, only. The words are not on a TV yet.
- A picture of the screen that a person sends with a report shows the words when they are open, as it shows anything else on the screen.
- If LRCLIB is away, YouTube Music's text is shown as before.
