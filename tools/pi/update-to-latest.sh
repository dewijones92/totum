#!/bin/sh
set -u
set -f
{

# Run on the Pi by the totum-update timer every 15 minutes (ADR 250), or by hand. It compares the release the
# Pi's totum-fetch says it runs (GET /health, "version") with the repo's newest Latest release on GitHub (the
# stable channel; it must say prerelease false and draft false), and when Latest is newer it hands that release to
# deploy-when-idle.sh with TOTUM_ONLY_IF_PI_OLDER=1, which takes the deploy lock, waits until nothing plays and
# reads the Pi's release again before the pull. It prints every decision with its inputs.
#
# It obeys a hold, the update timer switched off (sudo systemctl disable --now totum-update.timer, ADR 250), whoever
# started it (the timer, CI's kick, a person): once the clock check below has passed (so a refusal's record age is
# judged on a synced clock) and before the Pi, docker or GitHub is asked, and again just before the hand-off, it
# asks `systemctl is-enabled totum-update.timer` (TOTUM_UPDATE_TIMER, TOTUM_SYSTEMCTL) through releases.sh's
# timer_hold, under the same timeout as timedatectl (below). Only "enabled" goes on. Any other answer
# (disabled, masked ...) is a hold: it says so, deploys nothing, records nothing and exits 0, since a hold is chosen,
# not a fault. An answer it cannot read (a timeout, no systemctl, no temporary file) is refused and counted as a
# passing fault (exit 0, then 10 once there has been no successful check for 6 hours): nothing is deployed while it
# is unknown, and a systemd that stays unreadable shows as a failed unit rather than failing every run at once.
#
#   tools/pi/update-to-latest.sh
#
# On the Pi, fetch.env is root-only, so give docker through sudo and keep the release in its environment:
#   TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/update-to-latest.sh
#
# A successful check (up to date, the Pi ahead, deployed, the Pi no longer older at the pull, or the Pi busy: it
# answered and is in use) writes the time to the clone's .git/totum-update-last-ok (TOTUM_UPDATE_STATE). A passing
# fault exits 0 only while that time is less than 6 hours old (TOTUM_STALE_HOURS); after that it exits 10, so the
# unit shows failed. /health on the Pi unreachable passes only for 30 minutes (TOTUM_HEALTH_GRACE_MINUTES) from
# when it was first seen down, kept in totum-update-health-down beside that record (TOTUM_HEALTH_DOWN_STATE; also
# written by deploy-when-idle.sh when /health is unreadable after a build). The down record is cleared only when
# /health answers with a release number on two runs in a row: the first answer marks it "answered" and records no
# successful check, and a failure after that keeps the first time, so a container down on alternate runs still runs
# out of grace (one up for two runs in a row between falls is not caught; the restart count below is the backstop).
# The Pi
# busy counts as a good check, but busy on every run for 48 hours (TOTUM_BUSY_LIMIT_HOURS) since it was first seen
# busy (totum-update-busy-since, TOTUM_BUSY_STATE, cleared by any other good check and by a deploy that replaced the
# container, healthy or not) needs a person. A record that is
# not digits, dated in the future, too large or with a leading zero is reset to now and said; a record that cannot
# be written, or does not hold what was written when read back, fails the run.
#
# Every run first asks `timedatectl show -p NTPSynchronized --value` (TOTUM_TIMEDATECTL; stdout is the answer, any
# stderr is logged on its own, each through a temporary file read once it returns), through `timeout -k 5`
# (TOTUM_TIMEOUT; the kill-after grace is TOTUM_KILL_AFTER_SECONDS, 5 by default, at least 1) with its own limit
# (TOTUM_SYSTEMD_TIMEOUT_SECONDS, 10 by default, at least 1), so a wedged systemd costs at most 15 s; a timeout, or
# no temporary file to answer into (then it is not asked at all), is treated as a timedatectl that failed (below).
# On anything but yes it judges nothing and exits 0, recording the uptime (not the
# clock) when it was first seen unsynced (TOTUM_UNSYNCED_STATE, which the unit sets to its RuntimeDirectory,
# /run/totum-update/unsynced-since; by hand, totum-update-unsynced-since in $XDG_RUNTIME_DIR or /run/user/<uid>
# (TOTUM_RUNTIME_BASE) when writable, which a boot empties, else beside the last-ok record, where an uptime larger than
# the current one marks it as from an earlier boot); unsynced for 6 hours of uptime (TOTUM_UNSYNCED_LIMIT_HOURS, at
# least 1) exits 15. A synced run clears that record; a timedatectl that is missing or fails is said, the unsynced
# count is left as it was, and the run carries on. A record older than this boot (from /proc/uptime,
# TOTUM_UPTIME_FILE) is aged from the boot, so time powered off never counts towards a limit: a Pi that reboots more
# often than every 6 hours never exits 10 or 15, and one that reboots more often than every 30 minutes never exits 12
# (the stated trade-off, ADR 250). After reading /health, every run that gets that far logs totum-fetch's docker
# restart count (docker inspect, read-only; TOTUM_CONTAINER) through `timeout -k 5` (TOTUM_TIMEOUT,
# TOTUM_DOCKER_TIMEOUT_SECONDS, 20 by default, at least 1) into a temporary file read once timeout returns, so a wedged
# dockerd, or a docker left running after sudo was killed, costs at most 25 s. Temporary files come from mktemp
# (TOTUM_MKTEMP), else the unsynced record's folder (created with umask 077 and never over a file already there).
# timedatectl, docker inspect and systemctl get /dev/null as their stdin.
#
# After deploy-when-idle.sh returns, whatever it returned, it asks `systemctl show <units> -p NeedDaemonReload
# --value` (TOTUM_SYSTEMCTL, under the same timeout as timedatectl) about every unit file in the clone's
# server/systemd (TOTUM_UNIT_DIR; one systemd never loaded answers no). The units are linked from the clone, so a
# pull that changed one leaves systemd running the old copy: on a yes it logs "the unit files changed; run sudo
# systemctl daemon-reload" with the units named. It never runs that itself, and a query that fails, times out or
# answers a different number of values is said and the run carries on.
#
# Going back (ADR 267). When deploy-when-idle.sh left a pending record (.git/totum-update-pending: a run killed between
# starting a release and proving it), the run first calls it with --finish, before it reads /health. A release noted in
# .git/totum-update-bad-release (it was not healthy here) is not handed over again: the run says "skipping" and exits
# 18, so the unit stays failed while the Pi is held back, until Latest is a newer release. It gets one more try,
# 6 hours after its first failure, since the cause can pass (a full disk, a slow start); after a second failure, none.
# Once /health has given no HTTP answer for its grace, or going back has failed, the run asks GitHub all the same, and
# when Latest is newer than the release of the container that is down it hands it over with TOTUM_SERVER_DOWN=1;
# deploy-when-idle.sh then checks for itself that the server is down. Otherwise it exits 12 (or 11 or 19) as the
# server is still down; so does any fault on that route, however passing. A /health that answers an HTTP error is
# never taken as down: GitHub is not asked, and it is exit 12 past its grace, or 11 or 19 at once when going back failed.
#
# The whole script is one { ... } group, so the shell has read all of it before a pull can replace this file.
#
# Exit 0: a successful check, a passing fault within 6 hours of the last one, the clock not synced yet for less
# than its limit, or updates held (here, or found by deploy-when-idle.sh, its exit 16; nothing recorded).
# TOTUM_STALE_HOURS=0 fails the first passing fault at once (exit 10), as a grace or busy limit of 0 does.
# Passing faults: curl could not resolve, connect or finish (exit 6, 7, 28, 35, 52, 56), an HTTP 429 or 5xx, GitHub
# answering something not JSON, /health unreachable within its grace, whether updates are held unreadable, and from
# deploy-when-idle.sh the Pi's release unreadable before the pull (6), a failed fetch or pull (9), whether updates
# are held unreadable (17) and another deploy holding the lock (75).
# Exit 2: a numeric setting (TOTUM_STALE_HOURS, TOTUM_HEALTH_GRACE_MINUTES, TOTUM_BUSY_LIMIT_HOURS,
# TOTUM_UNSYNCED_LIMIT_HOURS, TOTUM_DOCKER_TIMEOUT_SECONDS, TOTUM_SYSTEMD_TIMEOUT_SECONDS, TOTUM_KILL_AFTER_SECONDS)
# that is not a whole number, or 0 for the four that must be at least 1 (TOTUM_UNSYNCED_LIMIT_HOURS,
# TOTUM_DOCKER_TIMEOUT_SECONDS, TOTUM_SYSTEMD_TIMEOUT_SECONDS, TOTUM_KILL_AFTER_SECONDS).
# Exit 4: needs a person: any other curl failure (127 no curl, an HTTP 403 or 404 ...), /health answering something
# that is not JSON or whose version is not a release number (no version, a debug build; both judged before GitHub
# is asked and before /health counts as having answered: in all of these an "answered" mark on the down record is
# removed, keeping its time), Latest's tag not a release number (checked before $(...) can strip a trailing newline
# or drop a NUL), Latest not saying prerelease false and draft false as JSON booleans.
# Exit 10: passing faults for more than 6 hours with no successful check.
# Exit 11: deploy-when-idle.sh rebuilt the release but /health did not report it in time (deployed but not healthy) and
# it did not go back.
# Exit 12: /health unreachable for longer than its grace.
# Exit 13: a record could not be written or cleared.
# Exit 14: busy on every run for longer than its limit, with no deploy.
# Exit 15: the clock has not synced for longer than its limit (counted in uptime), so nothing can be judged.
# Exit 18: the Pi went back to the release before Latest, or is still on it because Latest was not healthy here.
# Exit 19: Latest was not healthy, and going back failed too.
# Any other exit is deploy-when-idle.sh's own, passed on (4 the clone, 7 cannot read the targets or the logs,
# 8 docker compose failed, 20 what is running could not be remembered, 1 a step failed).

tag=update-to-latest
here=$(cd "$(dirname "$0")" && pwd)

. "$here/releases.sh"

health_url=${TOTUM_HEALTH_URL:-http://127.0.0.1:8772/health}
latest_url=${TOTUM_LATEST_URL:-https://api.github.com/repos/dewijones92/totum/releases/latest}
user_agent=${TOTUM_USER_AGENT:-totum-pi-updater}
state_file=$(update_state_file)
stale_hours=${TOTUM_STALE_HOURS:-6}
down_file=$(health_down_file)
grace_minutes=${TOTUM_HEALTH_GRACE_MINUTES:-30}
busy_file=${TOTUM_BUSY_STATE:-$(dirname "$state_file")/totum-update-busy-since}
busy_hours=${TOTUM_BUSY_LIMIT_HOURS:-48}
curl_cmd=${TOTUM_CURL:-curl}
python_cmd=${TOTUM_PYTHON:-python3}
docker_cmd=${TOTUM_DOCKER:-docker}
container=${TOTUM_CONTAINER:-totum-fetch}
timeout_cmd=${TOTUM_TIMEOUT:-timeout}
docker_timeout=${TOTUM_DOCKER_TIMEOUT_SECONDS:-20}
timedatectl_cmd=${TOTUM_TIMEDATECTL:-timedatectl}
systemctl_cmd=${TOTUM_SYSTEMCTL:-systemctl}
systemd_timeout=${TOTUM_SYSTEMD_TIMEOUT_SECONDS:-10}
kill_after=${TOTUM_KILL_AFTER_SECONDS:-5}
unit_dir=${TOTUM_UNIT_DIR:-$(dirname "$(clone_git_dir)")/server/systemd}
uptime_file=${TOTUM_UPTIME_FILE:-/proc/uptime}
unsynced_hours=${TOTUM_UNSYNCED_LIMIT_HOURS:-6}
mktemp_cmd=${TOTUM_MKTEMP:-mktemp}
runtime_dir=${XDG_RUNTIME_DIR:-${TOTUM_RUNTIME_BASE:-/run/user}/$(id -u)}
if [ -n "${TOTUM_UNSYNCED_STATE:-}" ]; then
    unsynced_file=$TOTUM_UNSYNCED_STATE
elif [ -d "$runtime_dir" ] && [ -w "$runtime_dir" ]; then
    unsynced_file=$runtime_dir/totum-update-unsynced-since
else
    unsynced_file=$(dirname "$state_file")/totum-update-unsynced-since
fi
scratch_dir=$(dirname "$unsynced_file")
deploy_cmd=${TOTUM_DEPLOY:-$here/deploy-when-idle.sh}
timer=$(update_timer)
pending_file=$(update_record pending)
bad_file=$(update_record bad-release)
previous_file=$(update_record previous)
just_recovered=0
server_down=0
down_exit=12

say() { printf '%s %s: %s\n' "$(date '+%H:%M:%S')" "$tag" "$*"; }

one_line() { printf '%s' "$1" | tr '\n' ' ' | cut -c1-"$2"; }

need_whole_number TOTUM_STALE_HOURS "$stale_hours"
need_whole_number TOTUM_HEALTH_GRACE_MINUTES "$grace_minutes"
need_whole_number TOTUM_BUSY_LIMIT_HOURS "$busy_hours"
need_whole_number TOTUM_UNSYNCED_LIMIT_HOURS "$unsynced_hours" 1
need_whole_number TOTUM_DOCKER_TIMEOUT_SECONDS "$docker_timeout" 1
need_whole_number TOTUM_SYSTEMD_TIMEOUT_SECONDS "$systemd_timeout" 1
need_whole_number TOTUM_KILL_AFTER_SECONDS "$kill_after" 1

http_get() {
    got_url=$1
    got_max=$2
    shift 2
    got=$($curl_cmd -sS --max-time "$got_max" -w '\n%{http_code}' "$@" "$got_url" 2>/dev/null)
    got_exit=$?
    got_status=$(printf '%s\n' "$got" | tail -n 1)
    got_body=$(printf '%s\n' "$got" | sed '$d')
    case $got_exit in
        0)
            case $got_status in
                2??) got_kind=ok ;;
                429 | 5??) got_kind=passing ;;
                *) got_kind=person ;;
            esac
            ;;
        6 | 7 | 28 | 35 | 52 | 56) got_kind=passing ;;
        *) got_kind=person ;;
    esac
    case $got_exit in
        0) got_said="HTTP $got_status" ;;
        6) got_said="curl exit 6, could not resolve the host" ;;
        7) got_said="curl exit 7, could not connect" ;;
        28) got_said="curl exit 28, timed out" ;;
        35) got_said="curl exit 35, the TLS handshake failed" ;;
        52) got_said="curl exit 52, the server answered nothing" ;;
        56) got_said="curl exit 56, the connection broke" ;;
        127) got_said="curl exit 127, $curl_cmd was not found" ;;
        *) got_said="curl exit $got_exit" ;;
    esac
}

