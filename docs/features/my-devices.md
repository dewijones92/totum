---
title: My devices
kind: feature
status: built 2026-12-29 (tests on GitHub; not yet tried against the home server)
area: settings
updated: 2026-12-29
---

# 📱 My devices

[ADR 341](../adr/0341-my-devices-who-is-signed-in-and-a-way-to-end-it.md). Reached from Library, Account, and from Settings under
Home server.

## What it does

- Lists every device that is signed in to the home server: this one first and marked, then the others, the last used first, with
  when each was last used and since when it is signed in.
- **Sign out** below each other device, and **🚪 Sign out all the others** below them, each after one confirm that says what ends and
  what stays. A device leaves the list when the server has said yes. One that stayed says why. Its own page says when it is being signed out.
- When the server cannot be heard, a list that is there stays, with that line and **Try again** above it.
- **✏️ Change its name** for this device. The server learns a name only from a sign-in, so it opens the sign-in page once more.
- **▶️ YouTube is separate**: what this page cannot see or end, and a button to Google's page that can.
- **Touch a device** for its own page: everything it told of itself, and a **label, an emoji and a note** that you give it. They stay on
  this device and in its backup. A device that signs in anew gets them back by the four letters at the end of its name. One that signed in
  without them (a TV, or a Totum from before this page) keeps its label only as long as that sign-in. The row shows the main facts: 🟢 now, 🟡
  today or ⚪ long ago, phone, tablet or TV, battery, network, how many items wait, what it plays on, and Totum's version, with ⬆️ when it is
  out of date.
- **🆕** marks a sign-in that was not there when this device last looked, until the page is left.
- With no home server, no sign-in, no answer or an old server there is a line for each, with the button that helps. The same goes for Cancel
  in the progress strip: the page says at once that it was stopped, also when the server never answers.

This device signs itself out where it always did: Settings, Home server. The server gets three seconds to forget the device and three to end the
sign-in; then the token goes from here in any case. **Another address there ends the sign-in at the old server too.** If that one cannot be
reached, this device stays on its list until it has not been used for a month. A backup that brings another address drops the token and
ends nothing.

## How it is built

- `SignedInDevicesClient` (`:core:data`, `data/home`) asks `GET /auth/devices` and `POST /auth/revoke?id=` with this device's token. It
  reads the fields it knows and keeps an entry that has others, so TVs can join the list with `"tv": true`.
- `MyDevicesViewModel` and `MyDevicesScreen` (`ui/devices`). A sign-out runs on when the page is left, and shows in the progress strip.
- `SignInName` (`homeserver`) is what this device is called there. `HomeServerSignIn` ends the old sign-in when there is a new one.
  `signOutRequest` (`data/torrent`) is the one request that carries a token of its own, and only to the server that gave it.
- No device name is written to the log or shown in the strip, because both can be part of a report.

- `DeviceBook` (`:core:data`, `data/home`) has the rules for what is kept about a device. `totum serve` keeps it (`DeviceRoutes`: `POST /devices`,
  `/devices/tell`, `/devices/forget`), `DeviceBookClient` asks it, and `DeviceTeller` tells it about this device.
- `factsOfThisDevice` is the one place that says what a device tells. `MyDevices` holds it all for the page.
- `DeviceLabels` (`:core:data`) has the rules for labels, `DeviceLabelStore` keeps them on this device, and `withDeviceLabels` puts them in its
  backup. `AskStateSource` takes them out of what ✨ Ask and a state dump are made from.
- The typed name, the labels and the sign-ins seen before are in `totum_my_devices`, which is in no report or state dump, and not in
  Android's own backup.

## Not done

- **After another address, close Totum and open it once.** Searching for torrents, ✨ Ask, the AI's jobs, what plays on the Pi's devices, Jellyfin
  and the downloads at home keep the address they started with. They are given no token until then (`Settings.tokenAt`), so the old server
  never sees the new one.
- No address on the internet, no town, and not what was played last: see the ADR for what each waits for.

- Not tried against the real home server. That nginx lets `/auth/devices` through to the sign-in service follows from ADR 90, and is
  not proven by a test.
- The proposals in the ADR: a main device, tidying up after a sign-out, news of a new sign-in, changing a name without signing in.
