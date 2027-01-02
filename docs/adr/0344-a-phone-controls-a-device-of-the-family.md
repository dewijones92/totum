---
title: "A phone controls a device of the family"
kind: adr
status: accepted
updated: 2026-12-29
---

# 344. A phone controls a device of the family

- Status: Accepted (29 December 2026). The first part is written: agree, see, order, end.
  What is under Later is not
- Date: 2026-12-29
- Builds on: [ADR 90](0090-a-token-per-device-and-none-in-links.md) (a token per device), ADR 169 (Play on…), ADR 260 (one queue page),
  ADR 297 (pairing with a PIN), [ADR 341](0341-my-devices-who-is-signed-in-and-a-way-to-end-it.md) (My devices)

## Context

A phone should be able to pick a device that somebody else in the house holds, such as a tablet, see its queue, send something to it and
change what it plays. That should work from any network, and also while the tablet plays on a TV or a speaker.

The phone can already do all of that to a speaker on the Pi: Play on…, the queue page, the player, the queue's edits. What is missing is
a way to reach a tablet, and a reason for the tablet to obey. Every device of ours has a valid token for the home server, and the server
does not tell its services which device is calling. So a token cannot be that reason.

## Decision

- **A controlled device is one more device in Play on…**, of the kind `OWN_DEVICE`. `FamilyTargets` puts it among the Pi's devices, so
  the picker, the queue page and the player are the ones that exist. There is no second remote.
- **The tablet's own queue is the only copy.** An order becomes a call on the tablet's queue and player (`ControlledDevice`). When it
  plays on a TV, the tablet passes the order on as if it had been tapped there.
- **Off until somebody says yes on the tablet.** Its page shows a PIN of six digits, and the phone types it. This is the pairing of a Totum
  TV (`TvPairing`), carried by the home server: two minutes, three wrong tries. It leaves both with a secret that never travels. The PIN is
  proven by SRP, so a server in between learns nothing from it, and cannot try PINs by itself afterwards.
- **One controller.** A new yes takes the place of the old one, so nobody else can ask once a phone has agreed, until it is let in again on
  the tablet. Either side can end it: that counts at once on the side that ends it, and the other is told when it can be.
- **A phone whose place was taken is told so.** It cannot open what the tablet tells any more, or its order is refused. It then shows "🔒 It does
  not take orders from this phone any more" in the place of the queue. It does not end the agreement by itself, for any signed-in device can
  tell nonsense in the tablet's name.
- **Every order is sealed with that secret** (AES-GCM, `FamilySeal`), together with a number that the tablet gave out. A number is good once
  and for half a minute by how long the tablet has been on, asleep or not. So a changed, repeated, late
  or misdirected order does nothing. The answer is sealed too.
  A stranger who is refused is given no number, so asking often does not push the phone's own number out.
- **What the tablet plays is sealed for its controller.** The home server sees who, when and how much, and no title.
- **The home server only passes letters on** (`FamilyRelay`, `/family/…` in `totum serve`), in memory. An order that is not fetched within
  ten seconds is thrown away, and the phone says that it was not delivered. When one was fetched and
  no answer came, the phone says that it does not know. It is never kept for later.
- **No request is over 900 KB.** The most that the web server on the way lets through is not known, and 1 MB is usual. A queue of 7,000 items
  is about 1 MB when it is sealed, so it goes in pieces. A letter counts when all its pieces are there, and not before. After an
  order only the changed rows come back. If the way still refuses the list, the tablet tries it once, and the phone shows what plays with
  "📦 Its list is too long to be shown here".
- **The home server's memory has one limit for all devices**: 16 MB of rows and 8 MB of letters on their way. What stands around a letter, such as
  an id, is 64 plain characters at most, and a request has 64 parts at most. The rows told longest ago go
  first, and their tablet is asked for them again.
- **Newer is counted, not timed.** Each picture says in which run of the app it was made and its number in that run. A clock that is put back
  changes nothing.
- **Little traffic while nobody looks.** The tablet has one waiting request open, renewed every 45 seconds, and a look ends the
  waiting at once. An hour is about 80 requests and under 20 KB of ours, plus one short one for each new item (`FamilyTabletTest` counts them).
  What that costs the battery of a real tablet is not measured yet. Once the phone looks, it tells each change within a second or
  so; half a minute after the last look, only when the item or the list changes.
- **Adding never starts a sound.** Only play, jump and "play now" do.
- **An open game goes first.** An item that would start on the tablet itself is put next, and does not start when the game closes. Play, next
  and previous have no item to put next, so they do nothing and the phone says why.
  Pause works, and so does everything while the sound comes from another room.
