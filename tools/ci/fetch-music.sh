#!/bin/sh
set -eu
into="$1"
mkdir -p "$into"
from=https://archive.org/download/MusopenCollectionAsFlac
fetch() { curl -fsSL --retry 5 --retry-delay 5 --retry-all-errors -o "$into/$1.mp3" "$from/$2"; }
fetch quartet "Beethoven_StringQuartetNo.6inBFlatMajorOp.18/LudwigVanBeethoven-StringQuartetNo.6InBFlatMajorOp.18No.6-04-adagioLaMalinconia.mp3" &
quartet=$!
fetch overture "Beethoven_EgmontOvertureOp.84/LudwigVanBeethoven-EgmontOvertureOp.84.mp3" &
overture=$!
wait "$quartet"
wait "$overture"
ls -l "$into"
