#!/bin/bash
# Plays every kind of file to stand-ins that refuse what they do not take, and decodes what they accepted: fussy.sh <folder>
set -eu
here=$(dirname "$(realpath "$0")")
TOTUM_RECEIVER_OUT=$(realpath -m "$1")/fussy
TOTUM_FUSSY_MEDIA=$(mktemp -d)
export TOTUM_RECEIVER_OUT TOTUM_FUSSY_MEDIA
mkdir -p "$TOTUM_RECEIVER_OUT"
began=$SECONDS
"$here/fussy-media.sh" "$TOTUM_FUSSY_MEDIA"
result=0
./gradlew :cli:test --rerun --tests '*FussyReceiver*' || result=1
grep -E '^[a-z0-9.-]+ ' "$TOTUM_RECEIVER_OUT/fussy.txt" || true
results=cli/build/test-results/test/TEST-com.dewijones92.totum.cli.serve.cast.receivers
grep -h '^fussy phone:' "$results".*FussyReceiverTest.xml || true
if grep -q '<skipped' "$results".*FussyReceiverTest.xml; then
    echo "::error::the fussy receivers were skipped"
    result=1
fi
rm -rf "$TOTUM_RECEIVER_OUT"/work-*
echo "dewidebug the fussy receivers took $((SECONDS - began)) s"
exit "$result"
