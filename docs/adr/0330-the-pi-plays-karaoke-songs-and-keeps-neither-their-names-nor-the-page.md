---
title: The Pi plays karaoke songs, and keeps neither their names nor the page
kind: adr
status: accepted
updated: 2026-12-29
---

# 330. The Pi plays karaoke songs, and keeps neither their names nor the page

- Status: Accepted (the choices are Claude's)
- Date: 2026-12-29
- Extends: [ADR 305](0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md),
  [ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md) (each device of the Pi has its own queue),
  [ADR 110](0110-downloads-at-home-the-pi-fetches-with-the-apps-own-code.md) (the Pi does not go into the home network for an address from outside)

## Context

A song of the owner's karaoke page played on the phone and on a TV near it. The home server's TVs and speakers refused it, because the Pi could not
look a song up. The page's address is private and the songs are other people's, so neither may be readable on the Pi. A song's id is as good as its
title: it is the title in another spelling.

## Decision

**The phone sends the id, a neutral name and the page's address; the Pi looks the song up at each start.** It does so with the phone's own code
(`:core:karaoke`): the film for a screen, the sound for a speaker. The address of a single file would be dead after the page's next release, and a
queue can wait for days.

| Where on the Pi | The song | The page's address |
|---|---|---|
| The queue file and the play log, both readable for their owner only from now on | its id | never |
| Memory | its id | until the next start |
| The log, the text of an error | a short name, different after each start | never |
| The command line and the own log of mpv, ffmpeg and ffprobe | never | never; they get a relay address on the Pi itself |
| An answer to a phone | its id, so that the phone can show its own name for it | never |

**One place leaves it out of the log.** Every line passes `KaraokeHidden`: an id becomes a short name, and an address of a page becomes
`<karaoke page>`. So a line written later by somebody who does not know the rule is safe too. The cast helpers wrote their errors straight to the terminal;
these now go through the same log. A request that cannot be read is not quoted when it is about karaoke, also in escapes, or when it is no JSON at
all. A name below the page's own is hidden too; one that only ends in the same letters stays. A failed look-up is told by its kind, such as
`SSLHandshakeException`, because the text of such an error names the host. What nobody caught in a thread of `serve` goes through the same place,
because the JVM would print it itself.

**No program on the Pi is given the address.** Everybody on the Pi can read the arguments of a running program, and mpv writes a log of its own. So
mpv, ffmpeg and ffprobe open a song at the relay that podcasts on a speaker already use, `http://127.0.0.1:…/y/<token>`; for a song it serves the
sound of a TV too. For a podcast that it cannot pass on, the relay sends the player to the source itself. For a song it answers with an error
instead, and the log says why. The relay asks outside only, also when it is sent on.

**The name of a list goes along only when it is the app's own word for the karaoke page.** Any other list with a song in it is "🎤" on the Pi, because a
list can be named after a song or a person.

**The address travels in the body of a signed-in request**, never in a URL. A second phone that reads the queue gets the id. It shows the name when it
has read a page with that song, and else "🎤 a karaoke song".

**After a new start the Pi has forgotten the page.** The phone names it again by itself with whatever it next asks of a device that holds a song. A
device that comes to such a song before that says that it does not know the page.

**A page on the home network is refused with a sentence**, before anything is asked of it. A name without a dot is such a page. What was to play on
the device then plays on the phone, as it did before; a song for "play next" is not added, and the phone says why. When only a song's file leads into
the home network, the device finds that out as the song starts: it does not play it, says the same sentence, and goes on to the next item.

**A Pi says that it can do this** (`TargetsAnswer.karaoke`). An older one is sent no karaoke song and no address: the song plays on the phone, as before.
A newer Pi does nothing about karaoke until somebody sends a song.

## Consequences

- Every start asks the page for two small files, and for the first byte of the song's file.
- The singer is chosen on the phone, and goes along with the next thing the phone asks of the device. It counts from the first start after that: a
  song that the device starts by itself before it still has the earlier choice. The Pi holds one choice for all its devices, the one that a phone
  named last. A device has no switch of its own for it.
- A song is looked up on the page it was last sent with, in whatever queue it stands. When it is not there any more, or the old address shows
  something else, the page that a phone named last is asked.
- A song's file must be a plain one: an answer without a length, or compressed, does not play on a speaker of the Pi, where a podcast would.
- This is about the devices. A playlist that phones share through the Pi, and items sent to another phone, still hold a song's name there, because the
  other phone may not have the page (ADR 305). They hold no address.
- A queue sent with a song in it loses the name of its list on the device, also for the other items.
- The TV shows "🎤 a karaoke song" where it shows a title.
- A device that fetches the film by itself learns the film's address. It has to, to play it.
- A host that a page sends on to is left out of the Pi's log too, also where another item uses it.
- While a TV gets a song's sound from the Pi, its pieces are in the cache folder. They are deleted when it ends, or at the next start.
- Not done: the words on a device's page, the volumes, and a switch for the singer on a device.
