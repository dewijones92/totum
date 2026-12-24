#!/bin/sh
# Installs apt packages on a CI runner, giving a hung mirror two minutes and then one more try.
# On 2026-12-24 a plain `apt-get` hung for 41 minutes on main and held up a release; it normally takes 17 s.
# The limit is per attempt, here, because a step's `timeout-minutes` ends the step and leaves nothing to retry.
set -u

for attempt in 1 2; do
    # The first line finishes anything an attempt that was cut off left half installed.
    if sudo timeout --kill-after=10 120 sh -c '
        dpkg --configure -a &&
        apt-get update -qq &&
        DEBIAN_FRONTEND=noninteractive apt-get install -y -qq "$@"
    ' apt-install "$@"; then
        exit 0
    fi
    echo "dewidebug apt-install: attempt $attempt of 2 failed or took over 120 s, installing: $*" >&2
done
echo "::error::apt could not install $* in two attempts"
exit 1
