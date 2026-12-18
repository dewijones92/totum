#!/bin/sh
set -u
set -f

# The forced command of CI's kick key on the Pi (ADR 250, amendment of 18 Dec 2026). When CI promotes a release to
# Latest it runs `ssh pi@<pi> kick <version>`; sshd runs this script instead, with the request in
# SSH_ORIGINAL_COMMAND. It accepts exactly `kick <version>` (three numbers, releases.sh's rule), refuses and logs
# anything else, and otherwise starts totum-update.service without waiting for it. It never deploys anything itself:
# the unit's update-to-latest.sh, its idle guard and the deploy lock decide what happens, exactly as on the timer.
#
#   ~pi/.ssh/authorized_keys:
#     restrict,command="/home/pi/code/totum/tools/pi/kick-update.sh" ssh-ed25519 AAAA... totum-pi-kick
#
# By hand on the Pi:
#   SSH_ORIGINAL_COMMAND="kick 0.1.1130" tools/pi/kick-update.sh
#
# Every line goes to stdout (CI's log shows it) and to the journal (journalctl -t totum-kick).
#
# A hold is the timer switched off (sudo systemctl disable --now totum-update.timer), and the kick obeys it: before
# starting anything it asks `systemctl is-enabled totum-update.timer` (TOTUM_KICK_TIMER, else TOTUM_UPDATE_TIMER;
# TOTUM_SYSTEMCTL) through releases.sh's timer_hold, the same question update-to-latest.sh and the timer's route
# through deploy-when-idle.sh ask, under `timeout -k 5 10` (TOTUM_TIMEOUT, TOTUM_KILL_AFTER_SECONDS,
# TOTUM_SYSTEMD_TIMEOUT_SECONDS, each at least 1), with its answer in a temporary file (TOTUM_MKTEMP, else a new
# file in the clone's .git folder, TOTUM_SCRATCH_DIR). Only the answer "enabled" starts the unit; disabled, masked
# or any other answer, and a query that fails, times out or cannot be asked, start nothing, so a hold fails safe.
# It then asks `systemctl is-active` about the unit the same way, only to say whether a run was already going; if that
# fails or times out it says so and starts the unit anyway, since start does nothing to a unit already running.
# A hold set between this check and the start is caught by the unit itself: update-to-latest.sh asks again at its
# start and before the hand-off, and deploy-when-idle.sh before the pull and before docker compose up -d.
#
# Exit 0: the unit was started, or was already running (start is then a no-op and the running check carries on).
# Exit 2: the request was refused, or a numeric setting is not a whole number or below 1; nothing was started.
# Exit 3: sudo or systemctl could not start the unit; the reason is printed.
# Exit 4: the timer is not enabled (updates are held), or whether it is could not be read; nothing was started.

tag=totum-kick
here=$(cd "$(dirname "$0")" && pwd)

. "$here/releases.sh"

unit=${TOTUM_KICK_UNIT:-totum-update.service}
timer=${TOTUM_KICK_TIMER:-$(update_timer)}
sudo_cmd=${TOTUM_SUDO:-sudo -n}
systemctl_cmd=${TOTUM_SYSTEMCTL:-systemctl}
logger_cmd=${TOTUM_LOGGER:-logger}
timeout_cmd=${TOTUM_TIMEOUT:-timeout}
systemd_timeout=${TOTUM_SYSTEMD_TIMEOUT_SECONDS:-10}
kill_after=${TOTUM_KILL_AFTER_SECONDS:-5}
mktemp_cmd=${TOTUM_MKTEMP:-mktemp}
scratch_dir=${TOTUM_SCRATCH_DIR:-$(clone_git_dir)}

one_line() { printf '%s' "$1" | tr '\n\r\t' '   ' | cut -c1-"$2"; }

say() {
    printf '%s %s: %s\n' "$(date '+%H:%M:%S')" "$tag" "$*"
    $logger_cmd -t "$tag" -- "$*" 2>/dev/null || printf '%s %s: (the journal did not take that line)\n' "$(date '+%H:%M:%S')" "$tag"
}

request=${SSH_ORIGINAL_COMMAND-}
shown=$(one_line "$request" 120)
say "request: '$shown' (${#request} characters)"

refuse() {
    say "refused: $1; this key only accepts 'kick <version>' with a version like 0.1.1130. Nothing was started"
    exit 2
}

case $request in
    'kick '*) version=${request#kick } ;;
    '') refuse "no command was given" ;;
    *) refuse "'$shown' is not a kick" ;;
esac

is_release "$version" || refuse "'$(one_line "$version" 60)' is not a release number"

need_whole_number TOTUM_SYSTEMD_TIMEOUT_SECONDS "$systemd_timeout" 1
need_whole_number TOTUM_KILL_AFTER_SECONDS "$kill_after" 1

timer_hold "$timer"
if [ "$hold_state" = unknown ]; then
    say "could not read whether $timer is enabled ($ask_said, stdout '$hold_answer'), so it is not known whether updates are held; refusing, as a hold must fail safe; nothing started for $version"
    exit 4
fi
if [ "$hold_state" = held ]; then
    say "the update timer is $hold_answer, so updates are held; nothing started (is-enabled $timer exit $ask_exit, for $version)"
    exit 4
fi
say "$timer is enabled, so updates are not held"

ask_systemd state $systemctl_cmd is-active "$unit"
before=$(one_line "$ask_out" 60)
case $ask_exit in
    124 | 125 | 126 | 127 | 137) before= ;;
esac
if [ -z "$before" ]; then
    say "could not read whether $unit is already running ($ask_said, stdout '$(one_line "$ask_out" 60)'); starting it anyway, as start does nothing to a unit that is already running"
    before=unknown
fi

started=$($sudo_cmd $systemctl_cmd start --no-block "$unit" 2>&1)
code=$?
if [ "$code" -ne 0 ]; then
    say "could not start $unit for $version (exit $code: $(one_line "$started" 300)); the timer still checks every 15 minutes"
    exit 3
fi

case $before in
    activating | reloading)
        say "$unit was already running (state=$before), so starting it again does nothing; that run may have read Latest before $version was promoted, and if so the timer's next run deploys it"
        ;;
    *)
        say "started $unit for $version without waiting (it was $before); it deploys only if Latest is newer than the Pi's release, once nothing plays. What it decided: journalctl -u totum-update"
        ;;
esac
exit 0
