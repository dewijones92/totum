---
title: "My devices: who is signed in, and a way to end it"
kind: adr
status: accepted
updated: 2026-12-29
---

# 341. My devices: who is signed in, and a way to end it

- Status: Accepted for the page (the choices are Claude's). The last section is a proposal and waits for Dewi's yes
- Date: 2026-12-29
- Builds on: [ADR 90](0090-a-token-per-device-and-none-in-links.md) (a token per device), ADR 88 (a page over a list), ADR 292 (tablet texts)

## Context

Dewi asked for a page on the main phone that says "you are also signed in on these devices", with a way to end each sign-in. A
device that somebody else in the house holds can have the same sign-in as the phone. The home server has answered both questions since ADR 90 (`GET /auth/devices`,
`POST /auth/revoke?id=`), and the app asked neither.

There are two sign-ins, and they are not alike:

| | Home server | YouTube |
|---|---|---|
| Whose | ours, one token per device | Google's, one token per device |
| Can this page see the others? | yes | no |
| Can it end one of them? | yes, each alone | no; Google's page ends all of them at once |

**What Google says.** Totum signs in to YouTube with the public client of YouTube on TV (`YouTubeTvClient`). YouTube's help says that
removing "YouTube on TV" at `myaccount.google.com/permissions` signs you out of any device that uses the YouTube on TV app with that
account ([Sign out or remove an account from YouTube on your TV](https://support.google.com/youtube/answer/7612539)). Google's page for
Workspace says that access is revoked per user and per app, not per device ([answer 2538798](https://support.google.com/a/answer/2538798)).
So it ends every Totum with that account and every real TV with the YouTube app. **That it does so for Totum is an inference**: no page
of Google's names clients like ours, and it was not tried, because it would sign out the owner's devices.

**A fault found on the way.** The server keeps one sign-in per name, so that signing in again replaces the old one. The app sent the
maker and model as the name. Two tablets of one model therefore had one name, and each sign-in ended the other's.

## Decision

- **One page, 📱 My devices**, from the account page and from Settings under Home server. The sign-in service on the Pi stays as it is.
- **This device first and marked**, then the others in the server's order, the last used first. "Sign out" beside each, and "Sign out
  all the others" when there is more than one. It signs out those that were on the page when it was asked, so one that signs in
  meanwhile is not taken along unseen.
- **One confirm, in plain words.** What ends: the way to the home server. What stays: saved items, lists and the YouTube sign-in. And it
  can sign in again wherever the Google account is still open in its browser.
- **A device leaves the list after the server's yes, never before.** One that the server had forgotten already counts as gone. One that
  stayed keeps its row with the reason. If the server cannot be reached, the rest are not asked one by one. The list is then kept too,
  with a line above it that the server didn't answer, and so are an open device page and what was being written there.
- **YouTube has its own part of the page**, always there, which says what this page cannot do and opens Google's page.
- **Never an empty page:** no home server, not signed in, a sign-in the server does not know any more, no answer, a server too old for
  the question, and anything else have a line each.
- **An entry with unknown fields stays on the list.** Only an id is needed. TVs (`"tv": true`) will come to the same answer, and their
  rows to this page.
- **A device signs in as its name and four letters of its id**, for example "Acme Tab 5 (a3f9)", the way the Pi's queues already name a
  phone. The name is the one typed in Totum, else the one given in Android's settings, else the model. It is not in a backup, because
  the next device to restore it would take the name.
- **Signing in again ends this device's old sign-in** with the old token, after the new one is saved, and nothing waits for it: its server
  may be gone. Under a new name the server would not replace it, and it
  would stay on the list for 30 days as a device that nobody has.
- **A sign-in belongs to the server that gave it.** Another address in the settings drops the token at once. Until then every call sent the
  old token to the new address. Going back to the old address needs a sign-in there. The sign-in at the old server is ended there with its own
  token. That token hangs on that one request (`signOutRequest`), from the moment of the change. The gate for tokens
  (`HomeServerAuthInterceptor`) sends it over https to the very host and port that gave it. Led on to any other address, the new home
  server included, the request goes without any token. Without an answer it is given up after 30 seconds, and the log says "not reached"
  and names no address. Parts of the app that keep the address they started with are given no token for another one until Totum starts again.
- **Signing this device out waits three seconds at most** for the home server to forget what it knew of it, three more for it to end the
  sign-in, and then goes on without. The questions run on by themselves.
- **Cancel in the progress strip cuts off a question and not a command.** `HomePiCall` ends a `GET` at once. Anything else may have been done
  at the server already, so its answer is waited for, but the page does not wait with it.
- **No device name in the log or in the progress strip.** People name a device after themselves, and a log can leave the phone.

## What is known about a device

Dewi asked the same day for more about each device, "such as location and IP address", and for "some sort of label or note", and is not
afraid of much on the screen. So a row has the main facts, and each device has a page of its own with everything.

- **A label, an emoji and a note** for each device. They outrank the name it sent, which stays below them. **They are kept on the phone they
  were typed on and in its backup, and are sent nowhere**, because every signed-in device, whoever holds it, can read what `totum
  serve` keeps, and a note about a device is private.
- **A label finds its device again.** It is kept by the server's id, and a new sign-in has a new id. So it moves to the sign-in whose name
  has the same four letters, once the old sign-in is gone. A device without letters (a TV) keeps its label for as long as its sign-in.
  A sign-out leaves the label, for when the device comes back. 60 are kept at most.
- **What a device tells of itself:** model, Android, Totum and whether that is out of date, phone, tablet or TV, battery and charging, free
  space, Wi-Fi or mobile data, how many items wait in its queue, which TV or speaker it plays on, its address on the Wi-Fi, its time zone, and
  the country of the mobile network. None of it needs a permission. All of it is told at once, so one line says how old it is.
- **When it tells:** after it has asked for its inbox, which it does anyway, and every 15 minutes at most; after a sign-in; and when this
  page is opened. Nothing asks a device, and nothing new runs by itself.
- **🟢 now, 🟡 today, ⚪ long ago**, by the later of the sign-in service's "last used" and the device's own last word. Sorted by that.
- **🆕** for a sign-in that was not there at the last look on this device. At the first look nothing is new.
- **Where it is kept:** `totum serve`, in `devices/known.json`, readable by its owner alone. The sign-in service alone says who is signed in.
  The rest are facts about them, by its id: the phone that asks sends the ids that are signed in, and what is about anybody else goes after
  a day. A sign-out from this page or on the device itself takes the facts with it at once.
- **How a device knows its own id:** the service gives it to nginx (`X-Totum-Device`), and nothing in this repository shows whether nginx
  hands it on to `totum serve`. So the device looks itself up in `/auth/devices`, where its entry has `"current": true`. It also sends
  a random id of its own, so that its new sign-in takes the place of the old one there.
- **Only the last word is kept.** There is no history of places.
- **Private words stay out of every log, report and state dump.** No line has them, an answer that cannot be read is not quoted, and the
  one redactor knows the labels and notes, and the names that were read since the app started. The name of the TV or speaker can hold a
  person's name: it is shown on the page and never logged by it. The phone's backup is also what ✨ Ask and a state dump are made from, so
  the labels are taken out there.
- **A label must not make a report useless.** The redactor takes a name of fewer than six letters out only where it is told as a name: alone
  in quotes, or as a `title=`. A longer one goes wherever it stands. So a name that has only everyday words of a report in it ("TV",
  "My old tablet", "broken"), or is no more than this device's model, is not given to the redactor: it tells nothing about anybody. The words are
  a short list in `PrivateDeviceWords`, not all the words of Totum's texts, because some of those are first names too.
- **`known.json` holds addresses at home and countries.** It is in no report, no state dump and no log. The log has a count only.
- **Until there is a main device, every signed-in device can read these facts, whoever holds it.** So only what is harmless to share in
  one house is sent. **What was played last is held back**, and so is any address on the internet and any town. The note's field says
  that it stays on this device.
- **A home server from before this** makes the page say so. The list and the sign-out work as before. It updates itself.

## Consequences

- Devices that are signed in now keep their old name until they sign in again. Two tablets of one model are cured once each of them has
  signed in with this version.
- To change a name, the device signs in once more, because the server has no call for it.
- **Any signed-in device can sign out any other, whoever holds it.** That was already so for whoever could call the server; now there
  is a button for it. The first proposal below is the cure.
- **A second phone does not see the labels** until a backup of the first is restored on it. What is labelled there already stays.
- **A TV's own key (ADR 332), of the owner's TV or of a visit, must be refused on `/fetch/devices`, `/fetch/devices/tell` and
  `/fetch/devices/forget`.** It is for a TV to play with, not to read which devices there are. `tv-addresses.json` has them, and the tests of the gate and of
  `totum serve` read it.
- A device that is signed out finds out at its next request to the home server, and plays on what it has saved.

## Proposed, not built: these change the sign-in service

They need Dewi's yes. They can go with the update of the same service in ADR 332, so that there is one yes and one restart.

**1. A main device.** Only a main device sees the list and signs others out. Every other device sees and ends only its own sign-in.

- The service keeps `"main": true` with a device. `/auth/devices` gives any other device its own entry alone, and `/auth/revoke` refuses
  it with 403 for every id but its own.
- **How the first one becomes main:** not by being first to ask, because that could be the tablet. The main device is made on the
  sign-in page, which needs the Google account: "Make this my main device" adds `main=1` to the sign-in, and the page asks once more.
  Being signed in to Totum is not enough. A device whose browser has the Google account open could still do it, so that
  account should not stay open there.
- **Until there is a main device,** everything stays as it is today, and the page suggests making one.
- **More than one** may be main, so a second phone can take over before the first is gone.
- **When the main phone is lost:** sign in on another device with the Google account as main, and sign the lost one out from there. With
  no other device: `docker exec totum-auth python server.py main <id>`, or `revoke <id>`, on the Pi.
- A main device unused for 30 days is forgotten like any other. The others then have today's rights again only if no main one is
  left, so the service must keep "there was a main device" and refuse until a new one is made.

**2. A device that was signed out tidies up.** When a person has ended its sign-in, it also drops its YouTube sign-in and its private
lists at its next start with a network.

- The service must tell "ended by a person" from "unused for 30 days", which today are both a bare 401. It keeps the hash of an ended
  token with `"endedBy": "person"` for a year and answers it with 401 and that reason. Only that reason makes a device tidy up. A server
  that is broken, new or restored from an old copy must never do it.
- The confirm then says so: "It also forgets its YouTube sign-in and its lists when it is next online".
- **A device that is never online again cannot be reached.** For that one, Google's page is the only way, and it ends all of them.
- Saved files are a question for Dewi: whoever holds the device may be on a journey with them.

**3. "New sign-in: <name>"** told on the main device. The service gives the time of the newest sign-in with an answer that the phone asks
for anyway, and the phone tells it once, with a way to this page. Nothing new runs in the background.

**4. A new name without a new sign-in:** `POST /auth/rename`, for the device's own entry.

**5. The address on the internet and a rough place.** nginx does not pass the caller's address on today, so no program on the Pi knows it.
In the `/fetch/` location of `/var/lib/totum-auth/snippets/totum-guard.partial`, beside its `auth_request`:

```nginx
auth_request_set $totum_device $upstream_http_x_totum_device;
proxy_set_header X-Totum-Device $totum_device;
proxy_set_header X-Real-IP      $remote_addr;
```

- `totum serve` may believe both headers, because nginx overwrites what a caller sends and the port is not published. With `X-Totum-Device`
  a device can no longer tell facts in another's name, which today it could.
- **`$remote_addr` on the Pi is the real caller and not Docker's gateway** (looked at on 29 Dec 2026), so nothing has to be found out first.
- Then `totum serve` keeps the last address with the facts and shows it **to a main device only**. So it comes with proposal 1 or after it.
- **The place** comes from a table on the Pi, never from a service that is asked "where is this address?". [DB-IP's City Lite](https://db-ip.com/db/download/ip-to-city-lite)
  is free under CC BY 4.0, is renewed each month, and asks for a mention with a link. MaxMind's GeoLite2 is no choice: it wants an
  account, and [its terms](https://www.maxmind.com/en/geolite2/eula) forbid using it to identify a household or a person.
- The words are "about", with a town at most. For a phone on mobile data it is often the provider's town, not the phone's.
- Until then the page says "🌍 Internet address: after the next update of your Pi".

**6. Not built: a precise place**, because it needs Android's permission for the place of that device also while Totum is closed, it would
follow whoever holds the device, and Google's Find Hub does it already, for a lost device too.

**7. Ideas:** "👋 Send a message to this device" and "🔔 Let it ring". Both could travel with the inbox. It is asked for every 5 minutes while
Totum runs, so a device rings late, and one with Totum closed not at all. That makes ringing a weak promise.
