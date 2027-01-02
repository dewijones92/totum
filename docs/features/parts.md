---
title: The parts of Totum, each like its own app
kind: feature
status: built
area: app
updated: 2026-12-31
---

# The parts of Totum, each like its own app

Decision: [ADR 342](../adr/0342-one-list-of-totums-parts-each-one-like-its-own-app.md).

## What it does

- **Library → 🧰 Everything in Totum**: a round icon for every part, as many beside each other as fit. A part with news says it under its
  name: when the next timer ends or alarm rings, how many long ones are ready, that a trip is being got ready.
- **Put on my home screen**: a long press on an icon in the grid, a visible add-to-home-screen icon button (`PartPinButton`, shown only when the launcher supports pinned shortcuts) or long press on Library card tiles (Browser, Kids' Corner, Downloads, Kid TV, Treat), or 📌 on the part's own page (the recorder's small dialog has none). The part
  gets an icon of its own on the phone's home screen. For the kids' corner there is a second one, "locked as it opens", which starts the
  games with the phone locked to them.
- **From that icon** the part opens at once, above whatever Totum had open, and back leaves Totum; a page opened
  inside the part goes back to the part first. What plays goes on. Back is Totum's again once somebody chooses a tab or opens
  Totum by its own icon.
- **Settings search** finds every part by its name and by other words for it.
- **`totum://part/<key>`** opens a part from another app or a web page. It only opens, and back goes to where the link was.
- Karaoke needs an address and Jellyfin the home server: they have no icon in the Library until that is set up. The other parts of the
  grid are always there.
- **🌐 Browser** is a card, and an app of its own ([Totum Browser](totum-browser.md)). Its icon, a link and the settings search open that
  app. Where it is not installed they show the Library and say that its card gets it; they fetch nothing.
- **Kid lock on:** only the kids' corner and the clock open. Anything else says "🔒 … stays shut".

## A new part

One entry in `TotumPart`, its strings in `part_strings.xml`, `drawable/ic_part_<name>.xml` for the picture and
`drawable/home_<name>.xml` for the home screen. If its page is a new `LibraryPage` the tests ask for the part. An activity of its own
wraps its content in `PartOnScreen(part)`, which gives the header its 📌.

## Where it lives

| What | Where |
|---|---|
| The list | `app/…/parts/TotumPart.kt` |
| The one way to open a part, and the refusals | `PartDoors`, `answerTo` |
| Which page is asked for, and whether back leaves | `PartRequests`, `PartWay` |
| The icon on the home screen | `HomeIconActivity`, `doorOf`, `HomeScreenShortcuts` |
| 📌 on a page and Library card tiles | `PartOnScreen` (shown by `BackHeader`) and `PartPinButton` (`PartHomePinning` over `HomeScreenShortcuts`) |
| The line under an icon | `PartNews` |
| The grid | `ui/library/PartsGrid.kt` |

Logged under `parts`: which key was asked for, by which way, and whether it opened or why not.

## Tests

`TotumPartTest` (the list), `EveryPartOpensTest` (every page from its key, the Library, the kid lock, pictures),
`APartOpensLikeItsOwnAppTest` (icons and links with no page of Totum open), `TheBrowserIsAPartOfTotumTest`, `WhatThePartIconsLookLikeTest`,
`LibraryTilePinButtonTest` (visible pin buttons on Library cards, screenshot `library-tile-pin.png`),
`ASettingsSearchPickLandsOnItsRowTest`.

Not checked: a real home screen, and how each one shapes and colours the icons.