record_age() {
    rec_now=$(date +%s)
    rec_age=0
    rec_note=
    if [ ! -e "$1" ]; then
        rec_state=none
        return
    fi
    rec_line=$(cat "$1" 2>/dev/null)
    rec=${rec_line%% *}
    case $rec_line in
        *' '*) rec_note=${rec_line#* } ;;
    esac
    case $rec in
        '' | *[!0-9]* | 0?* | ?????????????*)
            say "$1 holds '$(one_line "$rec_line" 30)', which is not a time this script can read (not digits, a leading zero, or too large); resetting it to now"
            write_record "$1"
            rec_note=
            rec_state=reset
            return
            ;;
    esac
    case $rec_note in
        '' | answered) ;;
        *)
            say "$1 holds '$(one_line "$rec_line" 60)', whose note after the time is not one this script writes; resetting it to now"
            write_record "$1"
            rec_note=
            rec_state=reset
            return
            ;;
    esac
    if [ "$rec" -gt "$rec_now" ]; then
        say "$1 says $rec, $((rec - rec_now)) s in the future (a clock that jumped back?); it cannot be trusted, resetting it to now"
        write_record "$1"
        rec_note=
        rec_state=reset
        return
    fi
    rec_age=$((rec_now - rec))
    if [ -n "$boot_at" ] && [ "$rec" -lt "$boot_at" ]; then
        say "$1 says $rec, $(((boot_at - rec) / 60)) min before this boot; counting its age from the boot instead ($(((rec_now - boot_at) / 60)) min ago), so time powered off is not counted"
        rec_age=$((rec_now - boot_at))
    fi
    rec_state=ok
}

