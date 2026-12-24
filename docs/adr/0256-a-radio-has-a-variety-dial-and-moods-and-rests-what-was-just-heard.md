---
title: A radio has a variety dial and moods, and rests what was just heard
kind: adr
status: accepted
updated: 2026-12-24
---

# 256. A radio has a variety dial and moods, and rests what was just heard

- Status: Accepted
- Date: 2026-12-24
- Related: [ADR 27](0027-radio-repeat-and-shuffle-are-queue-features.md) (the endless radio and its artist cap, amended here),
  [ADR 167](0167-discover-a-bolder-radio-that-walks-the-related-artist-graph.md) (🔭 Discover, unchanged),
  [ADR 203](0203-every-bulk-play-asks-where-it-goes-now-after-this-one-or-the-end.md) (the start question), [ADR 44](0044-stats-are-an-append-only-event-log.md)
  (the listening log this reads)
- Source: Dewi, 24 Dec 2026: *"Music discovery, such as the radio or mix based on an artist, tends to play a lot of the same
  songs over and over. Could we investigate how Spotify does it, and have a mood, or a bit more varied... analogous to a
  temperature setting in an LLM. I trust your judgment, just crack on"*. The dial's numbers and the shape are Claude's call.

## Context

**What was measured** (24 Dec 2026, a one-off GitHub Actions run, 12 polite calls, the public seeds of our fixtures):

| Asked for | Got |
|---|---|
| A song's radio, the same request twice | 50 songs each time, **33 of them the same**, in another order; 34 artists, the seed's own 12 times |
| Its **Discover** chip | 24 songs by 23 artists; 2 of the 24 are in the plain radio |
| Its **Deep cuts** chip | 24 songs by 24 artists; none in the plain radio, 3 in Discover |
| A mood chip (Romance) | 24 songs by 24 artists; 4 in the plain radio |
| Discover's second page | 24 songs, 5 of them on its first page |
| An artist's radio | 50 songs, 37 artists, the artist's own 14 times; all chips; 7 of its Discover's 24 are in it |
| An artist's shuffle radio | 50 songs, 43 by the artist; all chips |
| An album's radio | 49 songs; All and Discover, **no Deep cuts**, 11 moods |

So one radio request always comes from much the same pool, and Totum played that pool in the order it came. ADR 27 said YouTube's
radio "takes no temperature, so the only control Totum has is what it keeps". That was only half right: the reply also
carries **filter chips**, each a station of its own, and those reach songs the plain radio never offers.

The chips are at `musicQueueRenderer.subHeaderChipCloud.chipCloudRenderer.chips[].chipCloudChipRenderer`;
`header.musicQueueHeaderRenderer.buttons[]` holds only Save. A chip's own reply carries no chips, so the first reply's are kept.
Music requests always go out with `hl=en`, so the chips are told apart by their English names.

**How others do it:**

- Spotify's [Shuffle: Making Random Feel More Human](https://engineering.atspotify.com/2025/11/shuffle-making-random-feel-more-human)
  (Nov 2025) makes several random orders and keeps the freshest: an order loses points when songs heard lately come early.
  It gives no numbers. That is our *rest*.
- Spotify's older *Explore, Exploit, and Explain* ([RecSys 2018](https://doi.org/10.1145/3240323.3240354)) mixes sure things with
  things it is unsure of, on purpose. That is our *second source*.