- **Orders never unlock, lock, open or leave a page.** There is no such order.
- **Files stay where they are.** A path is taken out before a queue travels. What only the tablet has is marked, and what only the phone has
  is refused when nothing else can play it. A row of the tablet's own file that comes back in an order means that file. A photo is never sent:
  no queue of ours shows one, and it would stop what plays there.
- **A karaoke song goes there with its name, sealed, and never with the page's address.** The home server gets only an id for its own devices
  ([ADR 330](0330-the-pi-plays-karaoke-songs-and-keeps-neither-their-names-nor-the-page.md)). A tablet looks the song up on its own page, or says that it has
  none.
- **One name everywhere.** Play on…, the queue, the line on the controlled device and what it says all use the label that this device keeps in
  My devices, else the name the other one sent. No copy of the label is kept, so one from a backup counts at once.
- **Gone means gone, not silent.** An agreement ends when a person signs the other device out, or when two looks an hour apart both miss its
  own id and its last sign-in, in lists that were really read and hold this device itself. A new sign-in, as a new name makes, ends nothing.

- **It is chosen for a while only.** For a TV, Play on… keeps the last choice (ADR 169). Here somebody else holds the device, and a forgotten
  choice would start a sound in their hands. So ten minutes after the last order or the last look at its queue or player, and at a
  restart, plays go to this phone again. What was not delivered is never played on this phone in its place.
- **Nobody is asked whether to wake it.** ADR 359 asks before a sleeping device of the home server comes on. Nothing this phone sends
  can wake a tablet, so `wouldWake` is nothing for `OWN_DEVICE`, whatever the tablet says of itself. An order to a sleeping one is refused.
- **It listens while Totum is in front or plays, and for ten minutes after that.** Listening all day would need a service of its own and its
  notification. The phone shows "😴 Asleep, open Totum there" with when it was last seen.
- **The kid lock covers the agreement.** The page with the PIN and the way to end it are behind the lock, and both refuse while it is on.
  Whoever holds the device sees all the time, by name, which phone can change what plays there.
- **A change is said on the device when it happens**, also over a full-screen film and under the kid lock: something that stops by itself looks
  broken. A kids' game is not disturbed. After it, only the last change of what plays is said, and the rest is to be seen in the queue.
- **Versions.** An order that the other Totum does not know is refused as a whole, and the phone says that an update is needed there. A device or
  a home server from before this does not answer, and nothing else changes for it. An older phone knows nothing of it.

## What this does not protect against

- A device that is signed in to the home server can get in the way. It can take a tablet's place among the listeners, fill the room for letters
  or all the places to wait, and so stop orders from arriving. An order that it kept back for less than half a minute can still be
  delivered by it. It can show the phone an older picture of the tablet, or make it say that the tablet takes no orders from it. It cannot read an order or make one.
- The reason: the home server does not check that the id in a letter is that of the device that sent it
  ([to do](../todos/the-home-server-knows-which-device-sends-a-letter.md)). There is no limit on how often a device calls either.
- Eight requests can wait at once. While eight or more devices listen or wait, every order is answered with "busy", not only the ninth. That is
  enough for one household.
- Such a device can also see that another one is there, when it was last heard, and how much it sends. By looking all the time it keeps the
  tablet telling its changes, which costs battery.
- A home server that still accepts the old shared token opens this to it. `retire-legacy` ends that.
- A phone that was signed out and signs in again still has the agreement, for a new sign-in ends nothing. For a lost phone, end it on the
  tablet: that counts at once, and needs no server.
- Whoever holds the unlocked phone holds its powers.
- The secret is as safe as the app's own storage on the two devices.

## Rejected

- **The token as the reason to obey**: every signed-in device has one. A Totum TV has its own, which opens nothing of this
  ([ADR 332](0332-a-totum-tv-away-from-home-plays-its-own-queue-from-the-pi.md)).
- **A change in the sign-in service or in nginx** so that services know who calls. It would be good to have, and it is not needed for this.
- **The queue in the clear on the home server.** Sealing costs about a third more bytes after compression, and the list is sent only when
  it changed.
- **An order that waits until the tablet wakes.** Something that starts to play an hour later, at night, is worse than nothing.
- **Push messages.** They need Google's service. A tablet whose app is closed is asleep for the phone, and the phone says so.

## Later

Volume with a limit, undo, repeat and the sleep timer from afar; more than one controller.
