---
title: Other apps can work with Totum, by Android's own ways
kind: adr
status: accepted
updated: 2026-12-29
---

# 338. Other apps can work with Totum, by Android's own ways

- Status: Accepted. Not yet tried with a real automation app or assistant
- Date: 2026-12-29
- Builds on: [ADR 337](0337-a-clock-that-can-be-read-across-a-table.md) (the clock) and
  [ADR 342](0342-one-list-of-totums-parts-each-one-like-its-own-app.md) (the parts, and icons with a door of their own)
- Changes: [ADR 28](0028-pins-and-home-screen-shortcuts.md) and [ADR 76](0076-kid-lock-pins-the-app-to-a-bare-video.md)

## Context

Other apps were to hook into Totum: an assistant that sets a timer, an automation app that pauses at bedtime, a link on a page. Android
has standard ways for that. Totum answered a few links and shares, each in code of its own, and nobody could look up which.

Looking at them showed two that did too much. `totum://pin/<key>?lock=1` was meant for our own icons, but any app could send it to
`MainActivity`, start playback and lock the phone to it. The action behind the Treat icon worked from any app as well.

## Decision

**1. The two old doors are shut first.** Our icons go through `HomeIconActivity`, which is not exported. Icons that people have are moved
to it with their name and picture, whenever Totum's process starts, which Android already does right after an update. The Treat's icon is
part of the app, so the update itself moves it. One that Android does not let us move opens Totum and says how to renew it. A link to a pin
from another app starts nothing.

Totum does not try to tell an old icon from another app's knock: both arrive with the same link at the same place, and what a caller says
about itself can be made up. What counts is the entrance. Only Totum's own icons can come in by the closed one.

A person's own icons, tiles and notifications never pass the counter for other apps, so a noisy app cannot use up their turns. Who knocked
is what Android says; a name in the call itself is thrown away.

**2. One table, `AppDoor`.** Everything that can be asked is a row: the intent or link, its level, its entrance and one line of help. A
test compares the table with the manifest and with [the page for people who write to Totum](../for-other-apps.md), and names every other
entry that is open to other apps. The settings page shows the same rows.

**3. Three levels.** *Opens a page* is allowed for everybody, a web page included, and never starts anything. *Starts or quiets a timer*
needs the permission Android has for it, and its switch is on at first: hooking in is what was asked for. *Steers* what plays, the queue
and downloads has a switch that is off at first. While a switch is off its entrance is disabled, so that Android itself does not deliver
the call and does not offer Totum for it.

**4. An alarm is only filled in**, also when the caller asks to skip that. A person saves it. No app can silence an alarm that rings.

**5. A knock is only answered at its own entrance.** The entrances are aliases of one activity, each with its own permission or switch. The
name of the alias it came through is checked, so that sending "pause" straight to the open entrance is refused.

**6. Every value is read once, by its type, with a range**, before anything is done, and the names are cut to one line. At most 10 knocks a
minute of a kind and 30 in all. A knock on no door, or at the wrong entrance, has a limit of 3 a minute of its own: it neither uses up the
turns of right knocks nor fills the log. What is dropped is counted, with one line in the log and one under "Lately" a minute at most.
Every other knock is logged with who asked, its door and the answer, never the words. "Lately" says why a knock was refused. Totum says on
the screen which app did something; what was put in the queue can be taken out with Undo.

While the clock is locked no knock starts, fills in or quiets a timer. On the screen the sound of a locked clock stops only for somebody who
holds the padlock, so an app does not get around that either.

**7. Two broadcasts**, when a timer starts and when it ends, with its length and never its name, and only with a switch that is off at
first.

## Rejected

- **A service or a content provider of our own.** More to keep safe, and automation apps do not speak it.
- **A secret token in each call.** It would have to be copied into every automation, and ends up in screenshots. The switch and Android's own
  permission do the same with less.
- **Asking on the screen each time.** An automation at night has nobody to ask.
- **App Functions**, Android's newer way for assistants: a preview on Android 16 and up, and only "authorized system assistants" may call
  them. It is [a todo](../todos/app-functions-for-assistants.md).
- **Feeds and podcast episodes for "add to the queue".** One address does not say which episode is meant. A video link does.

## Consequences

Once Totum answers `SET_TIMER`, Android may ask which app to use the next time an assistant sets a timer. The line under the switch says so.
A new door is a row in the table, an entry in the manifest and a line on the page; without any one of the three a test fails.
