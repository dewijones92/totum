---
title: The Pi goes back to its last healthy release when an update is not healthy
kind: adr
status: accepted
updated: 2026-12-26
---

# 267. The Pi goes back to its last healthy release when an update is not healthy

- Status: Accepted
- Date: 2026-12-24
- Extends: [ADR 250](0250-the-pi-updates-itself-to-each-latest-release-when-idle.md), whose "No rollback" and whose exit 7
  on a server that is down it supersedes. Its lock, quiet checks, clean clone, hold and timeouts are unchanged
- Source: the "PR status and agent loop" thread, 2026-12-24, working for Dewi, who is away until about 14 January 2027 with
  only a phone and will review the decisions later. The thread set what it should do; every detail below is Claude's call

## Context

When a new release did not report itself on `/health` in time, `deploy-when-idle.sh` exited 11 and left it like that. The
idle guard then could not read `/targets` from the dead server, so every later run stopped at exit 7, and the updater never
got as far as asking GitHub. A fixed release could not help. Only a person on the Pi could.

## Decision

All of it is in `tools/pi/deploy-when-idle.sh`, `update-to-latest.sh` and `releases.sh`. The records are files named
`totum-update-…` in the clone's `.git`, beside the ones ADR 250 made.

1. **Remember before the build.** After the pull and its quiet check, the script asks `/health` which release answers. It
   tags that container's image `totum-fetch:previous` and writes `previous`: the release, the image id and the compose file.
   One tag that moves keeps one image, and `docker image prune` leaves a tagged image alone. `prune -a` does not, but that
   only matters in the minutes between a replacement and its health check.
   - **If it cannot be remembered** (a full disk, docker not answering), nothing is built or replaced: exit 20. A working
     server without a way back is worth more than a new release without one, and the unit shows it.
   - A server that is down is not remembered. What was remembered earlier stays.
   - **`/targets` answers but `/health` does not** (a busy Pi can miss one request): it asks three times, 5 seconds apart.
     On the timer's route it then stops, exit 20, as a live server would be replaced with no fresh way back. A deploy by
     hand says so and goes on: that is how a person replaces a server whose `/health` is broken for good.
2. **Go back when the new release is not healthy**, or `docker compose up` fails: tag the remembered image with its own
   release again, `docker compose -f previous --project-directory … up -d --no-build --force-recreate`, and wait for its
   `/health` as for any release. No build, no network, no git. **18**: it went back and answers. **19**: that failed too.
   With nothing remembered it stays 11 (or 8), as before. If the old container still answers after a failed `up`, it is left
   as it is. If a target is playing through the new release although its `/health` is wrong, it is left alone (11).
3. **A bad release gets one more try, 6 hours after it failed, then none.** It is noted in `bad-release`; the updater says
   "skipping" and takes the next newer Latest at once.
   - *Why one retry:* the cause can pass. The container updates yt-dlp from the network before the server starts, so a slow
     network looks like a bad release, and so does a full disk. With nobody merging for a while, no newer release would come
     to the rescue.
   - *Why only one, and late:* each try takes the server away for five minutes or more.
   - A deploy that replaced the container ends the updater's "busy since" count, healthy or not. The skip can last for days,
     and an old count would make one busy moment later look like 48 hours of it (exit 14).
   - Skipping exits 18, not 0. `systemctl --failed` shows only the last run, so a 0 a quarter of an hour later would hide it.
4. **Down is not the same as unreadable.** The updater used to stop at an unreachable `/health` (exit 12 after 30 minutes).
   Now, once that grace is over, it asks GitHub and hands over a release that is newer than the container that is down, with
   `TOTUM_SERVER_DOWN=1`. The deploy script checks for itself, each time it checks for quiet, and two things must agree:
   - `/targets` gives **no HTTP answer** (refused, timed out, empty or cut off), and
   - **docker** says the container is absent or not running, or its own health check, which asks another port from
     inside, says `unhealthy` or `starting`. Then the logs must also show nothing served in the last 10 minutes.

   An HTTP error, a list that cannot be read, logs that cannot be read, or a container docker calls healthy is still exit 7.
   Without `TOTUM_SERVER_DOWN=1` nothing about the guard has changed. Not covered: a server so stuck that both ports are
   silent for half an hour while a speaker plays on without a log line. It would be replaced.
5. **The previous version is the image and the compose file it came up with**, not the image alone. The pull has already
   changed the clone's file, and that change may be what broke. Each release that proves healthy leaves a copy in
   `good-compose`. The first time there is none, and the clone's file from before the pull is used; that is the right one
   unless an earlier run pulled and then found the Pi busy. The clone itself is never moved back, so the next pull works.
6. **A run that is killed is finished by the next one.** `pending` is written just before `up -d` and removed once the
   release is proved or gone back from. The updater hands it to `deploy-when-idle.sh --finish` before anything else: it waits
   for the new release if going back had not begun, and otherwise goes back. After an exit 19 it stays, so every run tries
   again; the same run also looks for a newer release, without waiting for the grace.
7. **A pull cannot change a script that is running.** It worked before by luck: git writes a new file, so the shell kept the
   old one open. Both scripts are now one `{ … }` group that the shell reads whole before it runs a line.
