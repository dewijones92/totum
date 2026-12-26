---
title: One card says what is happening while something is sent to a TV or speaker, and why
kind: adr
status: accepted
updated: 2026-12-26
---

# 301. One card says what is happening while something is sent to a TV or speaker, and why

- Status: Accepted (26 Dec 2026). Dewi asked for it: *"things like casting or converting: I want the app to clearly say what is going on. Don't
  worry about being verbose, I like lots of information. Where it makes sense, make it expandable."* How is Claude's while Dewi is away.
- Date: 2026-12-26
- Extends: [ADR 68](0068-cast-a-stream-the-phone-serves.md) and [ADR 156](0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md)
  (one casting brain), [ADR 294](0294-a-tv-that-does-not-connect-says-so-and-gets-nothing.md) (a TV that does not connect)
- Replaces: the stage, quality, stepped-down and codec lines of the cast strip (`CastStage`, `CastCodecStep` and the maps beside them)

## Context

The strip over the player had a line for each thing somebody once needed: a stage, a height, a step down, a codec, a problem. Each was a
field of its own from the code that sends to the screen, only the Chromecast filled all of them, and none said *why*. A target of the Pi had
other words again.

## Decision

**One model, `Sending` in `:core:domain`, filled by the code that decides.** It holds facts and reasons, no sentences: the steps with their
times, what is done to the picture and to the sound, what the device is and says it can play, what was tried before and why it was dropped,
and what does not work this way. What is not known is `Unknown` and the card says so. It is never guessed from something else.

- **One recorder** (`SendingRecorder` in `:core:cast`) makes it, on the phone and on the Pi, for every way of sending: Chromecast, DLNA,
  AirPlay, Kodi, a browser, a Jellyfin app. A new way of sending gets a card by calling the recorder, and has no words of its own.
- The Pi sends it as one text inside `TargetState`. Both sides pass over what they do not know, so an old phone and a new Pi, or the other
  way round, still understand the rest. The Pi's `problem` stays, because older phones read it.
- **What a device answered is somebody else's text.** It is cut short and cleaned as it is taken in (`Said`): no address, no token.
- The recorder tells of a change, never of a tick, and the seconds on the card are counted by the card only while it is open and something
  is going on (ADR 61).

**One card.** Closed it is one plain sentence, which says first whether there is a picture and then how it is sent; a long name of a device
comes last. Open it says everything, and stays open for the next item until it is closed. The mini player has the sentence only, and a tap
opens the player.

- The steps are one line ("✅ Took 3 s") while all is well, and open by themselves when something hangs or fails, unless the person chose.
- A step only *hangs* when a watch in the code says so. "Longer than usual" is said once three earlier tries were measured.
- Every reason ends with what can be done, where there is something. Technical words are explained where they first stand.
- **Copy these details** gives the card as text, through the one redactor. The log has the same facts in one line for each change, and a
  report has that line for the phone (`cast.sending`) and for each target of the Pi.

**One class sends to a device, whatever kind it is.** `DeviceSends` does what `ChromecastSends` and `NearbySends` each did, and only how a
device is connected to stands behind `SendRoad`. So all of ADR 294 holds for DLNA and AirPlay too: the wait is in the progress strip with
Cancel, a failure is said once with **Try again**, which sends the same item, and the home device chosen before stays chosen until the new one is
connected. A nearby device's failure is said in its own words; Google's advice to unplug the TV is for a Chromecast only. A device tapped again
while it connects is one try. One difference stays: a Chromecast that connects although something newer was played stays connected, and the
connecting to a nearby device is given up.

**On a narrow screen the buttons of the strip go below the words** when there is no room beside them (`SentenceBesideButtons`).

## Consequences

- The Pi never converts a picture, so `Made.Converted` for a picture can only come from the phone. A still picture sent as a video will be one
  more kind of `Part`. A conversion on the phone before sending, when it comes, tells the same recorder and uses the same words.
- A device that takes an address and fetches it from the internet shows nothing of the fetching, and a Jellyfin app does not say what it does
  with the file. The card says that this cannot be seen.
- The times of a device of the Pi are by the Pi's clock. While something is still going on there, a phone whose clock is wrong counts wrongly.
- Not looked at on a real TV yet.
