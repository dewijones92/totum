---
title: The PC screen page is served under the relay's session path, so the home server's tokenless route reaches it
kind: adr
status: accepted
updated: 2026-12-08
---

# 221. The PC screen page is served under the relay's session path

- Status: Accepted
- Date: 2026-12-08
- Amends: [ADR 81](0081-the-pc-screen-is-a-page-the-phone-serves.md) (the relay address the phone announces),
  [ADR 68](0068-cast-a-stream-the-phone-serves.md) ("the PC screen page is not relayed")

## Context

Finding 307, report 20261207T105649-8171bc2a: a phone on the home tunnel announced `https://totum.333133333.xyz/cast/screen#key=…`
as its PC screen page, and a PC browser opened from the bookmark got `401`. [ADR 81](0081-the-pc-screen-is-a-page-the-phone-serves.md)
(amended 2026-11-20) made the crash-log server *accept* that address, because it had been refusing it with a `400`; nobody
opened it, so the address was never shown to work.

It cannot. The Pi's nginx puts every request for `totum.<home>` behind `auth_request` (the device token in `X-Totum-Token`, which a
PC browser does not have). The one token-free relay route is a regex location in the hand-managed `totum-guard.partial`,
read over ssh on 2026-12-08:

```
location ~ "^/cast/(c/[0-9a-f]{16}/.*)$" {
    auth_request off;
    proxy_pass http://192.168.0.19:18766/$1$is_args$args;
    proxy_http_version 1.1; proxy_buffering off; proxy_request_buffering off; proxy_read_timeout 120s;
}
```

`/cast/screen` matches nothing but the guard. Tried on a local nginx with that location and a catch-all `401`: `/cast/screen` is `401`
and `/cast/c/<16 hex>/screen` goes through. The relay behind it is a plain DNAT to the phone's `10.13.13.2:8765`
(dot-files ADR 7, `wg-home-init/20-cast-relay.sh`): it does not look at the session, so any `/c/<16 hex>/…` path reaches the phone,
and the phone's server decides what it means.

## Decision

- **The phone serves its screen page under a session path of its own.** `ScreenAddress.sessionFor(key)` is 16 hex characters
  (SHA-256 of the screen key, with a salt, first eight bytes); it is stable, so the Pi's bookmark survives a restart, and it
  tells nobody the key. `ScreenLink` answers `/c/<session>/screen` and `/c/<session>/screen/hello|poll|state|watch|seek|bye`
  exactly as it answers `/screen` and `/screen/…`: it removes the prefix and carries on, key check included. Any other session
  path, the bare `/c/<session>`, and `/c/<session>/<anything but the screen's own paths>` are not its to answer, so they fall
  through to the cast server and get the `404` they got before. The Pi's own page (no key) has no session and does nothing new.
- **The announce carries that address when the phone is on the relay.** `ScreenAddress.pageUrl(base, key)` is
  `https://<home server>/cast/c/<session>/screen#key=<key>` when `CastAddress.isRelay(base)`, and `http://<ip>:<port>/screen#key=…`
  otherwise (home Wi-Fi, unchanged). `PcScreens` is the only caller, for the first address and for every refresh.
