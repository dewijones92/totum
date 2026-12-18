#!/bin/sh
set -u
set -f

# Run on the Pi by the totum-update timer every 15 minutes (ADR 250), or by hand. It compares the release the
# Pi's totum-fetch says it runs (GET /health, "version") with the repo's newest Latest release on GitHub (the
# stable channel; it must say prerelease false and draft false), and when Latest is newer it hands that release to
# deploy-when-idle.sh with TOTUM_ONLY_IF_PI_OLDER=1, which takes the deploy lock, waits until nothing plays and
# reads the Pi's release again before the pull. It prints every decision with its inputs.
#
#   tools/pi/update-to-latest.sh
#
# On the Pi, fetch.env is root-only, so give docker through sudo and keep the release in its environment:
#   TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/update-to-latest.sh
#
# A successful check (up to date, the Pi ahead, deployed, or the Pi no longer older at the pull) writes the time
# to the clone's .git/totum-update-last-ok (TOTUM_UPDATE_STATE). A passing fault exits 0 only while that time is
# less than 6 hours old (TOTUM_STALE_HOURS); after that it exits 10, so the unit shows failed.
#
# Exit 0: a successful check, or a passing fault within 6 hours of the last one. Passing faults: curl could not
# resolve, connect or finish (exit 6, 7, 28, 35, 52, 56), an HTTP 429 or 5xx, GitHub answering something not
# JSON, and from deploy-when-idle.sh still busy (3), the Pi's release unreadable before the pull (6), a failed
# fetch or pull (9) and another deploy holding the lock (75).
# Exit 4: needs a person: any other curl failure (127 no curl, an HTTP 403 or 404 ...), /health not JSON, a release
# that is not a release number, Latest not saying prerelease false and draft false.
# Exit 10: passing faults for more than 6 hours with no successful check.
# Any other exit is deploy-when-idle.sh's own, passed on (4 the clone, 7 cannot read the targets or the logs,
# 8 docker compose failed, 1 a step failed).

tag=update-to-latest
here=$(cd "$(dirname "$0")" && pwd)

. "$here/releases.sh"

health_url=${TOTUM_HEALTH_URL:-http://127.0.0.1:8772/health}
latest_url=${TOTUM_LATEST_URL:-https://api.github.com/repos/dewijones92/totum/releases/latest}
user_agent=${TOTUM_USER_AGENT:-totum-pi-updater}
state_file=${TOTUM_UPDATE_STATE:-$(clone_git_dir)/totum-update-last-ok}
stale_hours=${TOTUM_STALE_HOURS:-6}
curl_cmd=${TOTUM_CURL:-curl}
python_cmd=${TOTUM_PYTHON:-python3}
deploy_cmd=${TOTUM_DEPLOY:-$here/deploy-when-idle.sh}

say() { printf '%s %s: %s\n' "$(date '+%H:%M:%S')" "$tag" "$*"; }

one_line() { printf '%s' "$1" | tr '\n' ' ' | cut -c1-"$2"; }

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

write_state() {
    if printf '%s\n' "$(date +%s)" >"$state_file.$$" 2>/dev/null && mv -f "$state_file.$$" "$state_file" 2>/dev/null; then
        return 0
    fi
    say "could not write $state_file, so the time of this check is not recorded"
    return 1
}

checked_ok() {
    write_state && say "recorded a successful check in $state_file"
    exit 0
}

passing_fault() {
    say "$1"
    now=$(date +%s)
    last=$(cat "$state_file" 2>/dev/null)
    case $last in
        '' | *[!0-9]*)
            say "no record of a successful check in $state_file; starting the ${stale_hours}-hour clock now"
            write_state
            exit 0
            ;;
    esac
    minutes=$(((now - last) / 60))
    if [ "$minutes" -ge $((stale_hours * 60)) ]; then
        say "no successful check for $((minutes / 60)) h $((minutes % 60)) min (limit $stale_hours h, record in $state_file), only passing faults; failing so the unit shows it"
        exit 10
    fi
    say "the last successful check was $minutes min ago (failing after $stale_hours h without one); the next run tries again"
    exit 0
}

say "pi-health=$health_url latest=$latest_url deploy=$deploy_cmd state=$state_file stale-after=${stale_hours}h"

http_get "$health_url" 10
health=$got_body
case $got_kind in
    passing)
        passing_fault "cannot read $health_url ($got_said), so the Pi's release is not known (totum-fetch starting or rebuilding?); nothing was deployed"
        ;;
    person)
        say "cannot read $health_url ($got_said, $(one_line "$health" 80)); this does not pass by itself, look at what answers on that port. Nothing was deployed."
        exit 4
        ;;
esac
pi_release=$(printf '%s' "$health" | release_json version)
if [ $? -ne 0 ]; then
    say "the answer from $health_url was not readable JSON ($(one_line "$health" 80)); nothing was deployed, look at what answers on that port"
    exit 4
fi

http_get "$latest_url" 20 -A "$user_agent" -H 'Accept: application/vnd.github+json'
latest_json=$got_body
case $got_kind in
    passing)
        passing_fault "cannot read GitHub's Latest release at $latest_url ($got_said; unreachable or rate-limited?); the Pi stays on $(one_line "${pi_release:-an unknown release}" 40)"
        ;;
    person)
        say "cannot read GitHub's Latest release at $latest_url ($got_said, $(one_line "$latest_json" 80)); this does not pass by itself. Nothing was deployed."
        exit 4
        ;;
esac
latest_tag=$(printf '%s' "$latest_json" | release_json tag_name)
if [ $? -ne 0 ]; then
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
if ! is_release "$pi_release"; then
    say "the Pi's release '$(one_line "$pi_release" 40)' is not a release number like 0.1.1130 (an older build with no version, or a debug build), so it cannot be compared; nothing was deployed"
    exit 4
fi
if ! is_release "$latest"; then
    say "GitHub's Latest tag '$(one_line "$latest_tag" 40)' is not v and a release number like v0.1.1130, so it cannot be compared; nothing was deployed"
    exit 4
fi

case $(release_order "$latest" "$pi_release") in
    same)
        say "up to date: the Pi already runs Latest $latest; nothing to deploy"
        checked_ok
        ;;
    older)
        say "the Pi is ahead: it runs $pi_release, newer than Latest $latest (deployed by hand from a prerelease?); nothing to deploy"
        checked_ok
        ;;
esac

say "Latest $latest is newer than the Pi's $pi_release; handing it to $deploy_cmd, which waits until nothing plays and checks the Pi again before the pull"
TOTUM_ONLY_IF_PI_OLDER=1 $deploy_cmd "$latest"
status=$?
case $status in
    0)
        say "done: deploy-when-idle deployed $latest (the Pi was on $pi_release)"
        checked_ok
        ;;
    5)
        say "deploy-when-idle found the Pi no longer older than $latest before the pull; nothing was deployed"
        checked_ok
        ;;
    3)
        passing_fault "deploy-when-idle gave up because the Pi stayed busy; it is still on $pi_release, and the next run tries $latest again"
        ;;
    6)
        passing_fault "deploy-when-idle could not read the Pi's release before the pull; nothing was deployed"
        ;;
    9)
        passing_fault "deploy-when-idle could not fetch or pull from GitHub; nothing was rebuilt"
        ;;
    75)
        passing_fault "another deploy holds the deploy lock (one by hand, or an earlier run still waiting); leaving it to finish"
        ;;
    *)
        say "deploy-when-idle exited $status, so $latest may not be running; read its lines above"
        exit "$status"
        ;;
esac
