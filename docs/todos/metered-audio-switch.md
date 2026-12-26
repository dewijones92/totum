---
title: Drop to audio when Wi-Fi drops mid-video
kind: todo
area: playback
priority: high
status: shipped — unit-tested, and proven on a device with the radios actually toggled
updated: 2026-12-25
---

# Drop to audio when Wi-Fi drops mid-video

Dewi, 2026-08-04: *"if the phone is playing video but then there is suddenly no wifi, a notification
appears saying 'hey we have switched to listening only mode'"*.

Confirmed as the **metered** reading: the phone falls off Wi-Fi onto mobile data. (The other
reading — no network at all — is a different feature: audio needs the network too, so the honest
response there is "playing your downloads", which is the offline-skip path in
`offline-queue-e2e.md`.)

The saving is why it is worth doing at all: **15.2 MB/min** for a whole stream against **2.1** for
the audio alone, measured on the Pi. Walking out of the house with a video playing otherwise spends
mobile data at eight times the rate, silently.

## It needed almost no new machinery

Every part already existed — listen mode, an audio-only route per pillar (a YouTube audio stream, an
HLS playlist the home server remuxes), `replayCurrent` to switch without losing your place, and
`NetworkStatus.isMetered()`. `MeteredAudioSwitch` decides *when*; it knows nothing about pillars,
which is the unified seam paying off rather than three implementations.

It flips the real playback mode, so the player's own toggle is the undo and the choice carries to
the next item as anyone would expect.

## Hysteresis is the whole risk

A connection bouncing between Wi-Fi and mobile — a lift, a train, the end of the drive — would
otherwise re-prepare the player every few seconds and stutter playback continuously. Mobile has to
hold for **15 seconds** before anything happens, which turns flapping into a no-op. That case has
its own test, because it is the one that decides whether the feature is tolerable.

The 15 seconds are measured from the first look that saw mobile data (24 December 2026). It looks every 5 seconds, and
until then it added 5 seconds at each look, the first one too, so three looks passed for 15 seconds after little more
than 10. A drop with Wi-Fi back after 10 to 15 seconds could lose the picture. The switch now comes 15 to 20 seconds
after leaving Wi-Fi, where it was 10 to 15, and the log gives the time measured.

Sampled on a clock rather than collected, for the same reason `StallWatchdog` is: connectivity is a
level, and the interesting case is a state that persists.

## Decisions taken

- **Coming back to Wi-Fi does NOT restore video.** Dewi's call: a screen lighting up with video
  nobody asked for is worse than staying put, and it is one tap away.
- ~~**Once per item**~~ **Once per stretch of mobile data** (changed 2026-10-22), re-armed by returning to
  Wi-Fi, so a second trip out switches again. Per item was wrong: report 20261017T082929 (0.1.645) had Dewi put
  the picture back on for a Miss Rowena video on mobile data, and the next video was switched to audio again 17 s
  later, because the stretch had long passed the hold: *"it kept weirdly switching back to audio"*. Putting the
  picture back by hand now holds until Wi-Fi returns. The per-item "keep video" override this replaced was never
  wired to anything; only its tests called it.
- **A video playing from a file on the phone keeps its picture** (2026-12-24), over the daily limit too. The switch
  exists to save mobile data and a file costs none, but it only asked "is the connection metered and is a picture
  playing?". Report 20261224T094124 (0.1.1288): a downloaded video was turned to sound 5 s after Dewi chose Watch.
  Whether the bytes come from the phone is `PlayRoutes.playsFromThisPhone`, the route recorded as the play is handed
  over. It does not use up the stretch's one switch, so a streamed video after it still goes to sound.
- **A failed switch is never announced.** Video is still running, and saying otherwise would be a
  lie in a notification.
- **A failed switch does not use up the stretch's one switch** (2026-12-25). Until then the item was marked as switched
  before the try, so a phone that counted as offline at that moment kept its picture on mobile data until Wi-Fi came back.
  It is tried again after 5, 10, 20 and 40 seconds and then every minute, because each try may ask YouTube or the home
  server again. The log has the first failure, and then one line with `failedTries=` when it works, when the picture is
  put back by hand or when mobile data ends.
- **A picture put back by hand after a failed switch is told by the chosen mode.** Every try chooses Listen, also one
  that fails. So when anything else is chosen, somebody pressed Watch, and the picture stays until Wi-Fi returns (over
  the daily limit it still goes to sound). "Watch this one only" (Shorts, a tap on full screen) does not change the mode,
  so there one later try may still take the picture away, once.
- **Its own notification channel**, so it can be silenced alone. A notification you cannot turn off
  separately is one people turn off entirely, taking the useful ones with it.

## Proven on a device, 2026-08-04

`MeteredAudioSwitchDeviceTest` plays a real clip with a real video track and turns Wi-Fi off. The
emulator carries BOTH a mobile and a Wi-Fi network, so `svc wifi disable` falls back to mobile
exactly as a phone does when you walk out of the house — a change of network, not a loss of one.

Two cases, and the pair is what makes it meaningful: mobile that HOLDS switches the mode to AUDIO,
and a six-second blip changes nothing. Either alone would be satisfied by a broken implementation
(one that always fires, or one that never does).

It also settled the assumption underneath the whole feature: **the emulator's mobile network really
is reported as metered.** If it were not, `isMetered()` would be false and nothing would ever fire —
the feature would have looked fine in unit tests and done nothing on a phone.

The clip is a 90-second black 320x240 H.264 with silent audio, ~69KB, generated with ffmpeg rather
than sourced, so the repository carries no real media.

Since 2026-12-24 those two cases stream the clip from a server inside the test, and a third plays it from a file and
expects the picture to stay.

Since 2026-12-25 the blip case also asserts that the app noticed the drop and its end (its "re-armed" line), and then
waits for one more look. Until then it slept for 25 seconds, and would have passed if the app had never seen the drop.

**What this does NOT prove:** that less data is used. The server is on the device, so nothing crosses the mobile
network either way. The saving was measured separately (15.2 MB/min against 2.1); what was unproven was the
machinery, and that is what runs here.

## Still to do

- A **"keep video"** action on the notification itself. `MeteredAudioSwitch.keepVideo` exists and is
  tested; nothing calls it yet, because switching back through the player's toggle already prevents
  a re-downgrade (the item is marked switched until Wi-Fi returns).
- **For Dewi: a switch that never worked leaves the app on Listen** (found 2026-12-25, not changed). Nobody is told, and if
  Wi-Fi returns before a try works, the next video plays as sound only. Left as it is, because after a switch that worked
  the app stays on Listen on Wi-Fi too, and one tap changes it.
