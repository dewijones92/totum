---
title: The kids' corner is pictures and voices kept in the app, under the kid lock
kind: adr
status: accepted
updated: 2026-12-27
---

# 285. The kids' corner is pictures and voices kept in the app, under the kid lock

- Status: Accepted (Dewi, 25 Dec 2026, asked for it and for it to be "very visually appealing"; the design is Claude's). Nobody has listened to the
  voices yet.
- Date: 2026-12-25
- Amended by: [ADR 289](0289-the-train-arrives-in-the-meadow-and-every-visit-differs.md) (the train arrives in the meadow; a visit starts in a language picked at random),
  [ADR 293](0293-the-kids-games-change-language-at-a-touch-and-show-their-words.md) (a round can change its language, and words are written on the pictures: no reading is *needed*),
  [ADR 306](0306-the-kids-games-remember-on-this-device-how-it-goes.md) (levels remembered on this device and an optional evening),
  and [ADR 307](0307-the-kids-games-climb-six-levels-answer-clearly-and-put-the-child-in-the-scene.md) (six levels, clear right/wrong indicators, text-free streak stars, vehicle rewards and the child's face across the journey)
- Extends: [ADR 76](0076-kid-lock-pins-the-app-to-a-bare-video.md) (the kid lock)

## Context

Small games for a young child, about three, to hear words in Mandarin, Welsh and English. The child cannot read. The phone is in the child's
hands, so nothing on the screen may lead out of the games, and nothing may need the internet.

## Decision

### The games

Four: **Tap and hear**, **Where is…?**, **Count with me** and **Pairs**. All of them are one `Round` in `:lib:kids` (pure JVM): a touch goes in, what
is to be said comes out. A round is in one language, named on the screen in words, and the next round takes the next language, unless a flag was touched ([ADR 293](0293-the-kids-games-change-language-at-a-touch-and-show-their-words.md)).

- **No score, timer, lives, streak or reward that asks for more.** A wrong touch is answered with the word of what was touched, and then the
  word that was asked for. No sound says "wrong". *(Amended by [ADR 307](0307-the-kids-games-climb-six-levels-answer-clearly-and-put-the-child-in-the-scene.md): clear visual right/wrong marks with a chime and gentle nudge, a golden hint after two misses, text-free streak stars and on-device vehicle rewards — still no numeric score, timer, lives or nagging.)*
- **A round is short and ends by itself.** Each word found rides on a little train. When the train is full it leaves, and the four games are back (how it leaves: [ADR 289](0289-the-train-arrives-in-the-meadow-and-every-visit-differs.md)).
- Every game has six levels, which go up after easy rounds and down after a hard one (or two shaky rounds in a row), and are remembered on this device ([ADR 306](0306-the-kids-games-remember-on-this-device-how-it-goes.md), [ADR 307](0307-the-kids-games-climb-six-levels-answer-clearly-and-put-the-child-in-the-scene.md)).
- The words are one table, `words.tsv`: id, set, picture, the three languages, pinyin. Animals, vehicles and dinosaurs come up three times as
  often as the other sets. South Welsh is the default (*llaeth*, *mam-gu*, *tad-cu*). Every word stands in two dictionaries or more. A word whose picture
  shows something else is not used: the emoji for *station* is a train beside a platform, so a child would say "train".

### The look

A painted landscape that moves a little, not a page with buttons: a meadow, a valley of dinosaurs and a seaside, each by day and, when the
phone is dark, by night.

- **Drawn in the app** (`Scenery`, `Train`, `Lively`): sky, sun or moon, clouds, hills, trees, flowers, the train and its smoke. No video, no animation
  library, and the colours are in `theme/Color.kt` like all others.
- **The pictures are Microsoft's Fluent Emoji** (3D, MIT), 70 of them, about half a megabyte. A phone maker's own emoji differ from phone to phone and are
  flat. A picture that is missing falls back to the phone's emoji.
- **Everything touched answers.** A picture moves in its own way (a frog hops, a rocket flies off and comes back) with a few stars; a touch on the
  landscape grows a flower. The dragon says the word again.
- **One clock** drives all that moves by itself, about 30 pictures a second, read only while drawing, so nothing is composed again for it. It stops when the
  screen is not seen. With animations switched off in Android it stands still and every game works the same.
- **Measured once, on a test phone without a graphics chip** (25 Dec 2026): with the landscape moving, the app's own work for a picture took 2 to 6 ms, of the
  33 there are. The painting itself cannot be judged there, because a processor does what a graphics chip does on a real phone. Left alone for two
  minutes, no picture was drawn in 10 seconds and the app used 1% of one processor core; with the screen off, no picture and 0.4%. No real phone has
  been measured.

### Under the kid lock

`KidLock` now knows what it is locked over: `VIDEO` or `GAMES`. The pin, the way out and the ignored Back are the same code. What only suits a
video (1x, looping, auto-play) follows `playsForKids`, which is about a video or a TV only.

- Starting the games pauses what **Totum** plays on this phone. What plays on a speaker or a TV is left alone. Leaving the games starts nothing.
- **Other apps pause too** (`VoiceOfTheGames`): the games ask Android for the phone's sound (audio focus) for good, so a music app pauses and does not go on by
  itself afterwards, and give it back when they close. Only the player on this phone listens to that, so what Totum plays on a speaker or a TV goes on.
  A phone call or another app that takes the sound for a while makes the games quiet; a short chime does not.
- **The alarms come first.** When an alarm begins the games stop speaking in the middle of a word, and while it rings they say nothing and ask for nothing. An alarm uses Android's alarm sound, which the games' request
  does not pause. A test sees the alarm's volume setting stay as it was before the games opened; how loud it comes out was not measured.
- **One message of Totum's appears over the games**, and no other: when Android has not pinned the phone after 30 seconds, how to leave and that
  the phone is not pinned, once, as over a video. The way out comes first, and it is short enough for the two lines Android gives it, at the largest letters too; what to do about pinning is on the grown-up's page. Without
  the message a grown-up may believe that the phone is locked while the Home gesture still leaves the games. It goes away by itself, a touch goes through
  it, and the place of the icon that is the way out stays free ([ADR 298](0298-an-icon-unlocks-and-nothing-lies-over-a-locked-picture-at-rest.md)).
- **Left alone, it rests.** After two minutes without a touch the landscape stands still and the phone may put its screen off as usual; the next touch
  wakes it. (Over a video the kid lock keeps the screen on, as before.)
- An alarm rings over the games and can be stopped there ([ADR 286](0286-what-rings-opens-inside-the-app-that-is-pinned.md)).
- The games have no link, no network, no microphone and no way into the app. (Only the grown-up's page can record a word:
  [ADR 288](0288-a-grown-up-says-a-word-and-the-recording-stays-on-this-phone.md).) How a child plays stays on this device, in no report and
  no backup ([ADR 306](0306-the-kids-games-remember-on-this-device-how-it-goes.md)); a log line says that a game opened, closed, or could not play a clip, or that a level moved, never which.

### The voices

One sound file for each word and language, in the app. The phone's own speech engine was not used: many phones have no Welsh voice, and a
Mandarin one can be missing or need the internet.

- **Mandarin** is Mandarin as spoken in Taiwan, with traditional characters (26 Dec 2026; the first version had the words and simplified characters of the mainland).
  Words and readings follow the two dictionaries of Taiwan's Ministry of Education, the concise one and the revised one: 公車, 腳踏車 and 番茄 for the bus, the bike and the
  tomato, and yǎnjīng, gútou and bǎobǎo for the eye, the bone and the baby. For 眼睛 and 寶寶 only the revised one could be read. People say 71 of the 81 clips
  (audio-cmn, spoken by Yue Tan, and one Lingua Libre recording); ten are made with Kokoro. Their accent was not chosen for Taiwan, and nobody has judged it.
  眼睛 is still the person's recording, which may say the second syllable lightly (yǎnjing) where the reading says yǎnjīng: none of the made takes was heard as the
  word by both recognisers. 阿嬤 has no sound: every made take was heard as something else.
  外公 was heard right by both, but the check of its tones was not sure.
- **Welsh:** all 80 made with Bangor University's `cy_GB-bu_tts`, its southern voice. It swallowed sounds in some words (the r of *tri*, *trên* and
  *draig*). For those the sounds were written out for it with that one doubled, and then they were heard right. Eleven Welsh recordings of people exist
  under a free licence. They are not used: one was misheard, and a word here and there in another voice was not worth it.
- **English:** made with Kokoro's British voice Emma (64 words). A word said alone came out with a sound added in front or behind, so each is cut out of
  a longer line. Twelve words that still had something added (*frog* as "froggy", *hen* as "hens"), and *hello*, are in a second British voice, Piper's `cori`.
  `cori` alone was tried first: it does those well and *egg*, *red*, *bread* and *baby* badly. *Ear* had no English sound at first; a later take
  in `cori` was written as "ear" by one recogniser and "er" by the other.
- **Nobody has listened to them.** Two speech recognisers did: one writes letters, one writes words. Each of the 80 Welsh and 77 English clips was nearer to its
  own word than to any other in the table, and the second recogniser wrote 70 and 75 of them as the word itself or as one that sounds the same. (*Taid* it wrote as "paid".) That
  finds a clip that says something else. It does not say that a word sounds natural.
- **The eight words of the journey** (ADR 295) were made the same way. The Welsh voice gets *penblwydd hapus* without its hyphen; the screen keeps it. *Mefusen* is
  one letter off in both recognisers. 蠟燭 is Yue Tan's recording. 阿嬤 was tried again, 40 takes, and still has no sound.
- So the grown-up's page says this plainly, plays every clip, and has "🔇 Leave out" for each clip in each language. Every game works with
  whatever is left, and a game with too little left is not shown.
- **The build never makes a clip.** The finished files are committed; `tools/kids-voices` made them on GitHub, with every model pinned by its hash.

**Licences.** Pictures and recordings keep their own licences beside the GPL-3.0 code. They are separate files that the app shows and plays. The page
names the author, licence, link and changes for each voice, and `THIRD-PARTY-NOTICES.md` names all. audio-cmn was first published as CC BY-SA 3.0 US and says 4.0
in the copy used; both are named.

## Alternatives not taken

- **The tile at the top of Library**: tried, and on a small phone it pushed Stats and Downloads off the first screen. It stands below the everyday
  tiles, because those are opened far more often.
- **The phone's speech engine**: see above.
- **All three languages for each word**: a child of three hears one word for one thing at a time; the other languages come in the next rounds.
- **A home-screen shortcut straight into the games**: left out, because Library has a tile for them and a shortcut would be a second way in to
  keep right.
- **A second lock for the games**: the kid lock has been tried on a phone; a second one would have its own mistakes.
