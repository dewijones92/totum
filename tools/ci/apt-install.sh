#!/bin/sh
# Installs Ubuntu packages on a GitHub runner: apt-install.sh <package...>
#
# Only the download is limited (120 s; it normally takes 5 to 20 s) and only the download is tried again, once, from another
# mirror. The runner asks its own cloud's mirror first, and that one can crawl for minutes in one region while the others
# are fast. apt's own timeout sees only a transfer that has stopped, so it stays there (actions/runner-images#14823).
# On 24 and 25 Dec 2026 both tries went to the same slow mirror, and a check was red for nothing.
# The limit is here, because a step's `timeout-minutes` ends the step and leaves nothing to try again.
set -u

if [ "$#" -eq 0 ]; then
    echo "usage: apt-install.sh <package...>" >&2
    exit 2
fi
mirrors=${APT_MIRRORS:-/etc/apt/apt-mirrors.txt}
seconds=120

# Ubuntu's own package lists only, without translations: no other list on the runner can then hold this up.
# The other lists stay on the disk. `-q` keeps apt's line for each file, whose times show what was slow.
options="-q -o Dir::Etc::sourcelist=/etc/apt/sources.list.d/ubuntu.sources -o Dir::Etc::sourceparts=-
    -o APT::Get::List-Cleanup=0 -o APT::Update::Error-Mode=any -o Acquire::Languages=none"

download() {
    # shellcheck disable=SC2016 # expanded by the inner shell
    sudo timeout --kill-after=10 "$seconds" sh -c '
        options=$1
        shift
        apt-get $options update &&
        apt-get $options install -y --no-install-recommends --download-only "$@"
    ' apt-install "$options" "$@"
}

if ! download "$@"; then
    echo "dewidebug apt-install: the download failed or took over $seconds s, for: $*" >&2
    if grep -q 'priority:1$' "$mirrors" && grep -qv 'priority:1$' "$mirrors"; then
        echo "dewidebug apt-install: leaving out $(grep 'priority:1$' "$mirrors" | cut -f1), so the next mirror is asked" >&2
        sudo sed -i '/priority:1$/d' "$mirrors"
    else
        echo "dewidebug apt-install: $mirrors names no other mirror, so the same one is asked again" >&2
    fi
    if ! download "$@"; then
        echo "::error::apt could not download $* in two attempts"
        exit 1
    fi
fi

# From the disk alone. Never cut off half way, and never tried again: a failure here is not the network's.
# shellcheck disable=SC2086 # options are words
if ! sudo env DEBIAN_FRONTEND=noninteractive apt-get $options install -y --no-install-recommends --no-download "$@"; then
    echo "::error::apt downloaded $* but could not install it"
    exit 1
fi
