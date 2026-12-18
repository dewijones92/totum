#!/bin/sh
set -u
set -f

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
# A deploy holds a flock on TOTUM_DEPLOY_LOCK (/tmp/totum-deploy.lock) from before it waits until it ends, so a
# run by hand and the timer's run never overlap; the second one says so and stops. It deploys only from a clone
# on main with no changes to tracked files. TOTUM_ONLY_IF_PI_OLDER=1 (the timer's route sets it) reads the
# Pi's release again just before the build and deploys nothing unless the Pi is still older.
#
# Exit 0 deployed (or --check: quiet), 1 a step failed, 2 a bad argument, 3 still busy at the limit,
# 4 the clone is not on main or has changes, 5 the Pi is no longer older, 6 the Pi's release could not be read
# just before the build, 75 another deploy holds the lock; any other is docker compose's own.

tag=deploy-when-idle
here=$(cd "$(dirname "$0")" && pwd)
dir=${TOTUM_DEPLOY_DIR:-$HOME/code/totum/server/totum-fetch}
targets_url=${TOTUM_TARGETS_URL:-http://127.0.0.1:8772/targets}
health_url=${TOTUM_HEALTH_URL:-http://127.0.0.1:8772/health}
container=${TOTUM_CONTAINER:-totum-fetch}
quiet_minutes=${TOTUM_QUIET_MINUTES:-10}
poll_seconds=${TOTUM_POLL_SECONDS:-60}
max_wait_minutes=${TOTUM_MAX_WAIT_MINUTES:-180}
served_pattern=${TOTUM_SERVED_PATTERN:-'^\[(home\] serving |jellyfin\] stream |cast\]|cast-out\]|cast-target\])'}
not_served_pattern=${TOTUM_NOT_SERVED_PATTERN:-'^\[cast-target\] configured [0-9]+ cast target'}
lock_file=${TOTUM_DEPLOY_LOCK:-/tmp/totum-deploy.lock}
only_if_pi_older=${TOTUM_ONLY_IF_PI_OLDER:-0}
curl_cmd=${TOTUM_CURL:-curl}
docker_cmd=${TOTUM_DOCKER:-docker}
git_cmd=${TOTUM_GIT:-git}
python_cmd=${TOTUM_PYTHON:-python3}
sleep_cmd=${TOTUM_SLEEP:-sleep}
flock_cmd=${TOTUM_FLOCK:-flock}
held_exit=75

. "$here/releases.sh"

say() { printf '%s %s: %s\n' "$(date '+%H:%M:%S')" "$tag" "$*"; }

check_only=0
version=
for arg in "$@"; do
    case "$arg" in
        --check) check_only=1 ;;
        -*) say "unknown option $arg"; exit 2 ;;
        *) version=$arg ;;
    esac
done

if [ "$check_only" = 0 ] && ! is_release "$version"; then
    say "give the release to deploy as three numbers, for example: deploy-when-idle.sh 0.1.912 (or --check); got '$version'"
    exit 2
fi

busy_now=
not_served_now=0
quiet_reason() {
    busy_now=
    not_served_now=0
    answer=$($curl_cmd -fsS --max-time 10 "$targets_url" 2>/dev/null 9>&-)
    if [ $? -ne 0 ] || [ -z "$answer" ]; then
        busy_now="cannot read $targets_url, so it is not known whether anything is playing"
        return
    fi
    names=$(printf '%s' "$answer" | $python_cmd -c 'import json,sys; d=json.load(sys.stdin); print(", ".join(str(t.get("target",{}).get("label") or t.get("target",{}).get("id")) for t in d.get("targets",[]) if t.get("playing") or t.get("starting")))' 2>/dev/null 9>&-)
    if [ $? -ne 0 ]; then
        busy_now="the answer from $targets_url was not readable, so it is not known whether anything is playing"
        return
    fi
    if [ -n "$names" ]; then
        busy_now="playing or starting on: $names"
        return
    fi
    logs=$($docker_cmd logs --since "${quiet_minutes}m" "$container" 2>&1 9>&-)
    if [ $? -ne 0 ]; then
        busy_now="cannot read the logs of $container, so it is not known whether anything was served"
        return
    fi
    not_served_now=$(printf '%s\n' "$logs" | grep -Ec "$not_served_pattern")
    served_lines=$(printf '%s\n' "$logs" | grep -Ev "$not_served_pattern" | grep -E "$served_pattern")
    if [ -n "$served_lines" ]; then
        served=$(printf '%s\n' "$served_lines" | wc -l | tr -d ' ')
        last=$(printf '%s\n' "$served_lines" | tail -n 1 | cut -c1-120)
        busy_now="$served log line(s) of serving in the last $quiet_minutes min, the last: $last"
    fi
}

