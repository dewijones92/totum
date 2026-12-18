#!/bin/sh
set -u
set -f

# Run on the Pi by the totum-update timer every 15 minutes (ADR 250), or by hand. It compares the release the
# Pi's totum-fetch says it runs (GET /health, "version") with the repo's newest Latest release on GitHub (the
# stable channel; never a prerelease or a draft), and when Latest is newer it hands that release to
# deploy-when-idle.sh with TOTUM_ONLY_IF_PI_OLDER=1, which takes the deploy lock, waits until nothing plays and
# reads the Pi's release again just before the build. It prints every decision with its inputs.
#
#   tools/pi/update-to-latest.sh
#
# On the Pi, fetch.env is root-only, so give docker through sudo and keep the release in its environment:
#   TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker" tools/pi/update-to-latest.sh
#
# Exit 0: deployed, up to date, the Pi ahead, another deploy holding the lock, the Pi stayed busy, the Pi no
# longer older at the build, or a passing fault (GitHub or /health unreachable, rate-limited or not JSON from
# GitHub, the Pi's release unreadable just before the build): the next run tries again.
# Exit 4: needs a person: a release that is not a release number, /health answering something not JSON,
# GitHub calling Latest a prerelease or a draft, or (from deploy-when-idle.sh) a clone off main or with changes.
# Any other exit is deploy-when-idle.sh's own, passed on (a failed pull or build).

tag=update-to-latest
here=$(cd "$(dirname "$0")" && pwd)
health_url=${TOTUM_HEALTH_URL:-http://127.0.0.1:8772/health}
latest_url=${TOTUM_LATEST_URL:-https://api.github.com/repos/dewijones92/totum/releases/latest}
user_agent=${TOTUM_USER_AGENT:-totum-pi-updater}
curl_cmd=${TOTUM_CURL:-curl}
python_cmd=${TOTUM_PYTHON:-python3}
deploy_cmd=${TOTUM_DEPLOY:-$here/deploy-when-idle.sh}

. "$here/releases.sh"

say() { printf '%s %s: %s\n' "$(date '+%H:%M:%S')" "$tag" "$*"; }

first_line() { printf '%s' "$1" | head -n 1 | cut -c1-"$2"; }

say "pi-health=$health_url latest=$latest_url deploy=$deploy_cmd"

health=$($curl_cmd -fsS --max-time 10 "$health_url" 2>&1)
if [ $? -ne 0 ]; then
    say "cannot read $health_url ($(first_line "$health" 160)), so the Pi's release is not known (totum-fetch starting or rebuilding?); nothing was deployed, the next run tries again"
    exit 0
fi
pi_release=$(printf '%s' "$health" | release_json version)
if [ $? -ne 0 ]; then
    say "the answer from $health_url was not readable JSON ($(first_line "$health" 80)); nothing was deployed, look at what answers on that port"
    exit 4
fi

latest_json=$($curl_cmd -fsS --max-time 20 -A "$user_agent" -H 'Accept: application/vnd.github+json' "$latest_url" 2>&1)
if [ $? -ne 0 ]; then
    say "cannot read GitHub's Latest release at $latest_url ($(first_line "$latest_json" 160); unreachable or rate-limited?); the Pi stays on ${pi_release:-an unknown release}, the next run tries again"
    exit 0
fi
latest_tag=$(printf '%s' "$latest_json" | release_json tag_name)
if [ $? -ne 0 ]; then
    say "GitHub's answer from $latest_url was not readable JSON ($(first_line "$latest_json" 80)); nothing was deployed, the next run tries again"
    exit 0
fi
prerelease=$(printf '%s' "$latest_json" | release_json prerelease)
draft=$(printf '%s' "$latest_json" | release_json draft)
latest=${latest_tag#v}

say "the Pi runs '$pi_release'; GitHub's Latest is '$latest_tag' (release '$latest' prerelease=${prerelease:-unsaid} draft=${draft:-unsaid})"

if [ "$prerelease" = true ] || [ "$draft" = true ]; then
    say "GitHub's Latest '$latest_tag' says prerelease=$prerelease draft=$draft; the Pi follows stable releases only (ADR 202), so nothing was deployed"
    exit 4
fi
if ! is_release "$pi_release"; then
    say "the Pi's release '$pi_release' is not a release number like 0.1.1130 (an older build with no version, or a debug build), so it cannot be compared; nothing was deployed"
    exit 4
fi
if ! is_release "$latest"; then
    say "GitHub's Latest tag '$latest_tag' is not v and a release number like v0.1.1130, so it cannot be compared; nothing was deployed"
    exit 4
fi

case $(release_order "$latest" "$pi_release") in
    same)
        say "up to date: the Pi already runs Latest $latest; nothing to deploy"
        exit 0
        ;;
    older)
        say "the Pi is ahead: it runs $pi_release, newer than Latest $latest (deployed by hand from a prerelease?); nothing to deploy"
        exit 0
        ;;
esac

say "Latest $latest is newer than the Pi's $pi_release; handing it to $deploy_cmd, which waits until nothing plays and checks the Pi again before building"
TOTUM_ONLY_IF_PI_OLDER=1 $deploy_cmd "$latest"
status=$?
case $status in
    0)
        say "done: deploy-when-idle deployed $latest (the Pi was on $pi_release)"
        ;;
    3)
        say "deploy-when-idle gave up because the Pi stayed busy; it is still on $pi_release, and the next run tries $latest again"
        exit 0
        ;;
    5)
        say "deploy-when-idle found the Pi no longer older than $latest just before the build; nothing was deployed"
        exit 0
        ;;
    6)
        say "deploy-when-idle could not read the Pi's release just before the build; nothing was deployed, the next run tries again"
        exit 0
        ;;
    75)
        say "another deploy holds the deploy lock (one by hand, or an earlier run still waiting); leaving it to finish"
        exit 0
        ;;
    *)
        say "deploy-when-idle exited $status, so $latest may not be running; read its lines above"
        exit "$status"
        ;;
esac
