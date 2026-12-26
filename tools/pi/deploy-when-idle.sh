#!/bin/sh
set -u
set -f
{

# Run by hand, on the Pi, when a release is ready (ADR 235). It waits until the Pi is quiet, then runs the
# documented deploy. It never runs on a timer or from cron: it prints every decision and stops at the limit.
# Since ADR 250 the totum-update timer calls it through update-to-latest.sh with each new Latest release; the
# timer lives in server/systemd/, never here.
#
# On the Pi, fetch.env is root-only, so give docker through sudo and keep the release in its environment:
#   TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/deploy-when-idle.sh 0.1.912
#
#   tools/pi/deploy-when-idle.sh 0.1.912          wait for quiet, then deploy that release
#   tools/pi/deploy-when-idle.sh --check          say whether the Pi is quiet now and change nothing
#
# A deploy holds a flock on the clone's .git/totum-deploy.lock (TOTUM_DEPLOY_LOCK) from before it checks anything
# until it ends, so a run by hand and the timer's run never overlap; the second one says so and stops. The file is
# opened read-only, so it locks whoever created it. It deploys only from a clone on main with no changes to
# tracked files and nothing unpushed. TOTUM_ONLY_IF_PI_OLDER=1 (the timer's route sets it) reads the Pi's release
# again after the wait and before the pull, and deploys nothing unless the Pi is still older. On that route alone it
# also obeys a hold (the update timer switched off, ADR 250): just before the pull, and again just before docker
# compose up -d, it asks `systemctl is-enabled totum-update.timer` (TOTUM_UPDATE_TIMER, TOTUM_SYSTEMCTL) through
# releases.sh's timer_hold, under `timeout -k 5 10` (TOTUM_TIMEOUT, TOTUM_KILL_AFTER_SECONDS,
# TOTUM_SYSTEMD_TIMEOUT_SECONDS, each at least 1) with its answer in a temporary file (TOTUM_MKTEMP, else the clone's
# .git folder, TOTUM_SCRATCH_DIR). Only "enabled" goes on. A deploy by hand never asks and is never held. A hold set
# after the last check, in the seconds before up -d, does not stop that replacement, and the log says so.
#
# The build is given the week (PACKAGES_WEEK, such as 2026-52; TOTUM_PACKAGES_WEEK), so the system packages in the image are
# made anew once a week and a release in the same week adds only its own layer (server/totum-cli/Dockerfile). It is a build
# argument, not an environment variable, because sudo --preserve-env=TOTUM_VERSION would drop that.
#
# After the pull it runs docker compose build, checks for quiet once more (busy: exit 3 with nothing replaced), and
# only then docker compose up -d, which replaces the container. A request that starts in the seconds between that
# last check and the replacement can still be cut (ADR 250). It then polls /health every TOTUM_HEALTHY_POLL_SECONDS
# (10) until the container reports the release it was built on, within TOTUM_HEALTHY_MINUTES (5) counted on one
# clock, seconds since boot from /proc/uptime (TOTUM_UPTIME_FILE; the wall clock when unreadable at the start of the
# wait, chosen once so the two are never mixed; uptime unreadable later ends the wait), that covers the requests as
# well as the sleeps: each request and each sleep is capped to the time left, and a reply that arrives after the
# limit does not count. A /targets answer without a list of targets is unreadable, and so are the logs
# when grep cannot apply a pattern (exit 2, a bad TOTUM_SERVED_PATTERN or TOTUM_NOT_SERVED_PATTERN). When it gives
# up with /health unreadable, it writes the time to update-to-latest.sh's health-down record
# (.git/totum-update-health-down, TOTUM_HEALTH_DOWN_STATE) unless one is there, so the updater's grace starts at the
# failed deploy rather than at its next run; one that is there keeps its time and loses any "answered" mark.
#
# Going back (ADR 267). Before the build it remembers what is running and healthy: the release /health reports, its
# image (docker tag <image id> totum-fetch:previous, one tag that moves, so docker image prune keeps it) and the
# compose file that release came up with (totum-update-good-compose when it is that release's, else the clone's before
# the pull), all in .git/totum-update-previous. If it cannot, it builds and replaces nothing (exit 20). A server that
# answers /targets but not /health is asked three times, 5 s apart; then the timer's route stops there too, while a
# deploy by hand says that there is no fresh way back and goes on, as that is how a person replaces one. Just before
# docker compose up -d it writes .git/totum-update-pending. When up fails, or the release is not healthy in time, it
# notes the release in .git/totum-update-bad-release and starts the remembered image with the remembered compose file
# (up -d --no-build --force-recreate: no build, no network), waits for its /health the same way, and exits 18 or 19.
# With nothing remembered it exits 8 or 11 as before. It does not go back while a target plays through the new release:
# it exits 11 and the next run looks again. --finish (the updater's, whenever a pending record is there) takes up
# a run that was killed: it waits for the pending release unless going back had begun, then goes back.
#
# Old images (ADR 267). Only once a release is proved healthy, and still under the lock, it removes images named
# totum-fetch:<release> that are older than the one running, one at a time and by name. It keeps the running one, the
# remembered one (the record and totum-fetch:previous), the two newest of the rest, and any image that a container uses,
# stopped ones too. It never forces and never prunes, so no other project's image and no build cache is touched. It
# looks before each one whether something plays, and then leaves the rest for the next good update. The release has only
# just started, and its start-up lines ([cast-target], [cast], [cast-out]) would read as serving for 10 minutes, so here
# only /targets and lines about something being sent count. If docker's lists cannot be read, or nothing is remembered, it
# removes nothing. Each removal is said with its count and the free space before and after. Whatever happens here, the
# deploy was good and the exit stays 0.
#
# TOTUM_SERVER_DOWN=1 (the updater's, once /health has been down for its grace, or by hand) lets a release be deployed
# although /targets cannot be read, but only when the server is really down: /targets gave no HTTP answer, and docker
# says the container is absent or not running, or its own health check says "unhealthy" or "starting" and its logs
# show nothing served. Anything else, such as an HTTP error or a container docker calls healthy, is still exit 7.
#
#   TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" TOTUM_SERVER_DOWN=1 tools/pi/deploy-when-idle.sh 0.1.912
#
# The whole script is one { ... } group, so the shell has read all of it before the pull can replace this file.
#
# Exit 0 deployed and answering on the release (or --check: quiet), 1 a step failed or (--check) busy, 2 a bad
# argument or a numeric setting (TOTUM_QUIET_MINUTES, TOTUM_POLL_SECONDS, TOTUM_MAX_WAIT_MINUTES,
# TOTUM_HEALTHY_MINUTES, TOTUM_HEALTHY_POLL_SECONDS) that is not a whole number, 3 still busy at the limit, or busy
# again after the pull or the build (nothing replaced), 4 the clone is not on main, has changes or is ahead of
# origin/main, 5 the Pi is no longer older, 6 the Pi's release could not be read before the pull, 7 the targets or
# the container's logs could not be read, 8 docker compose build or up failed, 9 git could not fetch or pull, 11
# deployed but not healthy (rebuilt, but /health did not report the release in time) and not gone back from (nothing
# remembered, or a target is playing through it), 16 updates are held (the
# timer's route only; nothing replaced), 17 whether they are held could not be read (the timer's route only; nothing
# replaced), 18 the release was not healthy, so it went back and the previous one answers again, 19 it went back and that
# failed too, 20 what is running could not be remembered (nothing replaced), 75 another deploy holds the lock. A bad TOTUM_SYSTEMD_TIMEOUT_SECONDS or TOTUM_KILL_AFTER_SECONDS is 2.

tag=deploy-when-idle
here=$(cd "$(dirname "$0")" && pwd)

. "$here/releases.sh"

dir=${TOTUM_DEPLOY_DIR:-$HOME/code/totum/server/totum-fetch}
targets_url=${TOTUM_TARGETS_URL:-http://127.0.0.1:8772/targets}
health_url=${TOTUM_HEALTH_URL:-http://127.0.0.1:8772/health}
container=${TOTUM_CONTAINER:-totum-fetch}
quiet_minutes=${TOTUM_QUIET_MINUTES:-10}
poll_seconds=${TOTUM_POLL_SECONDS:-60}
max_wait_minutes=${TOTUM_MAX_WAIT_MINUTES:-180}
healthy_minutes=${TOTUM_HEALTHY_MINUTES:-5}
healthy_poll_seconds=${TOTUM_HEALTHY_POLL_SECONDS:-10}
served_pattern=${TOTUM_SERVED_PATTERN:-'^\[(home\] serving |jellyfin\] stream |cast\]|cast-out\]|cast-target\])'}
not_served_pattern=${TOTUM_NOT_SERVED_PATTERN:-'^\[cast-target\] (configured [0-9]+ cast target|dewidebug a phone asks again after |dewidebug .+: its power is now checked every [0-9]+ms \[no phone asked for [0-9]+ms, playing or paused=false\])'}
sent_pattern='^\[(home\] serving |jellyfin\] stream |cast-out\] dewidebug session )'
lock_file=${TOTUM_DEPLOY_LOCK:-$(clone_git_dir)/totum-deploy.lock}
down_file=$(health_down_file)
good_file=$(update_record good-compose)
previous_file=$(update_record previous)
pending_file=$(update_record pending)
bad_file=$(update_record bad-release)
note_file=${TOTUM_WENT_BACK_NOTE:-/var/lib/totum-fetch/home/.totum/pi-went-back.txt}
image_name=${TOTUM_IMAGE:-totum-fetch}
older_kept=2
packages_week=${TOTUM_PACKAGES_WEEK:-$(date +%G-%V)}
compose_file=$dir/docker-compose.yml
only_if_pi_older=${TOTUM_ONLY_IF_PI_OLDER:-0}
server_down_allowed=${TOTUM_SERVER_DOWN:-0}
curl_cmd=${TOTUM_CURL:-curl}
docker_cmd=${TOTUM_DOCKER:-docker}
git_cmd=${TOTUM_GIT:-git}
df_cmd=${TOTUM_DF:-df}
python_cmd=${TOTUM_PYTHON:-python3}
sleep_cmd=${TOTUM_SLEEP:-sleep}
flock_cmd=${TOTUM_FLOCK:-flock}
systemctl_cmd=${TOTUM_SYSTEMCTL:-systemctl}
timeout_cmd=${TOTUM_TIMEOUT:-timeout}
systemd_timeout=${TOTUM_SYSTEMD_TIMEOUT_SECONDS:-10}
kill_after=${TOTUM_KILL_AFTER_SECONDS:-5}
mktemp_cmd=${TOTUM_MKTEMP:-mktemp}
scratch_dir=${TOTUM_SCRATCH_DIR:-$(clone_git_dir)}
timer=$(update_timer)
held_exit=75

say() { printf '%s %s: %s\n' "$(date '+%H:%M:%S')" "$tag" "$*"; }

one_line() { printf '%s' "$1" | tr '\n' ' ' | cut -c1-"$2"; }

need_whole_number TOTUM_QUIET_MINUTES "$quiet_minutes"
need_whole_number TOTUM_POLL_SECONDS "$poll_seconds" 1
need_whole_number TOTUM_MAX_WAIT_MINUTES "$max_wait_minutes"
need_whole_number TOTUM_HEALTHY_MINUTES "$healthy_minutes"
need_whole_number TOTUM_HEALTHY_POLL_SECONDS "$healthy_poll_seconds" 1
need_whole_number TOTUM_SYSTEMD_TIMEOUT_SECONDS "$systemd_timeout" 1
need_whole_number TOTUM_KILL_AFTER_SECONDS "$kill_after" 1

check_only=0
finish_only=0
version=
for arg in "$@"; do
    case "$arg" in
        --check) check_only=1 ;;
        --finish) finish_only=1 ;;
        -*) say "unknown option $arg"; exit 2 ;;
        *) version=$arg ;;
    esac
