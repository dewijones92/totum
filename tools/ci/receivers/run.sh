#!/bin/bash
# Plays everything Totum casts to real receivers and says what each did with it: run.sh <folder for what was seen> <receiver...>
# A receiver is <receiver>.sh here (how to get and start it) and an entry in Receiver.kt (how to see what it shows).
# RECEIVERS=newest takes the newest release of each instead of the pinned one.
set -u
here=$(dirname "$(realpath "$0")")
seen=$(realpath -m "$1")
shift
mkdir -p "$seen"
TOTUM_RECEIVER_MEDIA=$(mktemp -d)
export TOTUM_RECEIVER_MEDIA
"$here/media.sh" "$TOTUM_RECEIVER_MEDIA" || exit 1
"$here/shapes.sh" "$TOTUM_RECEIVER_MEDIA" || exit 1
ffmpeg -loglevel error -re -stream_loop -1 -i "$TOTUM_RECEIVER_MEDIA/video.mp4" -c copy -f hls -hls_time 2 -hls_list_size 6 \
    -hls_flags delete_segments+omit_endlist "$TOTUM_RECEIVER_MEDIA/live/live.m3u8" < /dev/null > "$seen/live.log" 2>&1 &
live=$!

result=0
for receiver in "$@"; do
    export TOTUM_RECEIVER=$receiver TOTUM_RECEIVER_OUT=$seen/$receiver
    mkdir -p "$TOTUM_RECEIVER_OUT"
    unset -f start_receiver stop_receiver
    # shellcheck source=/dev/null
    . "$here/$receiver.sh"
    began=$SECONDS
    if ! start_receiver; then
        echo "::error::$receiver did not start"
        result=1
    else
        echo "dewidebug $receiver started after $((SECONDS - began)) s: $TOTUM_RECEIVER_VERSION"
        ./gradlew :cli:test --rerun --tests '*.TsBenchTest' || result=1
        grep '=>' "$TOTUM_RECEIVER_OUT/report.txt"
        { echo "### $TOTUM_RECEIVER_VERSION"; echo; cat "$TOTUM_RECEIVER_OUT/table.md"; } | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
        results=cli/build/test-results/test/TEST-com.dewijones92.totum.cli.serve.cast.receivers.TsBenchTest.xml
        if grep -q '<skipped' "$results"; then
            echo "::error::$receiver was skipped"
            result=1
        fi
        echo "dewidebug $receiver took $((SECONDS - began)) s"
    fi
    stop_receiver
    if [ "$receiver" = castbay ]; then "$here/cpu.sh" "$(ls -d "$TOTUM_RECEIVER_OUT"/work/JOINED-* | tail -1)" 2>&1 | tee "$seen/cpu.txt"; fi
    cat "$TOTUM_RECEIVER_OUT"/work/JOINED*/ffmpeg.log | sort | uniq -c | sort -rn | head -20 > "$TOTUM_RECEIVER_OUT/ffmpeg.txt"
    rm -rf "$TOTUM_RECEIVER_OUT/work"
done
kill "$live"
exit "$result"
