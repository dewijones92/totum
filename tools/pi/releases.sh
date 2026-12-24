# Sourced by update-to-latest.sh, deploy-when-idle.sh and kick-update.sh (ADR 250): the one place that reads a
# release number from JSON, says whether a string is a release number, compares two of them, and names the clone's
# .git folder, where the deploy lock and the updater's last-good-check record live. It also names the updater's
# records (last ok, /health first seen down), writes a record and reads it back (exit 13 when it does not hold what
# was written), and refuses a numeric setting that is not a whole number (exit 2). The scripts that source it define
# say and one_line.
#
# release_number_json <field> [<prefix>] prints the field and returns 0 only when it is a string that, after an
# optional prefix such as GitHub's v, is digits and dots alone (python decides that on the decoded value, before $(...)
# can strip a trailing newline or the shell drop a NUL) and is_release accepts; otherwise it returns 3 and prints its
# JSON text (a NUL as \u0000, a newline as \n; nothing for a missing field), a form that is never a release. Not JSON
# at all, or no python, returns 1. release_json <field>
# prints a JSON boolean as true or false and anything else as its JSON text, so the string "false" is never false.
# drop_answered_mark <down record> keeps the first-seen-down time and removes an "answered" mark (1: no mark).
# read_uptime <file> sets uptime_seconds to the whole seconds since boot in a /proc/uptime-style file (1: unreadable).
# ask_systemd <what> <command...> (update-to-latest.sh, deploy-when-idle.sh and kick-update.sh) runs the command under
# `$timeout_cmd -k $kill_after $systemd_timeout` with /dev/null as stdin and its stdout and stderr each in a temporary
# file (scratch_file: $mktemp_cmd, else a new file in $scratch_dir under umask 077), then sets ask_out (stdout),
# ask_exit and ask_said (the exit, or how it timed out) and logs any stderr; with no temporary file it runs nothing,
# says so and leaves ask_exit 1 and ask_out empty. The caller sets those five variables.
#
# A hold is the update timer switched off (ADR 250). update_timer prints its name (TOTUM_UPDATE_TIMER, else
# totum-update.timer). timer_hold <timer> asks `$systemctl_cmd is-enabled <timer>` through ask_systemd and sets
# hold_state: enabled (the answer is exactly "enabled" and the exit 0), held (any other answer: disabled, masked ...)
# or unknown (no answer, nothing asked, "enabled" with a failing exit, or exit 124, 125, 126, 127 or 137 whatever
# it printed first, since a partial answer cut off by timeout is no answer), and hold_answer
# (the answer on one line). Only enabled goes on, so a hold fails safe; each caller says and exits its own way.
#
# Going back (ADR 267). update_record <name> prints the path of totum-update-<name> beside the last-ok record: pending
# ("<release> starting|going-back", a release put in and not yet proved), bad-release ("<release> <tries> <time>"),
# previous ("# <release> <image id>", then the compose file it ran with) and good-compose (the same for the last
# release proved healthy, with no image). read_bad_release sets bad_release, bad_tries and bad_since, and read_pending
# sets pending_release and pending_phase; both return 1 when there is no record they can read. record_release prints
# the release in the first line of a previous or good-compose record (1: none). bad_retry_hours is how long after its
# first failure a bad release gets its one more try.

bad_retry_hours=6

release_json() {
    ${python_cmd:-python3} -c '
import json, sys
v = json.load(sys.stdin).get(sys.argv[1])
print(("true" if v else "false") if isinstance(v, bool) else ("" if v is None else json.dumps(v)))
' "$1" 2>/dev/null 9>&-
}

release_number_json() {
    number_raw=$(
        ${python_cmd:-python3} -c '
import json, sys
v = json.load(sys.stdin).get(sys.argv[1])
p = sys.argv[2]
n = v[len(p):] if isinstance(v, str) and p and v.startswith(p) else v
if isinstance(n, str) and n and set(n) <= set("0123456789."):
    sys.stdout.write(v)
    sys.exit(0)
sys.stdout.write("" if v is None else json.dumps(v))
sys.exit(3)
' "$1" "${2:-}" 2>/dev/null 9>&-
    )
    number_exit=$?
    if [ "$number_exit" -eq 0 ] && is_release "${number_raw#"${2:-}"}"; then
        printf '%s\n' "$number_raw"
        return 0
    fi
    printf '%s\n' "$number_raw"
    case $number_exit in
        0 | 3) return 3 ;;
    esac
    return 1
}

is_release() {
    case $1 in
        '' | *[!0-9.]*) return 1 ;;
    esac
    printf '%s' "$1" | grep -Eq '^(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})$'
}

release_order() {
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

clone_git_dir() {
    printf '%s/.git' "$(cd "$here/../.." && pwd)"
}

update_state_file() {
    printf '%s' "${TOTUM_UPDATE_STATE:-$(clone_git_dir)/totum-update-last-ok}"
}

health_down_file() {
    printf '%s' "${TOTUM_HEALTH_DOWN_STATE:-$(dirname "$(update_state_file)")/totum-update-health-down}"
}

update_record() {
    printf '%s/totum-update-%s' "$(dirname "$(update_state_file)")" "$1"
}

read_bad_release() {
    bad_release=
    bad_tries=0
    bad_since=0
    set -- $(cat "$1" 2>/dev/null)
    is_release "${1:-}" || return 1
    bad_release=$1
    case ${2:-} in
        [1-9]) bad_tries=$2 ;;
        *) bad_tries=1 ;;
    esac
    case ${3:-} in
        '' | *[!0-9]* | 0?* | ?????????????*) bad_since=$(date +%s) ;;
        *) bad_since=$3 ;;
    esac
}