- **The page works out its own base.** `screen.html` read `/screen/…` from the origin's root; it now takes `base` from its own path
  (`/cast/c/<session>` when served as `/cast/c/<session>/screen`, nothing when served at `/screen` or at the Pi's bare address) and
  every call, including the goodbye beacon, is `base + '/screen/…'`. The media addresses were already right: a relayed
  manifest URL is `https://<home server>/cast/c/<token>/manifest.mpd`, and the page's rewrite onto its own origin keeps that path.
- **The crash-log server accepts exactly the new shape.** `https://<a host in CRASHLOG_SCREEN_RELAY_HOSTS>/cast/c/<16 lowercase hex>/screen#key=<8-64 of [0-9a-z]>`
  and the LAN shape as before; the old `/cast/screen` shape is refused (`400`), since it never worked, and an entry in
  `screens.json` of that shape is dropped when read, as any entry that no longer passes the check is.
- **The relay route must keep `$is_args$args`.** The page's calls are all query strings (`key`, `id`, `tab`, `after` …). A
  `proxy_pass …/$1` with no `$is_args$args` drops the query (shown on a local nginx: `/c/…/screen/hello?key=…` reached the backend as
  `/c/…/screen/hello`), and every call would be answered `wrong key`. The live snippet has it; `server/README.md` now says why.
- **Which address a phone announces, and why (the question the finding raised).** On Wi-Fi at home with the tunnel up the phone
  announces the relay, on purpose. The tunnel is full (`routes=0.0.0.0/0` in the report), so it covers the Wi-Fi address, and a
  phone's replies to a LAN peer go into the tunnel with the wrong source and are dropped (ADR 68, 2026-10-31, report 0.698); the
  home server reaches the phone through the tunnel instead, and the router loops the public name back for the home LAN. When the
  tunnel's routes do *not* cover the Wi-Fi address (a split tunnel, or no tunnel) `relayFor` returns nothing and the LAN address
  is announced. `CastAddress.chooseRelay` returns the reason with the choice, and `CastHost` logs it every time it picks an
  address: `dewidebug address choice for port 8765: <address> because <reason>`, with the routes, the tunnel addresses seen and the
  home server's presence in the reason, so the next report says which of the three situations the phone was in.

## Consequences

- No nginx or guard change, and nothing on the Pi except a rebuild of the crash-log container (its accepted shape changed). The phone
  needs the new build. Order: either first is safe. A new phone against an old crash-log server gets a `400` for its relay announce
  (as it did for the shape before 2026-11-20); an old phone against a new server gets a `400` for the old relay shape. Neither shape
  was ever openable, so nothing that worked stops working.
- The phone's cast server is now reachable from the internet at one more path family, `/c/<session>/screen*`, through the
  tokenless route. The page itself is public text; every call still needs the 128-bit screen key, which is in the link's fragment
  and the bookmark only. The session is not a secret the key depends on.
- `ScreenLink` logs each page load through the relay and every 500th call (`dewidebug <from> reached the screen through the home
  server's relay session path: …`), so a report shows whether a browser ever arrived that way.
- A PC browser at home with the phone's tunnel up now goes through the home server and back down the tunnel, so the page's calls
  and a played stream share the home upload (ADR 68).

## Not proven

A real phone and a real Pi: the phone's `PcScreens` and `CastHost` are Android glue (compiled, linted, not run), and the live nginx was
read, not driven. The route's behaviour was driven on a local nginx with the same location block. Whether a PC on the home LAN could
reach a tunnelled phone directly was not measured; the argument for the relay there is the TV's, from ADR 68.

## Evidence

- Red first: `ScreenThroughRelayTest` against a `ScreenLink` that does not strip the session prefix: `expected:<200> but was:<404>` over a
  real socket, and the screen link answering `null` for the page and every call. The relay-shape crash-log test: `AssertionError: False is
  not true` for the new address, and the old `/cast/screen` address accepted (`True is not false`).
- Green: `ScreenThroughRelayTest` (8), `ScreenAddressTest` (5), `RelayChoiceTest` (6); `tests/test_screen.py` (9).
- End to end, `tools/cast-bench/screen/relay-screen.sh`: a real nginx with the live relay location and a catch-all `401` in front of the
  phone stand-in, and the real bundled `screen.html` in a headless Chromium. With the page as it was (`PAGE=` the old file): `who='⚠️ Cannot
  reach your phone; trying again…'`, and the only call the page made was `/screen/hello` at the origin's root. With the new page: `/cast/screen`
  `401`, a stray session `404` from the phone, the page says `✅ Connected as “PC (Chrome)”`, and hello, poll and state each arrive under
  `/cast/c/<session>/screen/` with their query keys (`codecs height key name tab`, `after id key tab`, `buffering ended id key load playing pos tab vol`).
