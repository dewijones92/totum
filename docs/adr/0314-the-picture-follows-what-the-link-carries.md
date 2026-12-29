---
title: The picture follows what the link carries, on the phone, on a cast and on the PC screen page
kind: adr
status: accepted
updated: 2026-12-28
---

# 314. The picture follows what the link carries

- Status: Accepted (Dewi's two reports of 27 and 28 Dec 2026; the choices are Claude's while Dewi is away). Not yet seen on
  Dewi's phone or PC.
- Date: 2026-12-28
- Amends: [ADR 81](0081-the-pc-screen-is-a-page-the-phone-serves.md) (the page's reports and commands) and
  [ADR 122](0122-a-cast-sends-the-best-rung-and-steps-down-itself.md) (one rung for a TV; several for a page that can switch)

## Context

**The PC screen page, through the home server's relay, froze about every half minute for 2 to 6 seconds**, while the phone
logged `playing=1 buffering=0` each time. From the log, the code and the source of the player the page uses (Shaka 4.11.0):

- The page never configured Shaka, so it kept 10 s ahead. Any pause of the link longer than that was a freeze.
- When it runs dry Shaka sets the video's speed to 0 and leaves `readyState` as it is. The page looked at `readyState`, so it
  told the phone that all was well, and ADR 122's step down, which waits for that word, never ran.
- The manifest held one picture, so the page had nothing lower to go to.
- For a film Shaka gives up for good after two failed fetches (5 s without a byte, or 30 s in all, is a failure).
- The phone made the sound about seven times faster than it plays. The sound was not the cause.

In the same session the page once **stood still for six minutes with about 7 s of film in hand**. A PC that slept, or a sound
device that went away, would look like that. Which it was is not known.

**On the phone**, after YouTube slowed it down, the player fell back to YouTube's HLS list with 1080p60 (about 3.9 Mbit/s)
pinned on a link that measured 0.3 to 2.9 Mbit/s, and stalled again and again. Nothing on the phone compared the two.

## Decision

### One rule: `LinkCarries` in `:core:domain`

A picture **fits** when it needs at most three quarters of the measured speed. `best` is the tallest that fits, else the
lightest. `lowerAfterStalls` is the best among the lower ones, and one height lower when nothing was measured. What a picture
needs comes from its address (`clen` and `dur`), else from one table by height, the one the manifest used already. The phone's
player, a cast to a TV and the page all ask this rule. What counts as a stall was one rule already (`CastStallJudge`), and
the page and the phone now use it too.

### The page

- **It keeps up to a minute ahead**, picture and sound alike, within 50 MB and never less than 20 s. It keeps 20 s behind.
- **It tells the truth**: it asks Shaka whether it waits, and once a second also says how much it has in hand, the speed it
  measured, the height it shows, the heights it could show, whether it stands still and whether its tab is hidden. The phone
  logs a line every 30 s and every wait with its length.
- **It measures small pieces too.** A piece under 64 KB says little by itself: most of its time is the asking. At 144p every
  piece is that small (80 kbit/s for 5 s is 50 KB), so leaving them out, as the first version did, froze the number at its
  old low value and the picture never went back up, not even in the next film. The page adds small pieces of film together
  until they pass 64 KB, and that sum is one entry. The file's header and index are never counted.
  **How long an old slow speed lasts**: the number is all the bytes of the last 8 entries over all their time, so slow ones
  weigh the most. At 144p two pieces of 5 s make one entry, so once the link is good again the slow entries are all gone after **80 s** of film (40 s for a taller picture), and
  after about two minutes for a film that takes half as much. With a full buffer that is 80 s on the clock; after a jump or at
  the start of a film the page fetches a minute of film at once, and the number follows within seconds. The judge wants a calm
  minute before it goes up anyway, so this costs about 20 s more at the lowest picture, and never a freeze.
- **It is given up to five lower pictures** of the same codec and container in its manifest. Only a page that says
  `switches=1` in its hello gets them. A TV still gets one (ADR 122): the LG never changes rung.
  This costs time at the start: up to five file headers read side by side, for at most 4 s. The log says how long it took.
- **The phone decides, the page obeys** (`{"do":"quality"}`), and what is in hand plays on. Down: on the second stall in 90 s
  or a wait of 12 s; on the first stall if the link does not carry the picture; before any stall, if it does not and less than
  10 s is left. Up: after a minute without trouble, with the buffer three quarters full and a taller picture that fits. If
  that was wrong, the next try waits twice as long, up to 10 minutes. Shaka's own switching stays off, so one judge decides
  and the phone's log says why.
- **It does not give up**: each piece gets four tries and 20 s of silence, and then the page asks again every 2 s.
- **It says what happens**: "⏳ Waiting for more of it to arrive: the link gives 1.1 Mbit/s now", and for as long as the
  picture is lowered "🐢 The link is slow, so the picture is 480p to keep playing".
- **Standing still with film in hand is a different trouble** and says so: "😴 The picture stood still with 7 s ready (this
  computer may have slept); starting it again…". It is no reason for a lower picture. After 5 s the page pauses and plays,
  every 5 s; after 20 s it opens the film again at the same place, then after 40 s, 80 s and so on up to 10 minutes. It does
  not open it again in a hidden tab.