clear_record() {
    if [ -e "$1" ]; then
        if ! rm -f "$1" 2>/dev/null; then
            say "could not clear $1; failing, because $2"
            exit 13
        fi
        say "cleared $1: $3"
    fi
}

not_held_back_by_use() {
    clear_record "$busy_file" "a stale busy record would count a later busy spell from too early" "$1, so the Pi is no longer held back by being in use"
}

checked_ok() {
    if [ "${1:-}" != busy ]; then
        not_held_back_by_use "a good check found it not busy"
    fi
    if [ "$just_recovered" = 1 ]; then
        say "not recording a successful check in $state_file: $health_url answered on this run only, after being down; the next run that finds it answering records one"
        exit 0
    fi
    write_record "$state_file"
    say "recorded a successful check in $state_file"
    exit 0
}

health_answered() {
    record_age "$down_file"
    case $rec_state in
        none)
            return
            ;;
        ok)
            if [ "$rec_note" = answered ]; then
                clear_record "$down_file" "a stale record would cut the next outage's grace short" \
                    "$health_url answered on two runs in a row, after being first seen down $((rec_age / 60)) min ago"
                return
            fi
            write_record "$down_file" "$rec answered"
            ;;
        reset)
            write_record "$down_file" "$rec_now answered"
            ;;
    esac
    just_recovered=1
    say "$health_url answers again, after being first seen down $((rec_age / 60)) min ago; $down_file stays, marked answered, until it answers on a second run in a row, so a container down on alternate runs keeps its first time"
}

