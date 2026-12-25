#!/bin/sh
# Installs Playwright's Chromium and the Ubuntu packages it needs: install-chromium.sh <the playwright command...>
#   install-chromium.sh python3 -m playwright
#   install-chromium.sh pnpm exec playwright
#
# `playwright install --with-deps` runs its own `apt-get`, once and without a limit. Here Playwright only says what is missing,
# and apt-install.sh gets it. Playwright tries its browser download again by itself.
set -u

if [ "$#" -eq 0 ]; then
    echo "usage: install-chromium.sh <the playwright command...>" >&2
    exit 2
fi
here=$(cd "$(dirname "$0")" && pwd)

# Its exit code is 1 both when packages are missing and when it could not find out, so only its words count.
answer=$("$@" install-deps --dry-run chromium 2>&1)
printf '%s\n' "$answer"
case "$answer" in
    *"Missing system dependencies ("*)
        packages=$(printf '%s\n' "$answer" | sed -n '/^Missing system dependencies (/,$ s/^  \([a-z0-9][a-z0-9.+:-]*\)$/\1/p')
        if [ -z "$packages" ]; then
            echo "::error::Playwright says packages are missing, but names none this script can read"
            exit 1
        fi
        # shellcheck disable=SC2086 # one word for each package
        "$here/apt-install.sh" $packages || exit 1
        ;;
    *"All system dependencies are installed."*) ;;
    *)
        echo "::error::Playwright did not say which system packages Chromium needs"
        exit 1
        ;;
esac
exec "$@" install chromium
