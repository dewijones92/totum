---
title: The Pi updates itself to each Latest release when it is idle
kind: adr
status: accepted
updated: 2026-12-18
---

# 250. The Pi updates itself to each Latest release when it is idle

- Status: Accepted
- Date: 2026-12-18
- Supersedes: the "run by hand … no timer" part of [ADR 235](0235-the-pi-and-phone-say-when-they-drift-and-share-resume-pre-summaries-and-an-inbox.md)
  section 1 (the idle guard itself stays)
- Extends: [ADR 202](0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md)
  (the two release channels: the Pi follows the stable one), [ADR 85](0085-the-pi-back-end-lives-in-this-repo.md) (the Pi's
  back end and its units live in this repo)
- Source: Dewi, 2026-12-18 (relayed by the orchestrator), choosing a pull-based timer after a push from CI and blue/green had
  been discussed and rejected: *"1 ok then"*. The script's shape, the exit codes, the 15-minute interval with a random delay of
  up to 4 minutes, the 4-hour start timeout and the lock path are Claude's call.

## Context

ADR 235 made `tools/pi/deploy-when-idle.sh` a by-hand tool: "run by hand on the Pi; it has no timer, no cron and no service".
That default was the builder's call, never Dewi's, and nobody remembered to run it. By 18 December 2026 the Pi's `totum-fetch`
sat on 0.1.1076 while the phone was on 0.1.1130, 54 releases apart, so every phone feature that needs a newer Pi route was
quietly missing.

The same night's deploy by hand found two more faults:

- **The documented command did not work on the Pi.** `deploy-when-idle.sh` runs `docker compose` as `pi`, and compose reads
  `/var/lib/totum-fetch/fetch.env`, which is root-only: `open /var/lib/totum-fetch/fetch.env: permission denied`.
  `TOTUM_DOCKER="sudo docker"` failed too, because sudo drops `TOTUM_VERSION` and compose refuses to build without it.
  `TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker"` worked.
- **The idle guard counted a startup line as serving.** Its served pattern is deliberately over-inclusive (any `[cast-target]`
  line), and `totum serve` logs `[cast-target] configured 3 cast target(s): …` when it starts and again about every 30 minutes
  (`LogOnChange` repeats an unchanged line with `[unchanged: seen N more time(s) …]`), while nothing plays. That kept the Pi
  "busy" and delayed the deploy.

Options weighed with Dewi:

- **CI pushes the release to the Pi.** GitHub cannot reach the Pi. Opening SSH to it, or running a self-hosted runner for a
  public repo (any fork's pull request could run code on it), was rejected.
- **Blue/green** (a second `totum-fetch` started beside the first, traffic switched over). Rejected: the Pi has not got the
  RAM for two, and two copies would fight over the Bluetooth speakers and the TVs.
- **The Pi pulls** (chosen): a timer on the Pi asks GitHub whether there is a newer Latest release, and deploys it through the
  existing idle guard, so it never cuts off something playing.

## Decision

1. **`tools/pi/update-to-latest.sh`** (POSIX sh, beside `deploy-when-idle.sh`, the same `say` log style). It:
   - takes a `flock` on `/tmp/totum-update.lock` (`TOTUM_UPDATE_LOCK`), with `-n -E 75`, so a second run while one waits for
     quiet says "another update is already running" and exits 0, and a broken `flock` is not mistaken for a held lock;
   - reads the Pi's release from `GET 127.0.0.1:8772/health` (`version`; the loopback listener of ADR 158, no token);
   - reads the newest **Latest** release from `https://api.github.com/repos/dewijones92/totum/releases/latest` (`tag_name`,
     `v` stripped): the stable channel of ADR 202, never a prerelease, with no credentials and the User-Agent
     `totum-pi-updater` (GitHub allows 60 unauthenticated requests an hour from one address; the timer makes 4);
   - compares the two as three numbers, part by part (so 0.1.1130 is newer than 0.1.999), and when Latest is newer runs
     `deploy-when-idle.sh <latest>`;
   - otherwise says why nothing happened, with both values: up to date, the Pi ahead (a release deployed by hand from a
     prerelease), GitHub unreachable or not JSON, `/health` unreachable or not JSON, or a version that is not three numbers (an
     older build with no `version`, a debug `0.1.0-dev`);
   - exits 0 for every outcome that is normal (deployed, up to date, Pi ahead, lock held, and the deploy giving up because the
     Pi stayed busy, its exit 3), 4 when a release could not be read or compared, and passes any other exit of
     `deploy-when-idle.sh` on, so `systemctl --failed` shows a real fault and not a long film;
   - takes every command from the environment (`TOTUM_CURL`, `TOTUM_PYTHON`, `TOTUM_FLOCK`, `TOTUM_DEPLOY`), as
     `deploy-when-idle.sh` does, so it is tested with fakes.
2. **`server/systemd/totum-update.service`** (oneshot, `User=pi`, `WorkingDirectory=/home/pi/code/totum`, `ExecStart` from the
   Pi's clone as `totum-tv-arp.service` does) with `Environment="TOTUM_DOCKER=sudo --preserve-env=TOTUM_VERSION docker"` and
   `TimeoutStartSec=4h`, longer than the idle guard's 180-minute wait plus a build, so systemd never kills a run that is still
   waiting for quiet. No `RemainAfterExit` (the trap `torrserver-watchdog.service` records) and no `[Install]`: the timer starts
   it.
3. **`server/systemd/totum-update.timer`**: `OnCalendar=*:0/15`, `RandomizedDelaySec=4min`, `Persistent=true` (a run missed
   while the Pi was off happens at boot). systemd does not start a unit that is still running, and the `flock` covers a run by
   hand at the same time as the timer's.
4. **The idle guard no longer counts the configured line.** `deploy-when-idle.sh` drops lines matching
   `^\[cast-target\] configured [0-9]+ cast target` (`TOTUM_NOT_SERVED_PATTERN`) before it applies the served pattern, which is
   otherwise unchanged and as over-inclusive as ADR 235 wants: any other `[cast-target]` line still counts as busy. The quiet
   line says how many configured lines it left out.
5. **The by-hand route stays** and now works as written: `server/README.md` gives
   `TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/deploy-when-idle.sh 0.1.N`, for a particular release or a
   prerelease without waiting for the timer. The script itself still holds no timer or cron (its test still asserts that); the
   timer lives in the unit.

## What it does not do

- **No prereleases.** The Pi follows Latest, like the Pixel 7. A prerelease reaches the Pi only by hand; after that the timer
  leaves the Pi alone ("the Pi is ahead") until Latest passes it.
- **Only `totum-fetch`.** `ai-service`, `totum-auth`, TorrServer, Prowlarr and the rest are still deployed by hand as
  `server/README.md` says, and `updatepi.sh` still updates their images weekly.
- **No rollback.** A Latest release that breaks the Pi stays until a newer one, or a release deployed by hand.
- **No push to the phone.** The phone's drift banner (ADR 235, ADR 240) is unchanged; it should simply stop showing.

## Consequences

- The Pi is at most about 20 minutes plus the time to quiet behind each Latest release, so a phone and its Pi stay within a
  release or two of each other on the stable channel, and the drift banner should not appear on the Pixel 7.
- A deploy needs `pi` to run `sudo` without a password prompt, as Raspberry Pi OS gives `pi` by default. **Not checked on the
  Pi**: if `sudo` asks, the journal says `docker compose exited 1` with sudo's message above it.
- `git pull` runs in the Pi's clone on every deploy (as it did by hand), so the clone must stay clean and on `main`.
- What it decided is in `journalctl -u totum-update` (one line per decision, with both releases). Nothing here was run on the
  Pi; the scripts are tested with fakes (`tools/pi/update_to_latest_test.py`, `tools/pi/deploy_when_idle_test.py`, in CI and in
  preflight).
