---
title: A Totum TV away from home plays its own queue, straight from the Pi
kind: adr
status: accepted
updated: 2026-12-30
---

# 332. A Totum TV away from home plays its own queue, straight from the Pi

- Status: Accepted. Being built in steps; each section says whether its part is written. The gate and the Pi's part
  run since 30 Dec 2026; no phone can let a TV in yet.
- Date: 2026-12-29
- Extends: [ADR 90](0090-a-token-per-device-and-none-in-links.md) (tokens),
  [ADR 170](0170-a-browser-is-a-target-the-pi-plays-to-found-by-opening-its-address.md) (a screen that plays from the Pi),
  [ADR 297](0297-totum-tv-is-a-small-app-that-follows-the-phones-screen-link.md) (Totum TV)
- Source: Dewi, 29 Dec 2026: a TV that is not at home plays its own queue straight from the Pi, with the tablet switched off. The
  choices are Claude's.
- The plan is in [the todo](../todos/a-far-totum-tv-plays-from-the-pi.md).

## Context

A Totum TV plays only while the phone or tablet that sent something stays there: it fetches every byte from it. A TV that is not at home
should keep its queue on the Pi, as the devices at home do ([ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md)), and fetch
from the Pi by itself.

It calls out to the Pi, at the home server's address, and the Pi never calls it, so it works behind any router. That needs a key.
Today a key comes only from the Google sign-in, and every key opens the whole home server.

## Decision: a TV's key opens that TV's own door (written)

**A phone that is signed in lets a TV in.** `POST /auth/tv`, with the TV's id and name in the body and the phone's own token in the
header, gives the TV a token of its own (`server/totum-auth`). A TV's token and the old shared one cannot do that.

**What it opens** is judged by the gate before anything reaches the Pi's other services:

| Address | For |
|---|---|
| `/fetch/tv/<its own id>/screen/` and `hello`, `poll`, `state`, `do` or `bye` | its screen link |
| `/fetch/tv/<its own id>/c/<session>/<file>` or `…/<folder>/<file>` | what the Pi plays to it |

- Everything else is answered 403: the library, ✨ Ask, downloads, torrents, the list of devices, another TV, and minting, listing,
  revoking or signing out, its own token included.
- **The address is judged as it was sent.** Nothing is decoded or tidied first. A `%`, `//`, `..`, a leading dot, a question mark or any
  letter outside a small set is refused, so nginx and the gate cannot read one address in two ways.
- **What a TV says goes in the body of a POST**, never in the address. So it stays out of nginx's log, and its length does not
  depend on nginx's limit for an address.
- The id in the address is proved by the token, so the Pi can trust it without nginx passing anything more on.

**Where it is kept.** `tvs.json`, beside `devices.json` and in the same form: the SHA-256 only, compared in constant time. It is a file
of its own because an older `totum-auth` would take a TV in `devices.json` for a device and open everything to it. If the old version is
put back, the TVs' tokens stop working and the phones notice nothing.

**A damaged `tvs.json` never keeps a phone out.** Empty, cut short, not allowed to be read or not of the form expected, it counts as no TVs,
at the start and while the gate runs. The log says so once, the file is kept as `tvs.json.unreadable-<time>`, and a phone can let a TV
in again. `devices.json` is read as before.

**How many.** At most 8 TVs; one that is no longer let in makes room first, then the one unused for longest. TVs never push out a phone.
Letting the same TV in again ends its older token; two TVs of one name are two TVs. How long a token lives is the next section.

**Phones come and go, TVs stay.** A TV stays let in when the phone that let it in signs out, is replaced or is forgotten: it belongs to
the home server and not to that phone. Every signed-in phone is told of all TVs by `/auth/devices` (`"tv": true`, and the name of the
phone that let it in), and any of them can take one back with `/auth/revoke`. So can `server.py revoke <id>` on the Pi.

**Taking back ends what is running.** The gate is asked only when a call begins, and a long file is one call. So the gate also answers
`/standing?tv=<id>` with a mark that is new with every token and how long the TV may stay, or with 410 and `{"over": true}`. The Pi's part is to
ask it while something streams and to stop when the TV is over or the mark has changed. This address is for the Pi's own network; nginx must not lead to it.

**A stolen TV token** can play, stop or disturb that one TV's queue and hear what it plays. It cannot reach another TV, a person's list
or any other service.

## Decision: a TV is mine or a visit, and a visit ends by itself (written for the gate and the Pi)

