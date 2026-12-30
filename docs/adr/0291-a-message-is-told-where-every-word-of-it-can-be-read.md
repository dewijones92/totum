---
title: A message is told where every word of it can be read
in_short: What decides how a message is shown (a page's bar or a toast), how long it stays and which one comes first
kind: adr
status: accepted
updated: 2026-12-26
---

# 291. A message is told where every word of it can be read

- Status: Accepted (the design and the words are Claude's)
- Date: 2026-12-26
- Amends: [ADR 128](0128-undo-already-queued-and-not-for-me-share-the-queue-entry-seam.md) (its one snackbar is now this
  bar, on every page) and [ADR 101](0101-torrent-results-carry-trust-badges.md) (a warning no longer has to come first
  to be seen)

## Context

About 40 files made a toast. Android 12 and later cut a toast of text after two lines. On a phone 320 dp wide with letters
twice as large, that is 36 characters (measured on CI's emulator). So the reason why a play failed, which comes after the
title, was often not on the screen at all. The bar with Undo was a second way to say things, with rules of its own, and it
lay behind the keyboard: the Undo on the search page could not be tapped while typing.

## Decision

- **One seam: `Teller`** (`tell/`). What happened is told as a `Message`: `Plain` or `Failure`, chosen where it is told and
  never guessed from the words. `rememberTelling()` on a page, `context.teller` elsewhere. `MessageBoard` has the rules and
  `WaitingLine` who is next; both are without a clock, so they are tested as plain functions.
- **A page shows it on its bar**, whole, above the keyboard and above the controls of a full-screen player. It scrolls from
  half the height of the window. A swipe puts it away, and a tap beside it reaches the page.
- **The window with the focus shows it.** A menu that closes gives the focus back in 50 to 270 ms. When there is none
  after 600 ms, or no page at all, it is a toast. A failure over 36 characters, and anything with a button, is then also
  kept for the bar: 2 minutes for a failure, because it may have worked since, and 10 for an offer such as Undo.
- **Time to read:** 1.5 s and 60 ms a character, from 4 to 10 s, and longer when Android's accessibility setting asks.
- **Who gives way.** What went well gives way after 2 s once something waits. A failure and an offer keep their time. What
  answers a tap of this moment comes before all that waits. Of what went well only the newest waits, and so it is with
  failures about the same thing: of two items one TV would not play, the newer is told.
- **Many failures.** Three wait as themselves. From the fourth on it is the newest, and one line for the others:
  "⚠️ 7 more could not be played", or "⚠️ 7 more did not work" when they are of several kinds. That line has no button.
- **Covered while it is shown** (a sheet opens over it): a failure comes back with its whole time, an offer does so once.
  Covered within half a second it was not told at all, so it waits again.
- **An offer that can no longer be done is taken back** (`Withdraws`). It names what it needs (`Message.about`), and whoever
  deletes that calls `withdraw` with the same name, after the delete has happened: a group, a playlist, a group of work
  apps, and a downloaded file once its 12 seconds are over. The log says why. An Undo about another one stays. An Undo of the
  queue stays too: it says itself when the queue has changed since.
- **The words.** What may be a toast has at most 36 characters of ours, and a name or a reason comes last. On the bar our
  own words take at most four lines at the largest letters. The 36 hold for a tablet's words too: "tablet" is a letter longer
  than "phone" (ADR 292).
- **A toast is made in `tell/Teller.kt` only.** `preflight.py` checks it. The kid lock is the one exception: its stage lies
  over the bar.

## What was not chosen

- Only shorter words: a title or a reason of a website is as long as it is.
- To drop a failure when the same thing has worked since: the queue calls an item the one that plays before its stream is
  found, so this would sometimes drop a true one.
- A longer wait for the focus: a sheet that stays open never gives it back.

## Consequences

- A message can wait: for a failure being read, at most 10 s.
- When the app is left while a message is on the bar, it is a toast if it was there for under half a second. After that a
  failure or an offer comes back with the app, within its 2 or 10 minutes, and what went well does not.
- What is told is not taken back, save an offer that can no longer be done (below). Whoever can learn that it is no longer true keeps it until a page is open, as `CastStarts`
  does with a TV that did not connect ([ADR 294](0294-a-tv-that-does-not-connect-says-so-and-gets-nothing.md)). Left as it is: under a sheet that stays open, the
  message can still come after the TV has connected.
- A screen reader reads the bar out by itself, as it did a toast (`paneTitle`). What TalkBack says aloud was not heard.
