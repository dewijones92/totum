#!/bin/sh
# Downloads the Android SDK parts the emulator needs, trying up to three times.
# Usage: install-emulator-sdk.sh <api level> <target> <arch>
#
# android-emulator-runner downloads the same parts itself, once: a corrupt download ("Error on ZipFile unknown
# archive") then fails the whole job before any test runs, and only a re-run by hand helps. Run before it, this
# leaves it nothing to download. Only the download is tried again, never a test.
set -u

if [ "$#" -ne 3 ]; then
    echo "usage: install-emulator-sdk.sh <api level> <target> <arch>" >&2
    exit 2
fi
sdk=${ANDROID_HOME:?the Android SDK folder}
sdkmanager="$sdk/cmdline-tools/latest/bin/sdkmanager"
image="system-images;android-$1;$2;$3"
# The version android-emulator-runner@v2 asks for. If it moves on, the action downloads the newer one as before.
build_tools="build-tools;37.0.0"

for attempt in 1 2 3; do
    # A download takes about 45 s, so five minutes means it hangs.
    if timeout --kill-after=10 300 sh -c '
        tool=$1
        shift
        yes | "$tool" --licenses > /dev/null
        "$tool" --install "$@" > /dev/null
    ' install "$sdkmanager" "$build_tools" platform-tools "platforms;android-$1" emulator "$image"; then
        echo "dewidebug install-emulator-sdk: $image and the emulator are installed (attempt $attempt)"
        exit 0
    fi
    echo "dewidebug install-emulator-sdk: attempt $attempt of 3 failed or took over 300 s, installing $image" >&2
    # Where sdkmanager keeps a download it has not finished with, so the next attempt cannot meet the broken file.
    rm -rf "${sdk:?}/.downloadIntermediates" "${sdk:?}/.temp"
done
echo "::error::could not download the Android emulator and $image in three attempts"
exit 1
