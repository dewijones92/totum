---
title: A control shows what was given, and what was asked for is only what it sends
kind: adr
status: accepted
updated: 2026-12-30
---

# 362. A control shows what was given, and what was asked for is only what it sends

- Status: Accepted (amends [ADR 122](0122-a-cast-sends-the-best-rung-and-steps-down-itself.md): a quality picked for a TV is the most it gets)
- Date: 2026-12-30 (found by looking through every control of the player for every device; the choices are Claude's)

## Context

Dewi reported a captions button that said "on" while a TV showed none ([ADR 361](0361-the-captions-go-with-the-item.md)). A look at every control
found the same mistake in ten more places. A tile lit up on what you had pressed, and nobody asked the device. Skip silences was lit for a song on
a device of the Pi. The boost was lit for the Jellyfin app, which plays by itself. A quality of 720p was lit while the TV played 2160p.

## Decision

- **One question, one answer.** `gives(feature)` answers for each control: `Given`, `LeftOut` with the reason, or `NotKnown`. It is asked of what
  was sent (`Sending`), or of the player of the Pi (`TargetState`). A tile shows that. The press still changes the setting, for the next player.
- **A control has to say what it asks for** (`PlayerControl.asksFor`): a feature, or nothing with the reason why not. No tile has a default for
  "what is true there". `EveryChoiceHasAnAnswerTest` is a written table of every feature for every way to send, so a new one of either fails it
  until somebody has decided.
- **Nobody starts an item and forgets its segments or its captions.** `play` and `armNext` have no default for them any more.
- **A quality picked while a TV plays is the most that this TV gets**, for this video and the next. Without a pick a TV starts with the best that it
  can show, as before. The TV chooses among everything up to the pick, and the higher picture of the phone goes to it in no other way either: not when
  nothing else can be read, and not converted. A pick made on the phone is no limit there. "The best it can show" takes the limit away, and it ends when the TV
  is let go. The tile says what is really played, also when the rung that was asked for was refused or is not there.
- **Captions of the Pi can be switched on a device that lists no tracks** (DLNA, Kodi, a browser). Another choice sends the film again from its
  place. A paused one waits until it plays on. A start only remembers the choice, so the captions of what still plays are left alone.
- **Captions inside a film can be chosen on such a device too**, from the phone. What was sent says which languages a new sending can show
  (`Sending.captionOffer`). They also go beside an original. While they are still being taken out of the film, the card says so.
  Films name twenty languages by an older code (`fre`, `ger`, `wel`), which until now matched no choice.
- **A film that the home server sends by itself has no captions there, and says so.**
- **The next item is put in line without a gap only where the device can do that**: this phone and a Chromecast. The others got a command that they
  do not carry out. The setting says where it counts, and so do Fast start and the second caption line.

## Not chosen

- **Greying a control out.** What you press also counts for this phone and for the next device, so it stays a button and says so.
- **A pick on the phone that limits a TV too.** A small picture is picked for a small screen or for mobile data. On a TV it would be a surprise.

## Consequences

- An older Totum on the other side reads a new reason as "unknown" and leaves out the offer of captions.
- An item that was made ready with a limit keeps it when it moves to another TV before it is played again.
- Captions inside a film that is only streamed are not offered: to take them out, all of it has to be read. The log says so, the screen does not:
  [a todo](../todos/captions-inside-a-streamed-film-are-not-offered-without-a-word.md).
- [The captions of a film sent from away from home](../todos/captions-stay-behind-when-the-home-server-sends-a-film.md) need a place in the
  request to the home server. That is a todo.
- Not tried on a real TV.