health_down() {
    say "$1"
    record_age "$down_file"
    case $rec_state in
        none)
            write_record "$down_file"
            say "first seen down now: recorded in $down_file; this passes for up to $grace_minutes min from now"
            ;;
        ok)
            if drop_answered_mark "$down_file"; then
                say "$health_url answered on the last run but not on this one (a container that keeps falling over?); the grace still counts from when it was first seen down, as recorded in $down_file"
            fi
            ;;
    esac
    down_minutes=$((rec_age / 60))
    if [ "$got_exit" -ne 0 ] && { [ "$down_exit" -ne 12 ] || [ "$down_minutes" -ge "$grace_minutes" ]; }; then
        server_down=1
        say "$health_url has given no answer for $down_minutes min (limit $grace_minutes min, first seen down as recorded in $down_file): totum-fetch is down, so a newer release may replace it; asking GitHub"
        return
    fi
    if [ "$down_exit" -ne 12 ]; then
        say "$health_url answers with an error and going back did not get a healthy server ($deploy_cmd --finish exited $down_exit), so this is no passing fault; look at: docker logs totum-fetch. Nothing was deployed, the next run tries again"
        exit "$down_exit"
    fi
    if [ "$down_minutes" -ge "$grace_minutes" ]; then
        say "$health_url has been unreachable for $down_minutes min (limit $grace_minutes min, first seen down as recorded in $down_file): totum-fetch is not answering, which does not pass by itself; look at: docker logs totum-fetch. Nothing was deployed."
        exit 12
    fi
    passing_fault "$health_url unreachable for $down_minutes min of the $grace_minutes min allowed (totum-fetch starting or rebuilding?), so the Pi's release is not known; nothing was deployed"
}