done

if [ "$check_only$finish_only" = 00 ] && ! is_release "$version"; then
    say "give the release to deploy as three numbers, for example: deploy-when-idle.sh 0.1.912 (or --check); got '$(one_line "$version" 40)'"
    exit 2
fi

server_down() {
    container_runs=0
    case $1 in
        7 | 28 | 52 | 56) ;;
        *)
            down_said="something answers there (curl exit $1), so the server is not down"
            return 1
            ;;
    esac
    found=$($docker_cmd ps -a --filter "name=^$container\$" --format '{{.Names}}' 2>&1 9>&-)
    if [ $? -ne 0 ]; then
        down_said="docker could not say whether $container is there ($(one_line "$found" 120))"
        return 1
    fi
    if [ -z "$found" ]; then
        down_said="there is no container $container"
        return 0
    fi
    state=$($docker_cmd inspect -f '{{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$container" 2>&1 9>&-)
    if [ $? -ne 0 ]; then
        down_said="docker could not say what state $container is in ($(one_line "$state" 120))"
        return 1
    fi
    down_said="docker says $container is '$(one_line "$state" 60)' (state, health check)"
    case $state in
        'running unhealthy' | 'running starting') container_runs=1 ;;
        created\ * | exited\ * | dead\ * | restarting\ *) ;;
        *) return 1 ;;
    esac
}

