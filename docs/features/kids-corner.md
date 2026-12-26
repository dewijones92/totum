---
title: 🧸 Kids' corner
kind: feature
area: kids
status: built 2026-12-25, the journey and the weather 2026-12-26 (ADRs 285, 288, 289 and 290), flags to choose from and written words 2026-12-26 (ADR 293); nobody has listened to the voices, no child has played it, and nobody has recorded a word on a real phone
updated: 2026-12-26
---

# 🧸 Kids' corner

Small games for a young child, about three, to hear words in Mandarin as spoken in Taiwan, Welsh and English. No reading needed, no score, no internet.
Decisions: [ADR 285](../adr/0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md), and
[ADR 288](../adr/0288-a-grown-up-says-a-word-and-the-recording-stays-on-this-phone.md) for a grown-up's own voice, and
[ADR 289](../adr/0289-the-train-arrives-in-the-meadow-and-every-visit-differs.md) for the journey and the weather, and
[ADR 293](../adr/0293-the-kids-games-change-language-at-a-touch-and-show-their-words.md) for the flags to touch and the written words.

## What a person sees

- **Library → 🧸 Kids' corner** (below Stats, Downloads and the other everyday tiles) opens the grown-up's page: **🚂 Start and lock the phone to the games**, the languages, the games, **Check the voices**
  (play each one, 🔇 leave out what sounds wrong) and whose voices they are.
- **Say a word yourself**: the microphone beside each word. Press, say it, press again (it stops by itself after 4 seconds), then ▶️ hear it, ✅ keep it,
  🔁 again or ✖️ drop it. The games then use that recording, also for *ear*, which has no English sound otherwise. 🗑️ Delete brings the app's voice back, and
  🗑️ Delete all recordings asks first. The recordings stay on this phone and are not in a backup.
- **Whose voice it is** stands once under the language buttons, and beside a word only where it is another one.
  Nobody who speaks these languages has listened to the app's voices yet; the page says that nobody has.
- **Who drives the train**: a name, a face (a photo or an animal) and a "Hello, …" in a grown-up's own voice, all optional. The face looks out of the engine's window, the name is on its
  side and on the first screen, and the hello is said as the games open. They stay on this phone ([ADR 290](../adr/0290-the-driver-of-the-train-stays-on-this-phone.md)); one tap deletes them.
- **Start** pauses what plays on the phone, in Totum and in other apps, asks Android to pin the app and shows four little worlds to touch. To leave: unpin
  the app; when Android did not pin it, hold the small pale 🔓 for 3 seconds. It comes with a touch anywhere, top left on a phone held upright and under 🏠 sideways, and goes again 10 seconds after the last touch ([ADR 298](../adr/0298-an-icon-unlocks-and-nothing-lies-over-a-locked-picture-at-rest.md)). Not pinned after 30 seconds, it says so once, as over a video: the only
  message of Totum's on this screen.
- **👂 Tap and hear**: six pictures; each says its word and hops into the train.
- **🔍 Where is…?**: a word is said, the child finds the picture. The dragon says it again when touched.
- **🔢 Count with me**: touch each one, three to ten, while the numbers are said.
- **🃏 Pairs**: two to four pairs of cards.
- **When the train is full it rolls to the meadow**, large and close, over a bridge and through a tunnel. The passengers hop off, at most six stay there until the games
  close, and a touch on one says its word again, or its number after counting. A touch on the way skips it. With animations off they are simply there. 🏠 goes back to the four worlds at any time.
- **Every visit starts a little different**: in one of the languages that are on, and in sun, rain with a rainbow, snow or evening. Now and then something passes far off,
  but never during a round. On a phone that cannot keep up it stops raining or snowing by itself.
- **Every language has its flag**: large on the sign of a round, where it waves once as the round begins, and small on the grown-up's page beside each language and each word.
  Mandarin has the flag of Taiwan, Welsh the Welsh one, English the British one. TalkBack reads the name of the language, never the flag.
