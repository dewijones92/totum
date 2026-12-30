---
title: A Totum TV away from home plays its own queue, straight from the Pi
kind: adr
status: accepted
updated: 2026-12-30
---

# 332. A Totum TV away from home plays its own queue, straight from the Pi

- Status: Accepted. Being built in steps; each section says whether its part is written. The gate and the Pi's part
  run since 30 Dec 2026; letting a TV in from the phone is written, and no real TV has been tried.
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
pairing without the Pi. Still to come: "Stay longer" in "My devices", and one reminder when the phone has left while a visit is open.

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

## Decision: what a phone and a TV seal for each other (written)

`TvSeal` in `:core:cast` seals a text with AES-GCM and a key made from the pairing's secret. It is bound to a purpose, to a direction and to
a number that counts once and for 30 seconds, so a sealed text cannot be changed, repeated, sent back or used for something else. The
TV's token travels in it. It is general, so that later messages between the two do not each bring their own.

## Decision: a phone lets the TV in, in this order (written)

1. **The person is asked, once, right after the PIN**: "🏡 Let … play from home?", with "Not now". For a visit it says in the same dialog when the link ends.
   Afterwards the same question is a button in the TV's row. Nothing is asked and nothing is offered while the kid lock is on, or when the phone is not signed in. A TV
   that was paired before anybody was asked whose it is has to hear that first, with the next thing it is sent.
2. **The TV proves who it is before a token is made** (`TvCalls.askForHome`). Something that only claims to be the TV, a TV that is off and a TV that is too old get no token,
   and none is left lying at home.
3. **The home server makes the token**, for that TV's id only, as "mine" or as a visit, as the person said when it was paired.
4. **It goes to the TV sealed** (`giveHome`): address and token together, with the number that the TV has just given. The TV accepts an address only when it is plain `https`.
5. **When it could not be handed over, the token is ended again.** The phone notes that it owes a sign-out before it asks for the token, and takes the note back when the TV
   holds it or the home server clearly refused. So it is ended also when the app is closed in between, or when the answer got lost on the way. When the home server cannot be reached for that, the phone notes that it owes a sign-out, says so to
   the person, and tells it as soon as the home server answers. When it answers all along, that is at once. What it refuses is told again after half a minute, then after
   pauses that double, up to an hour. The same goes for a TV that is forgotten on the phone: forgetting it signs it out.

**Where the key is.** On the TV in Totum TV's own settings, which are in no backup. On the phone nowhere: it keeps only that this TV was let in. No log line, message or report has the
token or the address; what goes wrong on a call home is logged by its kind alone, since the reason in words names the address.

**It goes with the phone that brought it.** When the TV forgets that phone, by hand or because its visit is over, the key goes as well. When the gate answers 401, the
TV deletes the key and says so. Any other answer can pass, so the TV keeps the key and goes on trying, up to a minute apart.

## Decision: a TV has a line home beside the phone's, and one player (written)

**Both lines are open at once, and what was started last plays** (`TvFloor`). What it took the place of rests at its place and starts there when it is told to play again. So a phone in the
room can take the TV over, and the queue at home is neither lost nor moved on. It does not start again by itself.

**Home stays in charge.** The remote asks the home server, as it asks a phone, so there is still one queue. **Only a pause does not wait for home:** the TV pauses at once, also while home
is silent, and the queue at home follows what the TV reports, as it does for any device that is paused by its own remote. What was paused that way, the remote also plays on by itself.
Home would otherwise be asked to turn round something it may not know of yet. Leaving on the TV pauses the queue at home at its place.
The TV is back a moment later, ready for the next play, so the goodbye itself counts and not that the TV stays away.

**A TV that starts anew without a goodbye**, after a crash or a pulled plug, has nothing to play any more. It calls with a new number, so the queue at home waits at the last place it heard.
A line that only drops comes back with the same number, and stops nothing.

**A phone that only came stays** while home goes on to its next song. It hears goodbye when home takes the player from it. And when another app asks to play over a paused song from home,
the question is on the screen and the remote answers it; after a no the song is there again.

**A silence at home stops nothing.** The TV plays what it has, says "The home server doesn't answer", and goes on trying. It says hello again when it is back.