busy_now=
unreadable_now=
not_served_now=0
server_is_down=0
seen_read=0
pending_phase=
quiet_reason() {
    busy_now=
    unreadable_now=
    not_served_now=0
    server_is_down=0
    down_said=
    answer=$($curl_cmd -fsS --max-time 10 "$targets_url" 2>&1 9>&-)
    targets_exit=$?
    if [ "$targets_exit" -ne 0 ] && [ "$server_down_allowed" = 1 ] && server_down "$targets_exit"; then
        server_is_down=1
        if [ "$container_runs" = 0 ]; then
            return
        fi
        names=
    elif [ "$targets_exit" -ne 0 ] || [ -z "$answer" ]; then
        unreadable_now="cannot read $targets_url ($(one_line "$answer" 120))${down_said:+; $down_said}, so it is not known whether anything is playing"
        return
    else
        target_names || return
    fi
    if [ -n "$names" ]; then
        busy_now="playing or starting on: $names"
        return
    fi
    served_check
}

target_names() {
    names=$(printf '%s' "$answer" | $python_cmd -c '
import json, sys
d = json.load(sys.stdin)
targets = d.get("targets") if isinstance(d, dict) else None
if not isinstance(targets, list):
    sys.exit(3)
print(", ".join(str(t.get("target", {}).get("label") or t.get("target", {}).get("id")) for t in targets if t.get("playing") or t.get("starting")))
' 2>/dev/null 9>&-)
    if [ $? -ne 0 ]; then
        unreadable_now="the answer from $targets_url was not readable JSON with a list of targets ($(one_line "$answer" 80)), so it is not known whether anything is playing"
        return 1
    fi
}

served_check() {
    logs=$($docker_cmd logs --since "${quiet_minutes}m" "$container" 2>&1 9>&-)
    if [ $? -ne 0 ]; then
        unreadable_now="cannot read the logs of $container ($(one_line "$logs" 160)), so it is not known whether anything was served"
        return
    fi
    not_served_now=$(printf '%s\n' "$logs" | grep -Ec "$not_served_pattern")
    grep_exit=$?
    if [ "$grep_exit" -le 1 ]; then
        kept_lines=$(printf '%s\n' "$logs" | grep -Ev "$not_served_pattern")
        grep_exit=$?
    fi
    if [ "$grep_exit" -gt 1 ]; then
        unreadable_now="grep could not apply the not-served pattern '$(one_line "$not_served_pattern" 80)' (TOTUM_NOT_SERVED_PATTERN) to the logs of $container (grep exit $grep_exit), so it is not known whether anything was served"
        return
    fi
    served_lines=$(printf '%s\n' "$kept_lines" | grep -E "$served_pattern")
    grep_exit=$?
    if [ "$grep_exit" -gt 1 ]; then
        unreadable_now="grep could not apply the served pattern '$(one_line "$served_pattern" 80)' (TOTUM_SERVED_PATTERN) to the logs of $container (grep exit $grep_exit), so it is not known whether anything was served"
        return
    fi
    if [ -n "$served_lines" ]; then
        served=$(printf '%s\n' "$served_lines" | wc -l | tr -d ' ')
        last=$(printf '%s\n' "$served_lines" | tail -n 1 | cut -c1-120)
        busy_now="$served log line(s) of serving in the last $quiet_minutes min, the last: $last"
    fi
}

stop_if_unreadable() {
    if [ -n "$unreadable_now" ]; then
        say "$unreadable_now. This is not the same as busy: look at it (is totum-fetch up? can docker run as TOTUM_DOCKER gives it?). Nothing was deployed."
        exit 7
    fi
}

clone_ready() {
    branch=$($git_cmd symbolic-ref --short HEAD 2>/dev/null 9>&-)
    changed=$($git_cmd status --porcelain --untracked-files=no 2>&1 9>&-)
    status_exit=$?
    ahead=unchecked
    if [ "$branch" = main ] && [ "$status_exit" -eq 0 ] && [ -z "$changed" ]; then
        fetched=$($git_cmd fetch -q origin main 2>&1 9>&-)
        if [ $? -ne 0 ]; then
            say "git fetch of origin main failed ($(one_line "$fetched" 160)); nothing was deployed. The timer treats this as passing, which suits a network blip; a fault that lasts (permissions, a full disk, auth, a rewritten origin/main) shows as a failed unit after 6 hours"
            exit 9
        fi
        ahead=$($git_cmd rev-list --count origin/main..HEAD 2>&1 9>&-)
        if [ $? -eq 0 ] && [ "$ahead" = 0 ]; then
            say "the clone is on main with no changes to tracked files and nothing that origin/main lacks"
            return
        fi
    fi
    say "the clone at $dir is not ready to deploy from: branch='${branch:-none (detached or unreadable)}' changed-tracked-files='$(one_line "$changed" 160)' status-exit=$status_exit commits-ahead-of-origin/main='$(one_line "$ahead" 80)'; it must be on main with no changes to tracked files and nothing unpushed. Nothing was deployed."
    exit 4
}

pi_still_older() {
    if [ "$server_is_down" = 1 ]; then
        say "the server is down ($down_said), so there is no release to compare $version with; going on"
        return
    fi
    health=$($curl_cmd -fsS --max-time 10 "$health_url" 2>&1 9>&-)
    if [ $? -ne 0 ]; then
        say "cannot read $health_url before the pull ($(one_line "$health" 160)), so it is not known whether $version is still newer than the Pi; nothing was deployed"
        exit 6
    fi
    if ! pi_now=$(printf '%s' "$health" | release_number_json version); then
        say "the Pi's release before the pull is '$(one_line "$pi_now" 40)', not a release number, so it is not known whether $version is still newer; nothing was deployed"
        exit 6
    fi
    case $(release_order "$version" "$pi_now") in
        newer)
            say "the Pi still runs $pi_now, older than $version; going on to the pull and the build"
            ;;
        same)
            say "the Pi already runs $pi_now (deployed while this one waited?); nothing to deploy, the clone was not pulled"
            exit 5
            ;;
        older)
            say "the Pi now runs $pi_now, newer than $version (deployed while this one waited?); not going back, nothing was deployed and the clone was not pulled"
            exit 5
            ;;
    esac
}

