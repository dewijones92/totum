# server/: what Totum runs on the Pi

The app's back end on the home Pi, one compose project per service, deployed from the Pi's clone of this
repo (`~/code/totum`). The crash and diagnostics sink has its own home in `tools/crashlog-server/` and is
deployed the same way.

| Service | What it does for the app | Network |
|---|---|---|
| `prowlarr/` | Torrent search (The Pirate Bay, YTS, 1337x). Search only: no download client, no applications. | `bin_private` |
| `flaresolverr/` | Solves 1337x's Cloudflare challenge for Prowlarr, about 90 s a time. | `bin_private` |
| `torrserver/` | Streams a torrent's files with real seeking, plus its `/torrents` watchdog timer. | gluetun's netns |
| `totum-audio/` | Audio-only HLS of a TorrServer stream (`/audio/<hash>/<index>/index.m3u8`), about 2.1 MB a minute against 15.2 for the video. Segments live in memory (a 512 MB tmpfs). It stops at 440 MB, all together, and the playlist then says so in a line of its own ([ADR 287](../docs/adr/0287-a-films-sound-that-runs-out-of-room-on-the-pi-goes-on-from-the-film.md)); the log says what was dropped, held or stopped, and why. An unfinished one is dropped after 3 minutes with no listener; one that the torrent's stream cut short is made again when it is next asked for; the one played last is kept for 30 minutes once it is whole or ran out of room (`KEEP_SECONDS`; it is memory, and the Pi is short of it), so going on after a pause makes nothing again. Tests: `server_test.py`, run by preflight. | gluetun's netns |
| `totum-auth/` | A token per device: nginx asks it before every request to `totum.`; `totumauth.` (Google-gated) mints them ([ADR 90](../docs/adr/0090-a-token-per-device-and-none-in-links.md)). | `bin_private` |
| `ai-service/` | `totum ai-serve`: Claude Code with Haiku only, `POST /complete`, `GET /health`, `GET /usage` for any service on `bin_private` (no port published) ([ADR 113](../docs/adr/0113-an-ai-service-on-the-pi-and-health-the-pi-judges.md)). Built from a release like totum-fetch, from the shared `totum-cli/Dockerfile` (`target: ai`): `TOTUM_VERSION=0.1.N docker compose build --build-arg "PACKAGES_WEEK=$(date +%G-%V)"`, then `TOTUM_VERSION=0.1.N docker compose up -d`. Claude's sign-in is `CLAUDE_CODE_OAUTH_TOKEN` in `/var/lib/ai-service/claude.env` (600); usage is logged to `/var/lib/ai-service/home/.totum/ai-usage.jsonl`. The image carries `jq` (✨ Ask's `ask-state` job runs it on a snapshot file the service writes to a private temp directory for that one call and deletes after; the per-caller tool table in `CallerTools.kt` is the one gate) ([ADR 140](../docs/adr/0140-ask-answers-about-your-own-app-with-jq-only.md)). | `bin_private` |
| `totum-fetch/` | `totum serve` (the CLI): ✨ Ask's jobs, thinking through the AI service (`TOTUM_AI_URL`), at `totum./fetch/` behind the device token ([ADR 109](../docs/adr/0109-ask-haiku-picks-what-the-app-finds-and-ranks-which-copy.md)). Built from a release: `TOTUM_VERSION=0.1.N docker compose build --build-arg "PACKAGES_WEEK=$(date +%G-%V)"`, then `TOTUM_VERSION=0.1.N docker compose up -d`. `/var/lib/totum-fetch/fetch.env` holds `TOTUM_REWRITE=https://totum.<home>/ts/=http://gluetun:8090/`, so a torrent job reads TorrServer directly; a feed's address that leads into the home network is refused unless it is named here (several pairs with `;`, and a pair may name an address to itself, [ADR 110](../docs/adr/0110-downloads-at-home-the-pi-fetches-with-the-apps-own-code.md)). ✨ Ask's app-data snapshots arrive as `PUT /fetch/ask-state` (gzipped, about 0.3 to 3 MB) and are held in memory for 10 minutes, which the totum server block already allows (`client_max_body_size 0`, checked 2026-11-07) ([ADR 140](../docs/adr/0140-ask-answers-about-your-own-app-with-jq-only.md)). nginx's `/fetch/` location (in the hand-managed totum-guard snippet) has `proxy_buffering off`: a 2 GB file was otherwise spooled to the Pi's disk first ("an upstream is buffered", 2026-10-31). Downloads at home land in `/home/pi/ext_files/media/totum`; the container runs as uid 1000 (pi) and mounts the whole `/home/pi/ext_files/media` as `/media`, so a finished torrent is renamed into Jellyfin's `videos/movies` or `videos/series` (one filesystem, no copy) and Jellyfin is told through `TOTUM_JELLYFIN_URL`/`TOTUM_JELLYFIN_KEY` in `fetch.env` (an API key named "Totum", Dashboard → API Keys) ([ADR 111](../docs/adr/0111-finished-torrents-at-home-are-filed-into-jellyfin.md)); a folder owned by another uid (911) cannot be written, so the episode goes into another writable folder of the same show, else the clean `Title (Year)/Season NN` (never a numbered sibling, which Jellyfin shows as a different show), else a `Title (Year) [totum-split]` copy, and each of those is a problem on the health banner (if none can be made it stays in `totum/`, with the reason on the health banner, [ADR 168](../docs/adr/0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md), [ADR 242](../docs/adr/0242-a-show-is-its-cleaned-title-not-a-folder-name-and-a-later-season-never-makes-a-second-show.md)); a show already split is folded with `docker exec totum-fetch /opt/totum/bin/totum library tidy-shows` (a dry run; `--apply` only on Dewi's say-so, then restart `totum-fetch` so the records follow the moved files); an MKV whose Tracks come after its first cluster is remuxed with `ffmpeg -c copy` when it is filed; the Pi's YouTube sign-in, handed over by the phone, is `/var/lib/totum-fetch/home/.totum/youtube.json` (600). It also plays each target's queue (`/targets`, [ADR 152](../docs/adr/0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md); Bluetooth speakers with mpv, [ADR 116](../docs/adr/0116-speaker-queues-play-on-the-pi.md), and Chromecast TVs through `pychromecast`, [ADR 153](../docs/adr/0153-the-pi-runs-the-phones-sound-processing.md)): it mounts pi's PulseAudio socket (`/run/user/1000/pulse/native`, so pi's PulseAudio must be running before the container starts, or Docker makes a directory there) and cookie, and the system D-Bus for `bluetoothctl`; queues are saved in `home/.totum/targets/` (`target-<id>.json`; the older `speakers/` files are not read). **A karaoke song** ([ADR 330](../docs/adr/0330-the-pi-plays-karaoke-songs-and-keeps-neither-their-names-nor-the-page.md)) is in those files by its id; the address of its page is held in memory only, and `docker logs` has a short name for the song, different after each start, and `<karaoke page>` for the address. **The play log** ([ADR 224](../docs/adr/0224-the-pi-keeps-the-play-log-and-the-phone-collects-it-into-history.md)): every item that begins playing on a target is appended to `home/.totum/targets/plays.jsonl` (header line `{epoch, highWater}`, then one `{seq, targetId, label, item, atMs}` per line; the last 500 plays or 30 days, whichever is smaller) and served as `GET /fetch/targets/plays?after=<seq>` behind the device token (also on the 8772 loopback listener), so the phone's History shows plays that began while the app was closed; an older build answers 404 and the phone falls back to recording what it reads. A deleted or unreadable file starts a new log with a new `epoch` (an unreadable one is kept aside as `plays.jsonl.unreadable-*`); look for `dewidebug plays journal:` lines in `docker logs totum-fetch`. **TVs and Chromecasts** are named in `fetch.env`: `TOTUM_CAST_TARGETS=LG TV=192.168.0.30@00:00:5e:00:53:f8;Chromecast Ultra=192.168.0.31` (name=address, no mDNS discovery: multicast does not cross `bin_private`; an optional `@mac` makes the TV wake-on-LAN-able, so it is listed as 💤 when off and a play wakes it, with `TOTUM_WAKE_BROADCAST=<comma list>` for extra broadcast addresses besides 255.255.255.255 and the TV's own /24 — a broadcast from `bin_private` never leaves Docker (proved 2026-11-14), so the packet is also sent unicast to the TV's own address on UDP port 9, which needs a static ARP entry on the Pi **host** because a sleeping TV does not answer ARP: `sudo ip neigh replace <tv ip> lladdr <tv mac> nud permanent dev eth0` (it is lost on reboot unless made permanent, for example in a `systemd` unit or `/etc/network/interfaces` `up` line), [ADR 158](../docs/adr/0158-targets-end-of-batch-fixes.md), [ADR 152](../docs/adr/0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md)), and `TOTUM_CAST_BASE=http://<the Pi's LAN address>:8771` is the address the TV uses to fetch what the Pi serves: the phone's own cast stream, `/c/<token>/manifest.mpd` (or `live.mpd`) with its video relayed in ranges, processed AAC segments, captions and live segments ([ADR 156](../docs/adr/0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md)), and, for a stream the core declines and for ffmpeg and mpv over loopback, a YouTube stream relayed in ranges at `/y/<token>.<ext>` (YouTube stops a plain fetch after about a megabyte); the compose file publishes `8771` on the LAN and it answers per-offer random paths and, since [ADR 170](../docs/adr/0170-a-browser-is-a-target-the-pi-plays-to-found-by-opening-its-address.md), the browser receiver page at its bare address (`http://<the Pi's LAN address>:8771`, no key: the home network is the gate, so never publish this port or put it behind a public name without the pairing ADR 170 describes); a browser that opens it is listed in `/targets` as a `BROWSER` target and `GET /targets` carries `browserAddress` (`TOTUM_CAST_BASE` without its scheme) for the phone to show. **`GET /targets?have=<revision>@<target id>`** (repeatable, [ADR 239](../docs/adr/0239-queue-positions-are-gapped-a-pi-deck-has-a-revision-and-a-target-whose-source-keeps-failing-stops.md)): each deck serves a `revision` of its entries, and a deck whose revision the phone names is answered with its place and state and `entriesUnchanged: true` and no entries, so the phone's 2-second watch stops downloading every queue each time; a read with no `have` (an older phone) is answered in full, and a Pi built before ADR 239 ignores `have`. Look for `dewidebug GET /targets:` lines in `docker logs totum-fetch` (one per 30 reads). A target whose source cannot be reached for 3 items in a row stops with "⚠️ Stopped after 3 items in a row could not be reached"; the Pi must be rebuilt to get either. The image carries `pychromecast` and `chromecast_helper.py` (`TOTUM_CAST_HELPER`). **DLNA renderers and AirPlay receivers** are named the same way, and a name in two lists is one device ([ADR 174](../docs/adr/0174-dlna-and-airplay-are-more-controls-behind-the-one-cast-player.md)): `TOTUM_DLNA_TARGETS=Kodi=http://192.168.0.211:1285/` (the device description address; `tools/cast-bench/discover-dlna.py` prints candidates, run on the Pi host) and `TOTUM_AIRPLAY_TARGETS=LG TV=192.168.0.219`, with `TOTUM_CAST_PROTOCOL_FIRST=LG TV=airplay` to prefer one protocol for a device (default Chromecast, AirPlay, DLNA). Pair an AirPlay receiver once, interactively: `docker exec -it totum-fetch /opt/totum/bin/totum airplay-pair "LG TV"` (the TV shows a PIN); the credentials are kept in `/var/lib/totum-fetch/home/.totum/airplay/airplay-<id>.json`, mode 600, and never logged. They are played an HLS playlist of the same processed sound, sound only so far. The image carries `pyatv` and `airplay_helper.py` (`TOTUM_AIRPLAY_HELPER`); its Python packages are pinned in `totum-cli/requirements.txt` (pyatv needs `srptools==1.0.1`: 2.0.0 broke pairing, [ADR 174](../docs/adr/0174-dlna-and-airplay-are-more-controls-behind-the-one-cast-player.md)) and the build runs the AirPlay pairing smoke test, so a broken set fails the build instead of the pairing. The LG speaks AirPlay video v2 only, which pyatv 0.18.0 cannot play (501 on `PUT /setProperty`, pyatv#2393), so the build also applies two open upstream pull requests as patch files, `totum-cli/patches/` (pyatv#2941 and #2942; `apply.sh` fails the build if a hunk does not apply, its README says when to remove them), and the same test run covers an LG-style video v2 receiver ([ADR 174](../docs/adr/0174-dlna-and-airplay-are-more-controls-behind-the-one-cast-player.md)); the helper logs `dewidebug airplay route=…` once per device so a report says which route pyatv took. **Power (LG webOS, Kodi on the Fire Stick), [ADR 177](../docs/adr/0177-a-device-says-how-it-comes-on-and-goes-off-lg-over-webos-kodi-started-over-adb.md):** `TOTUM_WEBOS_TARGETS=LG TV=192.168.0.219` lets Totum read whether the panel is on, switch it off and put it on an input; pair once, interactively: `docker exec -it totum-fetch /opt/totum/bin/totum webos-pair "LG TV"` (the TV shows a PIN: type it there, or from a second shell `... webos-pair "LG TV" --pin=NNNN`); the client key and the TV's certificate are kept in `/var/lib/totum-fetch/home/.totum/webos/webos-<id>.json`, mode 600, and never logged. Kodi on the Fire Stick is started when it does not answer: `TOTUM_ADB_TARGETS=Kodi=192.168.0.211:5555|the Fire Stick`, `TOTUM_START_APPS=Kodi=org.xbmc.kodi/.Splash`, optionally `TOTUM_SHOWN_ON=Kodi=LG TV@HDMI_1` (put the TV on that input too); the image now carries `adb` and the compose file mounts the Pi's `/home/pi/.android/adbkey` read-only at `/home/totum/.android/adbkey` (check the file exists first: a missing source makes Docker create a directory there), the key the stick already authorises. Rebuild with the two commands above. A processed play needs `ffmpeg` (in the image). `TOTUM_SPEAKERS_KEEP_AWAKE=Soundmic` (names or ids, comma-separated, each with an optional `@07:00-22:30` window) keeps those speakers linked after a queue ends, reconnects them if they drop and sends two seconds of inaudible sound to their sink about once a minute while nothing plays (`TOTUM_SPEAKERS_KEEP_AWAKE_SIGNAL=silence` or `noise`; speakers not named are untouched); a speaker's volume slider writes its own Bluetooth transport volume with `busctl` (the image now carries the `systemd` package for it; mpv stays at 100%) and falls back to mpv's volume, logged, when the speaker offers none ([ADR 165](../docs/adr/0165-a-speaker-is-kept-awake-and-has-one-volume-its-own.md)). `TOTUM_SPEAKERS_SWITCHED_ON_BY_HAND=Soundmic` (names or ids, comma-separated) names the speakers that are switched on by hand, so a failed link says "Switch it on, then try again" instead of "off or out of range"; what Totum launched on a TV is remembered across a restart in `home/.totum/targets/handback-<id>.json` ([ADR 158](../docs/adr/0158-targets-end-of-batch-fixes.md)). **Jellyfin apps as targets** ([ADR 187](../docs/adr/0187-a-running-jellyfin-app-is-a-target-the-pi-drives-by-item-id.md)): `TOTUM_JELLYFIN_CLIENTS=Fire Stick=<part of its device name or its device id>;...` (label=match, `;` between several) makes each named Jellyfin client a TV-kind target, id `jellyfin-<label>`, listed whether or not its app is open (💤 and "open it by hand" while it is closed); the Pi sends it `PlayNow` with the item id through Jellyfin's Sessions API with the key it already holds (`TOTUM_JELLYFIN_URL`/`TOTUM_JELLYFIN_KEY`, nothing else to set) and takes only Jellyfin items; it needs a recreate of the container to be read, and is off when unset. `8770` is not published; `8772` is a second listener that serves only `/targets*` and `/health` (it refuses `/jobs`, `/files`, `/account`, `/ask`, `/jellyfin` and the rest) and is published on the Pi's loopback only (`127.0.0.1:8772`, no token: the same trust as `hermes-audio-ctl` on 8099; `TOTUM_LOOPBACK_PORT` moves it; [ADR 158](../docs/adr/0158-targets-end-of-batch-fixes.md)), and `/var/lib/hermes-audio` is mounted read-only at `/sounds` so an item `file:///sounds/<name>` plays a file the Pi holds (`TOTUM_SOUNDS` to move it; [ADR 155](../docs/adr/0155-a-target-repeats-plays-files-on-the-pi-and-says-why-it-could-not-play.md)). Home Assistant's brown noise and jazz call `hermes-audio-ctl`, which becomes an adapter over `/targets` (`tools/handoff/hermes-audio/`, deployed by hand; [ADR 152](../docs/adr/0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md)). | `bin_private` |

State lives outside the repo, in `/var/lib/prowlarr`, `/var/lib/torrserver`, `/var/lib/torrserver-watchdog` and
`/var/lib/totum-auth`, and is covered by the Pi's `pi-state-backup`.

## Who gets in (2026-10-24)

- `totum.` asks totum-auth on every request: `/var/lib/totum-auth/snippets/totum-guard.partial` is an `auth_request`
  to its `/check`. A device's token is only accepted as the `X-Totum-Token` header; a token in a link is refused.
- `totumauth.` (behind the Google gate) proxies to its `/signin` with a secret header from
  `/var/lib/totum-auth/snippets/totum-token.partial`, so nothing else on `bin_private` can mint tokens. It must pass the whole query:
  a newer app sends a `state` and a `challenge`, gets a code in the link, and swaps it at `totum.<domain>/auth/exchange` (a POST with a
  body; the one address `/check` allows without a token). Restarting the service forgets codes not yet swapped.
- Devices: `sudo docker exec totum-auth python server.py devices`, `... revoke <id>`. The old shared token
  (`/var/lib/totum-auth/token`) is accepted until `... retire-legacy`.
- **A Totum TV has a token of a smaller kind** ([ADR 332](../docs/adr/0332-a-totum-tv-away-from-home-plays-its-own-queue-from-the-pi.md)): a
  signed-in phone asks for it at `/auth/tv`, and it opens only `/fetch/tv/<that TV's id>/…`. TVs are kept in
  `/var/lib/totum-auth/tvs.json`; the two commands above list and revoke them too. It is `stay=mine` or, when nothing is said, a visit that ends by itself; `/auth/tv/longer`
  gives a visit 24 more hours and `/auth/tvs/signout` ends every TV. The gate judges `X-Original-URI` as it was sent, so
  nginx must fill it with `$request_uri`. `/check`, `/standing` and `/health` are for `bin_private` only: no nginx location leads to them.
  `totum serve` asks `/standing` every 15 s for the TVs it knows, at `TOTUM_AUTH_URL` (default `http://totum-auth:8097`, so nothing to set), and
  keeps their names in `home/.totum/targets/far-tvs.json`. Only 410 with `{"over": true}` deletes a TV's queue there; any other answer keeps it. Look for `far-tv` lines in `docker logs totum-fetch`.
- Both partials are single-file mounts: rewrite them in place (`cat new > file`, keeping the inode), then
  `docker exec nginx_dewi nginx -t && docker exec nginx_dewi nginx -s reload`.

## Search speed (2026-10-24)

- **1337x is the custom definition `prowlarr/definitions/1337x-fast.yml`**: Prowlarr's own 1337x with only pages
  1 and 2, sorted by seeders (40 best-seeded results, ~5 s warm against ~12 s for four pages; the definition's
  3 s `requestDelay` between pages is kept). Deploy: copy it to
  `/var/lib/prowlarr/config/Definitions/Custom/`, `docker restart prowlarr`. The stock four-page indexer is kept
  disabled as "1337x (4 pages)".
- **AudioBook Bay is the custom definition `prowlarr/definitions/audiobookbay.yml`** (2026-10-31), added as indexer 11
  ("AudioBook Bay"). Prowlarr no longer ships one; the site answers 404 to Prowlarr's own User-Agent, so the
  definition sends a browser one for the search and for the book page the info hash is read from when a result is
  chosen. Two pages (~14 books, ~3.5 s). Deploy like 1337x-fast. The phone asks it, with The Pirate Bay's Audio
  Books, for the audiobook category only ([ADR 105](../docs/adr/0105-audiobooks-are-books-from-the-archive-and-torrents.md)).
- **`prowlarr/search-warmer.{sh,service,timer}`** searches every FlareSolverr-backed indexer every 15 minutes, so
  Cloudflare's clearance is held and a real search skips the ~80 s solve. Its log (`journalctl -t search-warmer`)
  says each time whether the clearance had lapsed. Link it like the watchdog.
- **The phone also asks Torrentio directly** (Cinemeta for the IMDb id, then Torrentio's streams), beside Prowlarr;
  nothing runs on the Pi for it ([ADR 86](../docs/adr/0086-torrentio-beside-prowlarr.md)).
- **1337x results carry no magnet** in Prowlarr's search response, only `downloadUrl` (Prowlarr fetches the
  details page when it is asked) and the page address; the app asks that link for the magnet (a 301 to it) when a
  result is chosen ([ADR 89](../docs/adr/0089-a-result-without-a-magnet-is-resolved-when-chosen.md)).
- **Search stays on the home IP** (Dewi, 2026-10-24): Prowlarr and FlareSolverr sit on `bin_private`, only the
  swarm (TorrServer, totum-audio) uses PureVPN. Measured: the first two exit as the home address, the second two as
  PureVPN's.

## TorrServer's own settings (2026-10-31)

Some of TorrServer's behaviour lives in its database (`/var/lib/torrserver`), not in this repo, so it
is written down here. Set through its API from inside the container, e.g.
`docker exec torrserver wget -q -O - --post-data='{"action":"get"}' http://127.0.0.1:8090/settings`,
then post `{"action":"set","sets":{…the whole object…}}` with the change.

| Setting | Value | Why |
|---|---|---|
| `UploadRateLimit` | `1` (KB/s) | Dewi, 2026-10-31: "set upload speed to like 1 KB a second". Was `0` (unlimited). Read back after setting. |
| `DisableUpload` | `false` | Left on: a peer that uploads nothing is choked by others and downloads slower. |

## What stays in the Pi's `dot-files` repo

- **nginx**: one generated config for the whole Pi. The app reaches all of this through the `totum.` vhost
  (gated by totum-auth, 180 s timeout for the Cloudflare step); people reach Prowlarr and TorrServer at
  `prowlarr.`/`torrserver.` behind the Google gate. nginx proxies by container name, so it does not care where
  a compose file lives.
- **gluetun** (`vpn-stack/`), whose network namespace `torrserver` and `totum-audio` share, so every peer
  connection leaves through PureVPN. Their ports, 8090 and 8099, are in its `FIREWALL_INPUT_PORTS`.
- **`vpn-stack/reattach-passengers.sh`**, which the watchdog runs before every probe.

## Deploy

```bash
ssh pi@333133333.xyz
cd ~/code/totum && git pull --ff-only -q origin main
cd server/<service> && sudo docker compose up -d                     # prowlarr, flaresolverr, totum-auth
cd server/<service> && sudo docker compose up -d --force-recreate    # torrserver, totum-audio
cd server/totum-audio && sudo docker compose up -d --build --force-recreate   # after changing server.py
```

**The time zone of the services that run the command-line tool (`totum-fetch`, `ai-service`) is `TZ: Europe/London`.** Java does
not know the POSIX form (`GMT0BST,M3.5.0/1,M10.5.0`): it takes the offset of the moment it starts and keeps it, so times were an
hour out from the next clock change until a restart. `totum-auth` keeps the POSIX form: it is Python, which reads it rightly.

**`totum-fetch` updates itself to each Latest release** ([ADR 250](../docs/adr/0250-the-pi-updates-itself-to-each-latest-release-when-idle.md)).
`server/systemd/totum-update.timer` runs `totum-update.service` every 15 minutes (plus up to 4 minutes at random; a run missed
while the Pi was off happens at boot). The service runs `tools/pi/update-to-latest.sh` as `pi`: it reads the Pi's release from
`127.0.0.1:8772/health` (`version`) and the repo's newest **Latest** release from GitHub's public API (`releases/latest`,
`tag_name`; only when it says `prerelease` false and `draft` false; no token), and when Latest is newer it runs
`deploy-when-idle.sh <that release>` with `TOTUM_ONLY_IF_PI_OLDER=1`. That script:

- takes a `flock` on `/home/pi/code/totum/.git/totum-deploy.lock` (`TOTUM_DEPLOY_LOCK` overrides it) before anything else
  and holds it until it ends. **Every deploy through it holds the lock, the timer's and one by hand alike, run with `sudo` or
  without**, so two never overlap: the second says "another deploy holds …" and deploys nothing (the timer's run then tries
  again in 15 minutes). The file is opened read-only, so it still works when root created it. `--check` takes no lock. A
  plain `docker compose up` typed by hand does not take it either;
- deploys only from a clone on `main` with no changes to tracked files and nothing that `origin/main` lacks
  (`git symbolic-ref --short HEAD`, `git status --porcelain --untracked-files=no`, then `git fetch origin main` and
  `git rev-list --count origin/main..HEAD`), checked before it waits and again before the pull; otherwise it logs all three
  and stops (exit 4);
- waits until no target is playing or starting (`127.0.0.1:8772/targets`) and nothing was served in the last 10 minutes
  (`docker logs`; the `[cast-target] configured N cast target(s)` line that `totum serve` repeats about twice an hour is not
  counted, nor are the lines of the lighter power checks, "a phone asks again" and "its power is now checked every …" with
  nothing playing). The unit sets `TOTUM_MAX_WAIT_MINUTES=60` (180 by hand): the timer tries again 15 minutes later anyway. If it
  cannot read the targets or the logs at all (an HTTP error, JSON with no list of `targets`, or a served pattern `grep`
  cannot use), that is not "busy": it stops at once (exit 7). A server that is really down is told apart, below;
- on the timer's route only, reads `/health` again after the wait and before the pull: if the Pi is no longer older than the
  release (a newer one was deployed by hand while it waited), it deploys nothing, leaves the clone as it was and says so;
- runs `git pull` (exit 9 if it fails), checks for quiet, remembers what is running (below), runs `docker compose build` (the running container is left alone),
  checks for quiet **again**, and only then `docker compose up -d`, which replaces the container (exit 8 if either compose
  step fails, whatever compose said). Busy at that last check exits 3, "built but not replaced", with the old container still
  running. A request that starts in the seconds between that check and the replacement can still be cut (ADR 250);
- then polls `/health` every 10 seconds for up to 5 minutes (`TOTUM_HEALTHY_POLL_SECONDS`, `TOTUM_HEALTHY_MINUTES`) until the
  container reports the release it was built on. The 5 minutes count the requests as well as the sleeps (seconds since boot,
  from `/proc/uptime`, or the wall clock when that is unreadable as the wait starts; chosen once, and `/proc/uptime` lost
  during the wait ends it), each capped to the time left, and an answer after the limit does not count. If it never does, it
  goes back to the release before (below). With nothing to go back to it exits 11, "deployed but not healthy", and when `/health` could not be read at all it writes the time to
  `.git/totum-update-health-down` (unless a time is there already, which it keeps, dropping any `answered` mark), so the
  updater's 30-minute grace below counts from the failed deploy.

**When a release is not healthy, the Pi goes back by itself** ([ADR 267](../docs/adr/0267-the-pi-goes-back-to-its-last-healthy-release-when-an-update-is-not-healthy.md)).
Before the build the script remembers the release that answers on `/health`, its image (also tagged `totum-fetch:previous`)
and the compose file it came up with. If the new release does not answer in time, or `docker compose up` fails, it starts that
image with that file, without a build or the network, and waits for its `/health`.

| Exit | What happened | What happens next |
|---|---|---|
| 18 | It went back and the old release answers; or Latest is skipped because it was not healthy here | One more try after 6 hours, then only a newer Latest. The unit stays failed until one is deployed |
| 19 | It went back and that failed too: the server is down | Every run tries again, and a newer Latest can replace it |
| 20 | What is running could not be remembered (a full disk, docker not answering, or `/health` silent three times while `/targets` answers) | Nothing was replaced. Every run tries again. By hand, a silent `/health` alone does not stop it: it says that there is no fresh way back and goes on |
| 11 | Not healthy, and nothing to go back to, or something is playing through it | Every run looks again |

**A release adds only its own layer to the image** (ADR 267, amended 26 December 2026). In `totum-cli/Dockerfile` the release
comes last, and `totum-fetch` and `ai-service` share the layers below it. The system packages are made anew once a week, for
their security updates: the deploy script gives docker the week as the build argument `PACKAGES_WEEK` (`date +%G-%V`). So the
first deploy of a week takes as long as every one did before (15 to 20 minutes on the Pi) and the others only fetch the
command-line tool. A build by hand gives the same argument, as in the commands below. CI's "Ship check" builds two releases
and fails if they differ in more than one layer.

**Old images are removed after a good update** (ADR 267, amended 26 December 2026). Once the new release has proved healthy the
script removes `totum-fetch:0.1.N` images older than it, one at a time and by name. It keeps the one that runs, the one to go
back to, the two newest of the rest, and any that a container uses. It stops when something plays, and the rest goes after the
next good update. To see it: `journalctl -u totum-update.service | grep 'old images'`. The build cache is not touched, as other
projects share the builder.

The phone's home banner says it too. The records are in the clone's `.git`: `totum-update-pending` (a release put in and not
yet proved), `totum-update-previous`, `totum-update-good-compose` and `totum-update-bad-release`. To have a skipped release
tried again now, remove `totum-update-bad-release` and start the service, or deploy it by hand. Files the newer release wrote
in `/var/lib/totum-fetch/home` are not put back (ADR 267, "Data on disk").

Its numeric settings (`TOTUM_QUIET_MINUTES`, `TOTUM_POLL_SECONDS`, `TOTUM_MAX_WAIT_MINUTES`, `TOTUM_HEALTHY_MINUTES`,
`TOTUM_HEALTHY_POLL_SECONDS`) must be whole numbers, the two poll intervals at least 1; anything else exits 2 before it does
anything. The updater's (`TOTUM_STALE_HOURS`, `TOTUM_HEALTH_GRACE_MINUTES`, `TOTUM_BUSY_LIMIT_HOURS`,
`TOTUM_UNSYNCED_LIMIT_HOURS`, `TOTUM_DOCKER_TIMEOUT_SECONDS`, `TOTUM_SYSTEMD_TIMEOUT_SECONDS`, `TOTUM_KILL_AFTER_SECONDS`)
likewise, the last four at least 1. A limit of 0 for the other three fails at once: `TOTUM_STALE_HOURS=0` fails the first
passing fault (exit 10).

Only `totum-fetch` is updated; the other services above are still deployed by hand. Install it once, enabling the timer by
its full path after the link:

```bash
sudo systemctl link /home/pi/code/totum/server/systemd/totum-update.service /home/pi/code/totum/server/systemd/totum-update.timer
sudo systemctl enable --now /home/pi/code/totum/server/systemd/totum-update.timer
systemctl list-timers totum-update.timer          # when it runs next
journalctl -u totum-update -n 40 --no-pager       # what it decided: "up to date", "newer than the Pi's", "busy: ...", "cannot read ..."
systemctl --failed                                 # totum-update here means a person is needed (see below)
```

**Once, after the timer's first deploy**, read that run (`journalctl -u totum-update --since today --no-pager`). The lines
between the quiet check after the build and "totum-fetch is replaced by 0.1.N" are `docker compose up -d`'s, and must hold
no `Building` line: the build is meant to happen in `docker compose build`, before that last quiet check. If `up -d` builds
as well, the check came before the build that mattered; report it rather than relying on the guard. (Reported for the
timer's first deploy, 0.1.1182 on 18 Dec 2026: the build ran in `docker compose build`, `up -d` showed no `Building`
line, and `/health` answered 13 s later.)

**To hold a release**, hold first and change the Pi only afterwards. Before rolling `totum-fetch` back by hand, say,
hold, so the timer does not put Latest straight back, and roll back only once no run is replacing the container:

```bash
sudo systemctl disable --now totum-update.timer      # 1. hold: the timer starts no new run
journalctl -u totum-update -n 5 --no-pager           # 2. is a run still going, and where?
# 3. not pasted: stopping the service is a separate decision, below
systemctl is-active totum-update.service             # 4. repeat until it says "inactive" or "failed"
# 5. then roll back, or deploy by hand
```

Step 1 is enough to stop a run already going, once the hold-aware scripts are on the Pi (below): it asks again before
its pull and again before `docker compose up -d`, so it stops at the next of those.

Step 3, stopping the service by hand (`sudo systemctl stop totum-update.service`; the deploy lock is released when it
dies), only ends a wait for quiet sooner. Run it **only** if the journal shows the run waiting for quiet ("busy: …",
"waiting 60s, then checking again"), and **never** once it has said "deploying 0.1.N: git pull, docker compose build,
…": the unit sets no `KillMode`, so a stop then can kill `docker compose up -d` in the middle of recreating the
container and leave `totum-fetch` down. Re-read the journal (step 2) immediately before the stop: a run that was
waiting can start deploying between the two.

Step 4: the unit is `Type=oneshot`, so `is-active` says `activating` while a run is going and `inactive` (or `failed`)
once it has ended; `activating` means wait. A run that is deploying either stops at its check before `up -d` or,
already past it, replaces the container ("totum-fetch is replaced by 0.1.N") and then waits for
`/health`, and may go back: let it end before rolling back, or the roll back and that replacement race.

**The automatic hold checks apply only once the hold-aware scripts are on the Pi.** The scripts run from the Pi's clone,
so they arrive with the timer's own pull of the first release that contains them (a deploy pulls `main` into that
clone); a run after that pull uses them. Until then the Pi's scripts do not ask, so `disable --now` stops only the
timer: a run already going finishes regardless, deploy included, and step 4 is the only wait that holds.

