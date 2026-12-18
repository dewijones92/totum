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
# Exit 0: the unit was started, or was already running (start is then a no-op and the running check carries on).
# Exit 2: the request was refused; nothing was started.
# Exit 3: sudo or systemctl could not start the unit; the reason is printed.

tag=totum-kick
here=$(cd "$(dirname "$0")" && pwd)

. "$here/releases.sh"

unit=${TOTUM_KICK_UNIT:-totum-update.service}
sudo_cmd=${TOTUM_SUDO:-sudo -n}
systemctl_cmd=${TOTUM_SYSTEMCTL:-systemctl}
logger_cmd=${TOTUM_LOGGER:-logger}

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

before=$($systemctl_cmd is-active "$unit" 2>/dev/null)
[ -n "$before" ] || before=unknown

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