hold_check() {
    if [ "$only_if_pi_older" != 1 ]; then
        return
    fi
    timer_hold "$timer" 9>&-
    case $hold_state in
        enabled)
            say "$timer is enabled, so updates are not held ($1)"
            ;;
        held)
            say "the update timer is $hold_answer, so updates are held; nothing deployed (is-enabled $timer exit $ask_exit, $1). $2"
            exit 16
            ;;
        *)
            say "could not read whether $timer is enabled ($ask_said, stdout '$hold_answer', $1), so it is not known whether updates are held; refusing, as a hold must fail safe. $2"
            exit 17
            ;;
    esac
}

uptime_file=${TOTUM_UPTIME_FILE:-/proc/uptime}
healthy_limit=$((healthy_minutes * 60))
clock_tick() {
    if [ "$clock_source" = wall ]; then
        clock_read=$(date +%s)
    elif read_uptime "$uptime_file"; then
        clock_read=$uptime_seconds
    else
        clock_read=$((healthy_started + healthy_limit))
        say "$uptime_file could not be read during the wait, and the wall clock cannot stand in for it, so the time left is not known; counting the wait as over"
    fi
}

wait_healthy() {
    if read_uptime "$uptime_file"; then
        clock_source=uptime
        healthy_started=$uptime_seconds
        clock_said="seconds since boot from $uptime_file"
    else
        clock_source=wall
        healthy_started=$(date +%s)
        clock_said="the wall clock, as $uptime_file is unreadable"
    fi
    say "waiting up to $healthy_limit s for $health_url to report $1 (timed by $clock_said, chosen once for the whole wait, requests and sleeps alike)"
    while :; do
        clock_tick
        healthy_left=$((healthy_limit - (clock_read - healthy_started)))
        probe_max=10
        if [ "$healthy_left" -lt "$probe_max" ]; then
            probe_max=$healthy_left
        fi
        if [ "$probe_max" -lt 1 ]; then
            probe_max=1
        fi
        seen=$($curl_cmd -fsS --max-time "$probe_max" "$health_url" 2>&1 9>&-)
        if [ $? -eq 0 ]; then
            seen_read=1
            running=$(printf '%s' "$seen" | release_number_json version)
            seen_said="reports '$(one_line "$running" 40)'"
        else
            seen_read=0
            running=
            seen_said="cannot be read ($(one_line "$seen" 120))"
        fi
        clock_tick
        healthy_waited=$((clock_read - healthy_started))
        if [ "$healthy_waited" -le "$healthy_limit" ] && [ -n "$running" ] && [ "$running" = "$1" ]; then
            return 0
        fi
        if [ "$healthy_waited" -ge "$healthy_limit" ]; then
            if [ -n "$running" ] && [ "$running" = "$1" ]; then
                seen_said="reports $1, but only after the limit of $healthy_limit s"
            fi
            return 1
        fi
        nap=$((healthy_limit - healthy_waited))
        if [ "$nap" -gt "$healthy_poll_seconds" ]; then
            nap=$healthy_poll_seconds
        fi
        say "$health_url $seen_said after ${healthy_waited}s, not $1 yet; checking again in ${nap}s"
        $sleep_cmd "$nap" 9>&-
    done
}

