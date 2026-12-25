---
title: 🧸 Kids' corner
kind: feature
area: kids
status: built 2026-12-25 (ADR 285); nobody has listened to the voices, and no child has played it
updated: 2026-12-25
---

# 🧸 Kids' corner

Small games for a young child, about three, to hear words in Mandarin, Welsh and English. No reading, no score, no internet.
Decision: [ADR 285](../adr/0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md).

## What a person sees

- **Library → 🧸 Kids' corner** (below Stats, Downloads and the other everyday tiles) opens the grown-up's page: **🚂 Start and lock the phone to the games**, the languages, the games, **Check the voices**
  (play each one, 🔇 leave out what sounds wrong) and whose voices they are.
- **Start** pauses what plays on the phone, in Totum and in other apps, asks Android to pin the app and shows four little worlds to touch. To leave: unpin
  the app; when Android did not pin it, hold the top left corner for 3 seconds. Not pinned after 30 seconds, it says so once, as over a video: the only
  message of Totum's on this screen.
- **👂 Tap and hear**: six pictures; each says its word and hops into the train.
- **🔍 Where is…?**: a word is said, the child finds the picture. The dragon says it again when touched.
- **🔢 Count with me**: touch each one, three to ten, while the numbers are said.
- **🃏 Pairs**: two to four pairs of cards.
- The train leaves when it is full, and the four worlds are back. 🏠 goes there at any time.
- Nobody there: after two minutes without a touch it stands still, and the phone's screen goes off as usual.
- The landscape follows the round (a meadow, a valley of dinosaurs, a seaside) and is at night when the phone is dark.

## Where it lives

- `lib/kids/`: `Round` and its four kinds, `Rounds` (what comes next), `Words`, `Clips`, `KidsSettings`; tables in `resources/kids/`.
- `app/…/kids/`: `KidsCorner` (settings, start, diagnostics, backup), `KidsVoice`, `KidsStore`.
- `app/…/ui/kids/`: `KidsCornerStage` (the locked screen), `GameChooser`, `Scenery`, `PictureCard`, `Train`, `Teller`, `Manners` (how each picture moves),
  `KidsCornerScreen` (the grown-up's page), `Company` (two minutes without a touch).
- `app/src/main/assets/kids/`: the pictures and the voices. `tools/kids-pictures` and `tools/kids-voices` made them; the build does not run either.

## Diagnostics

`dewidebug` lines tagged `kids`: opened, a round of which game in which language, closed, a clip that did not play, what was paused at the start. A report has
`kidsCorner.languages`, `kidsCorner.games` and `kidsCorner.clipsLeftOut`. Nothing says how a child played.