- **A new boost or speech gate is still heard at once.** With a minute of sound in hand it would have come a minute late, so
  the phone sends `{"do":"sound"}` and the page fetches the sound again from 8 s ahead, **and the picture with it**. The player
  has no public call that lets go of the sound alone (`selectVariantTrack` clears both, read in 4.11.0). On a good link that
  costs a few seconds of fetching. While the picture is lowered for the link the page keeps the next 20 s and not 8, so a new
  boost is heard 12 s later there and nothing freezes.
- `play` before anything is loaded no longer starts an empty player, which was reported as "play needs a click".

### A cast to a TV

ADR 122's step down stays. It now goes to the picture the relay's own measured speed carries, not always one height lower, so a
slow link costs one restart and not three.

**Small pieces count nothing there yet.** What the phone relays is still judged piece by piece (`RelayLog`), so a TV that fetches only
pieces too small to judge has no measured speed, and a stall takes it one picture down instead of to the one that fits.

### The phone's player

- **At the start** the opening picture is lowered only when playback stalled in the last 10 minutes **and** the picture does not
  fit. A low speed alone lowers nothing. On one good link the player's estimate went from 0.4 to 2.2, 1.2, 6.3 and 9.5 Mbit/s
  within a minute: a few small or slowed pieces give a low number. Being wrong the other way costs one stall, because the first
  stall on a link that does not carry the picture steps down.
- **The way back is the next start**, of the same item or another. If the speed measured then carries the better picture, the
  link's ceiling for that item goes and the log says so. It also goes after 10 minutes. A speed older than five minutes is not
  used.
- **The link's ceilings and the picture judge's are kept apart** (`PictureCeilings`). Letting go of the link's never lifts one
  the decoder needs.
- **It does not climb in the middle of a play.** That needs a new start of the stream; it is
  [a todo](../todos/the-phones-picture-does-not-climb-back-mid-play.md).
- **After stalls** (nothing in hand; not after a jump, not while paused, not while casting) it steps down by the same rule and
  says "🐢 The link is slow, so the picture now plays at 480p".
- **A quality picked by hand wins**: nothing is lowered, and the log says that it was left alone and why.
- Each choice is one log line with the speed, the pictures offered and the reason.

## A direct way over the home Wi-Fi: not from this page today

The relay is slow because every byte goes up and down the home link, though phone and PC are often on one Wi-Fi. The page comes
over https, and the phone answers over plain http.

- **Firefox**, the browser in the report, blocks that as mixed content. There is no way round it without a certificate for the
  phone that the PC trusts.
- **Chrome and Edge** from version 142 may allow it for a private address once the person agrees to a
  [local network prompt](https://developer.chrome.com/blog/local-network-access). Not tried here.
- Serving the page itself over http, or a certificate shared by all phones, would weaken what ADR 81 and ADR 221 protect.

So it is not built. It is [a todo](../todos/the-pc-screen-page-straight-over-the-home-wi-fi.md). Opening the phone's own http
address on the home Wi-Fi works as before.

## How it was checked

- The rule, both judges and the host's side by JVM tests with a clock of their own (`docs/tests/_index.md`).
- The real `screen.html` in a headless Chromium with a film made by the test, over a link that is too slow, that stops for
  16 s and that fails for 15 s (`tools/cast-bench/screen/slow-link-check.py`). The same film over the same link also plays the
  way the page was before, and must freeze there. Freezes are counted from the video's clock, not from the page's word. Its
  144p pieces are all under 64 KB (the check makes sure), and it sees the speed the page tells rise from them alone once the
  link is better. It also reads which pieces a new sound makes the page fetch again.
- **Not proven**: the stand-in phone in that check sends the quality command by script; the real judge is tested apart from
  the browser. The 80 s themselves, because the check jumps back in the film so that the page fetches at once. Firefox itself,
  the real relay, the real home link, and what caused the six minutes.

## Alternatives not taken

- **Let Shaka choose the picture.** It would need no commands, but it would be a second rule beside ours, and the phone could
  not say why the picture changed.
- **Only the longer buffer.** It hides a link that pauses, not one that is slower than the picture.
- **Several pictures for a TV.** ADR 122 measured that the LG never changes and stalls instead.
- **A change on the server.** None is needed, and this works with the server as it is.
