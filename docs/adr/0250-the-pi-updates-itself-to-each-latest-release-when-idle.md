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
  up to 4 minutes, the 4-hour start timeout and the lock path are Claude's call. Decision 6, the 60-minute wait in the unit,
  the exit-0 treatment of passing faults and the prerelease and leading-zero refusals come from the Sonnet review of PR #69
  (relayed by the orchestrator the same day); how each is built (the lock in the deploy script, not the updater; exit codes
  4, 5, 6 and 75; the shared `releases.sh`) is Claude's call.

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
   - reads the Pi's release from `GET 127.0.0.1:8772/health` (`version`; the loopback listener of ADR 158, no token);
   - reads the newest **Latest** release from `https://api.github.com/repos/dewijones92/totum/releases/latest` (`tag_name`,
     `v` stripped): the stable channel of ADR 202, with no credentials and the User-Agent `totum-pi-updater` (GitHub allows 60
     unauthenticated requests an hour from one address; the timer makes 4). An answer saying `"prerelease": true` or
     `"draft": true` is refused by name, although `releases/latest` should never return one;
   - takes a release number to be three parts, each `0` or 1 to 9 digits with no leading zero (`0|[1-9][0-9]{0,8}`), so
     `0.1.01131` or a ten-digit part is "not a release number" rather than compared as something it may not mean;
   - compares the two part by part as numbers (so 0.1.1130 is newer than 0.1.999, and 0.2.1 newer than 0.1.1130), and when
     Latest is newer runs `deploy-when-idle.sh <latest>` with `TOTUM_ONLY_IF_PI_OLDER=1` (decision 6);
   - otherwise says why nothing happened, with both values: up to date, the Pi ahead (a release deployed by hand from a
     prerelease), or why a value could not be read;
   - exits **0** for every outcome that is normal or passes by itself: deployed, up to date, the Pi ahead, another deploy
     holding the lock (75 from the deploy), the Pi staying busy (3), the Pi no longer older at the build (5), and the
     transient faults (GitHub unreachable, rate-limited or answering something not JSON; `/health` unreachable, as during a
     rebuild or at boot; the Pi's release unreadable just before the build, 6). It exits **4** for what needs a person: a
     release that is not a release number (the Pi's or GitHub's), `/health` answering something that is not JSON, GitHub
     calling Latest a prerelease or a draft, and, passed on from the deploy, a clone off `main` or with changes. **Any other
     exit** of `deploy-when-idle.sh` (a failed pull or build) is passed on. So `systemctl --failed` shows a real fault, never
     a long film or a GitHub outage;
   - takes every command from the environment (`TOTUM_CURL`, `TOTUM_PYTHON`, `TOTUM_DEPLOY`), as `deploy-when-idle.sh` does,
     so it is tested with fakes. The release-number rules (read from JSON, is it a release number, which is newer) live once,
     in `tools/pi/releases.sh`, which both scripts source.
2. **`server/systemd/totum-update.service`** (oneshot, `User=pi`, `WorkingDirectory=/home/pi/code/totum`, `ExecStart` from the
   Pi's clone as `totum-tv-arp.service` does) with `Environment="TOTUM_DOCKER=sudo --preserve-env=TOTUM_VERSION docker"`,
   `Environment=TOTUM_MAX_WAIT_MINUTES=60` (the timer tries again 15 minutes later anyway, so a longer wait buys nothing; by
   hand the wait stays 180) and `TimeoutStartSec=4h`, well over the 60-minute wait plus a pull and a build, so systemd never
   kills a run that is still waiting or building; the unit test reads both values from the unit and asserts the margin. No
   `RemainAfterExit` (the trap `torrserver-watchdog.service` records) and no `[Install]`: the timer starts it.
3. **`server/systemd/totum-update.timer`**: `OnCalendar=*:0/15`, `RandomizedDelaySec=4min`, `Persistent=true` (a run missed
   while the Pi was off happens at boot). systemd does not start a unit that is still running; the deploy lock (decision 6)
   covers a deploy by hand at the same time as the timer's.
4. **The idle guard no longer counts the configured line.** `deploy-when-idle.sh` drops lines matching
   `^\[cast-target\] configured [0-9]+ cast target` (`TOTUM_NOT_SERVED_PATTERN`) before it applies the served pattern, which is
   otherwise unchanged and as over-inclusive as ADR 235 wants: any other `[cast-target]` line still counts as busy. The quiet
   line says how many configured lines it left out.
5. **The by-hand route stays** and now works as written: `server/README.md` gives
   `TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/deploy-when-idle.sh 0.1.N`, for a particular release or a
   prerelease without waiting for the timer. The script itself still holds no timer or cron (its test still asserts that); the
   timer lives in the unit.
6. **One lock, one clone check and one late re-check, all in `deploy-when-idle.sh`**, so the timer's route and the hand route
   both get them (added after the Sonnet review of PR #69, the same day):
   - **The lock.** A deploy (never `--check`) takes `flock -n -E 75` on `/tmp/totum-deploy.lock` (`TOTUM_DEPLOY_LOCK`) on fd 9
     before it checks anything and holds it until it exits, through the wait, the pull and the build. A second deploy, by hand
     or from the timer, says "another deploy holds …", deploys nothing and exits 75 (the updater turns that into 0). A broken
     `flock` exits 1 and is never mistaken for a held lock. The updater takes no lock of its own: an earlier draft did, which
     left the hand route unlocked and would have deadlocked had the deploy also locked. Every child (`curl`, `docker`, `git`,
     `python3`, `sleep`) runs with `9>&-`, so a process it leaves behind (a detached `git gc`, say) cannot keep the lock
     after the deploy ends. **It does not cover** a `docker compose up` typed by hand without the script, `updatepi.sh`, or a
     second clone with a different `TOTUM_DEPLOY_LOCK`.
   - **The clone check.** Before the wait and again just before the pull, `git symbolic-ref --short HEAD` must say `main` and
     `git status --porcelain --untracked-files=no` must be empty. Otherwise it logs both values, deploys nothing and exits 4.
     Untracked files (a local `.env`, say) do not count.
   - **The re-check.** With `TOTUM_ONLY_IF_PI_OLDER=1` (the updater sets it; a plain hand deploy does not), it reads
     `/health` again after the pull, just before `docker compose up`: if the Pi now runs the same release or a newer one (one
     deployed by hand while this one waited), it deploys nothing and exits 5; if `/health` cannot be read or its `version` is
     not a release number, it deploys nothing and exits 6. This closes the case the review found: the timer sees 1076 < 1130
     and waits, a prerelease 1135 is deployed by hand meanwhile, and the timer would have built 1130 over it.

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
- `git pull` runs in the Pi's clone on every deploy (as it did by hand), so the clone must stay clean and on `main`; the
  clone check (decision 6) now refuses to deploy otherwise, and the unit shows `failed` until a person tidies the clone.
- **Open, inherited from ADR 235:** the pull takes the tip of `main`, not the commit the release was built from. The image is
  labelled with the release (`TOTUM_VERSION`) but its Dockerfile, compose file and helper scripts are whatever `main` holds at
  that moment, which can be newer than the release. Not fixed here; checking out the release tag instead would change the
  hand route too and needs its own decision.
- A deploy by hand while the timer's run is waiting for quiet is refused by the lock ("another deploy holds …"). To let the
  hand one win, stop the service first (`server/README.md` says how).
- What it decided is in `journalctl -u totum-update` (one line per decision, with both releases). Nothing here was run on the
  Pi; the scripts are tested with fakes (`tools/pi/update_to_latest_test.py`, `tools/pi/deploy_when_idle_test.py`, in CI and in
  preflight).
