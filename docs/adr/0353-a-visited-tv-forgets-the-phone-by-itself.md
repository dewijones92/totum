---
title: A visited TV forgets the phone by itself
kind: adr
status: accepted
updated: 2026-12-29
---

# 353. A visited TV forgets the phone by itself

- Status: Accepted. Not tried on a real TV.
- Date: 2026-12-29
- Extends: [ADR 297](0297-totum-tv-is-a-small-app-that-follows-the-phones-screen-link.md) (Totum TV and its pairing)
- Source: Dewi asked on 29 Dec 2026 what stays behind on a TV that is not one's own. The choices are Claude's.

## Context

A phone and a Totum TV that were paired once knew each other for ever. On a TV that is not one's own nobody remembers to undo that.

## Decision

**Whose TV it is, is asked when it is paired, and a visit ends by itself.**

| | 👋 Just visiting | 🏠 My TV |
|---|---|---|
| Ends | 24 hours after it began, whatever happens, and earlier after 6 hours without use | when somebody forgets it |

- **The answer is the button.** Under the PIN stand the two answers instead of "Pair". They look the same and neither is chosen beforehand;
  Enter on the keyboard only closes it.
- **A TV that was paired before is asked about once**, when it is next chosen, and what was chosen waits for the answer. "Not now" plays as before,
  changes nothing, and it is asked again the next time. **Nothing is ever forgotten because nobody answered.**
- **The TV ends the visit, and so does the phone**, each by its own clock (`TvVisit`, `PairedTvs`). The TV looks once a minute, when it starts, and at every
  call, so it does not matter that it was off. Playing counts as use, and so does each call. A call never makes a visit longer than its 24 hours.
- **When it is over**, what the phone plays there stops and its name and key are gone from the TV. The TV does not say "the connection to … was lost" either,
  because that names the phone. The phone keeps the item, paused at its place
  ([ADR 336](0336-a-device-that-goes-away-by-itself-leaves-the-item-paused-on-the-phone.md)), and forgets the TV.
- **"👋 Forget everything here"** in the TV's settings, after a second press: every phone, and every device that other apps may send from. Each phone is
  also there by itself, with when its visit ends. This replaces the one button that forgot all phones.

**How it is said.** `stay=mine` or `stay=visit` in the last step of pairing, and in each signed "come here". The last step of pairing is not
signed, so somebody on the way could change the word there; the next signed call puts it right. A TV that was paired before hears it with the
first call after the answer. A word that is not known is a visit.

**Old and new together.** The version of the messages stays 1.

- A phone that does not say it (an older one) changes nothing: that TV and that phone know each other as before.
- A TV that does not know the word passes over it. The phone still forgets it after 24 hours, and the key left there opens nothing without that phone. The
  phone's name stays in its list until somebody forgets it there.

**The TV's clock.** Only a visit goes by it. While the clock is more than 2 hours before the visit began, the visit opens nothing and is not forgotten: a TV that
was just switched on may not know the time yet. A clock that jumps forward ends a visit early, never late.

## To be joined with other work

- **The far TV (ADR 332)** has the same rule at the Pi's gate, and a `TvStay` with the same two kinds. When it comes in, one `TvStay` stays: the file here is a part
  of the one there.
- **"📱 My devices" (ADR 341)** gets the TVs as rows, with "Stay longer" and "Sign out". Until then a phone cannot end a visit or change its answer: that is done on
  the TV, with "Forget". No second page is made here.

## Consequences

- A visit of several days asks for a PIN each day.
- A film that plays when the 24 hours are over is stopped. That is the price of "whatever happens".
- After 6 quiet hours the phone does not know yet that the TV forgot it. The next tap says so, and the one after it asks for the PIN.
- What else a visited TV keeps: only Totum TV's own settings, with no log file, no picture on its disk and no backup. Android's system log has the
  phone's name from when it paired and called, until newer lines push it out. From then on, and when it is forgotten, the log says only the first
  letters of the phone's id.
- Android's own list of recent apps can show the last picture of Totum TV until it is used again. Nothing here clears it.