clear_file() {
    [ ! -e "$1" ] || rm -f "$1" 2>/dev/null || say "could not remove $1"
}

pi_reports() {
    reported=
    health=$($curl_cmd -fsS --max-time 10 "$health_url" 2>&1 9>&-) || return 1
    reported=$(printf '%s' "$health" | release_number_json version) && return 0
    reported=
    return 2
}

load_previous() {
    back_release=
    back_image=
    set -- $(head -n 1 "$previous_file" 2>/dev/null)
    [ "${1:-}" = '#' ] && is_release "${2:-}" || return 1
    case ${3:-} in
        sha256:?*) ;;
        *) return 1 ;;
    esac
    back_release=$2
    back_image=$3
}

cannot_remember() {
    say "cannot remember what is running, so there would be no way back: $1. Nothing was built or replaced, $container still runs ${reported:-what it ran}"
    exit 20
}

remember_running() {
    remember_try=1
    while :; do
        pi_reports
        remember_said=$?
        if [ "$remember_said" -ne 1 ] || [ "$server_is_down" = 1 ] || [ "$remember_try" -ge 3 ]; then
            break
        fi
        say "cannot read $health_url to remember what is running (try $remember_try of 3: $(one_line "$health" 100)), though $targets_url answers; trying again in 5s"
        $sleep_cmd 5 9>&-
        remember_try=$((remember_try + 1))
    done
    if [ "$remember_said" -ne 0 ]; then
        if [ "$server_is_down" = 0 ] && [ "$only_if_pi_older" = 1 ]; then
            cannot_remember "$targets_url answers, but $health_url gave no release ($(one_line "$health" 100), tries: $remember_try)"
        fi
        if load_previous; then
            say "nothing healthy is running to remember ($health_url: $(one_line "$health" 100)); $back_release, remembered earlier, stays the one to go back to"
        else
            say "nothing healthy is running to remember ($health_url: $(one_line "$health" 100)) and nothing was remembered earlier, so if $version is not healthy there is no way back"
        fi
        return
    fi
    image=$($docker_cmd inspect -f '{{.Image}}' "$container" 2>&1 9>&-)
    [ $? -eq 0 ] || cannot_remember "docker could not say which image $container runs ($(one_line "$image" 160))"
    case $image in
        sha256:?*) ;;
        *) cannot_remember "docker gave '$(one_line "$image" 80)' as the image $container runs" ;;
    esac
    tagged=$($docker_cmd tag "$image" "$image_name:previous" 2>&1 9>&-)
    [ $? -eq 0 ] || cannot_remember "docker could not tag its image as $image_name:previous ($(one_line "$tagged" 160))"
    if [ "$(record_release "$good_file")" = "$reported" ]; then
        compose_ran=$(sed 1d "$good_file" 2>/dev/null)
        compose_from="the one it came up with, kept in $good_file"
    else
        compose_ran=$compose_before
        compose_from="the clone's before the pull, as $good_file does not hold $reported's"
    fi
    [ -n "$compose_ran" ] || cannot_remember "its compose file is empty or unreadable ($compose_from)"
    (write_record "$previous_file" "# $reported $image
$compose_ran") 9>&- || cannot_remember "$previous_file could not be written"
    say "remembered $reported to go back to: image $image, also tagged $image_name:previous; compose file: $compose_from"
}

