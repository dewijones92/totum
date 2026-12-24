---
title: Each media controller gets the commands it has a button for, and a phone file is shared by its folder and its type
kind: adr
status: accepted
updated: 2026-12-24
---

# 276. Each media controller gets the commands it has a button for, and a phone file is shared by its folder and its type

- Status: Accepted
- Date: 2026-12-24
- Related: [ADR 188](0188-the-selected-device-is-a-second-media-session-for-the-lock-screen-and-notification.md) (the
  second session), [ADR 215](0215-phone-files-and-photos-go-to-the-pis-targets-over-the-home-wi-fi-from-a-keyed-address-on-the-phone.md)
  (sharing a phone file), [ADR 236](0236-notification-actions-an-end-of-chapter-sleep-and-moments.md) (the notification's buttons)
- Source: Claude's reading of the playback service, under Dewi's standing go-ahead. The details are Claude's call.

## Context

`PlaybackService` serves two kinds of controller: the app's own screens, and the controls around them (the lock screen, the
notification, a watch, a headset, a car). It also hands a phone file to a TV or speaker (ADR 215). This records which commands
each kind of controller has, and which files a target may be given.

## Decision

1. **The app's own screens get every command.** `ControllerAccess` knows them by the app's uid. The notification's controller
   runs in the app too, but it stands for the system's controls, so it is treated as they are.
2. **Every other controller gets the commands behind the buttons, and play, pause, stop, seek and speed.** The buttons are Previous and
   Next in the queue, Switch to music or talk, Save this moment and Download. `SessionCommandAccess.buttons` is built from the
   same enums that build the buttons, so a new button brings its command with it, and `SessionCommandAccess.appOnly` lists the rest.
3. **The app's own screens choose the items and hold the picture.** The player commands that set or change the list, name it, pick
   the tracks or take the video surface (`SessionCommandAccess.screensOwn`) are the app's. The next and previous player commands are
   left out for every other controller too, because the queue is the app's and the Previous and Next buttons ask it.
4. **The state of a cast is told to the app's screens, one controller at a time.** `CastStatus` holds the TV, the screens and the nearby
   device; `ControllerAccess.tellTheApp` gives it to each of the app's controllers, and to a new one as it connects. It is never set as
   the session's own extras, because Media3 copies those to the platform session.
5. **The rule is asked twice**, when a controller connects and when a command or an item arrives.
6. **The selected device's session, when asked for by its connection hint, is for the app.** The lock screen reaches that session
   by the token in its notification, which has not changed.
7. **A phone file is shared from the places that hold media:** shared storage, the Google Photos imports and the pictures made for
   a screen. `PhoneFolders` names them once, for the code that fills them and the code that shares them. A download is not one:
   a target fetches a downloaded item from its source, and nothing shares the phone's copy. The real place
   of the file decides, after `..` and links are followed, and so does its real type.
8. **The type is always a known one**, as ADR 215 says. The list of known types covers every sound and video ending the app knows,
   and the less common ones a phone's media library lists, such as `mp2`, `m4r`, `ac3` and `m2v`. A MIDI file, a playlist and a file
   with no ending are not shared.

## How a button reaches the app

Checked against Media3 1.10.1. The platform's list of custom actions (lock screen, watch, car) holds each button whose command
the **notification's controller** was given, and a press from System UI is handed to the service as that controller. A press in
the notification itself also arrives as it. A Media3 controller in another app gets the button list and hides a button whose
command it was not given. So both kinds must be given all five.

## What the other controls use

Also read in Media3 1.10.1 and this repo:

- **Play with nothing loaded** (Bluetooth, a headset) asks whether the *player* can take items, not the controller, so it is as before.
- **Resuming after a reboot** needs a media button receiver or a browsing service. Totum has neither, so there is none today.
- **The media notification and the lock screen** use play, pause, seek and the five buttons.
- **Assistant and a car** can ask the platform session to play by a search, an id or an address. The session never answered those
  (Media3's default turns them down), and it no longer lists them.
- **The picture, the tracks and the list's name** have no action on the platform session, so no system control can use them.
  Picture-in-picture is the app's own activity, drawing through the app's own controller.
- **The cast state** is read only by `Media3PlaybackController`. The notification's device name is on the item (ADR 188), not here.

## What the log says

Under `session`: once for each controller outside the app, that it connected and with how many button commands; once for each, the
first command refused and the first items refused, with its package. Under `cast`: a file that was not shared, and whether its folder or its type was the reason.

## Consequences

- A new session command must be put in `appOnly`, or have a button, to work.
- `CastStreamServer` shares nothing unless it is told which folders to share from.
- A phone file with no ending says "📱 That file could not be shared from this phone" when sent to a target. It still plays on the phone.

## Not proven

A press on a real watch, headset or car.