read_pending() {
    pending_release=
    pending_phase=
    set -- $(cat "$1" 2>/dev/null)
    is_release "${1:-}" || return 1
    pending_release=$1
    pending_phase=${2:-starting}
}

record_release() {
    set -- $(head -n 1 "$1" 2>/dev/null)
    [ "${1:-}" = '#' ] && is_release "${2:-}" || return 1
    printf '%s\n' "$2"
}

write_record() {
    record_value=${2:-$(date +%s)}
    if [ ! -d "$1" ] && printf '%s\n' "$record_value" >"$1.$$" 2>/dev/null && mv -f "$1.$$" "$1" 2>/dev/null &&
        [ "$(cat "$1" 2>/dev/null)" = "$record_value" ]; then
        return 0
    fi
    rm -f "$1.$$" 2>/dev/null
    say "could not write $1 (or it did not hold '$record_value' when read back); failing, because without that record a fault that lasts would pass for ever"
    exit 13
}

drop_answered_mark() {
    mark_line=$(cat "$1" 2>/dev/null)
    mark_time=${mark_line%% *}
    case $mark_line in
        *' answered') ;;
        *) return 1 ;;
    esac
    case $mark_time in
        '' | *[!0-9]*) return 1 ;;
    esac
    write_record "$1" "$mark_time"
}

read_uptime() {
    uptime_line=$(cat "$1" 2>/dev/null)
    uptime_seconds=${uptime_line%%[. ]*}
    case $uptime_seconds in
        '' | *[!0-9]* | ??????????*)
            uptime_seconds=
            return 1
            ;;
    esac
}

need_whole_number() {
    case $2 in
        '' | *[!0-9]* | 0?* | ??????????*)
            say "$1 is '$(one_line "$2" 40)', not a whole number (digits only, no leading zero, at most 9 digits); nothing was done"
            exit 2
            ;;
    esac
    if [ "$2" -lt "${3:-0}" ]; then
        say "$1 is $2, below its least useful value of $3; nothing was done"
        exit 2
    fi
}

scratch_file() {
    made=$($mktemp_cmd 2>/dev/null)
    if [ $? -eq 0 ] && [ -n "$made" ] && [ -f "$made" ]; then
        printf '%s\n' "$made"
        return 0
    fi
    made=$scratch_dir/.totum-update-$1.$$
    if (umask 077 && set -C && : >"$made") 2>/dev/null; then
        printf '%s\n' "$made"
        return 0
    fi
    return 1
}

timed_out_said() {
    case $1 in
        124) printf 'timed out after %s s' "$2" ;;
        137) printf 'timed out after %s s, and killed %s s later because it ignored TERM' "$2" "$kill_after" ;;
        *) return 1 ;;
    esac
}

ask_systemd() {
    ask_what=$1
    shift
    ask_out=
    ask_exit=1
    ask_said="not asked, as there was no temporary file for its answer"
    if ! ask_out_file=$(scratch_file "$ask_what"); then
        say "$1 not asked: could not make a temporary file for its answer ($mktemp_cmd failed, and so did $scratch_dir)"
        return
    fi
    if ! ask_err_file=$(scratch_file "$ask_what-err"); then
        rm -f "$ask_out_file" 2>/dev/null
        say "$1 not asked: could not make a temporary file for its stderr ($mktemp_cmd failed, and so did $scratch_dir)"
        return
    fi
    $timeout_cmd -k "$kill_after" "$systemd_timeout" "$@" >"$ask_out_file" 2>"$ask_err_file" </dev/null
    ask_exit=$?
    ask_out=$(cat "$ask_out_file" 2>/dev/null)
    ask_err=$(cat "$ask_err_file" 2>/dev/null)
    rm -f "$ask_out_file" "$ask_err_file" 2>/dev/null
    if [ -n "$ask_err" ]; then
        say "$1 wrote to stderr: $(one_line "$ask_err" 200)"
    fi
    ask_said=$(timed_out_said "$ask_exit" "$systemd_timeout") || ask_said="$1 exit $ask_exit"
}

update_timer() {
    printf '%s' "${TOTUM_UPDATE_TIMER:-totum-update.timer}"
}

timer_hold() {
    ask_systemd timer $systemctl_cmd is-enabled "$1"
    hold_answer=$(one_line "$ask_out" 60)
    hold_state=held
    case $ask_exit in
        124 | 125 | 126 | 127 | 137) hold_state=unknown ;;
    esac
    [ -n "$hold_answer" ] || hold_state=unknown
    if [ "$hold_answer" = enabled ]; then
        if [ "$ask_exit" -eq 0 ]; then
            hold_state=enabled
        else
            hold_state=unknown
        fi
    fi
}
