---
title: A screen gets the picture, a speaker the sound, and one rule decides
kind: adr
status: accepted
updated: 2026-12-29
---

# 302. A screen gets the picture, a speaker the sound, and one rule decides

- Status: Accepted (26 Dec 2026; the choices are Claude's). Tested with stand-ins. No real TV has been tried.
- Date: 2026-12-26
- Extends: [ADR 70](0070-listen-and-watch-follow-the-picture-not-the-pillar.md) (Listen and Watch),
  [ADR 201](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) (nearby devices)

## Context

Whether an item goes out as sound or with its picture was decided from the phone's own mode, wherever it played. So a song with a video
came to a TV as sound over a blank screen, and so did everything while the phone was in Listen mode. The mode answers "do I want to look at
this phone?", which says nothing about a TV across the room.

## Decision

One fact, `PlaybackController.playsOn`: the device it plays on and whether that shows pictures, or nothing for this phone. The device says
so itself (`CastControl.showsPictures`, a Chromecast's video capability). A device that does not say counts as a screen, so a TV is never
silently taken for a speaker.

One decider, `PictureRule`, answers sound or picture with a typed reason. The queue, the next item made ready, the launcher, the rows and
Shorts all ask it; no cast code decides it again.

| Where | Picture | Sound only |
|---|---|---|
| This phone | as before: the mode, and music only when asked for | as before |
| A device with a screen | everything that has a picture, music too, also in Listen mode | Listen was pressed there; mobile data |
| A device without one | never | always |

- **Mobile data** counts only for bytes that come over it, and not in Watch mode. A film saved on the phone keeps its picture. The cast strip
  says `📶 Sound only, to save mobile data` and **Show the picture** brings it, for that one item, because it costs money. If the
  picture does not come, the sound goes on for the same reason as before, so the button is still there.
- **Listen or Watch on a screen** holds until that device is let go and is then forgotten. The phone's saved mode is not touched, by a tap or
  by the data saver, which also leaves a picture alone that was asked for there.
- **A device chosen while something plays**: it is loaded once more, at its place and paused if it was paused, only when the answer changed
  and there is a picture. If the picture cannot be had, the sound goes on and a message says so. Back on the phone, the phone's mode rules.
- **Straight from a Chromecast to another device (added 2026-12-29)** the same is asked again. A Chromecast has its own way over (`CastMoves`),
  because its session begins and ends in the app. But the session can outlast its turn, and then that way never comes. So each device says of what kind
  it is (`PlaysOn.way`), and only a Chromecast, or the way back from one, is left to it.
- **That session is ended then (added 2026-12-29)**, once the item is on the other device (`LeftForAnother`). It used to stay, so that Chromecast
  counted as chosen and choosing it again did nothing. Its receiver stops, so the two never play at once. The end moves nothing to the phone,
  whichever the app hears first, the end or the new device (`leftForAnotherDevice`). If the other device refuses the item, what follows is as with any
  device. Kids' TV on that Chromecast is over with it, as when its cast ends in any other way.
- **Watch pressed on a device without a screen** is kept as the phone's mode for later. A message says that the device has no screen, and the
  player leaves the sound there alone.
- **A copy saved as sound only** does not stand in for the picture on a screen, as it does not while watching. With no network it plays.
- **A picture given up on** for an item stays given up on until it is asked for, wherever it plays. *(Since 28 December: that is a picture
  its server refused. One that this phone cannot decode counts on the phone only, and until the item is started again,
  [ADR 327](0327-a-picture-that-fails-here-never-stops-the-queue.md).)*

## Consequences

- The card "What is happening" gives the same reason ([ADR 303](0303-one-card-says-what-is-happening-while-something-is-sent.md)); `SoundWhy` is where it comes from.
- The Pi answers the same for its own devices (`TargetState.showsPicture`, `TargetDeck.wantsPicture`): a kind with a picture gets the
  picture whatever the item is, and since 2026-12-27 offers Listen ⇄ Watch on a TV target through `SoundSettings.audioOnly` (`TargetAction.SOUND`),
  which also unlocks skip silence while listening there. It knows no mobile data, being on the home network.
- Since 2026-12-27, the full player's Listen ⇄ Watch toggle is offered whenever `canListen || hasVideo || hasPictureTrack`, so **🎧 Listen**
  stays visible while casting a video to a TV (`hasVideo = false`, `hasPictureTrack = false` on the phone) and stays hidden for plain audio.
  Videos without a separate audio-only URL still offer Listen by switching the picture track off (`audioOnly = true`, matching ADR 70),
  and `VideoPlaybackLauncher.listen` passes `audioOnly = true` so cast streams, captions and row menus agree on the active TV listen state.
- The kid lock and the bedtime rules are not touched. While kids' TV runs, the rule gives a TV its picture as for anyone else.
- On mobile data at a friend's house a TV now starts with sound where Watch mode is not on. That is on purpose, and one tap changes it.
- A saved sound-only copy of an item that came as a podcast still plays: for that pillar such a copy has always been enough.
- Not done: the same device chosen again soon after a lost connection counts as a new visit, so Listen has to be pressed again.