note_bad() {
    if [ "$pending_phase" = going-back ]; then
        return 0
    fi
    tries=1
    if read_bad_release "$bad_file" && [ "$bad_release" = "$version" ]; then
        tries=$((bad_tries + 1))
        [ "$tries" -le 9 ] || tries=9
    fi
    (write_record "$bad_file" "$version $tries $(date +%s)") 9>&- || return 1
    say "noted $version as a release that was not healthy here (failure $tries, in $bad_file)"
    (write_record "$pending_file" "$version going-back") 9>&- && pending_phase=going-back
    return 0
}

note_down() {
    if [ "$seen_read" = 0 ] && [ -e "$down_file" ]; then
        (drop_answered_mark "$down_file") 9>&-
        case $? in
            0) say "removed the answered mark from $down_file and kept its first-seen-down time, so the updater's grace keeps counting from then and one answer before this deploy does not count towards clearing it" ;;
            1) say "$down_file already records $health_url as down; left as it is, so the updater's grace keeps counting from then" ;;
            *) say "so the answered mark in $down_file could not be removed; the updater may clear it on its next answer" ;;
        esac
    elif [ "$seen_read" = 0 ]; then
        if (write_record "$down_file") 9>&-; then
            say "recorded $health_url as first seen down now in $down_file, so update-to-latest.sh's grace counts from this failed deploy"
        else
            say "so $health_url being down is not recorded; update-to-latest.sh's grace will count from its next run"
        fi
    fi
}

proved() {
    if ! (write_record "$good_file" "# $version
$(cat "$compose_file" 2>/dev/null)") 9>&-; then
        say "so the compose file $version came up with is not kept; the next deploy takes the clone's before its pull instead"
    fi
    if read_bad_release "$bad_file" && [ "$(release_order "$version" "$bad_release")" != older ]; then
        clear_file "$bad_file"
    fi
    clear_file "$note_file"
    clear_file "$pending_file"
}

free_space() {
    free_kb=$($df_cmd -Pk "$images_dir" 2>/dev/null 9>&- | awk 'NR == 2 { print $4 }' 9>&-)
    case $free_kb in
        '' | *[!0-9]*) printf 'unknown' ;;
        *) printf '%s MB' "$((free_kb / 1024))" ;;
    esac
}

sort_old_images() {
    old_releases=
    old_count=0
    kept_images=
    older_seen=0
    while read -r old_release old_id; do
        is_release "$old_release" && [ "$(release_order "$old_release" "$version")" = older ] || continue
        case $old_id in
            sha256:?*) ;;
            *) continue ;;
        esac
        if [ "$old_release" = "$back_release" ] || [ "$old_id" = "$back_image" ] || [ "$old_id" = "$previous_id" ]; then
            kept_images="$kept_images $old_release (to go back to),"
        elif [ "$older_seen" -lt "$older_kept" ]; then
            older_seen=$((older_seen + 1))
            kept_images="$kept_images $old_release,"
        else
            case " $used_images " in
                *" $old_id "* | *" $image_name:$old_release "*)
                    kept_images="$kept_images $old_release (a container uses it),"
                    ;;
                *)
                    old_releases=" $old_release$old_releases"
                    old_count=$((old_count + 1))
                    ;;
            esac
        fi
    done
}

