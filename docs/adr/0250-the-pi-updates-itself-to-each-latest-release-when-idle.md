---
title: The Pi updates itself to each Latest release when it is idle
kind: adr
status: accepted
updated: 2026-12-26
---

# 250. The Pi updates itself to each Latest release when it is idle

- Status: Accepted; "No rollback" and exit 7 on a server that is down superseded by [ADR 267](0267-the-pi-goes-back-to-its-last-healthy-release-when-an-update-is-not-healthy.md) (2026-12-24)
- Date: 2026-12-18
- Supersedes: the "run by hand … no timer" part of [ADR 235](0235-the-pi-and-phone-say-when-they-drift-and-share-resume-pre-summaries-and-an-inbox.md)
  section 1 (the idle guard itself stays)
- Extends: [ADR 202](0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md)
  (the two release channels: the Pi follows the stable one), [ADR 85](0085-the-pi-back-end-lives-in-this-repo.md) (the Pi's
  back end and its units live in this repo)
- Source: Dewi, 2026-12-18 (relayed by the orchestrator), choosing a pull-based timer after a push from CI and blue/green had
  been discussed and rejected: *"1 ok then"*. The script's shape, the exit codes, the 15-minute interval with a random delay of
  up to 4 minutes, the 4-hour start timeout and the lock path are Claude's call. Decisions 6 and 7, the 60-minute wait in the
  unit, the treatment of passing faults, the 6-hour limit, the network-only list of passing curl failures and the
  prerelease, draft and release-number refusals come from the Sonnet review of PR #69 and its re-review (relayed by the
  orchestrator the same day); how each is built (the lock in the deploy script, not the updater, opened read-only in
  `.git`; exit codes 4 to 10 and 75; the shared `releases.sh`; the record in `.git`; busy counting as a passing fault) is
  Claude's call. The third Sonnet review of PR #69 (relayed the same day, with the orchestrator's fixes) added the health
  wait after the build (about 5 minutes) and the 30-minute grace for `/health`, and the checked records; busy counting as a
  successful check (reversing Claude's earlier call) and `/targets` without a list counting as unreadable are the
  orchestrator's calls. The exit numbers 11, 12 and 13, the 10-second poll and the record's name are Claude's call. The
  fifth round (relayed by the orchestrator the same day, after a narrow review) asked for the down record to clear only on
  two answers in a row with no successful check recorded by the run that first recovered, the deploy to write the down
  record itself when `/health` is unreadable after a build, the 48-hour limit on busy, the read-back of every record,
  non-digit records reset and said, `time-sync.target` on the unit and exit 2 for a numeric setting that is not a whole
  number; how each is built (the record's `answered` mark, exit 14, the busy record's name, the minimum of 1 for the two
  poll intervals, and the record helpers moving into `releases.sh`) is Claude's call. The sixth round (the orchestrator,
  after checking the Pi itself) asked for the NTP check, record ages limited to this boot, the restart count logged
  every run, and the alternate-runs limit said plainly; the messages, `TOTUM_UPTIME_FILE`, `TOTUM_TIMEDATECTL` and
  `TOTUM_CONTAINER` in the updater, and carrying on when the uptime cannot be read are Claude's call. The seventh round
  (the orchestrator) asked for exit 15 after 6 hours unsynced counted in uptime, stdout-only `timedatectl`, the restart
  count after `/health` under `timeout 20`, and the reboot trade-off said plainly; the record's name, `-k 5`, the
  earlier-boot rule's wording and passing when the uptime cannot be read are Claude's call. The eighth round (the
  orchestrator, after a reviewer reproduced the hang with a docker that outlived `sudo`) asked for the restart count
  read through a file, `mktemp` for temporary files, the unit's own runtime directory for the unsynced record, a
  minimum of 1 for the unsynced limit, the left-as-it-was line and exit 15 in the reboot trade-off; the fallback file's
  name, `set -C`, the separate message for exit 137 and `TOTUM_MKTEMP`/`TOTUM_RUNTIME_BASE` are Claude's call. The
  ninth round (the orchestrator) asked for `timedatectl` under `timeout -k 5` with a 10-second limit of its own (at least
  1), the `daemon-reload` note in `server/README.md`, the `NeedDaemonReload` line after a deploy (never running the reload
  itself), the "at least 1" rules in the exit-2 docs, and tests pinning `</dev/null` on the inspect and `umask 077`/`set
  -C` on the fallback file; one setting for both systemd questions (`TOTUM_SYSTEMD_TIMEOUT_SECONDS`, `systemctl` under the
  same timeout), asking about the timer as well as the service, asking only after the deploy's 0 or 11, and
  `TOTUM_SYSTEMCTL` are Claude's call. The tenth round (CodeRabbit's review of PR #69 and a Sonnet review of the ninth
  round, relayed by the orchestrator) asked for: each `grep` in the idle guard checked on its own (exit 2 is
  unreadable); build, check for quiet again, then replace; one deadline for the health wait covering requests and
  sleeps, each capped to the time left, the first probe at once and no reply accepted after it; a down record that keeps
  its time and loses its `answered` mark when the deploy's health wait or a `/health` that needs a person ends the run;
  release numbers checked before `$(…)` can strip a newline; `prerelease`/`draft` as JSON booleans; the unit files asked
  about on every run that reaches the deploy, all of `server/systemd`'s, not only the update's two; `systemctl` and
  `timedatectl` answering into a file, and not asked at all without one; `write_record` refusing a folder and removing
  its temporary file; `TOTUM_KILL_AFTER_SECONDS`; the recovery, hold and full-path steps in `server/README.md`; and the
  doc corrections below. Zero for `TOTUM_STALE_HOURS` failing the first passing fault at once (rather than a minimum of
  1), asking after every deploy whatever it returned, keeping the quiet check between the pull and the build as well as
  the new one after it, the clock (`/proc/uptime` through `TOTUM_UPTIME_FILE`, the wall clock when unreadable),
  `TOTUM_UNIT_DIR`, the unit kinds counted and the messages are Claude's call. The eleventh round (a Sonnet review of
  the tenth, relayed by the orchestrator) asked for: python itself refusing a release field that is not digits and dots
  (dash drops a NUL inside `$(…)`, so `"0.1.912\u0000"`, `"0.1.9\u000012"` and `"\u00000.1.912"` all came back as
  `0.1.912`), the NUL and `\r` cases in both suites; the fake `docker` refusing an empty `TOTUM_VERSION` on `build` and
  `up` as the compose file's `${TOTUM_VERSION:?}` does; the health wait's clock chosen once, with the wall-clock fallback
  tested; tests for `write_record`'s folder and temporary-file guards and `drop_answered_mark`'s non-numeric time; and the
  `server/README.md` wording below (the recovery equivalent to the deploy's two steps and only for a container that is
  down, the docker timeout's settings, a first-run check for `Building` lines). Ending the wait when `/proc/uptime` is lost
  part-way, rather than switching clocks, printing a refused value as its JSON text, and keeping the exact release rule in
  `is_release` with python checking only the characters are Claude's call. The twelfth round (CodeRabbit's review of
  the eleventh, relayed by the orchestrator) asked for the Pi's release to be read and judged straight after a 200
  from `/health`, before the down record changes: only a release number counts as an answer, and anything else drops
  the `answered` mark, keeps the time and exits 4 with GitHub not asked. The later check of the Pi's release, which
  that left unreachable, is removed.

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
  public repo (any fork's pull request could run code on it), was rejected. (Corrected the same day: GitHub can reach the
  Pi, as Aerarium's deploy job already does over a forced-command SSH key. CI now only *kicks* the pull-based check; see
  the amendment at the end.)
