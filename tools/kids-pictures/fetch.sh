#!/bin/sh
# Usage: fetch.sh <folder for the finished pictures>. Needs curl, git and cwebp.
set -eu
REVISION=1ffb34c752ecf5d402f04cfb4b392c77f57c54bc
here=$(cd "$(dirname "$0")" && pwd)
out=$1
raw=$(mktemp -d)
mkdir -p "$out"
tail -n +2 "$here/pictures.tsv" | while IFS="$(printf '\t')" read -r file _ source blob; do
    address=$(printf '%s' "$source" | sed 's/ /%20/g')
    curl -sSf --retry 3 -o "$raw/$file.png" "https://raw.githubusercontent.com/microsoft/fluentui-emoji/$REVISION/$address"
    [ "$(git hash-object "$raw/$file.png")" = "$blob" ] || { echo "$source is not the picture it was" >&2; exit 1; }
    cwebp -quiet -q 88 -alpha_q 95 -m 6 "$raw/$file.png" -o "$out/$file.webp"
done
rm -r "$raw"