still_down() {
    say "$1"
    say "$health_url has been unreachable for $down_minutes min (limit $grace_minutes min): totum-fetch is not answering, which does not pass by itself; look at: docker logs totum-fetch"
    exit "$down_exit"
}

passing_fault() {
    if [ "$server_down" = 1 ]; then
        still_down "$1"
    fi
    say "$1"
    record_age "$state_file"
    if [ "$rec_state" = none ]; then
        say "no record of a successful check in $state_file; starting the ${stale_hours}-hour clock now"
        write_record "$state_file"
    fi
    minutes=$((rec_age / 60))
    if [ "$minutes" -ge $((stale_hours * 60)) ]; then
        say "no successful check for $((minutes / 60)) h $((minutes % 60)) min (limit $stale_hours h, record in $state_file), only passing faults; failing so the unit shows it"
        exit 10
    fi
    if [ "$rec_state" = none ]; then
        exit 0
    fi
    say "the last successful check was $minutes min ago (failing after $stale_hours h without one); the next run tries again"
    exit 0
}

say "pi-health=$health_url latest=$latest_url deploy=$deploy_cmd state=$state_file stale-after=${stale_hours}h health-down=$down_file health-grace=${grace_minutes}min busy-since=$busy_file busy-limit=${busy_hours}h unsynced-since=$unsynced_file unsynced-limit=${unsynced_hours}h docker-timeout=${docker_timeout}s systemd-timeout=${systemd_timeout}s kill-after=${kill_after}s units=$unit_dir pending=$pending_file bad-release=$bad_file hold-timer=$timer"

boot_at=
if read_uptime "$uptime_file"; then
    boot_at=$(($(date +%s) - uptime_seconds))
    say "booted $((uptime_seconds / 60)) min ago (from $uptime_file); no record's age counts from before then"
else
    say "could not read the time since boot from $uptime_file ('$(one_line "$uptime_line" 40)'); record ages are not limited to this boot"
fi

hold_check() {
    timer_hold "$timer"
    case $hold_state in
        enabled)
            say "$timer is enabled, so updates are not held ($1)"
            ;;
        held)
            say "the update timer is $hold_answer, so updates are held; nothing deployed (is-enabled $timer exit $ask_exit, $1). A hold is not a fault: the unit does not fail and no successful check is recorded"
            exit 0
            ;;
        *)
            passing_fault "could not read whether $timer is enabled ($ask_said, stdout '$hold_answer', $1), so it is not known whether updates are held; refusing, as a hold must fail safe: nothing was deployed. This passes like a network fault, so a systemd that stays unreadable fails the unit once there has been no successful check for ${stale_hours} h"
            ;;
    esac
}

clock_unsynced() {
    if [ -z "$boot_at" ]; then
        say "the clock is not synced yet (NTPSynchronized=$1); nothing judged or recorded, and with no readable time since boot how long it has been unsynced cannot be counted"
        exit 0
    fi
    since=
    if [ -e "$unsynced_file" ]; then
        since_line=$(cat "$unsynced_file" 2>/dev/null)
        since=$since_line
        case $since in
            '' | *[!0-9]* | 0?* | ??????????*)
                say "$unsynced_file holds '$(one_line "$since_line" 30)', which is not seconds of uptime; starting again from now"
                since=
                ;;
        esac
        if [ -n "$since" ] && [ "$since" -gt "$uptime_seconds" ]; then
            say "$unsynced_file says first seen unsynced at $since s of uptime, more than now ($uptime_seconds s), so it is from an earlier boot; starting again from now"
            since=
        fi
    fi
    if [ -z "$since" ]; then
        write_record "$unsynced_file" "$uptime_seconds"
        since=$uptime_seconds
        say "first seen unsynced now, at $uptime_seconds s of uptime: recorded in $unsynced_file"
    fi
    unsynced_minutes=$(((uptime_seconds - since) / 60))
    if [ "$unsynced_minutes" -ge $((unsynced_hours * 60)) ]; then
        say "the clock has not synced for $((unsynced_minutes / 60)) h $((unsynced_minutes % 60)) min (NTPSynchronized=$1, first seen unsynced at $since s of uptime in $unsynced_file, limit ${unsynced_hours} h), nothing can be judged; look at timedatectl timesync-status and the network"
        exit 15
    fi
    say "the clock is not synced yet (NTPSynchronized=$1); nothing judged or recorded (unsynced for $unsynced_minutes min of uptime, of the $unsynced_hours h allowed)"
    exit 0
}

