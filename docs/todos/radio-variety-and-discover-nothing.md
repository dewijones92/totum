---
title: Radio and mix are predictable, and Discover sometimes says it found nothing
kind: todo
area: music
priority: medium
status: radio variety built 2026-12-11 (ADR 27) and again 2026-12-24 with a dial, rests and moods (ADR 256); Discover "nothing" open, not reproducible from the report
updated: 2026-12-24
---

# 🎲 Radio and mix are predictable; Discover says "couldn't find anything"

**24 Dec 2026:** Dewi asked again for a "temperature" and moods. Built as [ADR 256](../adr/0256-a-radio-has-a-variety-dial-and-moods-and-rests-what-was-just-heard.md): a three-stop dial, heard songs
rest, Discover and Deep cuts mixed in, moods, and 🎛️ Tune. Still to do: read the first reports' `dewidebug radio` lines and adjust
the numbers; Discover's "nothing" is untouched. The same day a probe on real radios found an artist's radio always opening with the
same song, songs twice under different uploads, and junk uploads; all three are fixed above Familiar (ADR 256, amended).

Dewi, 9 Dec 2026 (voice note on report 20261209T182953-9ae4114a): a radio or mix is "very predictable, it's just playing
songs of it a million times", can it be less predictable ("temperature"), and "the Discover thing doesn't really work properly,
I find it says couldn't find anything".

## What the report shows

**Radio variety (measured on the 9 Dec state dump, the queue's radio groups):** YouTube Music's radio endpoint takes no
temperature, so the only control Totum has is what it keeps of each batch it is handed. What it keeps is every song not
already offered and not "not for me" (`MusicRadio.wanted`), so a batch dominated by one credited artist is queued whole.

| Radio group | Songs | Distinct artists | Commonest credited artist |
|---|---|---|---|
| Radio · Two Guitar Heroes | 40 | 35 | Francisco Tárrega, 24 (60%) |
| Radio · The Chopin Project : Trilogy | 49 | 72 | Camille Thomas, 17 (35%) |
| Radio · Rodrigo: Cançoneta … (the longer one) | 48 | 88 | Sir Neville Marriner, 13 (27%) |
| Radio · Pepe Romero | 110 | 116 | Pepe Romero, 29 (26%) |
| Radio · María (123 across three blocks) | 123 | 110 | Francisco Tárrega, 26 (21%) |

So the complaint is real for the artist level: one credited name can fill a quarter to three fifths of a radio block.

**Discover "couldn't find anything":** not reproducible from this report. The report's trail holds no `[discover]` line at all (the
tag is kept, so Discover was simply not started in the window it covers), and the dump has no Discover group. The toast text is
the `NothingBecause` ending, so a reason was shown; the code paths that end that way are: no artist found for the seed
(`Resolved.NotFound`), the walk dry (`DiscoverWalk.dryReason`: no similar artists, or all near artists heard in the last 14 days
and none lists anyone new), or YouTube Music not answering (shown as a failure, not "nothing"). Each logs its reason
(`"<title>": nothing queued near <artist> (dry=…, failure=…, reason=…)`), so the next report that has a Discover attempt in its
trail settles which one it was. Nothing was changed.

## Update, 11 December 2026: option (a) built

Dewi chose option (a) ("Yeah, they sound good. Crack on."). `capPerArtist` caps each credited artist at 3 songs in every fetched
batch (start, mix and each top-up), the seed's own artist exempt, cut songs counted as offered, `capped N song(s) from <artist>`
logged; see the 11 December amendment of [ADR 27](../adr/0027-radio-repeat-and-shuffle-are-queue-features.md) for the exact
rules and the calls Claude made. `MusicRadioTest`'s fixtures now use a different artist per song, so its batch-size assertions
do not pass only because everything is exempt as "the seed's artist". Still open: option (c), a station-wide cap (needs the
artist counts saved), and **Discover**: nothing was investigated or changed, there is still no Discover attempt in any report
to read. The next report with a `[discover]` line settles which ending the toast was.

## Proposal (as written before it was built)

**Cap each credited artist in a fetched radio batch (start, mix and every top-up) at 3 songs.** One helper (`capPerArtist`, next to
`interleaveRadios` in `RadioMix.kt`) applied inside `MusicRadio.wanted`, the one place the three paths already share, logging
`capped N song(s) from <artist>` so a report shows it working. Songs cut are marked offered (the station already treats the whole
batch as offered), so they do not return. (The size of a real batch was not measured here; the share it allows one artist depends on it.)

Why it was not built here:

- It changes shipped radio behaviour on a taste call: how much of an *artist's own* radio should be that artist (Pepe Romero's
  radio is expected to be mostly Pepe Romero). The cap, and whether the seed's own artist is exempt, are Dewi's to pick.
- `MusicRadioTest` builds every song with the same artist ("someone"), so the cap would turn its batch-size assertions red; the
  fixtures would need distinct artists first. Not a one-line change, so it was left for a decision rather than slipped in.
- The cap is per batch, not per station: a station's earlier songs are not counted, because `Station` persists only the offered
  ids (`Saved.OFFERED`). A station-wide cap needs the artist counts saved too.

Options for Dewi: (a) the per-batch cap above, cap 3, seed artist exempt; (b) the same with no exemption; (c) a station-wide cap,
which needs the saved-state change; (d) leave radio alone and rely on Discover for variety.
