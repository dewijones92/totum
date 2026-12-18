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

tag=deploy-when-idle
dir=${TOTUM_DEPLOY_DIR:-$HOME/code/totum/server/totum-fetch}
targets_url=${TOTUM_TARGETS_URL:-http://127.0.0.1:8772/targets}
container=${TOTUM_CONTAINER:-totum-fetch}
quiet_minutes=${TOTUM_QUIET_MINUTES:-10}
poll_seconds=${TOTUM_POLL_SECONDS:-60}
max_wait_minutes=${TOTUM_MAX_WAIT_MINUTES:-180}
served_pattern=${TOTUM_SERVED_PATTERN:-'^\[(home\] serving |jellyfin\] stream |cast\]|cast-out\]|cast-target\])'}
not_served_pattern=${TOTUM_NOT_SERVED_PATTERN:-'^\[cast-target\] configured [0-9]+ cast target'}
curl_cmd=${TOTUM_CURL:-curl}
docker_cmd=${TOTUM_DOCKER:-docker}
git_cmd=${TOTUM_GIT:-git}
python_cmd=${TOTUM_PYTHON:-python3}
sleep_cmd=${TOTUM_SLEEP:-sleep}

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

if [ "$check_only" = 0 ]; then
    case "$version" in
        [0-9]*.[0-9]*.[0-9]*) ;;
        *) say "give the release to deploy, for example: deploy-when-idle.sh 0.1.912 (or --check)"; exit 2 ;;
    esac
fi

busy_now=
not_served_now=0
quiet_reason() {
    busy_now=
    not_served_now=0
    answer=$($curl_cmd -fsS --max-time 10 "$targets_url" 2>/dev/null)
    if [ $? -ne 0 ] || [ -z "$answer" ]; then
        busy_now="cannot read $targets_url, so it is not known whether anything is playing"
        return
    fi
    names=$(printf '%s' "$answer" | $python_cmd -c 'import json,sys; d=json.load(sys.stdin); print(", ".join(str(t.get("target",{}).get("label") or t.get("target",{}).get("id")) for t in d.get("targets",[]) if t.get("playing") or t.get("starting")))' 2>/dev/null)
    if [ $? -ne 0 ]; then
        busy_now="the answer from $targets_url was not readable, so it is not known whether anything is playing"
        return
    fi
    if [ -n "$names" ]; then
        busy_now="playing or starting on: $names"
        return
    fi
    logs=$($docker_cmd logs --since "${quiet_minutes}m" "$container" 2>&1)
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

say "release=${version:-none} quiet-for=${quiet_minutes}min poll=${poll_seconds}s give-up-after=${max_wait_minutes}min"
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
    $sleep_cmd "$poll_seconds"
    waited=$((waited + poll_seconds))
done

if [ "$check_only" = 1 ]; then
    exit 0
fi

say "deploying $version: git pull, then docker compose up -d --build in $dir"
cd "$dir" || { say "cannot enter $dir"; exit 1; }
$git_cmd pull --ff-only -q origin main || { say "git pull failed; nothing was rebuilt"; exit 1; }
quiet_reason
if [ -n "$busy_now" ]; then
    say "busy again after the pull ($busy_now); not rebuilding. Run it again when it suits."
    exit 3
fi
TOTUM_VERSION="$version" $docker_cmd compose up -d --build
status=$?
if [ "$status" -ne 0 ]; then
    say "docker compose exited $status; the container may be down, check: docker logs $container"
    exit "$status"
fi
say "done: $container is rebuilt on $version; look for 'listening on' in: docker logs $container"