inspect_container() {
    inspect_out=
    inspect_exit=
    inspect_file=$(scratch_file restarts) || return 1
    $timeout_cmd -k "$kill_after" "$docker_timeout" $docker_cmd inspect -f "$1" "$container" >"$inspect_file" 2>&1 </dev/null
    inspect_exit=$?
    inspect_out=$(cat "$inspect_file" 2>/dev/null)
    rm -f "$inspect_file" 2>/dev/null
}

release_that_is_down() {
    pi_release=
    if inspect_container '{{.Config.Image}}' && [ "$inspect_exit" -eq 0 ] && is_release "${inspect_out##*:}"; then
        pi_release=${inspect_out##*:}
        say "the container that is down is on $pi_release (docker's image name '$(one_line "$inspect_out" 80)')"
    elif pi_release=$(record_release "$previous_file"); then
        say "docker did not say which release $container is on ($(one_line "$inspect_out" 120)); taking $pi_release, the one remembered in $previous_file"
    else
        say "docker did not say which release $container is on ($(one_line "$inspect_out" 120)) and none is remembered in $previous_file; any Latest may replace it"
    fi
}

finish_pending() {
    say "$pending_file is there, so an earlier deploy was not finished; handing that to $deploy_cmd --finish before anything else"
    $deploy_cmd --finish
    status=$?
    case $status in
        0) say "deploy-when-idle finished it: nothing is left half done" ;;
        11 | 19)
            say "deploy-when-idle could not get a healthy server back (exit $status); looking for a newer release that can replace it"
            down_exit=$status
            not_held_back_by_use "the earlier run replaced the container"
            ;;
        18)
            say "deploy-when-idle finished it by going back to the release before; the next run looks for a newer one"
            not_held_back_by_use "the container was replaced"
            exit 18
            ;;
        75) passing_fault "another deploy holds the deploy lock, so it is the one to finish that; leaving it to it" ;;
        *)
            say "deploy-when-idle --finish exited $status; read its lines above. Nothing else was tried"
            exit "$status"
            ;;
    esac
}

skip_bad_release() {
    if read_bad_release "$bad_file" && [ "$bad_release" = "$latest" ]; then
        bad_age=$(($(date +%s) - bad_since))
        bad_said="$latest was not healthy on this Pi (failure $bad_tries, $((bad_age / 60)) min ago, in $bad_file)"
        if [ "$bad_tries" -lt 2 ] && [ "$bad_age" -ge $((bad_retry_hours * 3600)) ]; then
            say "$bad_said; $bad_retry_hours h have passed, so it gets its one more try, in case the cause has passed"
            return
        fi
        if [ "$bad_tries" -lt 2 ]; then
            bad_next="one more try once $bad_retry_hours h have passed"
        else
            bad_next="no more tries"
        fi
    elif read_pending "$pending_file" && [ "$pending_release" = "$latest" ]; then
        bad_said="$latest was put in by a run that never finished ($pending_file)"
        bad_next="that is finished first"
    else
        return
    fi
    say "skipping $latest: $bad_said; $bad_next, or as soon as Latest is a newer release. Nothing was deployed, the Pi stays on ${pi_release:-what it has}. Failing so systemctl --failed shows it"
    if [ "$server_down" = 1 ]; then
        still_down "the server is down and Latest cannot help"
    fi
    exit 18
}

unit_files_check() {
    units=
    set +f
    for unit_path in "$unit_dir"/*; do
        case $unit_path in
            *.service | *.timer | *.socket | *.path | *.target | *.mount) units="$units ${unit_path##*/}" ;;
        esac
    done
    set -f
    if [ -z "$units" ]; then
        say "no unit files found in $unit_dir, so systemd was not asked whether any changed"
        return
    fi
    ask_systemd reload $systemctl_cmd show $units -p NeedDaemonReload --value
    if [ "$ask_exit" -ne 0 ]; then
        say "could not ask systemd whether the unit files in $unit_dir changed ($ask_said, stdout '$(one_line "$ask_out" 60)'); carrying on, so if a pull changed one nobody has been told"
        return
    fi
    set -- $ask_out
    answered=$#
    reload_said=
    stale_units=
    for unit in $units; do
        if [ $# -gt 0 ]; then
            reload_said="$reload_said $unit=$1"
            if [ "$1" = yes ]; then
                stale_units="$stale_units $unit"
            fi
            shift
        else
            reload_said="$reload_said $unit=unanswered"
        fi
    done
    unit_count=$(printf '%s\n' $units | wc -l | tr -d ' ')
    if [ "$answered" -ne "$unit_count" ]; then
        say "could not read systemd's answer about the unit files in $unit_dir ($answered value(s) for $unit_count unit(s): '$(one_line "$ask_out" 80)'); carrying on, so if a pull changed one nobody has been told"
    elif [ -n "$stale_units" ]; then
        say "the unit files changed; run sudo systemctl daemon-reload (NeedDaemonReload=yes for:$stale_units; asked about:$reload_said; this script never runs it)"
    else
        say "the unit files are as systemd loaded them (NeedDaemonReload, asked about:$reload_said)"
    fi
}