To resume, enable the timer again by its full path, since `disable` can remove the link as well:
`sudo systemctl enable --now /home/pi/code/totum/server/systemd/totum-update.timer`. A held run records nothing, so
after a hold longer than 6 hours the first run after resuming exits 10 if it meets a passing fault, once: the next
successful check clears it. With a busy record from before a hold longer than 48 hours, a busy run exits 14 until a
run finds the Pi idle. Stopping `totum-fetch`, or its container, does not stop the timer: the next run finds `/health`
down and, after its grace, fails.

Every part of an update obeys the hold, by asking `systemctl is-enabled totum-update.timer` (only the answer `enabled`
goes on; any other answer, or none in 10 s, goes no further). CI's kick (below) asks before it starts anything ("the
update timer is disabled, so updates are held; nothing started", exit 4, a warning on the run).
`update-to-latest.sh` asks once the clock check has passed, before it asks the Pi or GitHub, and again just before it
hands a release to `deploy-when-idle.sh`; held, it says "the update timer is disabled, so updates are held; nothing
deployed" and exits 0, recording no successful check (a hold is chosen, not a fault, so the unit does not fail however
long it lasts). On the timer's route, `deploy-when-idle.sh` asks again just before the pull and just before
`docker compose up -d` (exit 16, mapped to the same exit 0). A hold set while a run sits between the kick's check and
its start, or waits for quiet, is caught by one of these. What remains is a deploy already past its last check, in
the seconds between it and `docker compose up -d`: that replacement finishes, and the log says so ("…the last check,
just before docker compose up -d; a hold set after it does not stop this replacement"). If the answer cannot be read
(no answer, `enabled` with a failing exit, a timeout, no `systemctl`), nothing is deployed: the updater counts it as a
passing fault (exit 0, then exit 10 after 6 hours without a successful check) and `deploy-when-idle.sh` exits 17,
which the updater counts the same way. A deploy by hand never asks and is never held. `TOTUM_PI_KICK_ENABLED` only
switches CI's kick off; a hold does not need it.

**Recovery when `totum-fetch` is down.** Mostly it recovers by itself: once `/health` has given no answer for 30 minutes, or at
once when going back has failed, the updater asks GitHub and deploys a Latest that is newer than the release that is down. It
does so only when `/targets` gives no HTTP answer and docker says the container is gone, not running, or failing its own health
check. If Latest is not newer it exits 12 and a person is needed. By hand, the same thing with any release, through the lock and
with a way back:

```bash
cd ~/code/totum
TOTUM_SERVER_DOWN=1 TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/deploy-when-idle.sh 0.1.N
```

A `totum-fetch` stopped on purpose is started again by the next newer release: set a hold first (above).

If that refuses too, this override needs nothing from the scripts, with the release to run (Latest's number, or the one it ran,
such as `0.1.1182`, in place of `0.1.N`) as `TOTUM_VERSION`. It is the deploy's own two steps, `docker compose build` then
`docker compose up -d`, without the quiet check between them. The week is what lets it use the layers that are there already
(below); without it everything is made and downloaded again:

```bash
sudo systemctl stop totum-update.service                       # only if its journal shows a run waiting for quiet
cd ~/code/totum && git pull --ff-only -q origin main
cd server/totum-fetch && export TOTUM_VERSION=0.1.N
sudo --preserve-env=TOTUM_VERSION docker compose build --build-arg "PACKAGES_WEEK=$(date +%G-%V)"
sudo --preserve-env=TOTUM_VERSION docker compose up -d
curl -fsS http://127.0.0.1:8772/health                          # "version" should say 0.1.N
```

Use it only when the container is down: `curl -fsS http://127.0.0.1:8772/health` is refused (curl exit 7, "Failed to
connect"), or `sudo docker ps --filter name=totum-fetch` does not list `totum-fetch`. Never on a container that is up: it
skips the quiet check, the lock and the clone check, so `up -d` would recreate it and cut whatever is playing. When
the container is up and the guard still refuses (the targets or the logs unreadable), find out why instead.

The units are linked from the clone, so **a pull that changes a file in `server/systemd` needs `sudo systemctl
daemon-reload` on the Pi afterwards**, or systemd keeps running the old unit. That goes for a pull by hand and for the
updater's own: after every deploy, whatever it returned (a pull comes before the deploy's last quiet checks, so even a busy
result can follow one), it asks `systemctl show <every unit file in server/systemd> -p NeedDaemonReload --value` and, on a
`yes`, logs "the unit files changed; run sudo systemctl daemon-reload" with the units named. It never runs that itself; if
the question fails or times out it says so and carries on. Look for that line in the journal after a release that touched
the units.

`systemctl --failed` shows only the latest run: a run that passes clears it, so a fault that comes and goes can be gone from
there by the time you look. The journal keeps every run.

The unit fails at once (exit 4, or the deploy's 4, 7, 8, 11, 18, 19, 20 or 1) for what needs a person: `/health` answering a 404,
something that is not JSON, or a `version` that is not a release number (none at all, or a debug build: exit 4, judged
before GitHub is asked, and an "answered" mark on the down record is removed, keeping its time), GitHub's Latest tag
not a release number, GitHub answering a 403 or 404, no `curl`, Latest not saying prerelease false and draft false (as
JSON booleans), a clone off `main`, with changes or with unpushed commits, the targets or logs unreadable (docker
failing to run, say), a failed build, a build that never reported its release on `/health` (11), or a setting that is
not a whole number (2). It also fails at once (exit 13) when it cannot write its own records. A passing fault (curl
could not resolve, connect or finish; an HTTP 429 or 5xx from GitHub; GitHub answering something that is not JSON; a
failed fetch or pull; another deploy holding the lock; whether updates are held unreadable, above) exits 0,
**unless the last successful check (up to date, the Pi ahead, deployed, or the Pi busy, since it answered) is 6 hours old or
more**: then it exits 10 and the unit shows `failed`. The time of that check is one line in
`/home/pi/code/totum/.git/totum-update-last-ok`. A failed fetch or pull passes because that suits a network blip; a pull that
keeps failing for another reason (permissions on the clone, a full disk, auth, a rewritten `origin/main`) shows only through
that 6-hour rule, so read the pull's own words in the journal. **`/health` unreachable has a shorter grace**: it passes for 30
minutes from when it was first seen down (`TOTUM_HEALTH_GRACE_MINUTES`; the time is in
`/home/pi/code/totum/.git/totum-update-health-down`), then the run exits 12 unless a newer Latest can replace it (above). Runs come every 15 minutes plus a random delay of
up to 4, so a `totum-fetch` that dies shows as failed **about 30 to 60 minutes after it dies**, given the 15-minute timer and
its random delay (sooner when it died in a failed deploy, which starts the grace itself). The record is cleared only when
`/health` answers with a release number on **two runs in a row**: the first answer marks it "answered" (and that run
records no successful check),
and if `/health` is down again on the next run the grace still counts from the first time. That catches a container down on
alternate runs; one that is up for two runs in a row between falls (up, up, down) is not caught by this, and would need the
container's own restart count. So every run that reads `/health` then logs `totum-fetch restart-count=N` (`docker inspect -f
'{{.RestartCount}}'`, read-only, through `timeout -k 5 20` into a temporary file: 20 s is `TOTUM_DOCKER_TIMEOUT_SECONDS`
and the 5 s kill-after grace `TOTUM_KILL_AFTER_SECONDS`, both those defaults; so neither a wedged dockerd nor a docker left
behind by `sudo` can hold the run, never failing it; a hang says "restart count unreadable (timed out …)"): a count that
climbs between runs in the journal is that case. **The Pi busy counts as a good check, within a limit**: busy on every run, with no
deploy, for 48 hours (`TOTUM_BUSY_LIMIT_HOURS`; the first busy time is in `.git/totum-update-busy-since`, cleared by any other
good check, and by a deploy that replaced the container, healthy or not) exits 14, because something that long is more likely
the serving pattern matching lines it should not than real use. A record that is not digits, dated in the future or too large is said and reset to now; a record that cannot be written,
or does not hold what was written when read back, exits 13.
**Clock and boots:** the Pi boots with `fake-hwclock`, and `time-sync.target` does not wait for NTP there
(`systemd-time-wait-sync` is disabled), so each run first asks `timedatectl show -p NTPSynchronized --value` and, on anything
but `yes`, says "the clock is not synced yet", judges nothing and exits 0 (if `timedatectl` cannot answer, or does not
answer within 10 seconds, `TOTUM_SYSTEMD_TIMEOUT_SECONDS` under `timeout -k 5`, `TOTUM_KILL_AFTER_SECONDS`, it says so,
leaves the unsynced count as it was, and carries on). So that a clock that never syncs cannot hide everything for ever, the first
unsynced run records the **uptime** (not the clock, which is what cannot be trusted) in `/run/totum-update/unsynced-since`:
the unit's own `RuntimeDirectory=totum-update` (kept between runs by `RuntimeDirectoryPreserve=yes`, emptied by a boot), set
through `TOTUM_UNSYNCED_STATE=%t/totum-update/unsynced-since`. Run by hand, the script uses `$XDG_RUNTIME_DIR` or
`/run/user/<uid>` when writable, else a file beside the other records (an uptime larger than the current one then marks it as
from an earlier boot). Unsynced for **6 hours of uptime** (`TOTUM_UNSYNCED_LIMIT_HOURS`, at least 1) the
run exits 15, "the clock has not synced for N h …, nothing can be judged", and a synced run clears the record. A record older
than this boot (from `/proc/uptime`) is aged from the boot, so time powered off never counts: the first 6 hours after a boot
cannot fail with 10, and the 30-minute grace and the 48-hour busy limit start at the boot at the earliest. **The trade-off,
stated plainly:** a Pi that reboots more often than every 6 hours never reaches exit 10 or exit 15 (a boot starts the unsynced
count again), and one that reboots more often than every 30 minutes never reaches exit 12; the boot itself is in the journal (`journalctl --list-boots`), and the log line
"booted N min ago" on every run shows it.
To let a deploy by hand win over one the timer started that is still waiting, `sudo systemctl stop totum-update.service`
first.

**CI kicks it as soon as a release is promoted** (ADR 250, amendment of 18 Dec 2026). After `ci.yml` makes `v0.1.N` Latest,
its `kick-pi` job runs `ssh pi@<the Pi> kick 0.1.N` with a key whose only power is `tools/pi/kick-update.sh`: that script
accepts exactly `kick <release>`, starts `totum-update.service` without waiting (`sudo -n systemctl start --no-block`), and
refuses anything else. It starts nothing while the timer is not enabled (a hold, above), or when `systemctl is-enabled`
fails or takes longer than 10 s (`timeout -k 5`), so a hold fails safe; `sudo` is never run then. Its
`systemctl is-active` question (was a run already going?) has the same limit; if that one fails it says so and starts
the unit anyway, since `start` does nothing to a unit already running. The unit then decides as it does on the timer,
which stays as the backstop: a kick that fails shows as a warning on the run, never a failure. What it did:
`journalctl -t totum-kick`. Set it up once:

```bash
# On the laptop: a new key, used for nothing else (one key per forced command)
ssh-keygen -t ed25519 -N '' -C totum-pi-kick -f ~/totum-pi-kick
# On the Pi: append one line to ~pi/.ssh/authorized_keys (the public key from ~/totum-pi-kick.pub)
restrict,command="/home/pi/code/totum/tools/pi/kick-update.sh" ssh-ed25519 AAAA... totum-pi-kick
# On the laptop: the totum-pi environment, whose secrets only a job running for main may read
gh api -X PUT repos/dewijones92/totum/environments/totum-pi -F 'deployment_branch_policy[protected_branches]=false' -F 'deployment_branch_policy[custom_branch_policies]=true'
gh api -X POST repos/dewijones92/totum/environments/totum-pi/deployment-branch-policies -f name=main -f type=branch
# On the laptop: the private key into that environment, then switch it on
gh secret set TOTUM_PI_KICK_SSH_KEY --env totum-pi < ~/totum-pi-kick
gh variable set TOTUM_PI_KICK_ENABLED --body true
# Test it from the laptop with a real release number, the current Latest in place of 0.1.1182 ("0.1.N" is refused as
# not a release number): one line back, "started totum-update.service for 0.1.1182 ..." (or why it refused)
ssh -i ~/totum-pi-kick -o IdentitiesOnly=yes pi@<the Pi> kick 0.1.1182
ssh -i ~/totum-pi-kick -o IdentitiesOnly=yes pi@<the Pi> uptime     # must say "refused", proving the key runs nothing else
journalctl -t totum-kick -n 20 --no-pager                              # on the Pi
```

**What guards what.** The `kick-pi` job's own `if:` (a push to `main`) does not stop a branch pushed to this repo from
editing `ci.yml` to drop it; the environment's branch policy (the two `gh api` lines: `main` only) does, because GitHub then
refuses to start a job in `totum-pi` for any other branch, so its secrets never reach one. On the Pi, the key's only
limit is its forced command, which is the only thing the key can run: that `authorized_keys` line must never lose
`restrict,command=`.

**Preflight is a tripwire, not the control.** The control is that branch policy. Check 11 of `tools/ci/preflight.py`
catches the plain ways a job in `ci.yml` could reach the key (it must then run after `promote`, only on a push to `main`,
with the enable variable, `permissions: {}` and `environment: totum-pi`), so a mistake fails before it is pushed. It
follows nothing: it does not evaluate an environment given by an expression, expand a matrix, work out a secret name
computed in an expression, open a called workflow, or read any workflow file but `ci.yml`. What it can see but not
follow counts as reaching the key: an `environment` containing `${{`, a job with `uses:`, a bare `${{ secrets }}`, and any
job that mentions `totum-pi` as a word, in any case (`totum-pixel`, `xtotum-pi` and `_totum-pi` are not mentions). A
computed secret name in a job with none of those, a matrix feeding anything but the environment, and other workflow
files are not seen at all, so never weaken the branch policy on the strength of preflight passing.

The job also needs `PI_KNOWN_HOSTS` and `PI_HOST`, the same values Aerarium's deploy uses. Those are secrets of the
`aerarium-production` environment, not of the repository (checked on 18 Dec 2026), so a job in `totum-pi` cannot see them:
set both in `totum-pi` as well (`gh secret set PI_HOST --env totum-pi`, `gh secret set PI_KNOWN_HOSTS --env totum-pi <
known_hosts`). Without them the job warns "the totum-pi environment lacks …" and the timer carries on. Keep the private key out of
backups that leave the laptop, or delete `~/totum-pi-kick` once the secret is set: GitHub holds the copy that matters, and a
new key is two commands away.

The unit gives docker as `sudo --preserve-env=TOTUM_VERSION docker`: `/var/lib/totum-fetch/fetch.env` is root-only, so a plain
`docker compose` as `pi` fails with `open /var/lib/totum-fetch/fetch.env: permission denied`, and a plain `sudo docker` drops
`TOTUM_VERSION`, which compose then refuses. The same form works by hand, which is still the way to deploy a particular release
(or a prerelease) now, without waiting for the timer. Put the real release number, such as `0.1.1182`, in place of
`0.1.N`: the script refuses anything that is not three numbers.

```bash
cd ~/code/totum
TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/deploy-when-idle.sh 0.1.N   # wait for quiet, then deploy 0.1.N
TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/deploy-when-idle.sh --check # only say whether the Pi is quiet
TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/update-to-latest.sh         # what the timer does, once, now
```

A Pi deployed by hand ahead of Latest is left alone ("the Pi is ahead") until Latest passes it. `GET /health` carries `version`,
and the phone shows a banner when its release and the Pi's are 10 or more apart (one apart until 2026-12-12,
[ADR 240](../docs/adr/0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md)
section 8; this line said "more than one" until 2026-12-18). The tests are `python3 tools/pi/deploy_when_idle_test.py` and
`python3 tools/pi/update_to_latest_test.py`, with real docker `TOTUM_REAL_DOCKER=1 python3 tools/pi/go_back_docker_test.py`
(never on the Pi: it uses the container name `totum-fetch`), and for the kick `python3 tools/pi/kick_update_test.py` (fake `curl`, `docker`, `git`, `flock`, `sleep`, `python3` and deploy, plus a few
runs with the real `flock`; nothing on the machine is changed). The pull takes the tip of `main`, not the commit the release was built from, so the compose file and the image's
helpers can be newer than the release they are built with (inherited from ADR 235; open in ADR 250).

Each compose file pins its project `name:`, so the project (and `totum-audio`'s image) keeps its name whichever
directory it runs from. `updatepi.sh` finds these projects through docker's own labels and updates them weekly.

## Rules that bite

- **Recreate, never just start, anything in gluetun's netns.** `network_mode: container:gluetun` pins the
  container to gluetun's container ID; when gluetun is recreated (an update, a reboot) its passengers stay "Up"
  and serve nothing, and nginx answers 502. `reattach-passengers.sh` fixes that automatically, but only for a
  container whose compose labels point at a directory that exists, so after moving a project always recreate
  it from its new directory.
- **Probe `/torrents`, never `/echo`.** TorrServer once answered `/echo` in 5 ms for two days while `/torrents`
  (list and add) was deadlocked. The compose healthcheck and the watchdog both POST `{"action":"list"}`.
- **Prowlarr's `magnetUrl` carries its API key**; a result's real magnet is `guid`.

## Checking it from the Pi

```bash
# search
K=$(sudo grep -oP '(?<=<ApiKey>)[^<]+' /var/lib/prowlarr/config/config.xml)
sudo docker exec -e K="$K" nginx_dewi sh -c 'curl -s -H "X-Api-Key: $K" "http://prowlarr:9696/api/v1/search?query=big+buck+bunny&type=search"' | head -c 300
# FlareSolverr
sudo docker exec nginx_dewi curl -s http://flaresolverr:8191/
# TorrServer, the endpoint it exists for
sudo docker exec nginx_dewi curl -s -X POST -d '{"action":"list"}' http://gluetun:8090/torrents | head -c 300
# the watchdog
systemctl list-timers torrserver-watchdog.timer; journalctl -t torrserver-watchdog -n 5
```

The watchdog's and the warmer's units are symlinked from here into `/etc/systemd/system`
(`sudo systemctl link /home/pi/code/totum/server/torrserver/torrserver-watchdog.{service,timer}
/home/pi/code/totum/server/prowlarr/search-warmer.{service,timer}`, then
`sudo systemctl enable --now torrserver-watchdog.timer search-warmer.timer`).

Moved here from `dot-files` on 2026-10-23 ([ADR 85](../docs/adr/0085-the-pi-back-end-lives-in-this-repo.md)).

## Restarts keep the TV's place, and a film's sound is kept on disk (2026-12-04)

- **Stopping the container saves every target's place.** The JVM is PID 1 (`exec` in the image's `CMD`) and gets SIGTERM; a
  shutdown hook writes each deck's `target-<id>.json` within 8 s, and the compose file gives it `stop_grace_period: 20s`. A
  receiver that reads 0 (idle or asleep) no longer overwrites the place. Look for `saving for shutdown` in `docker logs
  totum-fetch` after a restart. A power cut still loses up to 5 s ([ADR 213](../docs/adr/0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md)).
- **A film cast to a TV has its sound kept in `/var/lib/totum-fetch/home/.totum/audio-cache`** (one folder per cast session,
  about 175 MB for 2 hours, removed when the session ends and swept at start). Set `TOTUM_AUDIO_CACHE_DIR=/media/totum-audio-cache`
  in `fetch.env` to put it on the media disk instead of the SD card; `TOTUM_AUDIO_CACHE_MB` (default 1024, `0` switches it off)
  and `TOTUM_AUDIO_CACHE_FREE_MB` (default 2048, the free space it must leave) bound it. ffmpeg for a cast runs at `nice -n 5`
  (`TOTUM_FFMPEG_NICE`, `off` to remove). Needs a rebuild with a release that contains it
  ([ADR 156](../docs/adr/0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md)).

## A pinned ARP entry for each wake-on-LAN TV (2026-11-27)

A sleeping TV does not answer ARP, and the wake packet a container sends never leaves Docker, so a cold wake needs a
permanent ARP entry for the TV on the Pi **host**. `server/systemd/totum-tv-arp.service` is a oneshot that, at boot,
reads every `name=address@mac` entry in `TOTUM_CAST_TARGETS` from `/var/lib/totum-fetch/fetch.env` (root-only, which is why
a unit and not `pi` runs it) and runs `ip neigh replace <address> lladdr <mac> nud permanent dev <the route's device,
else eth0>` for each; entries with no `@mac` are skipped and named in the journal. Install it once:

```bash
sudo systemctl link /home/pi/code/totum/server/systemd/totum-tv-arp.service
sudo systemctl enable --now totum-tv-arp.service
journalctl -u totum-tv-arp -n 20 --no-pager   # "pinned 192.168.0.219 -> 20:28:... on eth0"
ip neigh show 192.168.0.219                    # ... lladdr 20:28:... PERMANENT
```

After a change to `TOTUM_CAST_TARGETS`, run `sudo systemctl restart totum-tv-arp.service`. The unit's own test is
`python3 server/systemd/totum_tv_arp_test.py` (a fake `ip`; nothing is changed on the machine that runs it).

## The Bluetooth link of a speaker, measured on the host (2026-11-27)

The `totum-fetch` container cannot read a Bluetooth link's quality: `hcitool` is installed there but its network namespace sees no HCI
device (`hcitool con` and `hcitool dev` list nothing), and BlueZ's D-Bus `RSSI` is empty for a connected speaker. The host can:
`hcitool rssi|lq|tpl <mac>` work as `pi`. `server/systemd/totum-bt-link.service` runs `totum-bt-link.sh` as `pi`, which every 15 s writes
`at=<epoch> rssi=<n> lq=<n> tx=<n>` for each connected device to `/var/lib/totum-fetch/home/.totum/bt-link/<MAC with _>.txt` (the
container sees it as `/home/totum/.totum/bt-link/`; `TOTUM_BT_LINK_DIR` moves it for both). While a speaker plays, the deck logs one line per 30 s
with those numbers, mpv's underruns and the keep-awake reconnects ([ADR 191](../docs/adr/0191-casts-from-the-pi-carry-captions-and-a-speakers-bluetooth-link-is-measured.md)). Install once:

```bash
sudo systemctl link /home/pi/code/totum/server/systemd/totum-bt-link.service
sudo systemctl enable --now totum-bt-link.service
ls -l /var/lib/totum-fetch/home/.totum/bt-link/ && cat /var/lib/totum-fetch/home/.totum/bt-link/*.txt
journalctl -u totum-bt-link -n 5 --no-pager
```

The test is `python3 server/systemd/totum_bt_link_test.py` (a fake `hcitool`). Reading the line in a report: `rssi` is hcitool's, 0 inside the
receiver's best range and more negative the further out; `lq` is 255 at best; underruns that arrive with a falling `rssi` or a low `lq` point at
range, underruns with a steady strong link point at the Pi's load or the stream instead.

## The cast relay route (hand-managed, 2026-10-31)

`/var/lib/totum-auth/snippets/totum-guard.partial` (root, not in git, mounted into nginx) carries, after the guard,
a `location ~ "^/cast/(c/[0-9a-f]{16}/.*)$"` with `auth_request off` that proxies to `http://192.168.0.19:18766/$1`,
the `wg-home` relay to a phone on the VPN (dot-files ADR 7; Totum ADR 68). A TV cannot send the token, so only
per-session cast paths pass. A backup of the snippet before the change is beside it (`.bak-2026-10-31`). Edit it in
place (nginx pins the file's inode), `docker exec nginx_dewi nginx -t`, then `nginx -s reload`.

The same route carries the PC screen page when the phone is on the tunnel: the phone serves it at `/cast/c/<16 hex>/screen` (a session
derived from the screen key, [ADR 221](../docs/adr/0221-the-pc-screen-page-is-served-under-the-relays-session-path.md)), so the page opens in
a PC browser with no token. The page and its long poll depend on the location keeping `$is_args$args` (the key and the poll cursor are in the
query) and on no method limit (the goodbye beacon is a POST); keep both when editing it.


## Casting away from home: the public gate (2026-11-27, ADR 182)

`totum-fetch` can open a second listener, **8773**, that serves only `/cast-out/<64 hex>/<file>` (a cast session's own files), so a friend's
Chromecast can fetch a cast the Pi built. It is off unless `fetch.env` has `TOTUM_CAST_PUBLIC_BASE=https://totum.<home>/cast-out` (the
phone's home-server host, scheme https; `TOTUM_CAST_PUBLIC_PORT` moves it). The compose file publishes nothing for it: nginx reaches
`totum-fetch:8773` over `bin_private`. The phone mints a link with `POST /fetch/cast-out/session` behind the device token and ends it with
`DELETE /fetch/cast-out/session?id=<session id>`; the Pi's `8771` also answers `GET /lan-check` (`totum-home`) so a phone can tell it is on the
home network. The nginx patch, the snippet and the steps are in `tools/handoff/cast-out/`; the snippet goes into the same hand-managed
`totum-guard.partial` as the cast relay above, after it, and follows the same edit-in-place rule.

## Resume sync, the phone inbox and overnight summaries (2026-12-11, ADR 235)

Three more route families on `totum-fetch`, all behind the same `X-Totum-Token` as the rest of `/fetch/` (nothing new for nginx if it
already passes `/fetch/` through; **not checked on the Pi**):

- `GET|POST /jellyfin/progress`: a phone's resume points against the Jellyfin user named by `TOTUM_JELLYFIN_USER` (or the only enabled
  user). Several enabled users and no name means the route answers that it cannot choose, and the log says so (`jellyfin-progress`).
- `GET /inbox`, `POST /inbox/send`, `POST /inbox/ack`: items passed between the owner's phones. State is `phone-inbox/inbox.json` under the
  data directory; messages wait until acked, 30 days and 200 per phone at most. Back it up with the rest of the data directory or lose
  only what was in flight.
- `PUT /digest/candidates`, `GET /digest/ready`, `POST /digest/now`: the overnight TL;DR job (`presummaries/` under the data
  directory). It runs 02:00 to 06:00 local time, 3 summaries a night, Haiku only, caller `presummary`. **`TOTUM_PRESUMMARY=off` stops the
  job** (the routes stay up). The phone switch "Summaries ready overnight" is off by default; do not switch it on until the dry runs in
  ADR 235 are recorded (`tools/ai-dry-runs/presummary_run.py`).

## The shared playlists (2026-12-26, ADR 296)

`POST /playlists/sync` on `totum-fetch`, behind the same `X-Totum-Token` as the rest of `/fetch/`. State is `playlists/shared.json` under the
data directory, with a copy of each of the last seven days beside it (`before-<day>.json`), so the data directory's backup covers it. Putting an
older file back loses nothing: stop the container, replace the file, start it, and each device says again what it has. Look for
`[playlists] dewidebug heard` in `docker logs totum-fetch`; it says how many, never which.

## What is known about the signed-in devices (2026-12-29, ADR 341)

`POST /devices`, `/devices/tell` and `/devices/forget` on `totum-fetch`, behind the same `X-Totum-Token`. State is
`devices/known.json` under the data directory (600): the last facts each device told, among them its address at home. `totum-auth`
stays the only list of who is signed in. Look for `[devices] dewidebug` in `docker logs totum-fetch`; it says how many, never what.

## Letters between a phone and a device it controls (2026-12-29, ADR 344)

`POST /family/ask`, `/family/listen`, `/family/answer`, `/family/tell` and `/family/look` on `totum-fetch`, behind the same `X-Totum-Token`.
Nothing is written to disk: a restart forgets it all, and each device tells again what it plays. The bodies are sealed for the two devices, so
nothing here can read them. Look for `[family] dewidebug` in `docker logs totum-fetch`; it says between whom, how much and what came of it.
A device waits up to 45 seconds in `/family/listen`, and no request is over 900 KB. A web server in front has to allow both.
