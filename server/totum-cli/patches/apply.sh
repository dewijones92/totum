#!/bin/sh
set -eu

python="${1:?usage: apply.sh <python that has pyatv installed>}"
here="$(cd "$(dirname "$0")" && pwd)"
site="$(cd / && "$python" -c 'import os, pyatv; print(os.path.dirname(os.path.dirname(pyatv.__file__)))')"
version="$(cd / && "$python" -c 'from importlib.metadata import version; print(version("pyatv"))')"

echo "dewidebug pyatv patches: pyatv ${version} in ${site}"
for patch_file in "$here"/pyatv-pr*.patch; do
    name="$(basename "$patch_file")"
    if patch -p1 -d "$site" --dry-run --reverse --silent < "$patch_file" > /dev/null 2>&1; then
        echo "dewidebug pyatv patches: ${name} is already in this pyatv, skipped"
        continue
    fi
    patch -p1 -d "$site" --forward --no-backup-if-mismatch < "$patch_file"
    echo "dewidebug pyatv patches: ${name} applied"
done
