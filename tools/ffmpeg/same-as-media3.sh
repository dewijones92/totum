#!/usr/bin/env bash
# Are the files of lib/media3-ffmpeg still those of the Media3 version we build with? With --take it fetches the right ones.
set -euo pipefail

root=$(cd "$(dirname "$0")/../.." && pwd)
version=$(sed -n 's/^media3 = "\([^"]*\)"$/\1/p' "$root/gradle/libs.versions.toml")
[ -n "$version" ] || { echo "same-as-media3: no Media3 version in gradle/libs.versions.toml" >&2; exit 2; }
from="https://raw.githubusercontent.com/androidx/media/$version/libraries/decoder_ffmpeg"
module="$root/lib/media3-ffmpeg"
java=src/main/java/androidx/media3/decoder/ffmpeg
files="proguard-rules.txt src/main/jni/ffmpeg_jni.cc $java/FfmpegAudioDecoder.java $java/FfmpegAudioRenderer.java
$java/FfmpegDecoderException.java $java/FfmpegLibrary.java"

fetched=$(mktemp -d)
trap 'rm -rf "$fetched"' EXIT
other=0
for file in $files; do
  curl -fsS --retry 4 --retry-all-errors --max-time 60 -o "$fetched/file" "$from/$file"
  if cmp -s "$fetched/file" "$module/$file"; then continue; fi
  if [ "${1:-}" = --take ]; then
    cp "$fetched/file" "$module/$file"
    echo "took $file of Media3 $version"
  else
    echo "::error file=lib/media3-ffmpeg/$file::not the file of Media3 $version; tools/ffmpeg/same-as-media3.sh --take fetches it"
    other=1
  fi
done
[ "$other" -eq 0 ] && echo "lib/media3-ffmpeg is the same as Media3 $version"
exit "$other"