remove_old_images() {
    if [ -e "$pending_file" ]; then
        say "old images: none removed, as $pending_file is still there"
        return
    fi
    if ! load_previous; then
        say "old images: none removed, as $previous_file holds nothing to go back to"
        return
    fi
    listed=$($docker_cmd image ls --no-trunc --format '{{.Tag}} {{.ID}}' "$image_name" 2>&1 9>&-)
    if [ $? -ne 0 ]; then
        say "old images: none removed, as docker could not list them ($(one_line "$listed" 160))"
        return
    fi
    containers=$($docker_cmd ps -aq --no-trunc 2>&1 9>&-)
    if [ $? -ne 0 ] || [ -z "$containers" ]; then
        say "old images: none removed, as docker could not list the containers ($(one_line "$containers" 160))"
        return
    fi
    used_images=$($docker_cmd inspect -f '{{.Image}} {{.Config.Image}}' $containers 2>&1 9>&-)
    if [ $? -ne 0 ]; then
        say "old images: none removed, as docker could not say which are in use ($(one_line "$used_images" 160))"
        return
    fi
    used_images=$(printf '%s' "$used_images" | tr '\n' ' ')
    previous_id=$(printf '%s\n' "$listed" | sed -n 's/^previous //p')
    newest_first=$(printf '%s\n' "$listed" | sort -t. -k1,1nr -k2,2nr -k3,3nr)
    sort_old_images <<EOF
$newest_first
EOF
    kept_images=${kept_images%,}
    say "old images: running $version, keeping${kept_images:- no older one}; to remove, $old_count:${old_releases:- none}"
    if [ "$old_count" -eq 0 ]; then
        return
    fi
    images_dir=$($docker_cmd info -f '{{.DockerRootDir}}' 2>/dev/null 9>&-)
    free_at_first=$(free_space)
    removed=0
    tried=0
    served_pattern=$sent_pattern
    for old_release in $old_releases; do
        quiet_reason
        if [ -n "$busy_now$unreadable_now" ] || [ "$server_is_down" = 1 ]; then
            say "old images: stopping here, the rest goes after the next good update (${busy_now:-${unreadable_now:-$down_said}})"
            break
        fi
        tried=$((tried + 1))
        free_was=$(free_space)
        answer=$($docker_cmd image rm "$image_name:$old_release" 2>&1 9>&-)
        if [ $? -eq 0 ]; then
            removed=$((removed + 1))
            say "old images: removed $image_name:$old_release ($tried of $old_count), free space $free_was before, $(free_space) after"
        else
            say "old images: docker kept $image_name:$old_release ($tried of $old_count): $(one_line "$answer" 160)"
        fi
    done
    say "old images: removed $removed of $old_count; free space in ${images_dir:-an unknown folder} $free_at_first before, $(free_space) after"
}

went_back() {
    if ! note_bad; then
        say "went back to $back_release, which answers on $health_url, but $version could not be noted as bad; $pending_file stays, so the next run notes it before anything else is deployed"
        exit 18
    fi
    if ! (write_record "$good_file" "# $back_release
$(sed 1d "$previous_file" 2>/dev/null)") 9>&-; then
        say "so the compose file $back_release came up with is not kept as the last good one"
    fi
    if ! (write_record "$note_file" "$version $back_release") 9>&-; then
        say "so the phone is not told; the journal and systemctl --failed still say it"
    fi
    clear_file "$pending_file"
    say "went back: $version was not healthy, and $container answers on $health_url with $back_release again. The timer leaves $version alone (one more try after $bad_retry_hours h) and takes the next newer Latest; to see why it failed, read its lines above"
    exit 18
}

go_back() {
    note_bad || say "so $version is not noted as bad yet; $pending_file still names it, so the timer does not deploy it again"
    if ! load_previous; then
        say "there is nothing to go back to: $previous_file holds no release and image"
        note_down
        exit "$1"
    fi
    if pi_reports && [ "$reported" = "$back_release" ]; then
        say "$health_url reports $back_release already, so there is nothing to put back"
        went_back
    fi
    quiet_reason
    case $busy_now in
        'playing or starting on:'*)
            say "not going back to $back_release yet: $version is not healthy but it is in use ($busy_now); the next run looks again"
            exit 11
            ;;
    esac
    say "going back to $back_release: $image_name:$back_release is its remembered image $back_image, started with its compose file from $previous_file; no build, no network"
    tagged=$($docker_cmd tag "$back_image" "$image_name:$back_release" 2>&1 9>&-)
    if [ $? -ne 0 ]; then
        say "docker could not tag $back_image as $image_name:$back_release ($(one_line "$tagged" 160)); trying with whatever $image_name:$back_release is"
    fi
    TOTUM_VERSION="$back_release" $docker_cmd compose -f "$previous_file" --project-directory "$dir" up -d --no-build --force-recreate 9>&-
    status=$?
    if [ "$status" -ne 0 ]; then
        say "going back failed too: docker compose up exited $status for $back_release; $container may be down, look at: docker logs $container. The next run tries again"
        seen_read=0
        note_down
        exit 19
    fi
    say "$container is replaced by $back_release"
    if wait_healthy "$back_release"; then
        went_back
    fi
    say "going back failed too: after ${healthy_waited}s $health_url $seen_said, not $back_release; look at: docker logs $container. The next run tries again"
    note_down
    exit 19
}

finish_pending() {
    if ! read_pending "$pending_file"; then
        say "no deploy was left unfinished ($pending_file holds no release)"
        clear_file "$pending_file"
        exit 0
    fi
    version=$pending_release
    load_previous
    say "an earlier run put $version in and ended before it was proved or gone back from (it was $pending_phase); finishing that first"
    if pi_reports; then
        if [ "$reported" = "$version" ]; then
            proved
            say "done: $container answers on $health_url with $version, so that deploy is good"
            remove_old_images
            exit 0
        fi
        if [ "$reported" = "$back_release" ]; then
            went_back
        fi
        say "$health_url reports $reported, neither $version nor ${back_release:-a remembered release} (deployed by hand?); left alone"
        clear_file "$pending_file"
        exit 0
    fi
    if [ "$pending_phase" != going-back ] && wait_healthy "$version"; then
        proved
        say "done: $container answers on $health_url with $version after ${healthy_waited}s, so that deploy is good"
        remove_old_images
        exit 0
    fi
    say "$version did not become healthy on $health_url"
    go_back 11
}

