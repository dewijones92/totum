---
title: The Pi plays karaoke songs, and keeps neither their names nor the page
kind: adr
status: accepted
updated: 2026-12-29
---

# 330. The Pi plays karaoke songs, and keeps neither their names nor the page

- Status: Accepted (the choices are Claude's while Dewi is away)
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
| An answer to a phone | its id, so that the phone can show its own name for it | never |

**One place leaves it out of the log.** Every line passes `KaraokeHidden`: an id becomes a short name, and an address of a page becomes
`<karaoke page>`. So a line written later by somebody who does not know the rule is safe too. The cast helpers wrote their errors straight to the
terminal; these now go through the same log. A request that cannot be read is not quoted when it is about karaoke. A failed look-up is told by its
kind, such as `SSLHandshakeException`, because the text of such an error names the host.

**The address travels in the body of a signed-in request**, never in a URL. A second phone that reads the queue gets the id. It shows the name when it
has read a page with that song, and else "🎤 a karaoke song".

**After a new start the Pi has forgotten the page.** The phone names it again by itself with whatever it next asks of a device that holds a song. A
device that comes to such a song before that says that it does not know the page.

**A page on the home network is refused with a sentence**, before anything is asked of it. The same goes for a song's file when the page sends the Pi
on into the home network. The song then plays on the phone, as it did before.

**A Pi says that it can do this** (`TargetsAnswer.karaoke`). An older one is sent no karaoke song and no address: the song plays on the phone, as before.
A newer Pi does nothing about karaoke until somebody sends a song.

## Consequences

- Every start asks the page for two small files, and for the first byte of the song's file.
- The singer is chosen on the phone and counts from the next start on the device. A device has no switch of its own for it.
- The TV shows "🎤 a karaoke song" where it shows a title.
- A device that fetches the film by itself learns the film's address. It has to, to play it.
- A host that a page sends on to is left out of the Pi's log too, also where another item uses it.
- While a TV gets a song's sound from the Pi, its pieces are in the cache folder. They are deleted when it ends, or at the next start.
- Not done: the words on a device's page, the volumes, and a switch for the singer on a device.
