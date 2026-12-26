---
title: Totum TV is found, and opens, while something else is on the TV
kind: todo
area: cast
priority: medium
status: done 2026-12-26 (ADR 297), with the pull request that brings Totum TV; no real TV has been tried
updated: 2026-12-26
---

# Totum TV is found, and opens, while something else is on the TV

Dewi asked for it on 26 Dec 2026: ready when the TV starts, and it opens by itself when a phone sends something. Until then Totum TV had
to be opened on the TV, and Home stopped it.

## What Android allows, read on 2026-12-26

- **A service at boot.** Android 15 blocks some kinds from starting at boot; `connectedDevice` is not one of them
  ([Android 15](https://developer.android.com/about/versions/15/behavior-changes-15)). Its precondition is met by declaring
  `CHANGE_WIFI_MULTICAST_STATE` ([kinds](https://developer.android.com/develop/background-work/services/fgs/service-types)). A start
  after boot or after an update is allowed.
- **Opening over another app.** Android 7 to 9: free. From Android 10 it needs "Display over other apps"
  ([rules](https://developer.android.com/guide/components/activities/background-starts)). Android's own source still allows it that way
  in 15 and 16 (`BackgroundActivityStartController`, `BAL_ALLOW_SAW_PERMISSION`).
- **The page for that permission** is in Google's TV settings from Android 11 on, not in 10. A maker may differ.
- Android tells nobody when it refuses such a start, so the app has to look whether it is really in front.

Tried on Android TV emulators with 9, 12, 14 and 16 (`ATvIsReadyWithoutBeingOpenTest`), not on a real TV.

## How

1. One service owns the port and the announcing, from the first pairing on, at boot and after an update. A switch in Totum TV turns it
   off. Without a paired phone it does not run.
2. The player is made when a phone comes and let go afterwards. Idle memory is measured.
3. A paired phone plays something (connecting or something paused is not enough): wake the screen, open, and look for up to 6 s whether
   Totum TV is in front. If not, a notification, and the
   phone gets the failure `NOT_ON_SCREEN`, which every phone app knows.
4. The permission is asked for once, after the first pairing, with one sentence and a button. Without such a page: how it works without.
5. The screen goes back to what was there only if Totum TV opened by itself: at once when the phone lets go, or 30 s after the phone
   has nothing more to send. If somebody used the remote in it since, it stays.
6. Home stops what plays; the TV stays findable.
7. Strangers get the greeting, and a PIN only while Totum TV is on the screen (done).
8. The phone keeps a paired TV that is not found in its list, last. A tap calls it at its last address, or says what to do. It keeps the
   TV's name and address beside the secret, and the TV has to prove that it is the same one before it is sent anything.
9. Tests on TV emulators with Android 9, 12, 14 and 16.

What no emulator shows: a TV in standby, and makers that stop such services.
