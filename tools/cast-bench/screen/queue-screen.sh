#!/usr/bin/env bash
# The PC screen page's queue panel and play controls (ADR 254), end to end on the REAL bundled screen.html in a headless
# Chromium, against phone-screen-standin.py playing the phone's side with a 6,869-row queue. Runs it twice: on the LAN
# shape (bare /screen paths), served by a phone, and on the relay shape (/c/<session>/screen, ADR 221), served by a
# tablet, which the page then calls a tablet (ADR 292). A second stand-in offering no queue
# checks the panel and keys stay hidden, as on the Pi. Last, a page is closed and fetched again (ADR 336).
#   queue-screen.sh [shots dir]
# Needs: python3 with playwright and its Chromium. Nothing here touches a phone, the Pi or Dewi's browser.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../../.." && pwd)
shots=${1:-$(mktemp -d)}
page=${PAGE:-$repo/core/cast/src/main/resources/screen.html}
lan=18784 relay=18785 plain=18786
session=0123456789abcdef
pids=()
trap 'for p in "${pids[@]}"; do kill "$p" 2>/dev/null || true; done' EXIT
say() { echo "$(date +%T) $*"; }

mkdir -p "$shots"
python3 -u "$here/phone-screen-standin.py" "$page" $lan none queue >"$shots/lan.log" 2>&1 &
pids+=($!)
SCREEN_DEVICE=tablet python3 -u "$here/phone-screen-standin.py" "$page" $relay none queue $session >"$shots/relay.log" 2>&1 &
pids+=($!)
python3 -u "$here/phone-screen-standin.py" "$page" $plain "http://127.0.0.1:18787/never-loaded" direct >"$shots/plain.log" 2>&1 &
pids+=($!)
for port in $lan $relay $plain; do
  for _ in $(seq 1 20); do curl -s -o /dev/null "http://127.0.0.1:$port/" && break; sleep 0.5; done
done

status=0
say "LAN shape"
python3 -u "$here/queue-screen-check.py" "http://127.0.0.1:$lan" "http://127.0.0.1:$plain" "$shots" phone || status=1
mkdir -p "$shots/relay"
say "relay shape"
python3 -u "$here/queue-screen-check.py" "http://127.0.0.1:$relay/c/$session" "http://127.0.0.1:$plain" "$shots/relay" \
  tablet || status=1
say "a page that goes away"
waits=$(sed -n 's/.*RELOADS_WITHIN_MS = \([0-9_]*\)L.*/\1/p' \
  "$repo/core/playback/src/main/kotlin/com/dewijones92/totum/playback/cast/PageWatch.kt" | tr -d _)
python3 -u "$here/page-goodbye-check.py" "http://127.0.0.1:$relay/c/$session" "$waits" || status=1
for shape in lan relay; do
  say "what the $shape stand-in saw"
  cat "$shots/$shape.log"
done
say "screenshots in $shots"
say "result: $([ $status -eq 0 ] && echo PASS || echo FAIL)"
exit $status