8. **The phone says it**, with no change to the app: the updater writes `pi-went-back.txt` into the server's data folder
   (where `totum-bt-link` already writes), and the server that runs again adds it to the problems in its job list, which the
   phone shows as a banner and a notification. A note that names another release than the one running is ignored. A server
   from before this change does not know the note, so the first time only the journal and `systemctl --failed` say it.

## Data on disk

The new release may have written to `/var/lib/totum-fetch/home` before it was taken away. Nothing is restored.

- **Safe:** a file the older release cannot read is kept aside, never overwritten, and a download list is read row by row
  ([ADR 213](0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md)).
- **Not safe:** a row or a field that only the newer release knows is dropped the next time the older one saves. A change
  that moves or reshapes stored data must keep the previous release able to read it.

## What it does not do

- **It did not remove old images** until 26 December 2026 (below). Each release left a `totum-fetch:0.1.N` image behind, and
  nothing on the Pi cleared them.
- **It does not go back from a release that was healthy and dies later.** That is exit 12, and a newer release may replace it.
- **A hold still stops everything**, going back included: somebody is at work there.
- **The first deploy that brings these scripts runs the old one.** Nothing has to be done by hand on the Pi. If that very
  release does not start, the new scripts are already in the clone, and a newer release can replace it.
- A container stopped on purpose is started again by the next newer release, after 30 minutes. Set a hold first.

## Amended 26 December 2026: a release adds only its own layer

The Pi's disk was 99% full. 71 images `totum-fetch:0.1.N` were kept, one for each release since 9 December, and nine layers
in each belonged to it alone: about 0.9 GB by the layers' sizes. The cause was the order in `server/totum-cli/Dockerfile`:
`ARG TOTUM_VERSION` came before the system packages, so docker made and downloaded all of them again for each release.

- **The release comes last.** `totum-fetch` and `ai-service` share one base (Java, `curl`, `node`, the user), then each adds
  its own packages, then `get-cli.sh` puts in the command-line tool. A new release makes that one layer, about 18 MB.
- **The system packages are made anew once a week.** A layer that never changes never gets a security update. The deploy
  script gives docker the week as the build argument `PACKAGES_WEEK`. Per release was what filled the disk; per month would
  leave a known hole open for longer. A new `eclipse-temurin:21-jre` also makes everything anew, as before.
  A build argument, not an environment variable: the unit runs docker through `sudo --preserve-env=TOTUM_VERSION`, which
  drops any other variable, and a changed unit file needs a person on the Pi.
- **`yt-dlp` in the image can be a week old.** It does not matter while there is a network: the container updates it each time
  it starts, as it did before.
- CI's "Ship check" builds two releases of both images and fails unless they differ in exactly one layer, and unless another
  week makes the packages anew.

## Amended 26 December 2026: old images are removed after a good update

`deploy-when-idle.sh` does it, not the updater, so that a deploy by hand tidies up too and the deploy lock is still held.

- **When:** only after a release has answered on `/health` with its own number and its `pending` record is gone. Never after a
  failed build, a failed start or a going back, and never when nothing is remembered to go back to.
- **What stays:** the release that runs, the remembered one (by the record and by `totum-fetch:previous`, however old it is),
  the two newest of the rest, and any image that a container uses, stopped ones too. So four releases as a rule, and a fifth
  removes one. The two are for going back by hand past a release that turns out bad later.
- **How:** `docker image rm totum-fetch:<release>`, one at a time, oldest first. Only that name, only release numbers older
  than the one running. No force and no `prune`, so another project's image is never touched. If docker's lists cannot be read,
  nothing is removed. If docker refuses one, it is said and the next one goes.
- **It stops when something plays.** Deleting many thousands of small files can make a film stutter on the Pi, and the first
  run has a big pile. It looks before each image; the rest goes after the next good update. The wait before an update takes
  any `[cast]`, `[cast-out]` or `[cast-target]` line for serving, and the new release has just written such lines while it
  started. So here only `/targets` counts (a device plays or starts), and lines about something being sent: a file, a Jellyfin
  stream, or a cast away from home.
- **It is said** for each image: which of how many, and the free space before and after. The exit stays 0 whatever happens here.
- **The room comes back at once.** On the Pi a separate builder (`docker-container` driver) makes the images and keeps its
  cache for itself, so a removed image shares its layers with no cache (looked at on 26 December 2026). With docker's own
  builder the room would come back only once docker clears its cache.
- **The build cache is left alone** (11 GB that day). Other projects on the Pi use the same builder, and a limit on it would
  be theirs too: Dewi's to decide. It grows by far less now that a release makes one small layer.
- `ai-service` images are not touched: a person builds those, seldom.

## Tests

`deploy_when_idle_test.py` and `update_to_latest_test.py` (stand-ins), and `go_back_docker_test.py`: real docker and git on a
small stand-in image, in the "Pi update" workflow. `PiWentBackTest` for the phone's line. Not checked: the Pi itself, its
docker and compose versions, docker through `sudo`, and how `updatepi.sh` treats a container whose compose file is the
remembered one.