- **Choose a language by its flag**: on the first screen the flags hang on a rope, with a rainbow for all in turn; a touch says hello and the games are in that language until they
  close. In a round, a touch on the large flag goes on in the next language with the same pictures, and says the word again.
- **The words stand on the pictures**, and light up when they are said. Mandarin has pinyin, ㄅㄆㄇ or nothing beneath, chosen on the grown-up's page, where a switch turns the words off.
- **Grandma and grandad** can be the family's own words: three pairs in Mandarin and two in Welsh, chosen on the grown-up's page.
- Nobody there: after two minutes without a touch it stands still, and the phone's screen goes off as usual.
- The landscape follows the round (a meadow, a valley of dinosaurs, a seaside), and it is at night when the phone is dark.

## Where it lives

- **A game is two files.** `…Rules` in `lib/kids/` says when it can be played and deals a `Round` out of a `Bag` (the words one language can say); its round is in the same file.
  `…Look` in `app/…/ui/kids/` is a `GameLook`: its tile, its board, its words and its landscape. Then one line each in `Game` (`GameRules.kt`) and `Game.look` (`GameLook.kt`).
  The first screen, the grown-up's page and the tests read that list.
- `lib/kids/`: `Round`, `Rounds` (what comes next), `Words`, `Clips`, `Instead` (a family's own word for grandma or grandad), `KidsSettings`, `Zhuyin` (ㄅㄆㄇ out of pinyin); tables in `resources/kids/`.
- `app/…/kids/`: `KidsCorner` (settings, start, diagnostics, backup), `KidsVoice`, `KidsStore`.
- `KeptDriver` and `PickedPhoto` in `app/…/kids/`, `Driver` and `Cut` in `lib/kids/`: the driver. `NotInReports` in `app/…/diagnostics/quick/` keeps a name or face out of a report's picture.
- `app/…/ownvoice/`: `OwnVoice` (the recorder and its steps), `OwnRecordings` (the files), `PhoneMicrophone`. Only the grown-up's page names it.
  `OwnTake` in `lib/kids/` cuts the quiet away and sets the loudness.
- `app/…/ui/kids/`: `KidsCornerStage` (the locked screen), `Visit` (the round and the language that is chosen), `RoundScreen`, `FlagRope`, `Written` (the name tags), `Station` (the four games, the meadow and the train),
  `Trip` and `Halt` (where the train is and who got off), `Shot` (how close the view is, and where each one stands), `Journey` (bridge and tunnel), `Meadow`, `GameChooser`,
  `Flags` (which language has which flag), `Scenery`, `Sky`, `Weather`, `Passing`, `Pace` (does this phone keep up), `PictureCard`, `Train`, `Teller`, `Manners` (how each picture moves),
  `KidsCornerScreen`, `VoiceCheck` and `Recorder` (the grown-up's page), `Company` (two minutes without a touch).
- `app/src/main/assets/kids/`: the pictures and the voices. `tools/kids-pictures` and `tools/kids-voices` made them; the build does not run either.

## Diagnostics

`dewidebug` lines tagged `kids`: opened, the weather of the visit, a round of which game in which language, a language chosen or changed, the train left and
arrived (not who was on it), closed, a clip that did not play, what was paused at the start. A report has
`kidsCorner.languages`, `kidsCorner.games`, `kidsCorner.written` (off, or how Mandarin is read), `kidsCorner.clipsLeftOut`, `kidsCorner.ownRecordings` (a number) and `kidsCorner.driver` (nobody, animal, photo, or not read yet; never the name).
Its `vitals` have `kids.pictures.first_screen`, `.journey` and `.game`: how many of a hundred pictures were late and the longest, never how many were drawn, and
`kids.pictures.stopped_falling` when it stopped raining or snowing. Lines tagged `ownvoice` say recorded, kept,
deleted or why a recording ended, never which word. Nothing says how a child played.