- YouTube Music lets a listener [build and tune a radio](https://www.engadget.com/youtube-musics-redesigned-radio-experience-allows-you-to-create-totally-custom-stations-181729501.html)
  with artist variety, song selection and filters (popular, deep cuts, chill, focus …). That is the chips.
- An LLM's temperature flattens the odds before drawing. Drawing songs without repeats at a temperature is the same as adding
  `T × Gumbel noise` to each song's score and sorting.

## Decision

**One dial, three stops, remembered** (`RadioVariety`, `:core:data`; a setting, in the backup):

| | 🏠 Familiar | 🎚️ Balanced (default) | 🎲 Adventurous |
|---|---|---|---|
| Temperature | 0 | 0.5 | 1 |
| Songs per artist in a batch | 3 | 2 | 1 |
| The seed's own artist | no limit | 5 | 2 |
| Rest after hearing / after an early skip | none | 7 / 14 days | 30 / 60 days |
| Sources, at a start | All | two songs from All to one from Discover or Deep cuts | one from All to three from Discover or Deep cuts |
| Sources, top-ups | All | every other one from Discover or Deep cuts | four in five from Discover or Deep cuts |

**Familiar is exactly the radio from before.** The dial is read live, so moving it changes the next batch.

1. **One picker** (`RadioPicker`) serves start, mix, top-up and re-tune, after the not-for-me filter. A song's score is
   `-ln(1 + its place) + T × Gumbel`. Then the artist cap (`capPerArtist`, extended, not copied), then no artist twice in a row
   where that can be avoided (`spreadArtists`).
2. **Rest.** The latest play of each song in the listening log decides. A listen too short to count (under 30 s and under half) is a
   skip and rests twice as long. If fewer than 10 songs are left, resting ones go back in, the longest-unheard first and skipped
   ones last, so a radio never starves. A song's radio still opens with that song, and a mix with the songs chosen for it.
3. **Sources.** A start makes **at most one extra request**, a top-up always one, never two at once, through the same client and
   gate. Top-ups go round the station's sources and each keeps its own continuation. A second source that fails or is missing is
   logged and left out. When neither chip has more, that turn starts from a song in the second half of what is queued. A mix
   makes no extra request at its start.
4. **Moods.** Every chip but Save, All, Popular, Discover and Deep cuts is a mood. Choosing one makes it the only source; the
   dial still decides the order, the caps and the rest. ✨ Any goes back.
5. **Where it is.** The start question shows the three stops for a radio or a mix only. The live radio's header in the queue has
   **🎛️ Tune**: the same dial (`RadioVarietyDial`, one composable), the moods, and 🎛️ Re-tune. There is no Settings row, because no
   music section exists there.
6. **Re-tune** (`MusicRadio.retune`) replaces the station's songs still ahead; the playing song, the played ones and anything
   else in the queue stay. It fetches first, so a failure removes nothing and keeps the old mood. Songs it removes unheard may be
   offered again. It runs on the progress strip. While the queue plays on another device it says that only this phone's queue
   changed.
7. **🔭 Discover keeps its own walk**: no dial, no moods, no Tune button.
8. **Saved with the station**: turn, Discover, Deep cuts, the moods and the chosen mood, appended after the old lines of
   `radio.txt`. A file from before restores as it did; a mood that cannot be read is logged and means Any.

Smaller calls, all Claude's:

- Above Familiar an artist is the **first** of several credited ("A & B" counts towards A). Familiar keeps the whole credit, as before.
- An artist's **shuffle** radio (`RDAO…`) never caps that artist: it is a request for their songs.
- Any listen counts for the rest, sound or video, through `canonicalItemId`.
- A station begins at one of two places in its rotation at random, so Discover or Deep cuts may lead.
- Songs cut or resting count as offered, so they do not return in that station. Songs trimmed when two sources are blended do not.
- A new start is always ✨ Any, and a pin does not store a mood.

## Consequences

- Two starts of the same radio with listening in between share few songs (`MusicRadioVarietyTest`).
- A start above Familiar costs one more YouTube Music call than before; a top-up costs the same.
- Every batch writes one `dewidebug radio <start|mix|top-up|re-tune>` line: dial, T, sources and sizes, mood, rested (how many after a
  skip), put back, capped per artist, and what was left. `radio.live` in a report has the dial, mood and sources.
- The numbers are a first guess. Those lines are what to tune them from.
- If YouTube renames its chips, they are read as moods and the station falls back to the plain radio and to songs further out.

## Amended 2026-12-24 (fresh openings, one version of a song, no junk uploads)

**What was measured** (24 Dec 2026, a one-off GitHub Actions run of the shipped radio, run 51561521474: five public seeds, three
starts at each stop, the first 12 songs of each start counted as heard). Songs that were already in an earlier list, of 20:

| 🏠 Familiar | 🎚️ Balanced | 🎲 Adventurous |
|---|---|---|
| 10.1 | 3.2 | 3.0 |

The dial works, and the lists showed three faults. All three fixes are in `RadioPicker`, above Familiar only. Familiar is still
the radio from before.

1. **An artist's radio always opened with the same song**: Arctic Monkeys' and Broadcast's each opened with one song 10 times of
   10. YouTube Music's button for an artist's radio names a song, and Totum always kept that song first. Now only a radio started
   from a song (`RadioSeed.openingSong`: its playlist is `RDAMVM` plus that song) opens with it, and a mix with its chosen songs.
   Every other radio (an artist's, an album's, a playlist's, a pin of one) opens with a **fresh song by the seed's artist**, drawn
   like the rest, or with whatever is first when there is none. The request to YouTube is the same.
2. **The same song came twice under different uploads** (a track and its sped-up version, a track and its video). A station now
   plays **one version of a song by the same lead artist**, within a batch and across top-ups, re-tunes and a restart. `songKey`
   is the lead artist and the title without case, accents, punctuation, credits and version words, in brackets or at the end. A part after a dash goes only when it
   says nothing but a version (or is somebody's remix), so "Film - Main Theme Piano Version" keeps its name. A cover by
   another artist stays. Numbers stay, and a title that is only a version word keeps it. The official track is
   kept before the video, and the video before a user's upload. **Rest follows the song too**: the listening log has the title and the
   artist, so hearing the track rests its video.
3. **Junk uploads** (a dance tutorial, a "type beat", an hour-long session). Radio replies label each song
   (`musicVideoType`), kept as `MusicSong.origin`. `ATV` (official track), `OMV` and `OFFICIAL_SOURCE_MUSIC` (official video) and **no label** count as official;
   any other label is a user's upload. Uploads are left out, and come back last, after the resting songs, only while the batch has
   fewer than 10 songs. The song a radio was started from always stays.

Claude's calls: remixes, live and sped-up versions count as the same song when the lead artist is the same; a song left out as an
upload or a double does not stop its official track from coming later; a station saved by an older build takes its songs from the
queue.

Checked on real YouTube Music (24 Dec 2026, five seeds, three starts on each stop of the dial): the replies held 963 `ATV`, 291 `OMV`
and 13 `UGC` songs, so `UGC` is a user's upload, and none of those was played. On Balanced and Adventurous, Arctic Monkeys' and
Broadcast's radios opened with a different song each time.
**What is left**: YouTube labels some covers, remixes and little-known uploads `OMV` too, so the label cannot tell them from an
official video, and a radio for a very popular song still plays a few. The log line counts every label by name. It also has the doubles, the uploads left out and put back,
and the opener with its reason.