## Decision: on the phone it is one row (written)

**One TV, one row**, though the phone may find it on the Wi-Fi and the home server lists it as well (`eachDeviceOnce`). Both ways to play stand in it as buttons: "📱 From this phone"
and "🏡 From home". A tap on the row takes the way used last on this TV, and the row says which one that is. The first time there is no last way, so the buttons
are the choice. Away from the TV only "From home" is there, and it says why.

**Only the sound is said before it plays** (the choices are Claude's). For a film the phone asks first: "🔈 Only the sound for now", with "📱 Send it from this phone" beside it when the TV is near. That
sends all that was chosen, not the film alone. It does not ask for a song, or where Listen was chosen for that TV.

- **It asks only about what is to play at once, and only while Totum is on the screen.** A film anywhere in the list counts, not only the first item.
- **Everything else is sent at once, and a message says that only the sound plays:** what waits in the queue, and what is played from a notification, a tile or a shortcut, where nobody would see a question.
- **A newer play takes the place of a question that has no answer yet.** Of two plays, only the newer one is sent.
- **When what plays on the phone is sent, it goes from where the phone is after the answer,** since the phone played on while it asked.

The home server tells the phone which TV this goes for (`fromAnywhere` and `soundOnly` on a target), so the phone never guesses.

**A Wi-Fi that keeps devices apart is named only when that is what was seen:** the phone hears the TV announce itself, and no connection comes about.

## Decision: Totum TV brings two root certificates of its own (written)

Android before 7.1.1 does not know the issuer that many home servers have their certificate from, and Totum TV runs from Android 7. So it brings that issuer's two roots
(`tv/src/main/res/raw`), **beside** the system's own and never in place of them. Checking is never switched off.

| Root | SHA-256 | Ends |
|---|---|---|
| ISRG Root X1 | `96:BC:EC:06:26:49:76:F3:74:60:77:9A:CF:28:C5:A7:CF:E8:A3:C0:AA:E1:1A:8F:FC:EE:05:C0:BD:DF:08:C6` | 4 Jun 2035 |
| ISRG Root X2 | `69:72:9B:8E:15:A8:6E:FC:17:7A:57:AF:B7:17:1D:FC:64:AD:D2:8C:2F:CA:8C:F1:50:7E:34:45:3C:CB:14:70` | 17 Sep 2040 |

They were fetched from the issuer's own site on 30 Dec 2026 and compared with those in Debian's list of roots: the same. They are public, and named `.crt` because the check
for secrets refuses every `.pem`.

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
  same limit for phones, and proposes a main device. The app does not offer letting a TV in while the kid lock is on.
- **Letting a TV in needs phone and TV on one network that lets them talk.** Many guest networks do not. A code typed on the TV would do without
  ([todo](../todos/let-a-tv-in-by-a-code-typed-on-it.md)).
- **One line home for each TV.** When a second phone lets it in, the first phone's key is replaced.
- A sign-out that a phone still owes ends the TV's token whoever made it, so it can also end one that another phone has made since.
- **Another device on the network can make the phone sign a TV out.** "This phone is not paired with me" needs no proof, because a TV that has lost the pairing has nothing to
  prove it with. A device that takes the TV's address and says its id can say that, and the phone then forgets the TV and ends its key at home, though the TV still used it. It gets no key by
  that. The TV says that it is no longer let in, and is paired and let in again. A TV that really was reset, or forgot the phone, has lost its key too, so there the sign-out is right.
- When the home server starts anew, what the TV plays goes on to the end of that item.
- Android's own log on the TV can name the home server when a stream breaks. Totum TV's log does not, and nothing sends either anywhere.

## Not proven

- That it works through the real nginx. Its running settings were read on 29 Dec 2026: the gate gets `$request_uri`; `/fetch/` passes POST
  and `Range`, does not buffer and waits 120 s for an answer (the TV's poll is held for 20 s); `/check` and `/standing` cannot be reached from
  outside. On 30 Dec 2026 a made-up TV's key was tried on the Pi: its own door opened and nothing else. No TV has played that way yet.
- A line that is slow rather than gone: only the drops were tested.
- That the two certificates open the home server from Android 7. No test ran on so old a system.
