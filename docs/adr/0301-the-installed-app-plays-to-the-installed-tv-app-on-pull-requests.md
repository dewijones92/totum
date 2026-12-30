---
title: The installed app plays to the installed TV app on pull requests
kind: adr
status: accepted
updated: 2026-12-29
---

# 301. The installed app plays to the installed TV app on pull requests

- Status: Accepted
- Date: 2026-12-26
- Builds on: [ADR 299](0299-every-casting-change-is-played-to-real-receivers.md) (the receiver matrix)
- Source: Dewi, 26 Dec 2026: test on GitHub's computers with "like real apps, like our app against our TV app, our app against Kodi", with "really smart,
  fast tests", so as "to not introduce regressions". How it is built is the coordinator's and Claude's choice.

## Context

The matrix plays from the Pi's code to a real receiver. Nothing pressed the buttons of the installed phone app while a real TV app was at the other
end. A film that came to the TV as sound alone was right in every test we had: what decided it was the phone's own mode.

## Decision

**The installed Totum is driven through its screen, and the receiver says whether it worked.** Both apps run on one emulator, the receiver on a second
screen. `tools/ci/real-apps/driver.py` plays these journeys, in the order a person does:

1. choose the device in the list, and a song plays, and the phone says that the sound plays there;
2. a film that plays on the phone goes on there, with its picture and at its place;
3. pause, on, jump back, leave the app;
4. let go: the phone has the place;
5. a queue of two goes on by itself;
6. a receiver that is slow to answer and is tapped a second time gets the song once (CastBay only: Kodi does not say how often it was given one);
7. an item that is gone is passed over within 15 s, and the phone says that its file is gone;
8. after the last item nothing starts again, on the receiver or on the phone, also when the receiver is let go;
9. the volume boost, pressed while a quiet film plays there, makes that film louder, from the same place (played second,
   [ADR 351](0351-a-new-choice-is-heard-on-the-tv-at-once.md), 29 Dec 2026). Android's own notes of what it plays (`dumpsys media.audio_flinger`) say how
   loud it is. The film has DTS sound, because Totum makes that sound itself; the boost cannot be in an original file;
10. six new choices one after the other in that film: after each the picture moves on (played third, 30 Dec 2026). A TV can say that it plays, play the
   sound, and leave the last picture standing, so only its screen shows it. It is a matter of milliseconds, so one choice shows it seldom.

- **What counts is what the receiver does.** The film has its own second painted in it, so a picture of the screen says that the film is there, where it is and
  that it moves. Android says which app's sound runs. Our log is kept to explain a red, and never asked whether it plays. It is asked one thing: whether
  the receiver came for what it was given last, and at which address, which must be the phone's own on the Wi-Fi. The table of connections was asked
  first, but Totum closes each connection after one answer, and a short song could come and go unseen.
- **No fixed waits.** Every step waits for a fact, and a red says in one sentence which fact was missing. A picture, what the screen reader sees and both apps'
  logs are kept.
- **The buttons are pressed through Android's accessibility**, by a small app of our own (`hands/`). So a button that a screen reader cannot press is red here
  too; that is how the chip that opens the list of devices was found.
- **The emulator reaches nothing outside.** That is checked before the first journey. No account, no YouTube; all media are made for the test.
- **One fault is one red.** A journey that goes on from another one is "not tried" when that one was red.
- **A new phone each round.** Totum is installed again before a second round, so that no round begins where the one before it stopped.
- **Kodi is told to let go of its sound output.** By itself it keeps it open for a minute after a stop, with a noise nobody hears. Android then says that a
  sound runs when none does, and a silent song would pass (`audiooutput.streamsilence`, seen on 28 December 2026).
- **CastBay on pull requests, Kodi at night.** One round to CastBay runs on every pull request that changes what ships. Kodi takes much longer to start, so it
  plays every night, and a red night opens one issue. It is **not a required check** yet; that is Dewi's to switch. A change in the kids' games or the alarms
  alone does not start it: neither can reach a cast. A new version of a library does. The nightly run plays them all the same.
- **A journey that is red without a cause of ours twice in 20 runs is repaired or taken out.**

## Consequences

- One more emulator job on most pull requests.
- The second screen is Android's own simulated one. It lies over the phone's screen as a small window, which the driver moves out of the way.
  Now and then the window takes no touches yet and the swipe goes through it to the phone, so it is made again every 2 seconds (29 Dec 2026).
- On a small screen a button can lie below the edge. The driver scrolls to it, as a person does.
- A DLNA player starts a film at its beginning and jumps to the place then, so the first second or two on the TV are the film's first picture.
