# Sourced by update-to-latest.sh and deploy-when-idle.sh (ADR 250): the one place that reads a release number from
# JSON, says whether a string is a release number, compares two of them, and names the clone's .git folder, where
# the deploy lock and the updater's last-good-check record live.

release_json() {
    ${python_cmd:-python3} -c '
import json, sys
v = json.load(sys.stdin).get(sys.argv[1])
print(("true" if v else "false") if isinstance(v, bool) else (v if isinstance(v, str) else ""))
' "$1" 2>/dev/null 9>&-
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