say "release=${version:-none} quiet-for=${quiet_minutes}min poll=${poll_seconds}s give-up-after=${max_wait_minutes}min healthy-within=${healthy_minutes}min healthy-poll=${healthy_poll_seconds}s only-if-pi-older=$only_if_pi_older server-down-allowed=$server_down_allowed finish=$finish_only lock=$lock_file health-down=$down_file packages-week=$packages_week previous=$previous_file pending=$pending_file bad-release=$bad_file hold-timer=$timer (asked on the timer's route only)"

if [ "$check_only" = 0 ]; then
    if [ ! -e "$lock_file" ]; then
        (: >>"$lock_file") 2>/dev/null
    fi
    if [ ! -r "$lock_file" ]; then
        say "cannot create or read the lock file $lock_file, so nothing was deployed"
        exit 1
    fi
    exec 9<"$lock_file"
    $flock_cmd -n -E "$held_exit" 9
    locked=$?
    if [ "$locked" -eq "$held_exit" ]; then
        say "another deploy holds $lock_file (the timer's, or one by hand); nothing was deployed. If this one should win, stop the totum-update service (or the other run) first, then run this again"
        exit "$held_exit"
    fi
    if [ "$locked" -ne 0 ]; then
        say "$flock_cmd exited $locked, so it is not known whether another deploy is running; nothing was deployed"
        exit 1
    fi
    cd "$dir" || { say "cannot enter $dir"; exit 1; }
    if [ "$finish_only" = 1 ]; then
        finish_pending
    fi
    clone_ready
fi

waited=0
while :; do
    quiet_reason
    stop_if_unreadable
    if [ -z "$busy_now" ]; then
        if [ "$server_is_down" = 1 ]; then
            say "down: $targets_url gives no answer and $down_said, so nothing can be playing through it"
            break
        fi
        say "quiet: nothing is playing or starting, and nothing was served in the last $quiet_minutes min ($not_served_now [cast-target] line(s) about nothing being served not counted)"
        break
    fi
    say "busy: $busy_now"
    if [ "$check_only" = 1 ]; then
        exit 1
    fi
    if [ $((waited + poll_seconds)) -gt $((max_wait_minutes * 60)) ]; then
        say "still busy after $((waited / 60)) min; giving up without deploying. Run it again when it suits."
        exit 3
    fi
    say "waiting ${poll_seconds}s, then checking again (waited $((waited / 60)) min so far)"
    $sleep_cmd "$poll_seconds" 9>&-
    waited=$((waited + poll_seconds))
done

if [ "$check_only" = 1 ]; then
    exit 0
fi

if [ "$only_if_pi_older" = 1 ]; then
    pi_still_older
fi
hold_check "before the pull" "The clone was not pulled and nothing was built."
say "deploying $version: git pull, docker compose build, a last quiet check, then docker compose up -d in $dir"
clone_ready
compose_before=$(cat "$compose_file" 2>/dev/null)
pulled=$($git_cmd pull --ff-only -q origin main 2>&1 9>&-)
if [ $? -ne 0 ]; then
    say "git pull failed ($(one_line "$pulled" 160)); nothing was rebuilt. The timer treats this as passing, which suits a network blip; a fault that lasts (permissions, a full disk, auth, a rewritten origin/main) shows as a failed unit after 6 hours"
    exit 9
fi
quiet_reason
stop_if_unreadable
if [ -n "$busy_now" ]; then
    say "busy again after the pull ($busy_now); not building. Run it again when it suits."
    exit 3
fi
remember_running
TOTUM_VERSION="$version" $docker_cmd compose build --build-arg "PACKAGES_WEEK=$packages_week" 9>&-
status=$?
if [ "$status" -ne 0 ]; then
    say "docker compose build exited $status (this script exits 8 for it); nothing was replaced, $container still runs what it ran, check the build's lines above"
    exit 8
fi
quiet_reason
stop_if_unreadable
if [ -n "$busy_now" ]; then
    say "built but not replaced: busy again ($busy_now); $container still runs what it ran, and the next run builds $version again (from docker's cache) and checks again"
    exit 3
fi
hold_check "the last check, just before docker compose up -d; a hold set after it does not stop this replacement" \
    "$version was built but not started; $container still runs what it ran."
if ! (write_record "$pending_file" "$version starting") 9>&-; then
    say "$version was built but not started, because a run killed from here on could not be finished by the next one; $container still runs what it ran"
    exit 20
fi
pending_phase=starting
TOTUM_VERSION="$version" $docker_cmd compose up -d 9>&-
status=$?
if [ "$status" -ne 0 ]; then
    say "docker compose up exited $status (this script exits 8 for it), unless it can go back; the container may be down, check: docker logs $container"
    seen_read=0
    go_back 8
fi
say "$container is replaced by $version"
if wait_healthy "$version"; then
    proved
    say "done: $container answers on $health_url with $version after ${healthy_waited}s"
    remove_old_images
    exit 0
fi
say "deployed but not healthy: $container was rebuilt on $version, but after ${healthy_waited}s $health_url $seen_said; look at: docker logs $container"
go_back 11
}
