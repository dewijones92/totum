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
2. **Every other controller gets the commands behind the buttons, and the player commands it had.** The buttons are Previous and
   Next in the queue, Switch to music or talk, Save this moment and Download. `SessionCommandAccess.buttons` is built from the
   same enums that build the buttons, so a new button brings its command with it, and `SessionCommandAccess.appOnly` lists the rest.
3. **The rule is asked twice**, when a controller connects and when a command arrives.
4. **The selected device's session, when asked for by its connection hint, is for the app.** The lock screen reaches that session
   by the token in its notification, which has not changed.
5. **A phone file is shared from the places that hold media:** shared storage, the app's downloads, the Google Photos imports and
   the pictures made for a screen. `PhoneFolders` names them once, for the code that fills them and the code that shares them. The
   real place of the file decides, after `..` and links are followed, and so does its real type.
6. **The type is always a known one**, as ADR 215 says. The list of known types grew to cover every sound and video ending the app knows, and the ones
   Android's media library lists, so what played before still plays. A file with no ending is not shared.

## How a button reaches the app

Checked against Media3 1.10.1. The platform's list of custom actions (lock screen, watch, car) holds each button whose command
the **notification's controller** was given, and a press from System UI is handed to the service as that controller. A press in
the notification itself also arrives as it. A Media3 controller in another app gets the button list and hides a button whose
command it was not given. So both kinds must be given all five.

## What the log says

Under `session`: once for each controller outside the app, that it connected and with how many button commands; once for each, the
first command refused, with its package. Under `cast`: a file that was not shared, and whether its folder or its type was the reason.

## Consequences

- A new session command must be put in `appOnly`, or have a button, to work.
- `CastStreamServer` shares nothing unless it is told which folders to share from.
- A phone file with no ending says "📱 That file could not be shared from this phone" when sent to a target. It still plays on the phone.

## Not proven

A press on a real watch, headset or car.
