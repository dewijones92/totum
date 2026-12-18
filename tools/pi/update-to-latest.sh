#!/bin/sh
set -u
set -f

# Run on the Pi by the totum-update timer every 15 minutes (ADR 250), or by hand. It compares the release the
# Pi's totum-fetch says it runs (GET /health, "version") with the repo's newest Latest release on GitHub (the
# stable channel; never a prerelease), and when Latest is newer it hands that release to deploy-when-idle.sh,
# which waits until nothing plays. It prints every decision with its inputs, and only one runs at a time.
#
#   tools/pi/update-to-latest.sh
#
# On the Pi, fetch.env is root-only, so give docker through sudo and keep the release in its environment:
#   TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/update-to-latest.sh
#
# Exit 0: deployed, already up to date, the Pi ahead, another run holding the lock, or the Pi stayed busy.
# Exit 4: the Pi's release or GitHub's Latest could not be read or compared, so nothing was deployed.
# Any other exit is deploy-when-idle.sh's own, passed on.

tag=update-to-latest
here=$(cd "$(dirname "$0")" && pwd)
health_url=${TOTUM_HEALTH_URL:-http://127.0.0.1:8772/health}
latest_url=${TOTUM_LATEST_URL:-https://api.github.com/repos/dewijones92/totum/releases/latest}
user_agent=${TOTUM_USER_AGENT:-totum-pi-updater}
lock_file=${TOTUM_UPDATE_LOCK:-/tmp/totum-update.lock}
curl_cmd=${TOTUM_CURL:-curl}
python_cmd=${TOTUM_PYTHON:-python3}
flock_cmd=${TOTUM_FLOCK:-flock}
deploy_cmd=${TOTUM_DEPLOY:-$here/deploy-when-idle.sh}
held_exit=75

say() { printf '%s %s: %s\n' "$(date '+%H:%M:%S')" "$tag" "$*"; }

field() {
    $python_cmd -c 'import json,sys; v=json.load(sys.stdin).get(sys.argv[1]); print(v if isinstance(v, str) else "")' "$1" 2>/dev/null
}

is_release() {
    printf '%s' "$1" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$'
}

order() {
    old_ifs=$IFS
    IFS=.
    set -- $1 $2
    IFS=$old_ifs
    for pair in "$1 $4" "$2 $5" "$3 $6"; do
        set -- $pair
        if [ "$1" -gt "$2" ]; then
            echo newer
            return
        fi
        if [ "$1" -lt "$2" ]; then
            echo older
            return
        fi
    done
    echo same
}

say "pi-health=$health_url latest=$latest_url lock=$lock_file deploy=$deploy_cmd"

if ! (true >>"$lock_file") 2>/dev/null; then
    say "cannot open the lock file $lock_file, so nothing was checked or deployed"
    exit 1
fi
exec 9>>"$lock_file"
$flock_cmd -n -E "$held_exit" 9
locked=$?
if [ "$locked" -eq "$held_exit" ]; then
    say "another update is already running (it holds $lock_file); leaving it to finish, nothing else was done"
    exit 0
fi
if [ "$locked" -ne 0 ]; then
    say "$flock_cmd exited $locked, so it is not known whether another update is running; nothing was deployed"
    exit 1
fi

health=$($curl_cmd -fsS --max-time 10 "$health_url" 2>&1)
if [ $? -ne 0 ]; then
    say "cannot read $health_url ($(printf '%s' "$health" | head -n 1 | cut -c1-160)), so the Pi's release is not known; nothing was deployed"
    exit 4
fi
pi_release=$(printf '%s' "$health" | field version)
if [ $? -ne 0 ]; then
    say "the answer from $health_url was not readable JSON ($(printf '%s' "$health" | head -n 1 | cut -c1-80)); nothing was deployed"
    exit 4
fi

latest_json=$($curl_cmd -fsS --max-time 20 -A "$user_agent" -H 'Accept: application/vnd.github+json' "$latest_url" 2>&1)
if [ $? -ne 0 ]; then
    say "cannot read GitHub's Latest release at $latest_url ($(printf '%s' "$latest_json" | head -n 1 | cut -c1-160)); the Pi stays on ${pi_release:-an unknown release}, nothing was deployed"
    exit 4
fi
latest_tag=$(printf '%s' "$latest_json" | field tag_name)
if [ $? -ne 0 ]; then
    say "GitHub's answer from $latest_url was not readable JSON ($(printf '%s' "$latest_json" | head -n 1 | cut -c1-80)); nothing was deployed"
    exit 4
fi
latest=${latest_tag#v}

say "the Pi runs '$pi_release'; GitHub's Latest is '$latest_tag' (release '$latest')"

if ! is_release "$pi_release"; then
    say "the Pi's release '$pi_release' is not three numbers like 0.1.1130 (an older build with no version, or a debug build), so it cannot be compared; nothing was deployed"
    exit 4
fi
if ! is_release "$latest"; then
    say "GitHub's Latest tag '$latest_tag' is not v and three numbers like v0.1.1130, so it cannot be compared; nothing was deployed"
    exit 4
fi

case $(order "$latest" "$pi_release") in
    same)
        say "up to date: the Pi already runs Latest $latest; nothing to deploy"
        exit 0
        ;;
    older)
        say "the Pi is ahead: it runs $pi_release, newer than Latest $latest (deployed by hand from a prerelease?); nothing to deploy"
        exit 0
        ;;
esac

say "Latest $latest is newer than the Pi's $pi_release; handing it to $deploy_cmd, which waits until nothing plays"
$deploy_cmd "$latest"
status=$?
case $status in
    0)
        say "done: deploy-when-idle deployed $latest (the Pi was on $pi_release)"
        ;;
    3)
        say "deploy-when-idle gave up because the Pi stayed busy; it is still on $pi_release, and the next run tries $latest again"
        exit 0
        ;;
    *)
        say "deploy-when-idle exited $status, so $latest may not be running; read its lines above"
        exit "$status"
        ;;
esac
