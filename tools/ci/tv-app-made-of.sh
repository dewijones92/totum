#!/bin/sh
# Prints one line that changes when anything the TV app is made of changes, and says nothing else.
# The release job compares it with the line kept beside the published TV app, and builds the TV app only when they differ
# (ADR 297). It reads git's own names for the contents, so it needs no history.
set -eu
set -- tv/src/main tv/build.gradle.kts core/android \
    core/cast/src/main core/cast/build.gradle.kts core/domain/src/main core/domain/build.gradle.kts \
    lib/common/src/main lib/common/build.gradle.kts \
    lib/extractors/src/main lib/extractors/build.gradle.kts lib/media3-ffmpeg tools/ffmpeg \
    gradle gradle.properties build.gradle.kts settings.gradle.kts
found=$(git ls-tree HEAD "$@")
if [ "$(printf '%s\n' "$found" | wc -l)" -ne "$#" ]; then
    echo "tv-app-made-of: one of these is not in the repo any more: $*" >&2
    exit 1
fi
printf '%s\n' "$found" | sha256sum | cut -d ' ' -f 1
