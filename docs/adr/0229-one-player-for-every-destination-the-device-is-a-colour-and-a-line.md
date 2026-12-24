---
title: One player for every destination: the device is a colour and a line, not a second player
kind: adr
status: accepted
updated: 2026-12-17
---

# 229. One player for every destination: the device is a colour and a line, not a second player

- Status: Accepted (JVM-proved for the mapping, the control set and the routing; `UnifiedPlayerTest`, `TargetBarAcrossTabsTest` and
  `RemoteQueueTest` pass on `totum-api35` since 2026-12-09; the screens themselves were not looked at by the builder)
- Date: 2026-12-08
- Supersedes: [ADR 180](0180-the-selected-device-owns-the-dock-bar-and-the-remote-page-is-a-card-over-its-list.md) for the page layout: the
  remote card with its own transport, seek bar, volume line and Controls row, the device's own bar (`TargetNowPlayingBar`) and the
  "no bar on the Queue tab" rule (`dockBarFor`) are gone. What still holds from 180 is listed under "Kept".
- Amends: [ADR 188](0188-the-selected-device-is-a-second-media-session-for-the-lock-screen-and-notification.md) (nothing changes for the
  lock screen; the in-app player it mirrors is now the one player), [ADR 43](0043-every-state-string-starts-with-an-emoji.md) (the
  switch-off glyph), [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (kept, extended to the device's player)

## Context

Dewi, from a diagnostics report of 2026-12-08: *"I also want this UI to be exactly the same as playing on the phone... just a different
colour, like blue, to distinguish: hey I'm playing on the LG TV."*

ADR 180 gave a device its own bar and its own remote page: a card with a heading, a title, a seek bar, a transport, a volume line and a
Controls row of re-used tiles. Over three amendments it grew toward the phone's player (ADR 180's 2026-11-27 "the same controls as the
phone is using") but stayed a second implementation: a different layout, different sizes, a different order, no up-next in the same
place, no time labels in the same style, and the Queue tab drew neither the device's bar nor the phone's mini player. Two lines of the
same screenshot were plain defects: the switch-off checkbox showed a missing-glyph box (U+23FB, "⏻", which is not an emoji and is absent
from many fonts) and the volume row read "16% Not known".

This repo's twin laws (unified, DRY) cover code, design and flow alike (CLAUDE.md, 2026-12-08), so the answer is not to polish the second
player but to have one.

## Decision

### One player; the destination only decides what is fed to it

- **`PlaybackState` is the one state the player draws.** `TargetState.toPlaybackState(face)` (`TargetPlaybackState.kt`) maps a device's
  deck onto it: the item through `ItemFace` (so the spoiler shield applies as on every row), position, duration, playing / starting,
  repeat and sleep. `steady()` and `LocalLivePosition` carry the position exactly as for the phone (ADR 61), so a device's tick does not
  recompose the screen.
- **`PlayerActions` is the one seam for what the player does.** It has two implementations: `PhonePlayerActions` (the `PlaybackController`
  path: the controller, the queue skip, the repeat setting and the sleep timer) and `TargetPlayerActions` (a `TargetDeck`, the small
  interface `TargetsRepository` implements: play, pause, seek by `SeekSteps`, next, previous, repeat, sleep with the "switch off when it
  ends" flag). `FullPlayerOverlay`, `playbackToggles` and the mini player call `PlayerActions` and nothing else; no player composable
  asks whether it is on a device. `PlayerActionsTest` drives the same calls against both and asserts each reaches the right controller.
- **`rememberTargetPlayer` + `ProvideTargetPlayer` supply the destination.** The dock and the full player are the phone's. When the
  selected device has something to show (`dockPlayerFor`, which replaces `dockBarFor`) they are given a `TargetPlayer`: the mapped state,
  the actions, the destination, the device's up-next, repeat options and the strip below. Otherwise they are given the phone's. There is
  no `Hidden` answer any more: the one player is on every tab, including Queue.

### The allowed differences, and where each lives

- **Colour.** `PlayerDestinationTheme` re-tints the player's `primary` and containers with `TargetColours.of(…)` (ADR 170's one source of
  a device's colour), `Modifier.destinationWash` washes the full player's background, and `Modifier.destinationFrame` draws the tinted,
  bordered frame round the mini player. These are the same modifiers on both surfaces. **Amended 2026-12-11 (wave E pack K1):** the
  colour a device is tinted with is now derived from its name, from a palette checked for contrast on both themes (ADR 170's amendment),
  so the tint is the same on every phone; `DeviceColourPaletteTest` guards that every swatch survives the container tint, the frame
  and the badge label in light and dark.
- **"▶️ Playing on LG TV · 🟢 Linked".** The strip's first line is the one device-state vocabulary (`remoteHeadingWords`, which
  `deviceStateWords` owns and `DeviceMarksTest` guards, so there is no second "Playing on" string). `DestinationBadge` (`📺 LG TV`, the
  kind's emoji from `Target.kindEmoji` and the device's name) is on the artwork where the phone would show the video surface and on
  the mini player; `LocalPlayerDestination` is the only thing the mini player and the full player read to know they are drawn for a device.
- **A control the destination cannot do stays in its place, disabled, with the reason.** `TargetState.unavailable(feature)` in
  `:core:data` answers per `PlayerFeature` (speed, skip silences, auto-play next, fast start, explore, related, comments) with an
  `Unavailable` reason (`NOT_OFFERED_BY_DEVICE`, `PLAYS_THE_PICTURE`, `PHONE_ONLY_SETTING`, `LOADS_ON_THIS_PHONE_ONLY`);
  `ControlTile(disabledReason)` and `ExploreToggle` draw the disabled control with the reason as its state description, and the Related
  and Comments tabs show the same wording as a note. The wording is one family (`player_unavailable_*`).
- **Target-only actions live in one strip, in the slot the phone uses for the cast strip.** `TargetStrip` (`LocalDestinationStrip`): the
  link line, captions (ADR 191), volume (icon, slider, percentage, an owner word only where it is known), Switch off, Colour, "🔌 Stop and
  switch off when the timer ends" (what it shows and keeps: [ADR 246](0246-switch-off-when-the-timer-ends-is-kept-per-target-and-a-tick-changes-the-armed-timer.md)), and the power, keep-awake and trouble lines. On the phone that slot is the cast strip. The Queue tab's
  `RemoteStatus` is the same facts as a slim status line above the Up next list, with Stop.
- **Nothing else differs.** Layout, sizes, order, the chips row, the seek bar and its time labels, `SeekSteps` (back 10, forward 30),
  Up next, and the mini player are the phone's composables.

### Retired

`TargetNowPlayingBar`, `RemoteControlsSection`, `RemoteCaptions` (captions moved into the strip), the remote card's transport, seek and
Controls row, `REMOTE_PLAY_TAG` and `REMOTE_CONTROLS_TAG`, `dockBarFor` / `DockBar`, and `Dock`'s `remoteBar` and `showPlayer`
parameters. The three emptied files are left as a bare `package` line for the orchestrator to delete.

### Defects fixed from the same screenshot

- **The switch-off glyph is 🔌** (U+1F50C) in `target_switch_off`, `target_sleep_switch_off` and `target_sleep_will_switch_off`, an ADR 43
  emoji present in every font the app ships against.
- **"16% Not known" is gone.** `TargetState.volumeWording` is `HARDWARE` ("Speaker"), `SOFTWARE` ("Totum") or `PERCENT_ONLY`, which draws
  the percentage and no owner label; the info dialog for an unknown owner says what is unknown in plain words
  (`target_volume_why_unknown`). `TargetFeaturesTest` pins the three.

- **A device's player has no "📶 0s buffered ahead" line** (amended 2026-12-09, seen on the emulator with the LG soundbar selected).
  The line is the phone player's own buffer gauge; a device's state carries no buffer figure, so the gauge read zero and said so.
  `rememberBufferAhead` returns nothing while `LocalPlayerDestination` is set, the same signal the mini player and the strip already
  read, and logs once per device and item (`dewidebug <device>: no phone buffer line …`). No device-side buffer fact was invented:
  `TargetState` has none. `UnifiedPlayerTest.aDevicesPlayerNeverShowsThePhonesBufferLine` (seen red: `expected:<false> but was:<true>`)
  has a phone control, `thePhonesPlayerSaysHowFarAheadItHasBuffered`, so a pass cannot mean the instrument never sees the line.

### The three instrumented classes ADR 229 left unrun (amended 2026-12-09)

CI run 48348790769 (v0.1.1060) failed nine of them; all nine were wrong tests, not wrong code. `TargetBarAcrossTabsTest` looked for the
badge in the merged tree, where the mini player's click target absorbs it (`useUnmergedTree = true` now); `UnifiedPlayerTest` did not
provide `LocalQueueSkip`, which both real hosts provide, so no Skip button was drawn; `RemoteQueueTest.showStrip` read the device before
the first poll had landed. All three classes pass on `totum-api35`.

### Kept from ADR 180

The bar is the selected device's only while it has something to show, with every decision logged once per change (`barFor` and its
reason); the device's colour, never the phone's, tints everything of the device; `TargetConnection` and the link state words in the
heading; the chips (connection dot, scroll affordance, kind glyph, colour long-press, `doingLine` and `stateLine` words, equal heights);
the polling cadence while a device is selected; the Pi-side BlueZ and keep-awake fixes; and `SeekSteps` on every player (ADR 164).

## Claude decisions (settled without Dewi, for him to overturn)

- Listen/Watch switch, the picture offer and the trail are the phone's own features and are hidden, not disabled, on a device (their
  locals are null there). A device decides its picture from its kind.
- The mode chips on a device show repeat and sleep only; the phone's others (speed, silences, boost) appear as disabled tiles with the
  reason, in their usual place.
- The mini player has no ±10 / ±30 buttons on a device either, because the phone's has none; seeking is in the full player, by
  `SeekSteps`.
- Stop is on the Queue page's status line only. The phone's player has no Stop, so the device's does not.
- The full player's artwork badge shows only over a picture; for sound the strip's "Playing on" line says it, to avoid saying it twice.
  The mini player always carries the badge, as it has no strip.
- The volume slider, "🔌 Switch off" and Colour live in the strip slot above the title, which is where the phone's own cast strip already
  sits, so the slot is the same on every destination. The phone shows no volume slider of its own there (its volume is the hardware
  keys), rather than a new phone-only control.
- Kid lock stays as on the phone. Speed is disabled with a reason on a device (the Pi has no speed stage, as in ADR 180).
- **Superseded 2026-12-24 by [ADR 260](0260-one-queue-page-and-one-set-of-edits-for-the-phone-and-every-device.md): the device's page is the phone's, tools included.** What follows is what it replaced.
- **The Queue tab keeps its "Queue" title when a device is selected (amended 2026-12-09, wave E pack G; Claude's call, Dewi
  delegated the choice, for him to overturn).** Dewi's report: selecting a device took the Queue title and the page's tools away.
  ADR 229 never said the header was phone-only (it removed the page's Play and seek buttons, not its title), and ADR 66 gives
  every list one `ActionsHeader` title row, so the device's page now wears the same `ActionsHeader` with the same
  "Queue" title in all three of its states (device answered with a playing item, answered with nothing current, not answered yet).
  Of the phone's tools only **Jump to what's playing** is offered, and only while the device has a current item
  (`remoteQueueShowsJump`: `at` inside the entries). The rest are left out on purpose, not greyed, because a device's list takes only
  play, pause, jump and remove (`TargetAction`): sort and filter would reorder or hide the Pi's own list, which is its play order;
  shuffle, clear, collapse and send-to have no action to send; and a disabled button for each would be eight dead controls
  above a list. The reason is logged once per selection: `dewidebug the queue header on target <id> shows the title [jump=…
  known=…]; sort, filter, shuffle, collapse, clear and send-to are not offered because …`. If one of those becomes a `TargetAction`
  later, it joins this header. Test: `RemoteQueueTest` (the title is there before and after the device answers).
- **"Up next" counts the same thing in both places (amended 2026-12-09, wave E pack G).** The Queue page heading
  ("📋 Up next on LG TV · N") counted every entry, played and current included, while the player's "N items queued after this" counted
  only what follows the current one, so a device with 1,510 entries and 31 played read 1,510 against 1,478 on the emulator. Both now
  mean "still to come, after the current one", from one helper, `TargetState.stillToCome()` (entries after `at`, kept with their place
  in the whole queue, minus any the phone cannot play): the player's list and the heading both use it (since ADR 260, `QueueSnapshot.upNext` of the device's queue).
  The list under the heading still shows every entry, so the played rows above the current one are not counted in the number. With nothing
  current every entry is still to come; with the last one current the heading reads 0. Logged when the count changes
  (`dewidebug the queue heading on target <id> counts N still to come [entries=… current=…]`). Test: `StillToComeTest` (`:app` unit; red
  before the fix on the played-entries, ran-out and unplayable cases) and `RemoteQueueTest.theQueueIsHeadedWithTheDeviceAndHowManyItemsAreStillToComeAfterTheCurrentOne`.

## Consequences

- A change to the player (a control, a size, a gesture) is made once and appears on every destination; there is no second layout to keep
  in step, and a device sibling cannot drift.
- `FullPlayerOverlay` gained an overload taking `PlayerActions`; the lambda-based signature stays so existing tests compile.
- The Queue tab is shorter (a slim status, then Up next). The page's Play and seek buttons are gone; `TargetBarAcrossTabsTest` and
  `RemoteQueueTest` now assert the player's own buttons reach the device and that the page has no second set.
- A device's player redraws when its polled state arrives (every 2 to 3 s), not smoothly; the position between polls is the steady
  `LocalLivePosition` clock, as on the phone.
- **At Dewi's scale** (5,857 queue items, 1,623 subscriptions): the device's queue is the Pi's list for it; the Queue page is still one
  `LazyColumn` keyed by position, and the full player's up-next is a window of the entries after the current one, so nothing scales
  with the phone's queue.
- Not seen on a real TV or soundbar and not screenshot from here (builders cannot use the emulator). To reach each screen: select a device
  in the Queue tab's chips; the mini player then shows on every tab in the device's colour with a "📺 <device>" badge; tap it for the
  full player; the Queue tab shows the slim status plus Up next.
