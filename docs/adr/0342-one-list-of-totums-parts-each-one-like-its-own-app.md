---
title: One list of Totum's parts, and each one opens like its own app
kind: adr
status: accepted
updated: 2026-12-30
---

# 342. One list of Totum's parts, and each one opens like its own app

- Status: Accepted. Not yet tried on a real phone, tablet or home screen
- Date: 2026-12-29
- Builds on: [ADR 337](0337-a-clock-that-can-be-read-across-a-table.md) (an icon that opens a page),
  [ADR 28](0028-pins-and-home-screen-shortcuts.md) (icons on the home screen) and
  [ADR 76](0076-kid-lock-pins-the-app-to-a-bare-video.md) (the kid lock)

## Context

Totum holds a clock, alarms, a screen recorder, statistics, karaoke, games for children and more. They were to be reached as small apps:
an icon each in the Library and, when wanted, on the phone's home screen. Until now each part was a tile of its own make in the Library,
a row in Settings, or both, and a new one meant a new tile, a new callback and a new way in.

## Decision

**1. One list, `TotumPart`.** An entry holds the key, the name, one line about it, the icon with its colour, what it opens, the words it
is found by, its place in the Library and whether it opens under the kid lock. The Library, the icons, the links, the settings search and
the tests read that list. A new part is one entry; a page of the Library that no part opens fails a test.

**2. The Library shows them as a grid of round icons**, "🧰 Everything in Totum". A part has one place, `GRID` or `CARD`, so it cannot
stand there twice. Cards are left for what acts or shows a lot: Downloads, Kid TV, Treat, the browser and the kids' corner. What a tile used to say
("ends at 17:30", "7 ready") is a line under the icon; the clock also says a timer that is paused or has ended. 🐞 Send a report stays the first thing on the page,
above Carry on and the grid; it is a button and no part.

**3. An icon on the home screen is a pinned shortcut**, asked for through `HomeScreenShortcuts.requestPin`: with a long press on an icon in
the Library, or 📌 on the part's page. Each has its own picture and colour, and a layer in one colour for themed icons. Whether a home
screen recolours shortcuts is its own choice.

**4. Opened from its icon, a part is on its own.** It opens at once, above whatever Totum had open, and back leaves Totum. A page
opened inside the part goes back to the part first, Settings to Account as well: the phone's back used to jump from Settings to the
Library, while the arrow went to Account. Back is Totum's again as soon as somebody chooses a tab or opens Totum by its own icon.
What plays goes on.

**5. `totum://part/<key>` opens a page and does no more.** Any app and any web page can send it. It never starts a recording, a cast or a
timer, and it never locks. Back goes to where the link was, also from a part with a screen of its own: Totum's page, which took the link,
steps aside for it. An unknown key is refused in words, because an icon of a later version can outlive a downgrade.

The browser ([ADR 334](0334-totum-browser-is-an-app-of-its-own-with-ublock-origin-in-it.md)) is the one part that is another app. Where it
is not installed, its icon and its link show the Library and say that the card there gets it. They fetch nothing.

**6. "Locked as it opens" belongs to our own icon.** The kids' corner can be put on the home screen so that it starts the games with the
phone locked to them. That icon starts `HomeIconActivity`, which is not exported: Android opens a pinned shortcut with the rights of the
app that made it, and refuses the same intent from anybody else.

**7. With the kid lock on only the kids' corner and the clock open**; the clock has a padlock of its own.

## Rejected

- **`activity-alias` entries**, so that each part is in the app drawer. They would put every part there at once, or need a switch for each, where
  one tap on "put on my home screen" is what was asked for.
- **A lock asked for in the link.** Whoever can send a link could then lock the phone.
- **A tile and an icon for the same part.** Two ways that look different and do the same.
- **Every card turned into an icon.** Kid TV and Treat act on one tap, and an icon in a grid of pages would hide that.

## Consequences

Every coloured tile that was only a way in is gone from the Library, with its callback, and is an icon in the grid: stats, starred, alarms,
playlists, subscriptions, history, account, the clock, "On this phone", Jellyfin, trip mode, long ones, new from my devices and karaoke. The
app icon's own long-press menu is unchanged. A key can never change once it is released, since icons on home screens hold it.