Dewi asked on 29 Dec 2026 what stays behind on a TV that is not one's own. Nobody remembers to sign out there, so nobody has to.

| | 👋 Just visiting | 🏠 My TV |
|---|---|---|
| Ends | 24 hours after it began, whatever happens, and earlier after 6 hours without a call | 180 days after its last call |
| More time | "Stay longer" gives 24 hours from then (`/auth/tv/longer`), with the same token | each call |

- **The gate ends it, not the TV.** A TV that is off, or that ignores the rule, holds a dead key.
- **What does not say is a visit.** `/auth/tv` without `stay`, and an entry in `tvs.json` without it or with one that is not understood, is a
  visit that begins now. That is saved, so that it does not begin again at each start. It is never "mine".
- **Clocks.** The gate goes by its own and tells everyone the seconds that are left, because a TV's clock can be wrong. A visit that would
  begin more than 2 hours in the future means that the gate's clock went back: it opens nothing. A visit that was seen to end stays ended.
- **On the Pi nothing of a visit waits for the next one.** When a token is over, of either kind, what plays stops within a minute, the TV leaves the
  list and its saved queue is deleted. What was played stays in the person's own history at home, which no TV can ask for.
- **Signing out works without the TV.** `/auth/revoke` for one and `/auth/tvs/signout` for all kill the key at the gate. For 30 days
  `/auth/devices` still lists the TV, with `ended` and `endedBy`, so a phone can say that the key is dead and that the TV clears itself when it is next on.
- **One type for it**, `TvStay` in `:core:cast`: `Mine` or `Visit(until)`.
- **No page of its own.** TVs are rows on the page for all sign-ins, "📱 My devices" (ADR 341). `/auth/devices` gives each TV `"tv": true`,
  `stay`, and for a visit `until`.

**What a TV's key never opens**, tested address by address: any account or its token, mail, Drive, photos, reports, state dumps, history,
other TVs, the person's lists, settings, downloads and deletions. A TV is never given an account's token of any kind.

**What others can still see.** During the visit, whoever holds the TV's remote sees what is in that TV's queue, and can play, pause and skip it. Whoever runs
the TV's network sees that it talks to the home server, and how much, but not what: it is https.

The question on the phone, the TV that clears itself and "👋 Forget everything here" came with [ADR 353](0353-a-visited-tv-forgets-the-phone-by-itself.md), for the
pairing without the Pi. Still to come: letting a TV in from the phone; the rows in "My devices" with "Stay longer" and "Sign out"; one reminder when
the phone has left while a visit is open.

## Decision: the Pi plays to it as to any other device (written)

**One more target, not a second path.** `totum serve` answers `/tv/<id>/…` (`cli/serve/tv`). A TV that has called is a target of kind TV
with the TV's own id, and its queue is a deck like every other ([ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md)):
the same player, the same ladder of ways to send, the same cast server. It stays listed while it is off, over a restart too. Before a phone
has let a TV in, nothing of this shows anywhere.

**The Pi does not lean on the gate.** It takes the id from the path only; an id or a key in the body is dropped. It opens the five screen
calls, by POST, and the last four streams it gave to *that* TV, and answers 404 to all else. Both sides are tested with one table of
addresses, `server/totum-auth/tv-addresses.json`.

**Why the gate must judge the raw address.** nginx tidies a path before it hands it on: it decodes `%2e`, resolves `..` and joins `//`. The
gate is given the address as it was sent. So an address that is written in two ways would be one thing to the gate and another to the Pi.
The gate refuses every such address, and the two can never disagree. That check must not be loosened.

**The id alone opens nothing.** It is in the path, so nginx's log has it. The token is in the header only.

**No limit goes by the caller's address.** Both services see nginx as the caller, and an `X-Forwarded-For` is whatever the caller wrote. So
the limits are per TV: one poll and two streams at once, where the newest takes the place of the oldest, and at most 8 calls of one TV
and 4 TVs at a time. `totum serve` has that many threads more than before, so hanging TVs take none from a phone.

**A line that drops is no loss.** A far TV holds minutes of sound. So:

| Silent for | What the Pi does |
|---|---|
| 15 s | the place goes on as a guess; no sponsor skip, no "stalled", no pause followed |
| 45 s | the TV shows as asleep, and a new play says to open Totum TV there |
| 5 min | the queue stops, at the place where the TV was last heard |

What the TV says when it is back counts, also an end that came meanwhile.

**Sound only, and it says so.** A film plays its sound, with "📶 Only the sound for now: films straight from home come later".