ask_systemd ntp $timedatectl_cmd show -p NTPSynchronized --value
synced=$ask_out
if [ "$ask_exit" -ne 0 ]; then
    say "could not check whether the clock is synced ($ask_said, stdout '$(one_line "$synced" 60)'); carrying on as if it were, and the unsynced count in $unsynced_file is left as it was"
elif [ "$synced" = yes ]; then
    clear_record "$unsynced_file" "a stale record would count a later unsynced spell from too early" "the clock is synced"
else
    clock_unsynced "$(one_line "$synced" 40)"
fi

hold_check "at the start, before the Pi, docker or GitHub is asked"

if [ -e "$pending_file" ]; then
    finish_pending
fi

http_get "$health_url" 10
health=$got_body

if inspect_container '{{.RestartCount}}'; then
    case $inspect_exit in
        0)
            say "$container restart-count=$(one_line "$inspect_out" 20) (docker's count since the container was created; climbing between runs means it keeps falling over)"
            ;;
        124 | 137)
            say "$container restart count unreadable ($(timed_out_said "$inspect_exit" "$docker_timeout"); dockerd may be wedged); carrying on"
            ;;
        *)
            say "could not read $container's restart count (exit $inspect_exit: $(one_line "$inspect_out" 120)); carrying on"
            ;;
    esac
else
    say "could not make a temporary file for docker inspect's answer ($mktemp_cmd failed, and so did $(dirname "$unsynced_file")); $container's restart count not read"
fi
case $got_kind in
    passing)
        health_down "cannot read $health_url ($got_said)"
        ;;
    person)
        if drop_answered_mark "$down_file"; then
            say "removed the answered mark from $down_file and kept its first-seen-down time: $health_url did not answer with a release on this run, so it has not answered on two runs in a row"
        fi
        say "cannot read $health_url ($got_said, $(one_line "$health" 80)); this does not pass by itself, look at what answers on that port. Nothing was deployed."
        exit 4
        ;;
esac
if [ "$server_down" = 1 ]; then
    release_that_is_down
else
    pi_release=$(printf '%s' "$health" | release_number_json version)
    pi_release_read=$?
    if [ "$pi_release_read" -ne 0 ]; then
        if drop_answered_mark "$down_file"; then
            say "removed the answered mark from $down_file and kept its first-seen-down time: $health_url answered without a release on this run, so it has not answered on two runs in a row"
        fi
        if [ "$pi_release_read" -eq 3 ]; then
            say "the Pi's release '$(one_line "$pi_release" 40)' from $health_url is not a release number like 0.1.1130 (an older build with no version, or a debug build), so it cannot be compared; GitHub was not asked and nothing was deployed"
        else
            say "the answer from $health_url was not readable JSON ($(one_line "$health" 80)); GitHub was not asked and nothing was deployed, look at what answers on that port"
        fi
        exit 4
    fi
    health_answered
fi

http_get "$latest_url" 20 -A "$user_agent" -H 'Accept: application/vnd.github+json'
latest_json=$got_body
case $got_kind in
    passing)
        passing_fault "cannot read GitHub's Latest release at $latest_url ($got_said; unreachable or rate-limited?); the Pi stays on $pi_release"
        ;;
    person)
        say "cannot read GitHub's Latest release at $latest_url ($got_said, $(one_line "$latest_json" 80)); this does not pass by itself. Nothing was deployed."
        exit 4
        ;;
esac
latest_tag=$(printf '%s' "$latest_json" | release_number_json tag_name v)
if [ $? -eq 1 ]; then
    passing_fault "GitHub's answer from $latest_url was not readable JSON ($(one_line "$latest_json" 80)); nothing was deployed"
