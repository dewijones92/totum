---
title: One card says what is happening while something is sent to a TV or speaker, and why
kind: adr
status: accepted
updated: 2026-12-28
---

# 303. One card says what is happening while something is sent to a TV or speaker, and why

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
- **What a device answered is somebody else's text.** It is cleaned as it is taken in (`Said`), so no address and no token,
  and then cut to 200 characters with "…", because it can be a whole page.
- **A failure that is over is taken back.** Whoever clears the notice of a failure (`CastFailures`, `CastReach`) tells the recorder too, and
  the step is again what it was before it failed. Where the pieces of a relayed stream fail, other pieces that come are not enough: the
  sound can fail while the picture comes. So it counts as over once nothing has failed for 10 s.
- **Sent another way, it is still the same item.** What was tried before stays on the card, and the steps are ticked anew, also where a device
  of the Pi first lets the item go. An item for which there is no address of the right kind fails on the card with its reason, unless a more
  exact one was told already.
- **Only the last four items are kept, the one that plays always among them**, because all of them are told with each change and a speaker can
  play hundreds of songs in one go. A next item that is replaced before it plays is not let go on the phone, so the oldest can be the one that plays.
- **The card says in plain words that a file is gone, at the first miss** (`Reason.FILE_IS_GONE`; Claude's choice, 26 Dec 2026). Whether it is gone
  is asked of the disk, not read out of the error. A `content:` address has no path to look at, so there Totum says only that it could not
  read the file. Neither the error nor the path is shown, copied or put in the report's line of the card; the log has both.
- **How much the device fetched** is counted where the server answers it, and told at most every 5 s while something comes. It gets no line
  in the log. What a device fetches from the internet by itself is not counted.
- **The sound is always converted when the phone or the Pi serves it.** The reason said is the volume boost when that is on, then the
  skipping of silences, then that nearly every device plays AAC. A boost switched off is off the card with the next piece.
- **Why an item goes out as sound only is told by whoever chose it.** `PictureRule` decides that ([ADR 302](0302-a-screen-gets-the-picture-and-a-speaker-the-sound.md)),
  and the code that sends sees only sound: it cannot know that there is a picture. So the queue's typed reason goes to the recorder as
  `OnlySound`, and takes the place of "no picture" or "you chose to listen". It never covers a picture that is sent, or a reason the sender
  saw itself. The reason can change while the same sound plays on, and the card follows.
- **A picture is "left out" only where there is one** (28 Dec 2026). The card of a plain song said that its picture was left out, because only the
  sound was asked for. `CastItem.picture` now carries what Totum knows of the item: with a picture it is said to be left out, and without one, or
  where nobody knows, the card says "🔊 The sound plays on …".
- **The card and the message bar say the same.** A message is told once, when something changes; the card holds as long as it is so. Where the
  queue goes on past a refusal, the message names the item and the card is already about the next one. Where it waits, the card keeps the
  failure and no message is told. That holds for a device of the Pi too: its failure stays on the card until Play, Next or Stop.
- **A refusal can come while the item is still handed over** (DLNA, AirPlay, Kodi), or just before the phone has noted that it arrived (Totum
  TV). The item was asked for then, and has failed. It is not waited for.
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

- To save mobile data the sentence itself is `📶 Sound only, to save mobile data, on <TV>`, with **Show the picture** below it. Where the
  sentence says something else, such as paused, the reason stands beside the button. It is never there twice.

**One class sends to a device, whatever kind it is.** `DeviceSends` does what `ChromecastSends` and `NearbySends` each did, and only how a
device is connected to stands behind `SendRoad`. So all of ADR 294 holds for DLNA and AirPlay too: the wait is in the progress strip with
Cancel, a failure is said once with **Try again**, which sends the same item (what was not sent is kept for each device, because
the messages of two of them can wait at once), and the home device chosen before stays chosen until the new one is
connected. A nearby device's failure is said in its own words; Google's advice to unplug the TV is for a Chromecast only. A device tapped again
while it connects is one try. One difference stays: a Chromecast that connects although something newer was played stays connected, and the
connecting to a nearby device is given up.

**A PIN is part of the wait** (Totum TV and AirPlay, same day). The item is in `DeviceSends` from the tap on, and its road asks for the PIN
before it connects. So Cancel and a newer choice let go of it there too. The card has no step for it: before a device is connected there is
no card of it. The dialog has the PIN and the strip has the wait.

**On a narrow screen the buttons of the strip go below the words** when there is no room beside them (`SentenceBesideButtons`). On every
strip the buttons have the colour of its words (`PlayerStrip`): the brand's orange on its blue was 2.3 to 1 in the light and 4.4 in the
dark, and text needs 4.5.

## Consequences

- The Pi never converts a picture, so `Made.Converted` for a picture can only come from the phone. A still picture sent as a video will be one
  more kind of `Part`. A conversion on the phone before sending, when it comes, tells the same recorder and uses the same words.
- A device that takes an address and fetches it from the internet shows nothing of the fetching, and a Jellyfin app does not say what it does
  with the file. The card says that this cannot be seen.
- The times of a device of the Pi are by the Pi's clock. While something is still going on there, a phone whose clock is wrong counts wrongly.
- Which app answers on the device, and its version, is not on the card: nobody asks for it yet ([todo](../todos/the-card-does-not-name-the-app-on-the-device.md)).
- Not looked at on a real TV yet.