**It is told a path** (`/c/<session>/…`), never an address of the home network or of a feed. What the Pi cannot give it that way is not sent: the
queue says that the TV cannot fetch it, and goes on with the next item, since no phone may be there to do that.

**A guess is shown and never kept.** While a TV is silent, the place on the phone runs on, up to the end of the item. What goes to the
YouTube account, to the phones and to the disk is the place where the TV was last heard, to within 15 seconds. An item that is sent again meanwhile, for another sound, starts from
that place too.

**A queue belongs to one stay.** `far-tvs.json` holds, for each TV, the mark of its present token and what its queue is kept under: the TV's id and
the mark of the stay that began it. A new stay has another name, so no timer, late answer or restart of the Pi can bring the
queue of one visit into the next. Only a TV that is mine and is let in again as mine goes on with the queue it has. The Pi asks the gate
at each hello of a TV as well, so a visit that begins seconds after another one finds nothing. A TV is no place to play until the gate has said that it is let in.

**Only the gate's own word deletes a queue.** That is 410 with `{"over": true}`, or the mark of another stay. No answer, 404, an error or the page of
a proxy mean "not known": running calls end within a minute, and the TV and its queue stay. Before that, the 404 of an older gate counted as "taken
back", so putting the old gate back would have deleted the queue of every far TV. When the Pi stops between the end of a stay and the end of its
queue, the next look finds the queue that nobody owns and asks the gate about it.

**A TV's streams go by its id**, not by its name, which the TV says itself and which can be the name of a device at home.

**A live stream plays with its picture**, because it goes as it comes. Its pieces are the only addresses two folders deep
(`/c/<session>/live/<track>/<number>`), and the gate and the Pi open just those.

**Taken back within a minute.** Every 15 s the Pi asks `/standing` for each TV it knows. When the token was taken back or replaced, its
running calls are ended, a stream that nobody reads too; taken back or over, the TV also leaves the list and its saved queue goes. When the gate does not
say for 45 s, running calls are ended and the TV stays known.

## Decision: what a phone and a TV seal for each other (written, not used yet)

`TvSeal` in `:core:cast` seals a text with AES-GCM and a key made from the pairing's secret. It is bound to a purpose, to a direction and to
a number that counts once and for 30 seconds, so a sealed text cannot be changed, repeated, sent back or used for something else. The
TV's token will travel in it. It is general, so that later messages between the two do not each bring their own.

## Old and new together

- A phone that asks an older `totum-auth` for a TV's token is answered 404, and the TV plays through the phone as before.
- **The gate can go back.** `devices.json` has the same five fields as before and TVs are in a file of their own, so the gate from before this
  runs on the folder that this one wrote: phones stay signed in, and no TV gets in. The new one starts on a folder without `tvs.json`.
- **An older gate with this `totum serve`**: it answers `/standing` with 404, which counts as "not known". No far TV plays, and no queue is deleted.
  **This gate with an older `totum serve`**: nobody asks `/standing`, and `/tv/…` is 404 there.
- An older app that lists devices sees a TV as one more device, also for 30 days after it was signed out.

## Consequences

- The gate knows the addresses a TV needs. A new kind of address for a TV needs `totum-auth` to be deployed again, by hand.
- [ADR 90](0090-a-token-per-device-and-none-in-links.md)'s "only the Google sign-in mints" has one exception, for a token that opens far less.

## Known limits

- A `tvs.json` that is damaged signs every TV out, so their queues on the Pi go too. The person's own history stays.
- Photos do not go to a far TV: the gate does not open `/p/`, where they would come from.
- **Any signed-in device may let a TV in, make it "mine", give a visit more time and sign a TV out**, also a tablet with the kid lock on:
  the Pi cannot tell which signed-in device is the main one. [ADR 341](0341-my-devices-who-is-signed-in-and-a-way-to-end-it.md) has the
  same limit for phones, and proposes a main device. The app is to hide these while the kid lock is on (not built yet).

## Not proven

- That it works through the real nginx. Its running settings were read on 29 Dec 2026: the gate gets `$request_uri`; `/fetch/` passes POST
  and `Range`, does not buffer and waits 120 s for an answer (the TV's poll is held for 20 s); `/check` and `/standing` cannot be reached from
  outside. On 30 Dec 2026 a made-up TV's key was tried on the Pi: its own door opened and nothing else. No TV has played that way yet.
- A line that is slow rather than gone: only the drops were tested.