fi
prerelease=$(printf '%s' "$latest_json" | release_json prerelease)
draft=$(printf '%s' "$latest_json" | release_json draft)
latest=${latest_tag#v}

say "the Pi runs '$(one_line "$pi_release" 40)'; GitHub's Latest is '$(one_line "$latest_tag" 40)' (release '$(one_line "$latest" 40)' prerelease=${prerelease:-unsaid} draft=${draft:-unsaid})"

if [ "$prerelease" != false ] || [ "$draft" != false ]; then
    say "GitHub's Latest '$(one_line "$latest_tag" 40)' says prerelease=${prerelease:-unsaid} draft=${draft:-unsaid}; the Pi follows stable releases only (ADR 202) and takes one only when both say false, so nothing was deployed"
    exit 4
fi
if ! is_release "$latest"; then
    say "GitHub's Latest tag '$(one_line "$latest_tag" 40)' is not v and a release number like v0.1.1130, so it cannot be compared; nothing was deployed"
    exit 4
fi

if [ -z "$pi_release" ]; then
    order=newer
else
    order=$(release_order "$latest" "$pi_release")
fi
if [ "$server_down" = 1 ] && [ "$order" != newer ]; then
    still_down "Latest $latest is not newer than $pi_release, the release that is down, so no release can replace it; nothing was deployed"
fi
case $order in
    same)
        say "up to date: the Pi already runs Latest $latest; nothing to deploy"
        checked_ok
        ;;
    older)
        say "the Pi is ahead: it runs $pi_release, newer than Latest $latest (deployed by hand from a prerelease?); nothing to deploy"
        checked_ok
        ;;
esac

skip_bad_release
hold_check "just before handing $latest to $deploy_cmd"
say "Latest $latest is newer than the Pi's ${pi_release:-unknown release}; server-down=$server_down; handing it to $deploy_cmd, which waits until nothing plays and checks the Pi and the hold again before the pull"
TOTUM_SERVER_DOWN=$server_down TOTUM_ONLY_IF_PI_OLDER=1 $deploy_cmd "$latest"
status=$?
unit_files_check
case $status in
    0)
        say "done: deploy-when-idle deployed $latest (the Pi was on ${pi_release:-an unknown release})"
        checked_ok
        ;;
    5)
        say "deploy-when-idle found the Pi no longer older than $latest before the pull; nothing was deployed"
        checked_ok
        ;;
    16)
        say "deploy-when-idle found updates held (the update timer switched off while it waited); $latest was not deployed and the Pi stays on $pi_release. A hold is not a fault: the unit does not fail and no successful check is recorded"
        exit 0
        ;;
    17)
        passing_fault "deploy-when-idle could not read whether updates are held, so it refused; $latest was not deployed and the Pi stays on $pi_release"
        ;;
    3)
        if [ "$server_down" = 1 ]; then
            still_down "deploy-when-idle found the server in use or serving a moment ago, so $latest waits for the next run"
        fi
        record_age "$busy_file"
        if [ "$rec_state" = none ]; then
            write_record "$busy_file"
            say "first seen busy with $latest waiting: recorded in $busy_file"
        fi
        busy_minutes=$((rec_age / 60))
        if [ "$busy_minutes" -ge $((busy_hours * 60)) ]; then
            say "busy on every run for $((busy_minutes / 60)) h $((busy_minutes % 60)) min with no deploy (limit $busy_hours h, first seen busy as recorded in $busy_file), so the Pi has stayed on $pi_release behind Latest $latest; if nothing has really been playing that long, the serving pattern may be matching lines it should not. This does not pass by itself, look at: tools/pi/deploy-when-idle.sh --check"
            exit 14
        fi
        say "busy, counted as a good check: the Pi answered and is in use, so deploy-when-idle left it on $pi_release; the next run tries $latest again (busy for $busy_minutes min of the $busy_hours h allowed)"
        checked_ok busy
        ;;
    6)
        passing_fault "deploy-when-idle could not read the Pi's release before the pull; nothing was deployed"
        ;;
    9)
        passing_fault "deploy-when-idle could not fetch or pull (a network blip passes; a fault that lasts, such as permissions, a full disk, auth or a rewritten origin/main, fails the unit after ${stale_hours} h); nothing was rebuilt"
        ;;
    75)
        passing_fault "another deploy holds the deploy lock (one by hand, or an earlier run still waiting); leaving it to finish"
        ;;
    11)
        say "deploy-when-idle rebuilt $latest but the container did not report it on $health_url in time (deployed but not healthy; if /health was unreadable it recorded it as first seen down in $down_file); this does not pass by itself, look at: docker logs totum-fetch"
        not_held_back_by_use "the container was replaced"
        exit 11
        ;;
    18)
        say "$latest was not healthy, so deploy-when-idle went back and the release before it answers again; it is not tried again before $bad_retry_hours h have passed, and a newer Latest is taken at once. Failing so systemctl --failed shows it"
        not_held_back_by_use "the container was replaced"
        exit 18
        ;;
    19)
        say "$latest was not healthy and going back failed too, so totum-fetch is down; the next run tries again to go back, and a newer Latest can replace it. Look at: docker logs totum-fetch"
        not_held_back_by_use "the container was replaced"
        exit 19
        ;;
    *)
        say "deploy-when-idle exited $status, so $latest may not be running; read its lines above"
        exit "$status"
        ;;
esac
}