- **Blue/green** (a second `totum-fetch` started beside the first, traffic switched over). Rejected: the Pi has not got the
  RAM for two, and two copies would fight over the Bluetooth speakers and the TVs.
- **The Pi pulls** (chosen): a timer on the Pi asks GitHub whether there is a newer Latest release, and deploys it through the
  existing idle guard, so it never cuts off something playing.

## Decision

1. **`tools/pi/update-to-latest.sh`** (POSIX sh, beside `deploy-when-idle.sh`, the same `say` log style). It:
   - reads the Pi's release from `GET 127.0.0.1:8772/health` (`version`; the loopback listener of ADR 158, no token);
   - reads the newest **Latest** release from `https://api.github.com/repos/dewijones92/totum/releases/latest` (`tag_name`,
     `v` stripped): the stable channel of ADR 202, with no credentials and the User-Agent `totum-pi-updater` (GitHub allows 60
     unauthenticated requests an hour from one address; the timer makes 4). The answer must say `"prerelease": false` and
     `"draft": false` as JSON booleans; anything else, a missing field or the string `"false"` included, is refused by
     name, although `releases/latest` should never return one;
   - takes a release number to be three parts, each `0` or 1 to 9 digits with no leading zero (`0|[1-9][0-9]{0,8}`), and
     nothing else (no newline, no second line), so `0.1.01131`, a ten-digit part or `0.1.1130` followed by another line is
     "not a release number" rather than compared as something it may not mean. Since the tenth round the decoded field
     (`version`, or `tag_name` after its `v`) is checked by `release_number_json` in `releases.sh` before it is printed:
     a command substitution strips trailing newlines, so `"0.1.1130\n"` used to come back as a valid `0.1.1130`. Since the
     eleventh round python itself refuses a value that is not a string of digits and dots (after the optional `v`),
     because dash also drops NUL bytes inside `$(…)`: `"0.1.912\u0000"`, `"0.1.9\u000012"` and `"\u00000.1.912"` had all
     come back as `0.1.912`. `is_release` still holds the exact rule. A value that fails is printed as its JSON text
     (`"0.1.912\u0000"`, `"0.1.1130\n"`, quotes included; nothing for a missing field), a form that is never a release
     number;
   - compares the two part by part as numbers (so 0.1.1130 is newer than 0.1.999, and 0.2.1 newer than 0.1.1130), and when
     Latest is newer runs `deploy-when-idle.sh <latest>` with `TOTUM_ONLY_IF_PI_OLDER=1` (decision 6);
   - otherwise says why nothing happened, with both values: up to date, the Pi ahead (a release deployed by hand from a
     prerelease), or why a value could not be read;
   - sorts every outcome into three kinds (decision 7 has the reasons):
     - **a successful check**: up to date, the Pi ahead, deployed (and answering on the new release, decision 7), the Pi
       found no longer older before the pull (the deploy's 5), or the Pi busy (the deploy's 3: it answered and is in use;
       changed after the third review of PR #69, see decision 7). It writes the time to `.git/totum-update-last-ok` in the
       Pi's clone (`/home/pi/code/totum/.git/totum-update-last-ok`, `TOTUM_UPDATE_STATE`) and exits **0**;
     - **a passing fault**: curl could not resolve, connect or finish (curl exit 6, 7, 28, 35, 52 or 56), an HTTP 429 or 5xx
       (from GitHub or `/health`), GitHub answering a 200 that is not JSON, `/health` unreachable within its 30-minute grace
       (below), and from the deploy the Pi's release unreadable before the pull (6), a failed `git fetch` or `git pull` (9)
       and another deploy holding the lock (75). It exits **0** while the last successful check is less than 6 hours old
       (`TOTUM_STALE_HOURS`), and **10** after that, so a fault that only looks passing (a network that never comes back, a
       pull that keeps failing) fails the unit within about 6 hours. With no record yet, the first passing fault starts the
       clock; `TOTUM_STALE_HOURS=0` fails that first one at once (exit 10), as a grace or busy limit of 0 does (tenth
       round; it used to pass, being the one fault judged before any age);
     - **`/health` unreachable has a shorter grace**: it is the Pi's own loopback, so it should only be down while
       `totum-fetch` starts or rebuilds. The first time it is seen down, the time goes into `.git/totum-update-health-down`
       beside the last-ok record (`TOTUM_HEALTH_DOWN_STATE`); `deploy-when-idle.sh` writes it too when `/health` cannot be
       read at the end of its health wait (exit 11), unless a time is already there, so the grace starts at the failed
       deploy. While that time is under 30 minutes old (`TOTUM_HEALTH_GRACE_MINUTES`) it is a passing fault; after that the
       run exits **12**, so a container left down (by a failed build, say: the deploy's 8 fails the unit, and the next run
       would otherwise have turned it green again) shows as a failed unit about 30 to 60 minutes after it dies, given the
       15-minute timer and its random delay, rather than 6 hours;
     - **a container down on alternate runs does not hide** (fifth round): one answer from `/health` no longer clears
       the record. The first answer rewrites it as `<time> answered`, keeping the first time, and that run records no
       successful check; the next run clears it if `/health` answers again, and if it does not, drops the mark and keeps
       counting from the first time. Before this, a container that answered on every other run reset its grace each
       time and never failed. Since the tenth round the mark is also dropped, the time kept, when `/health` answers
       something that needs a person (a 404, a certificate error: exit 4) and when the deploy's health wait ends with
       `/health` unreadable (11), so neither counts as the first of two answers. Since the twelfth round (CodeRabbit,
       relayed by the orchestrator) a 200 from `/health` counts as an answer only once its `version` has been read as a
       release number: an answer that is not JSON, has no `version` or one that is not a release (a debug build, a NUL)
       drops the mark the same way and exits 4 before GitHub is asked. Before, the record was cleared or marked first,
       so such an answer counted towards clearing it, and a bad Pi release went on to ask GitHub, where a GitHub fault
       could pass (0, or 10 after 6 hours) instead of exiting 4. **This catches only that pattern**: a container that is up for two runs in a row between
       falls (up, up, down) clears the record each time and is not caught; that would need the container's own restart
       count. As a cheap backstop (sixth round), every run logs `docker inspect -f '{{.RestartCount}}' totum-fetch`
       through the same docker command the deploy uses (read-only, `TOTUM_CONTAINER`), so a report shows the count
       climbing; it never fails the run. Since the seventh round it runs after `/health` is read, through `timeout -k 5
       20` (`TOTUM_TIMEOUT`, `TOTUM_DOCKER_TIMEOUT_SECONDS`), so a wedged dockerd can neither block the health judgement
       nor hold the run; a timeout logs "restart count unreadable (timed out after 20 s …)" and the run carries on. A run
       that stops before `/health` (an unsynced clock) does not log it. Since the eighth round its output goes to a
       temporary file read once `timeout` returns, not through `$(…)`: a command substitution waits for end of file, so a
       process that outlived the killed command while holding its output (a docker left behind by `sudo`; the reviewer
       reproduced it with a child in its own session) held the run for as long as it lived. A command that ignores TERM
       is killed 5 s later (`TOTUM_KILL_AFTER_SECONDS`, at least 1, since the tenth round) and logs "… and killed 5 s
       later because it ignored TERM". Temporary files (this one, and since the tenth round the stdout and the stderr of
       `timedatectl` and `systemctl`, which no longer go through `$(…)` either) come from `mktemp` (`TOTUM_MKTEMP`), else a
       `.totum-update-<what>.<pid>` file created with `umask 077` and without clobbering (`set -C`, so a file or link
       already at that name is never written through) in the unsynced record's folder; with neither, the restart count
       is not read and `timedatectl` or `systemctl` is not asked at all, each said (the clock then counts as one that
       could not be checked);
     - **a clock not yet synced judges nothing** (sixth round): every run first asks `timedatectl show -p
       NTPSynchronized --value` (`TOTUM_TIMEDATECTL`); on anything but `yes` it says "the clock is not synced yet",
       judges no age, writes none of the other records and exits 0. When `timedatectl` is missing or fails, it says it
       could not check, that the unsynced count is left as it was, and carries on as before. Since the ninth round it
       runs under `timeout -k 5 10` (`TOTUM_SYSTEMD_TIMEOUT_SECONDS`, at least 1) with `/dev/null` as its stdin, and a
       timeout ("timed out after 10 s", or "… and killed 5 s later because it ignored TERM") is treated exactly as a
       `timedatectl` that failed, so a wedged systemd costs at most 15 s and never holds the run. Only its stdout is the
       answer; anything on stderr is logged on its own
       line (seventh round: merged, a warning on stderr read as "not synced"). The Pi boots with `fake-hwclock` (every
       reboot logs 1 Jan until NTP answers), so without this a run just after boot could date records wrongly;
     - **a clock that never syncs fails** (seventh round): otherwise it would hide every other fault for ever. The first
       unsynced run records the **uptime** in seconds, not the clock, in `totum-update-unsynced-since`
       (`TOTUM_UNSYNCED_STATE`). The unit sets it, since the eighth round, to `%t/totum-update/unsynced-since`: for a
       system unit `%t` is `/run`, and `RuntimeDirectory=totum-update` makes `/run/totum-update` owned by `pi` before
       each run, with `RuntimeDirectoryPreserve=yes` keeping it between runs until a boot empties `/run`. That does not
       wait on `pi`'s `user@1000` session to create `/run/user/1000`, so there is no race at boot. Run by hand, the
       script keeps its own default: `$XDG_RUNTIME_DIR`, else `/run/user/<uid>` (`TOTUM_RUNTIME_BASE` for the
       `/run/user` part) when it is a writable folder, else beside the last-ok record, where an uptime larger than the
       current one marks it as from an earlier boot and it starts again. Unsynced for 6 hours of uptime
       (`TOTUM_UNSYNCED_LIMIT_HOURS`, at least 1, at or past the limit) exits **15**,
       "the clock has not synced for N h, nothing can be judged"; before that it exits 0, and a synced run clears the
       record. With no readable uptime the spell cannot be counted, so it says so and exits 0. The fallback's
       earlier-boot test is only a heuristic: a record from an earlier boot with a smaller uptime than now is kept, and
       then counts from that uptime in this boot, which is at most the time to this boot's first run early;
     - **time powered off does not count** (sixth round): the boot time is read from `/proc/uptime`
       (`TOTUM_UPTIME_FILE`) and `now`, and a last-ok, busy or down record older than this boot is aged from the boot
       instead, and said. So the first 6 hours after a boot cannot exit 10, and the 30-minute grace and the 48-hour busy
       limit also start no earlier than the boot. An unreadable uptime is said and ages are then not limited. **This is
       the stated trade-off**: a Pi that reboots more often than every 6 hours never reaches exit 10 or exit 15 (the
       unsynced count is uptime, and a boot starts it again), and one that reboots more often than every 30 minutes
       never reaches exit 12. Reboots that often are visible on their own
       (`journalctl --list-boots`, and "booted N min ago" on every run), and counting time powered off would fail a Pi
       for being switched off, which is not a fault of the updater's;
     - **busy has a limit of its own**: busy still counts as a successful check, but the first busy time goes into
       `.git/totum-update-busy-since` (`TOTUM_BUSY_STATE`), any other successful check clears it, and busy on every run for
       48 hours (`TOTUM_BUSY_LIMIT_HOURS`) exits **14**. The serving pattern is over-inclusive by design (ADR 235), so a log
       line it should not match could otherwise read as busy for days, with the Pi never updated and nothing failing;
     - **the records are checked**: a record that cannot be written, does not read back as what was written (its path is a
       folder, which `write_record` refuses before writing since the tenth round, removing any temporary file a failed
       write left), or a down or busy record that cannot be cleared exits **13**, because without it a fault that lasts
       would pass for ever; a record that is not digits, is dated in the future (a clock that jumped back), has a leading
       zero or is too large to be a time is said, reset to now and not trusted;
     - **a numeric setting that is not a whole number** (`TOTUM_STALE_HOURS`, `TOTUM_HEALTH_GRACE_MINUTES`,
       `TOTUM_BUSY_LIMIT_HOURS`, `TOTUM_UNSYNCED_LIMIT_HOURS`, `TOTUM_DOCKER_TIMEOUT_SECONDS`,
       `TOTUM_SYSTEMD_TIMEOUT_SECONDS`, `TOTUM_KILL_AFTER_SECONDS`, and the deploy's five) exits **2** with its name and
       value before anything runs, rather than failing in shell arithmetic. Some must also be **at least 1**, and 0 exits 2
       too: the deploy's two poll intervals (0 would poll for ever), the unsynced limit (0 would fail every unsynced run at
       once), the docker and `timedatectl`/`systemctl` timeouts (0 means no timeout to `timeout`) and the kill-after grace;
     - **the unit files after a deploy** (ninth round, widened in the tenth): the units are linked from the clone
       (`systemctl link`), so a pull that changes one leaves systemd running the old copy until `daemon-reload`. After the
       deploy returns, **whatever it returned**, the updater asks `systemctl show <units> -p NeedDaemonReload --value`
       about every unit file in the clone's `server/systemd` (`TOTUM_UNIT_DIR`; `.service`, `.timer`, `.socket`, `.path`,
       `.target` and `.mount`), since the other Pi units are linked the same way (`TOTUM_SYSTEMCTL`, under the same
       timeout as `timedatectl`, stdin `/dev/null`), and on an exact `yes` for any logs "the unit files changed; run sudo
       systemctl daemon-reload" with the units named; otherwise it logs each unit's answer. It **never runs the reload
       itself**, and a question that fails, times out or answers a different number of values than units is said and the
       run carries on with its own exit. The ninth round asked only after the deploy's 0 or 11, on the grounds that a
       busy result implies no pull; that was wrong: the deploy pulls before its last quiet checks, so a busy (3), a failed
       build (8) or an unreadable guard (7) can follow a pull that changed the units. A run that hands nothing to the
       deploy (up to date, the Pi ahead) asks nothing. A unit systemd never loaded answers `no` (not checked on the Pi);
     - **needs a person**: any other curl failure (127, no curl; an HTTP 403 or 404; a certificate error), `/health`
       answering something that is not JSON, a release that is not a release number (the Pi's, including no `version` at
       all or a debug build, judged straight after `/health` and before GitHub is asked; or GitHub's), Latest not
       saying prerelease false and draft false as JSON booleans: exit **4**. From the deploy, deployed but not healthy (11), a clone not ready
       (4), the targets or logs unreadable (7), docker compose failing (8) or a step failing (1) are passed on.

     So `systemctl --failed` shows a real fault, a down `totum-fetch` shows about 30 to 60 minutes after it dies, and a
     GitHub outage shows only once it has lasted 6 hours. `systemctl --failed` shows only the latest run: a run that passes
     clears it, so the journal is the record of a fault that came and went;
   - takes every command from the environment (`TOTUM_CURL`, `TOTUM_PYTHON`, `TOTUM_DEPLOY`), as `deploy-when-idle.sh` does,
     so it is tested with fakes. The release-number rules (read from JSON, is it a release number, which is newer), the
     clone's `.git` path, the paths of the last-ok and health-down records, writing a record and reading it back, and the
     whole-number check on settings live once, in `tools/pi/releases.sh`, which both scripts source.
2. **`server/systemd/totum-update.service`** (oneshot, `User=pi`, `WorkingDirectory=/home/pi/code/totum`, `ExecStart` from the
   Pi's clone as `totum-tv-arp.service` does) with `Environment="TOTUM_DOCKER=sudo --preserve-env=TOTUM_VERSION docker"`,
   `Environment=TOTUM_MAX_WAIT_MINUTES=60` (the timer tries again 15 minutes later anyway, so a longer wait buys nothing; by
   hand the wait stays 180) and `TimeoutStartSec=4h`, well over the 60-minute wait plus a pull and a build, so systemd never
   kills a run that is still waiting or building; the unit test reads both values from the unit and asserts the margin.
   `After=` and `Wants=time-sync.target` are kept, but **they do not wait on this Pi**: it runs systemd 247 (Debian 11)
   with `systemd-time-wait-sync` disabled, so `time-sync.target` is reached without waiting for NTP (checked by the
   orchestrator on 18 Dec 2026). The NTP check in the script (decision 1) is what holds a run back until the clock is
   synced. No
   `RemainAfterExit` (the trap `torrserver-watchdog.service` records) and no `[Install]`: the timer starts it.
3. **`server/systemd/totum-update.timer`**: `OnCalendar=*:0/15`, `RandomizedDelaySec=4min`, `Persistent=true` (a run missed
   while the Pi was off happens at boot). systemd does not start a unit that is still running; the deploy lock (decision 6)
   covers a deploy by hand at the same time as the timer's.
4. **The idle guard no longer counts the configured line.** `deploy-when-idle.sh` drops lines matching
   `^\[cast-target\] configured [0-9]+ cast target` (`TOTUM_NOT_SERVED_PATTERN`) before it applies the served pattern, which is
   otherwise unchanged and as over-inclusive as ADR 235 wants: any other `[cast-target]` line still counts as busy. The quiet
   line says how many configured lines it left out. Since 26 December 2026 it also leaves out the two lines of the lighter
   power checks that say the opposite of serving: "a phone asks again after …" and "its power is now checked every …" when
   it says `playing or paused=false`. They come 10 minutes after a phone last asked, or when one asks again, and each made an
   update wait up to 10 minutes more (seen on the Pi that day). `WatchPaceTest` holds the pattern against the real lines.
5. **The by-hand route stays** and now works as written: `server/README.md` gives
   `TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/deploy-when-idle.sh 0.1.N`, for a particular release or a
   prerelease without waiting for the timer. The script itself still holds no timer or cron (its test still asserts that); the
   timer lives in the unit.
6. **One lock, one clone check and one late re-check, all in `deploy-when-idle.sh`**, so the timer's route and the hand route
   both get them (added after the Sonnet review of PR #69, the same day, and tightened after its re-review):
   - **The lock.** A deploy (never `--check`) takes `flock -n -E 75` on `.git/totum-deploy.lock` in the Pi's clone
     (`/home/pi/code/totum/.git/totum-deploy.lock`, found from the script's own path; `TOTUM_DEPLOY_LOCK` overrides it) on
     fd 9 before it checks anything and holds it until it exits, through the wait, the re-check, the pull and the build. A
     second deploy, by hand or from the timer, says "another deploy holds …", deploys nothing and exits 75 (the updater counts
     that as a passing fault). A broken `flock` exits 1 and is never mistaken for a held lock. The file is created if missing
     and then opened **read-only** (`exec 9<`): `flock` does not need write access, so a lock file left by a run under
     `sudo` (owned by root) still locks the `pi` runs and never wedges them. It is not in `/tmp`: there,
     `fs.protected_regular` refuses an open that may create (as `>>` does) of a file another user owns, and the tmp cleaner
     can delete a file that has not changed for days, even while it is held. The updater takes no lock of its own: an earlier draft did, which left the
     hand route unlocked and would have deadlocked had the deploy also locked. The children that can outlive a moment
     (`curl`, `docker`, `git`, `python3`, `sleep`) run with `9>&-`, so a process left behind (a detached `git gc`, say) cannot
     keep the lock after the deploy ends; the tests check each of those five. The text tools in a pipeline (`grep`, `tr`,
     `cut`, `date` …) inherit it for the instant they run. **It does not cover** a `docker compose up` typed by hand without
     the script, `updatepi.sh`, or a second clone (each clone has its own lock).
   - **The clone check.** Before the wait and again just before the pull, `git symbolic-ref --short HEAD` must say `main`,
     `git status --porcelain --untracked-files=no` must be empty, and after `git fetch origin main`,
     `git rev-list --count origin/main..HEAD` must be 0, so a commit made on the Pi and never pushed is never built as a
     release. Otherwise it logs all three values, deploys nothing and exits 4. Untracked files (a local `.env`, say) do not
     count. A failed fetch exits 9.
   - **The re-check.** With `TOTUM_ONLY_IF_PI_OLDER=1` (the updater sets it; a plain hand deploy does not), it reads
     `/health` again after the wait and before the clone check, the pull and the build: if the Pi now runs the same release
     or a newer one (one deployed by hand while this one waited), it deploys nothing, leaves the clone unpulled and exits 5;
     if `/health` cannot be read or its `version` is not a release number, it deploys nothing and exits 6. This closes the
     case the review found: the timer sees 1076 < 1130 and waits, a prerelease 1135 is deployed by hand meanwhile, and the
     timer would have built 1130 over it.
7. **Faults say what they are** (after the re-review of PR #69, which reproduced three faults that exited 0 for ever):
   - the targets or the container's logs unreadable (`docker logs` failing, say) is its own
     exit, **7**, at once: it is not "busy", which waited the whole hour and then read as a passing 3. Since the tenth
     round that includes a `grep` that cannot apply the served or not-served pattern (exit 2, a bad
     `TOTUM_SERVED_PATTERN` say): each `grep` runs on its own with its status checked, where a pipeline used to hide it
     and an empty result read as quiet;
   - **build, check again, then replace** (tenth round): after the pull and a quiet check it runs `docker compose build`,
     which leaves the running container alone, then checks for quiet once more, and only then `docker compose up -d`,
     which replaces it. Busy at that last check exits 3, "built but not replaced: busy again", with the old container
     still running; the next run builds again from docker's cache. Before this one `up -d --build` replaced the container
     at the end of a build of several minutes on a Pi, long after the last check. **What it still does not close**: a
     request that starts in the seconds between that last check and the replacement can still be cut. Closing that needs
     an admission guard in the server itself (refuse or hold new plays while a replacement is announced), not a check from
     outside;
   - docker compose failing (the build or the `up`) exits **8**, whatever compose itself exited, so its codes cannot be
     mistaken for 3, 4, 5, 6 or 75; a failed build replaces nothing;
   - **after the replacement it waits for the container to answer**: it polls `/health` every 10 seconds
     (`TOTUM_HEALTHY_POLL_SECONDS`) for up to 5 minutes (`TOTUM_HEALTHY_MINUTES`) until it reports the release just built,
     and otherwise exits **11**, "deployed but not healthy", with the last answer it saw; the updater passes 11 on as
     needing a person. Before this, a deploy that exited 0 never checked that the new container answered (third review of
     PR #69). Since the tenth round the 5 minutes are one deadline on one clock (seconds since boot from `/proc/uptime`,
     `TOTUM_UPTIME_FILE`; the wall clock when it is unreadable as the wait starts, chosen once since the eleventh round so
     the two are never mixed, and `/proc/uptime` lost part-way ends the wait as over) that covers the requests as well as
     the sleeps, which
     used to be all it counted (seven 10-second requests could add 70 s): the first request goes at once, each request's
     `--max-time` and each sleep is capped to the time left, and a reply that arrives after the deadline does not count;
   - a `/targets` answer that is JSON without a list under `targets` is unreadable (7), not quiet, and every read of
     `/targets` and `/health` fails on an HTTP error status (`curl -f`), so a 500 with a JSON body is never taken as an answer;
   - `git fetch` or `git pull` failing exits **9**, and the updater counts it as a passing fault under the 6-hour rule.
     **That is a choice, not a certainty**: this ADR first said that after the clone check a pull can only fail for the
     network. It can also fail for permissions on the clone, a full disk, an expired or revoked credential, or a rewritten
     `origin/main` that a fast-forward cannot follow. A network blip passes as it should; any of those others lasts, and
     surfaces as a failed unit (exit 10) once 6 hours pass with no successful check. The pull's own words are in the log;
   - the updater's 6-hour rule (decision 1) catches what still looks passing but lasts, and the 30-minute grace on `/health`
     catches a container left down far sooner, rather than clearing the failed state for ever;
   - **the Pi staying busy counts as a successful check** (the orchestrator's call after the third review of PR #69, which
     reversed this decision's first form): the Pi answered and is in use, which is healthy. Counted as a passing fault, a
     night of audio longer than 6 hours raised a false alarm every night. What this gives up: a target stuck "starting" for
     ever no longer fails the unit within 6 hours; it fails only when busy on every run reaches 48 hours (exit 14,
     decision 1), and until then the journal says "busy" with the target's name on every run.

## What it does not do

- **No prereleases.** The Pi follows Latest, like the Pixel 7. A prerelease reaches the Pi only by hand; after that the timer
  leaves the Pi alone ("the Pi is ahead") until Latest passes it.
- **Only `totum-fetch`.** `ai-service`, `totum-auth`, TorrServer, Prowlarr and the rest are still deployed by hand as
  `server/README.md` says, and `updatepi.sh` still updates their images weekly.
- **No rollback** (superseded by [ADR 267](0267-the-pi-goes-back-to-its-last-healthy-release-when-an-update-is-not-healthy.md): it goes back by itself). A Latest release that breaks the Pi stays until a newer one, or a release deployed by hand. After a
  rollback by hand, the timer would put Latest straight back, so `server/README.md` gives the hold, **before** the roll
  back, in this order: `sudo systemctl disable --now totum-update.timer`; `journalctl -u totum-update -n 5 --no-pager`;
  `sudo systemctl stop totum-update.service` only if the journal, re-read just before the stop, shows a run waiting for
  quiet, never once it says "deploying"; wait for a replacement in progress to finish (the unit is `Type=oneshot`, so
  `systemctl is-active totum-update.service` says `activating` while a run is going: wait until it says `inactive` or
  `failed`); then roll back. `sudo systemctl enable --now` with the timer's full path resumes. A run already going
  stops at its next hold check only once the hold-aware scripts are on the Pi, which they reach with the timer's own
  pull of the release that contains them; before that, a run already going finishes regardless.
  Stopping `totum-fetch` does not stop the timer. Until the hold amendment below, the docs called the first command
  "the whole hold"; that was wrong (CodeRabbit on PR #72): the kick checked the timer, then asked `is-active` for up to
  its timeout, then started the unit, so a `disable --now` in that window still started an update, and a run already
  going carried on, since `disable --now` stops only the timer. `TOTUM_PI_KICK_ENABLED` only switches CI's kick off;
  a hold does not need it.
- **No recovery of its own when `totum-fetch` is down.** The idle guard reads `/targets` first, so a container that is down
  stops every deploy at exit 7, and a down `/health` fails the updater with 12 after its grace. `server/README.md` gives
  the manual override that needs nothing from the service: `docker compose up -d --build`, equivalent to the deploy's
  `build` then `up -d` without the quiet check between them, so it is only for a container that is down (`/health`
  refused, or `docker ps` not listing `totum-fetch`), never one that is up and may be playing.
- **No push of the release itself.** Since the amendment below, CI kicks the check; it still sends nothing but a release
  number, and the Pi still fetches, judges and deploys on its own.
- **No push to the phone.** The phone's drift banner (ADR 235, ADR 240) is unchanged; it should simply stop showing.

## Consequences

- The timer looks for a newer Latest every 15 minutes (plus up to 4 at random). That is how often it checks, not a bound on
  how far behind the Pi can fall: a Pi that stays busy, a pull or build that fails, or a fault that needs a person keeps it
  on its release until a run gets through. When runs do get through, a phone and its Pi stay within a release or two of
  each other on the stable channel, and the drift banner should not appear on the Pixel 7.
- A deploy runs docker through `TOTUM_DOCKER`, as the unit sets it. If that docker cannot be run, `docker logs` fails
  first and the journal says "cannot read the logs of totum-fetch (…)" with docker's own words, and exit 7.
- Four files in the clone's `.git` folder belong to this ADR: `totum-deploy.lock` (the deploy lock, decision 6),
  `totum-update-last-ok` (the updater's last successful check, one line of seconds since 1970, decision 1),
  `totum-update-health-down` (when `/health` was first seen down, the same format, followed by ` answered` after one
  answer, present until it has answered on two runs in a row) and `totum-update-busy-since` (when the Pi was first seen
  busy with a release waiting, present until another successful check). git ignores all four; deleting the second
  restarts the 6-hour clock, the third the 30-minute grace, the fourth the 48-hour busy limit.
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

## Amendment, 18 Dec 2026: CI kicks the update as soon as a release is promoted

Source: Dewi, 2026-12-18 (relayed by the orchestrator), asked whether CI should start the Pi's check the moment a release
becomes Latest rather than wait for the timer: *"if that is better then yes"*. Keeping the timer as the backstop, the
forced-command pattern copied from Aerarium's deploy, a new key and the `totum-pi` environment came in the orchestrator's
brief; the script's exit codes, the separate job, its warnings and the preflight rule are Claude's call. The ninth
round (the orchestrator) asked for preflight to be called a tripwire with the routes it does not follow named, and for
the four shapes named in "Preflight is a tripwire" below to count as reaching the key; the reasons it gives and the order it checks them in are Claude's
call.

- **What happens.** After `ci.yml`'s `promote` job has made `v0.1.N` Latest and read it back, a `kick-pi` job ("Kick the
  Pi's update") runs `ssh pi@<PI_HOST> kick 0.1.N` with its own key. On the Pi that key's `authorized_keys` line is
  `restrict,command="/home/pi/code/totum/tools/pi/kick-update.sh"`, so sshd runs only that script, with the request in
  `SSH_ORIGINAL_COMMAND`. The script accepts exactly `kick <version>` (three numbers, `releases.sh`'s `is_release`), logs
  the request on one line to stdout and the journal (`logger -t totum-kick`), refuses anything else with exit 2 and starts
  nothing, and otherwise runs `sudo -n systemctl start --no-block totum-update.service` and returns at once (`-n`, so it
  is never interactive; exit 3 with sudo's or systemctl's own words if it fails). If the unit is already running,
  `start` is a no-op and the script says so: that run may have read Latest before the promotion, and then the timer's
  next run deploys it.
- **It obeys a hold** (eleventh round, the orchestrator's call, after Claude found that the kick started the service with
  the timer disabled). Before `sudo`, the script asks `systemctl is-enabled totum-update.timer` through `releases.sh`'s
  `ask_systemd`, the updater's own helper, moved there so both use one copy: under `timeout -k 5 10`, with stdin
  `/dev/null` and its answer in a temporary file (`TOTUM_TIMEOUT`, `TOTUM_SYSTEMD_TIMEOUT_SECONDS`,
  `TOTUM_KILL_AFTER_SECONDS`, `TOTUM_MKTEMP`, else `TOTUM_SCRATCH_DIR`, the clone's `.git` folder by default; Claude's
  call). Only an answer of exactly `enabled` (exit 0) goes on. `disabled`, `masked` or any other answer logs "the
  update timer is <state>, so updates are held; nothing started" and exits 4; a query that fails, times out, answers
  nothing, answers `enabled` with a failing exit or cannot be asked logs "could not read whether totum-update.timer is
  enabled (…); refusing, as a hold must fail safe" and exits 4 too. Either way `sudo` is never run. The job's
  `::warning::` for exit 4 says the Pi refused because the timer is not enabled or could not be read. "Any other answer"
  includes `static`, `indirect`, `alias` and `enabled-runtime`: the timer installed as `server/README.md` says answers
  `enabled`, so none of those is the normal state. Since a later round the same day (the orchestrator's item) the
  `systemctl is-active` question that follows, which only decides whether the log says a run was already going, goes
  through `ask_systemd` as well; when it fails or times out the script says so and starts the unit anyway, since `start`
  does nothing to a unit already running.
- **It decides nothing.** The kick only starts the same unit the timer starts; `update-to-latest.sh` still reads Latest from
  GitHub itself, and the deploy lock, the clone check and the idle guard decide whether and when anything is deployed. The
  version CI sends is logged, never trusted, so a kick with an old or a made-up number at worst starts one check early.
- **The 15-minute timer stays as the backstop.** A kick that does not arrive (CI cannot reach the Pi, the key is missing,
  the job is switched off) costs at most one timer interval. So a failed kick never fails the release or the run: the job
  turns every outcome into a `::warning::` with the reason (refused, held, could not start, ssh exit 255, the secrets missing)
  and exits 0, and it is `continue-on-error` as well.
- **Where it runs, and who can reach it.** `kick-pi` needs `promote` and runs only when `promote` succeeded and set the
  version (the read-back step writes it only when Latest is the new tag), on a push to `main`, with the repository
  variable `TOTUM_PI_KICK_ENABLED` set to `true`, in the environment `totum-pi`, whose branch policy is `main` only. It has
  no token permissions (`permissions: {}`). Its secrets are `TOTUM_PI_KICK_SSH_KEY` (a new key: one key per forced
  command, so Aerarium's `PI_DEPLOY_SSH_KEY` can never start this and this key can never deploy Aerarium) and
  `PI_KNOWN_HOSTS` and `PI_HOST`, the values Aerarium's deploy uses (they are secrets of the `aerarium-production`
  environment, not of the repository, so they are set in `totum-pi` too); ssh runs with `IdentitiesOnly`, `BatchMode`, `StrictHostKeyChecking=yes` and a
  20-second `ConnectTimeout`, and the key and host are never printed (`PI_HOST` is a secret, so GitHub masks it). Preflight
  check 11 now knows a job that needs the promote job runs after it (so it cannot gate the promotion and is not counted
  among the jobs promote must wait for) and fails unless such a job is limited to a push to `main`, so no `pull_request`
  run can reach the environment or its secrets. Since a later round the same day (the orchestrator's item; the rules
  below are Claude's reading of it), the condition is read as parts joined by `&&`, not searched for words: any `||`, or a
  group that spans an `&&`, fails, and `github.event_name == 'push'` and `github.ref == 'refs/heads/main'` must each be a
  part (for `promote` too). For `kick-pi` itself, `vars.TOTUM_PI_KICK_ENABLED == 'true'` and
  `needs.promote.outputs.version != ''` must be parts as well, and it must have `permissions: {}` and
  `environment: totum-pi` (the long form `{name: totum-pi}` counts). A substring check had let
  `startsWith(github.ref, 'refs/heads/main')` or a trailing `|| github.event_name == 'pull_request'` pass. In the seventh
  round (the orchestrator's item) these rules follow the role, not the name: "after promote" now includes a job that
  needs it through another job (which promote therefore need not wait for), and any such job that names an environment
  or mentions `TOTUM_PI_KICK_SSH_KEY`, whatever it is called, must meet the push-to-`main` parts, the enable variable,
  `permissions: {}` and `environment: totum-pi`; the promoted-version part is required only of a job that needs
  `promote` directly, since only that job can read `needs.promote` (Claude's call). Keyed on the name, a second job or a
  renamed one would have reached the key unchecked. In the eighth round (the orchestrator's item, after a reviewer's
  probes) preflight scans every job in `ci.yml`, not only those after promote: a job that names
  `environment: totum-pi` (in any case, short or long form), mentions `TOTUM_PI_KICK_SSH_KEY` in any case, uses
  `toJSON(secrets)` or passes `secrets: inherit` fails unless it runs after promote, and is held to the same kick rules
  wherever it runs (`promote` itself included). A job that only names some other environment is held to them only
  after promote, as before. Other workflow files are not scanned.
- **What actually guards the key** (same round). The job's `if:` does not stop a branch pushed to this repo from editing
  `ci.yml`; the `totum-pi` environment's branch policy (`main` only, set with the two `gh api` calls in `server/README.md`)
  does, because GitHub will not start a job in that environment for any other branch. On the Pi the key's only limit
  is its forced command, the only thing the key can run; its `authorized_keys` line must keep `restrict,command=`.
- **Preflight is a tripwire, not the control** (ninth round, the orchestrator's item). The control is that branch
  policy. Preflight check 11 catches the plain ways a job in `ci.yml` could reach the key, so a mistake on `main` fails
  before it is pushed; it reads the workflow as text and follows nothing. It does not evaluate an environment given by
  an expression, expand a matrix, work out a secret name computed in an expression (`secrets[format(…)]`), open a
  called workflow, or read any workflow file but `ci.yml`. Since this round the shapes it can see but not follow count
  as reaching the key, so each must run after promote and meet the kick rules: an `environment` whose value contains
  `${{` (short or long form, so a matrix or a variable feeding the environment is caught there), a job with `uses:` (a
  called workflow; such a job cannot name an environment, so after promote it always fails the rules), a bare
  `${{ secrets }}` (any spacing or case), and any job whose text mentions `totum-pi` in any case (as a word since the
  tenth round, so `totum-pixel` and `totum-pip` are not mentions, nor since the eleventh `xtotum-pi` and `_totum-pi`,
  while `totum-pi-kick` is). What it still does not
  see: a computed secret name in a job with none of those, a matrix that feeds anything but the environment, and other
  workflow files. Those are left to the branch policy. A job after promote that names some other environment is held to
  the kick rules as before; a test now pins that (the orchestrator's item).
- **Why the forced command lives in the Totum clone, not in dot-files as Aerarium's `deploy.sh` does.** Aerarium's script
  deploys images and must not change when a commit lands, so it sits in dot-files, which only Dewi pushes to. This one
  only starts `totum-update.service`, whose `ExecStart` is already `/home/pi/code/totum/tools/pi/update-to-latest.sh` from
  the same clone, and which already `git pull`s `main` and builds it on every deploy. Anyone who can land a commit on
  `main` already controls what the Pi deploys and runs, so keeping the kick beside the scripts it starts gives them nothing
  new, and it keeps the script, its tests and the unit in one place. The script changes on the Pi only when a deploy pulls
  `main`, so a change to it takes effect one deploy later.
- **Setting it up is the orchestrator's step** (the key, the secret, the environment and the variable, and the
  `authorized_keys` line on the Pi); `server/README.md` gives the commands. Until then the job is skipped and the timer
  carries on alone.
- Tests: `tools/pi/kick_update_test.py` (fake `sudo`, `systemctl` and `logger`; a valid kick, a running unit, 15 refused
  requests, no command, a request split over lines, sudo failing or missing, the journal refusing a line, and the
  defaults: with no overrides and fakes on `PATH`, `sudo` gets `-n systemctl start --no-block totum-update.service` and
  `logger` takes the lines) and `tools/ci/preflight_release_channels_test.py` (+5: jobs after promote, and the real
  `kick-pi` job's wiring; +9 later the same day: each required part, a part that only contains the words, any `||`, a
  group spanning an `&&`, `permissions`, the environment and its long form, and `promote` with an `||`; +5 in the
  seventh round: a renamed kick job held to each rule, a job after promote held to them by its environment or by the
  key, a second such job after the kick, and a job two steps after promote neither counted for promote nor let off the
  push-to-`main` parts; +4 in the eighth: the reviewer's probes A and B and three more ways in, each on a job not after
  promote, probes C to E after promote, `promote` itself naming `totum-pi`, and a job with some other environment left
  alone; +3 in the ninth: the reviewer's shapes that preflight cannot follow, each caught with its reason on a job not
  after promote, three of them held to the kick rules after promote, and a job after promote with some other
  environment held to them). The ssh
  step itself is not run by any test; its shell is checked by preflight's `sh -n` like every `run:` block.

## Amendment, 18 Dec 2026: every part of an update obeys the hold

CodeRabbit's review of PR #72 (on `tools/pi/kick-update.sh`, relayed by the orchestrator, who confirmed it) showed the
hold above was not whole. The kick asked `is-enabled`, then `is-active` (up to its timeout), then started the unit, so a
`disable --now` in that window still started an update; and a run already going carried on, because `disable --now`
stops only the timer. The orchestrator asked for the updater and the timer's route through the deploy to check the hold
themselves, and for the docs to give the real procedure.

- **One question, in one place.** `releases.sh` gains `timer_hold <timer>`, which asks `systemctl is-enabled` through
  `ask_systemd` and sorts the answer into `enabled` (exactly `enabled` with exit 0), `held` (any other answer) or
  `unknown` (no answer, `enabled` with a failing exit, a timeout, exit 125 to 127, nothing asked), and `update_timer`,
  the timer's name (`TOTUM_UPDATE_TIMER`, else `totum-update.timer`; Claude's call). The kick's own check now goes
  through it, with the same messages and exit 4, and `TOTUM_KICK_TIMER` still overrides the name for the kick alone.
- **The updater checks twice** (the orchestrator's item). Once the clock check has passed and before it asks `/health`,
  docker or GitHub, and again just before it hands a release to `deploy-when-idle.sh`. After the clock check rather than
  first of all (Claude's call), so that a refusal's record age is judged on a synced clock; an unsynced clock already
  stops the run before anything is deployed. Held: "the update timer is <state>, so updates are held; nothing
  deployed", exit 0, no successful check recorded and no other record touched (the orchestrator's call: a hold is a
  choice, not a fault, so the unit never fails however long it lasts). Unreadable (Claude's call, as the orchestrator
  asked): refused with "could not read whether totum-update.timer is enabled (…); refusing, as a hold must fail safe:
  nothing was deployed", classed as a passing fault, so exit 0 while the last successful check is under 6 hours old
  and exit 10 after. Nothing is deployed while the answer is unknown, which is what failing safe requires; failing the
  unit at once (exit 4, "needs a person") would page on a systemd that answers late once, and exiting 0 for ever would
  hide a systemd that never answers. Exit 10 is how every other fault that might pass is classed.
- **The timer's route through the deploy checks twice more** (the orchestrator's item). With `TOTUM_ONLY_IF_PI_OLDER=1`
  only, `deploy-when-idle.sh` asks just before the pull and just before `docker compose up -d`, with fd 9 (the lock)
  closed for the question. Held is exit 16 and unreadable exit 17 (Claude's numbers, unused by either script); the
  updater maps 16 to the held exit 0 and 17 to a passing fault. Held before `up -d`, the release is built but not
  started and the container runs what it ran; the next run after the hold is lifted builds it again from docker's
  cache. A deploy by hand never asks and is never held, and the script still starts, stops and enables nothing: its
  test now checks for those verbs rather than for the word `systemctl`.
- **What remains.** A deploy already past its last check, in the seconds between it and `docker compose up -d`,
  finishes; the check's own line says so. A run that is past the hand-off and waiting for quiet is caught at the pull.
  So `disable --now` is what holds, but it is not the whole procedure: before a roll back by hand, the journal is read
  and any replacement in progress is waited out (`server/README.md` gives the steps). `sudo systemctl stop
  totum-update.service` (the lock is released when the run dies) only ends a wait for quiet sooner, and `server/README.md` limits it to a run whose last journal lines show
  it waiting (the orchestrator's correction): the unit sets no `KillMode`, so a stop once it says "deploying …" can
  kill `docker compose up -d` mid-recreate and leave `totum-fetch` down. CodeRabbit's last review of #72 (after its
  merge; the orchestrator relayed it) corrected the order in the docs: the hold comes first, before any roll back by
  hand, then the journal, the stop only for a run waiting for quiet, a wait for any replacement in progress to finish,
  and only then the roll back. These checks apply only once the hold-aware scripts are on the Pi; they arrive with the
  timer's own pull of the release that contains them, and until then a run already going finishes regardless.
- Tests, each red against the code before this amendment by reading (none was run by the builder) except the deploy by
  hand ignoring a disabled timer and the kick's own `TOTUM_KICK_TIMER` winning, which pass on the old code too and
  guard what must not change: in `update_to_latest_test.py`, an enabled timer asked before
  the first curl and again after the last one, before the hand-off; `disabled`, `masked`, `static` and `linked` each
  holding with no curl, docker or deploy and the record untouched; a 30-hour hold not failing the unit; no answer,
  `enabled` failing, a hang, no `systemctl` and `disabled` printed before a hang (so the exit-code rule, not the
  empty-answer one, decides; a later round, the orchestrator's item) refused, exit 0 at 1 hour and 10 at 7 (the kick's
  test has that case too, and `disabled` before `timeout` itself fails with 125); a timer switched off between the
  two checks caught before the hand-off; no temporary file for the second check; deploy exits 16 and 17 mapped (17 also
  failing after 6 hours); and through the real deploy, a hold set while it waits stopping it before the pull and one
  set during the build stopping it before `up -d`. In `deploy_when_idle_test.py`, the two checks' order on the timer's
  route, a hold before the pull and before `up -d` (exit 16), five unreadable answers (exit 17), a deploy by hand
  ignoring a disabled timer, the new settings, and `systemctl` among the children that must not inherit the lock. In
  `kick_update_test.py`, `TOTUM_UPDATE_TIMER` naming the timer unless `TOTUM_KICK_TIMER` does. Tests that counted
  `systemctl`, `timeout` or `mktemp` calls now count the hold's as well, and the two tests of a run with no temporary
  file at all, or none for `timedatectl`'s stderr, now let the hold be asked or expect it refused.
- **Consequence.** A held run records nothing, so after a hold of more than 6 hours the last successful check is that
  old: if the first run after the hold is lifted meets a passing fault, it exits 10 at once rather than after 6 more
  hours (the next successful check clears it), and a busy record from before the hold can likewise have passed its
  48-hour limit, so each busy run exits 14 until a run finds the Pi idle. `server/README.md`'s resume step says so.