clone_ready() {
    branch=$($git_cmd symbolic-ref --short HEAD 2>/dev/null 9>&-)
    changed=$($git_cmd status --porcelain --untracked-files=no 2>&1 9>&-)
    status_exit=$?
    if [ "$branch" != main ] || [ "$status_exit" -ne 0 ] || [ -n "$changed" ]; then
        say "the clone at $dir is not ready to deploy from: branch='${branch:-none (detached or unreadable)}' changed-tracked-files='$(printf '%s' "$changed" | tr '\n' ' ' | cut -c1-160)' status-exit=$status_exit; it must be on main with no changes to tracked files. Nothing was deployed."
        exit 4
    fi
    say "the clone is on main with no changes to tracked files"
}

pi_still_older() {
    health=$($curl_cmd -fsS --max-time 10 "$health_url" 2>&1 9>&-)
    if [ $? -ne 0 ]; then
        say "cannot read $health_url just before the build ($(printf '%s' "$health" | head -n 1 | cut -c1-160)), so it is not known whether $version is still newer than the Pi; nothing was deployed"
        exit 6
    fi
    pi_now=$(printf '%s' "$health" | release_json version)
    if ! is_release "$pi_now"; then
        say "the Pi's release just before the build is '$pi_now', not a release number, so it is not known whether $version is still newer; nothing was deployed"
        exit 6
    fi
    case $(release_order "$version" "$pi_now") in
        newer)
            say "the Pi still runs $pi_now, older than $version; building"
            ;;
        same)
            say "the Pi already runs $pi_now (deployed while this one waited?); nothing to deploy"
            exit 5
            ;;
        older)
            say "the Pi now runs $pi_now, newer than $version (deployed while this one waited?); not going back, nothing was deployed"
            exit 5
            ;;
    esac
}

say "release=${version:-none} quiet-for=${quiet_minutes}min poll=${poll_seconds}s give-up-after=${max_wait_minutes}min only-if-pi-older=$only_if_pi_older lock=$lock_file"

if [ "$check_only" = 0 ]; then
    if ! (true >>"$lock_file") 2>/dev/null; then
        say "cannot open the lock file $lock_file, so nothing was deployed"
        exit 1
    fi
    exec 9>>"$lock_file"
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
    clone_ready
fi

waited=0
while :; do
    quiet_reason
    if [ -z "$busy_now" ]; then
        say "quiet: nothing is playing or starting, and nothing was served in the last $quiet_minutes min ($not_served_now '[cast-target] configured' line(s) not counted as serving)"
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

say "deploying $version: git pull, then docker compose up -d --build in $dir"
clone_ready
$git_cmd pull --ff-only -q origin main 9>&- || { say "git pull failed; nothing was rebuilt"; exit 1; }
quiet_reason
if [ -n "$busy_now" ]; then
    say "busy again after the pull ($busy_now); not rebuilding. Run it again when it suits."
    exit 3
fi
if [ "$only_if_pi_older" = 1 ]; then
    pi_still_older
fi
TOTUM_VERSION="$version" $docker_cmd compose up -d --build 9>&-
status=$?
if [ "$status" -ne 0 ]; then
    say "docker compose exited $status; the container may be down, check: docker logs $container"
    exit "$status"
fi
say "done: $container is rebuilt on $version; look for 'listening on' in: docker logs $container"
