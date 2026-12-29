---
title: A Totum TV away from home plays its own queue, straight from the Pi
kind: adr
status: accepted
updated: 2026-12-29
---

# 332. A Totum TV away from home plays its own queue, straight from the Pi

- Status: Accepted. Being built in steps; each section says whether its part is written. Nothing of it runs on the Pi yet.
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

**How long.** 180 days from its last call, since a TV may wait months for the next visit. At most 8 TVs; the one unused for longest
makes room. TVs never push out a phone. Letting the same TV in again ends its older token; two TVs of one name are two TVs.

**Phones come and go, TVs stay.** A TV stays let in when the phone that let it in signs out, is replaced or is forgotten: it belongs to
the home server and not to that phone. Every signed-in phone is told of all TVs by `/auth/devices` (`"tv": true`, and the name of the
phone that let it in), and any of them can take one back with `/auth/revoke`. So can `server.py revoke <id>` on the Pi.

**Taking back ends what is running.** The gate is asked only when a call begins, and a long file is one call. So the gate also answers
`/standing?tv=<id>` with a mark that is new with every token, or 404. The Pi's part is to ask it while something streams and to
stop when the mark is gone or has changed. This address is for the Pi's own network; nginx must not lead to it.

**A stolen TV token** can play, stop or disturb that one TV's queue and hear what it plays. It cannot reach another TV, a person's list
or any other service.

## Old and new together

- A phone that asks an older `totum-auth` for a TV's token is answered 404, and the TV plays through the phone as before.
- An older app that lists devices sees a TV as one more device.

## Consequences

- The gate knows the addresses a TV needs. A new kind of address for a TV needs `totum-auth` to be deployed again, by hand.
- [ADR 90](0090-a-token-per-device-and-none-in-links.md)'s "only the Google sign-in mints" has one exception, for a token that opens far less.

## Known limits

- Photos do not go to a far TV: the gate does not open `/p/`, where they would come from.

## Not proven

- The real nginx has not been looked at: that it hands the gate the address as it was sent (`$request_uri`), and passes a POST on.
