#!/usr/bin/env bash
# Run the live-YouTube instrumented test through Dewi's home broadband.
#
# WHY: a GitHub runner is a datacentre IP and YouTube bot-checks it, so SabrPlaybackTest comes
# back `Unplayable` and skips. His Pi already runs a WireGuard server whose clients exit the
# home connection (dot-files vpn-stack, `wg-home`), so CI borrows it for this one test. Note the
# Pi's OTHER exits are useless here on purpose: the web proxy and `wg-vpn` both leave via
# PureVPN by design, and a commercial VPN IP is bot-checked at least as hard as a datacentre one.
#
# A file rather than inline YAML for two reasons: `android-emulator-runner` rewrites backslash
# line-continuations inside its `script:` (its own log shows `sh -c \yes | sdkmanager`), which
# silently turned a wrapped gradle command into a task named backslash; and this has to run
# INSIDE that action's script, because it kills the emulator the moment the script returns.
#
# Exit codes are deliberate:
#   0  the live tests RAN and passed, or the tunnel could not come up at all (a home connection is
#      not a build dependency, and CI should not claim the app is broken because a router rebooted)
#   1  the live tests ran and FAILED, or the peer can still reach the LAN
#
# A test FAILURE fails this script. That is a deliberate change of 2026-08-18, and it is the whole
# lesson of that day: YouTube stopped serving the app's streams, `LiveStreamPlaysToItsEndTest` hit
# exactly that, its own `assumeTrue` called it "an environment condition and not this defect", this
# script printed "test SKIPPED", and CI went green while nothing in the app would play. Dewi found
# out by using it. "YouTube refused us" was true as an excuse in August and is now the defect
# itself, so it has to be able to turn the build red.
set -uo pipefail

WG_MTU=${WG_MTU:-1380}
HEARTBEAT_SECONDS=${HEARTBEAT_SECONDS:-30}
INSTRUMENTED_LIVE_TIMEOUT=${INSTRUMENTED_LIVE_TIMEOUT:-25m}
JVM_LIVE_TIMEOUT=${JVM_LIVE_TIMEOUT:-15m}

if [ -z "${WG_CI_CONF:-}" ]; then
  echo "[live-test] no tunnel configured — skipping the live YouTube test"
  exit 0
fi

sudo apt-get update -qq && sudo apt-get install -y -qq wireguard-tools || {
  echo "[live-test] could not install wireguard-tools — skipping"
  exit 0
}

EXPECTED=""
if [ -n "${TOTUM_HOME_SERVER:-}" ]; then
  EXPECTED=$(getent ahostsv4 "$TOTUM_HOME_SERVER" 2>/dev/null | awk 'NR==1 {print $1}')
fi
if [ -n "$EXPECTED" ]; then
  echo "[live-test] expecting the home domain's current address"
else
  EXPECTED="${WG_EXPECTED_EGRESS_IP:-}"
  echo "[live-test] home domain did not resolve; expecting WG_EXPECTED_EGRESS_IP"
fi

printf '%s\n' "$WG_CI_CONF" | sudo tee /etc/wireguard/wg0.conf >/dev/null
sudo chmod 600 /etc/wireguard/wg0.conf

if ! sudo wg-quick up wg0; then
  echo "[live-test] tunnel would not come up — skipping (home connection is not a build dependency)"
  exit 0
fi
trap 'sudo wg-quick down wg0 >/dev/null 2>&1 || true' EXIT

# Never print the IP itself: this repo is PUBLIC, so its logs are. Compare and state a verdict.
EGRESS=$(curl -s --max-time 20 https://api.ipify.org || true)
if [ "$EGRESS" != "$EXPECTED" ]; then
  if [ -z "$EGRESS" ]; then
    echo "[live-test] egress check got NO answer through the tunnel — it is not carrying web traffic; skipping"
  elif [ -z "$EXPECTED" ]; then
    echo "[live-test] no expected home address (domain unresolved, secret unset); skipping"
  else
    echo "[live-test] egress is a DIFFERENT IP from the expected home address; skipping"
  fi
  exit 0
fi
echo "[live-test] egress is the expected residential IP"

# Asserted, never assumed. `wg-home` peers normally get FULL LAN access and this key lives in a
# public repo's secrets; the Pi firewalls this peer to internet-only egress
# (vpn-stack/wg-home-init/10-ci-peer-lockdown.sh). If that has stopped working, everything else
# here is irrelevant and the run must go red.
for TARGET in 192.168.0.1 192.168.0.19; do
  if timeout 5 bash -c "cat < /dev/null > /dev/tcp/$TARGET/80" 2>/dev/null; then
    echo "[live-test] LAN host reachable through the CI peer — LOCKDOWN FAILED"
    exit 1
  fi
done
echo "[live-test] LAN unreachable from the CI peer, as intended"

WG_AUTO_MTU=$(cat /sys/class/net/wg0/mtu 2>/dev/null || echo unknown)
if sudo ip link set dev wg0 mtu "$WG_MTU"; then
  echo "[live-test] tunnel MTU set to $WG_MTU (wg-quick had chosen $WG_AUTO_MTU from the runner's own interface)"
else
  echo "[live-test] could not set the tunnel MTU to $WG_MTU; it stays at $WG_AUTO_MTU"
fi

exempt_runner_control_plane() {
  local default_via default_dev meta ranges count probe probe_dev
  default_via=$(ip -4 route show default table main | awk '{for (i = 1; i < NF; i++) if ($i == "via") {print $(i+1); exit}}')
  default_dev=$(ip -4 route show default table main | awk '{for (i = 1; i < NF; i++) if ($i == "dev") {print $(i+1); exit}}')
  if [ -z "$default_dev" ]; then
    echo "[live-test] no default route in the main table; GitHub's runner service stays inside the tunnel"
    return 0
  fi
  meta=$(curl -fsS --max-time 20 https://api.github.com/meta) || {
    echo "[live-test] could not read https://api.github.com/meta; GitHub's runner service stays inside the tunnel"
    return 0
  }
  ranges=$(printf '%s' "$meta" | python3 "$(dirname "$0")/github_runner_routes.py") || ranges=""
  if [ -z "$ranges" ]; then
    echo "[live-test] no runner-service ranges found in the meta answer; they stay inside the tunnel"
    return 0
  fi
  count=$(printf '%s\n' "$ranges" | wc -l)
  printf '%s\n' "$ranges" | while read -r cidr; do
    if [ -n "$default_via" ]; then
      echo "route add $cidr via $default_via dev $default_dev"
    else
      echo "route add $cidr dev $default_dev"
    fi
  done | sudo ip -force -batch - 2>/dev/null
  probe=$(printf '%s\n' "$ranges" | head -1 | cut -d/ -f1)
  probe_dev=$(ip -4 route get "$probe" | awk '{for (i = 1; i < NF; i++) if ($i == "dev") {print $(i+1); exit}}')
  echo "[live-test] $count GitHub runner-service ranges offered to the main route table via $default_dev; $probe now leaves by ${probe_dev:-unknown}"
}
exempt_runner_control_plane

heartbeat() {
  local tick=0 previous_rx=0 previous_tx=0 rx tx handshake github
  while sleep "$HEARTBEAT_SECONDS"; do
    tick=$((tick + 1))
    read -r rx tx < <(sudo wg show wg0 transfer | awk '{print $2, $3}')
    handshake=$(sudo wg show wg0 latest-handshakes | awk '{print $2}')
    github=$(curl -s -o /dev/null -w '%{http_code} in %{time_total}s' --max-time 10 https://api.github.com/zen || echo "no answer")
    echo "[live-test] heartbeat $(date -u +%T) tick=$tick tunnel received=$(( ${rx:-0} - previous_rx ))B sent=$(( ${tx:-0} - previous_tx ))B" \
      "since the last one, last handshake $(( $(date +%s) - ${handshake:-0} ))s ago; github=$github;" \
      "load=$(cut -d' ' -f1 /proc/loadavg) free_memory_mb=$(awk '/MemAvailable/ {print int($2 / 1024)}' /proc/meminfo)"
    previous_rx=${rx:-0}
    previous_tx=${tx:-0}
  done
}
heartbeat &
HEARTBEAT_PID=$!
trap 'kill "$HEARTBEAT_PID" 2>/dev/null; sudo wg-quick down wg0 >/dev/null 2>&1 || true' EXIT

# Every live test, for the same reason: they need a residential IP. SabrPlaybackTest proves SABR
# playback; LiveDownloadedVideoOfflineTest proves a real yt-dlp download plays with the radios off;
# LiveStreamPlaysToItsEndTest plays a real stream to its actual END, which the deterministic
# version cannot: a generated WAV carries explicit sample sizes, so the extractor never reads to
# the data source's end-of-input. See docs/todos/stalls-near-the-end-of-an-item.md.
#
# LiveSabrDownloadTest proves the app can FETCH a stream itself — the path that reaches the
# members-only videos yt-dlp is refused.
#
# :app only. A bare `connectedDebugAndroidTest` runs every module, and :core:database has no
# class by this name, so the filter matches nothing there and the runner reports
# `initializationError` — a real red build caused entirely by asking the wrong module.
# The same ONE list instrumented-shard.sh excludes, so a test cannot be skipped there and unrun here.
# NOT `package=` plus `class=`: AndroidJUnitRunner INTERSECTS those rather than unioning them, and the
# combination ran a single test while silently skipping the rest — green, with no live coverage.
# `manual:` entries are excluded from CI but not run HERE either — see the file's own header.
LIVE=$(grep -vE '^[[:space:]]*(#|$)' "$(dirname "$0")/live-instrumented-tests.txt" | grep -v '^manual:' | paste -sd,)
# An EMPTY list must stop the script, not run silently. In ci.yml the same expansion came back empty
# (each line of android-emulator-runner's `script:` runs in its own shell, so the assignment was lost)
# and the job excluded nothing at all -- a wrong filter that announced itself only as a blank value in
# a log line nobody reads.
if [ -z "$LIVE" ]; then
  echo "ERROR: no live tests parsed from live-instrumented-tests.txt — refusing to run a filter that" >&2
  echo "matches nothing, because that reports success having tested nothing." >&2
  exit 1
fi
# POST_NOTIFICATIONS is granted by TotumTestRunner, in the test process, not here. A `pm grant`
# at this point is aimed at a package `connectedAndroidTest` is about to replace, and one against
# a missing package exits 0 saying `Failure [package not found]` on stderr — so the customary
# `2>/dev/null || true` turned a no-op into a line that looked like a fix. It lived here for one
# commit and never granted anything.

echo "running live instrumented tests: $LIVE"
timeout --kill-after=60 "$INSTRUMENTED_LIVE_TIMEOUT" ./gradlew :app:connectedDebugAndroidTest --no-daemon \
  -Pandroid.testInstrumentationRunnerArguments.class="$LIVE"

INSTRUMENTED_STATUS=$?
if [ "$INSTRUMENTED_STATUS" -eq 124 ]; then
  echo "[live-test] the instrumented live tests were STOPPED after $INSTRUMENTED_LIVE_TIMEOUT; the heartbeat lines above say whether the tunnel, the runner or a test was the one not moving"
fi

# The FAST live tests: plain JVM, no emulator, seconds rather than minutes. These are the ones that
# fetch real bytes and insist on getting most of a real stream — the guard that was missing when
# YouTube capped every stream at its first megabyte and the suite stayed green.
echo "[live-test] running the JVM live tests (real bytes, real YouTube)"
timeout --kill-after=60 "$JVM_LIVE_TIMEOUT" ./gradlew test -Ptotum.liveTests --no-daemon
JVM_STATUS=$?
if [ "$JVM_STATUS" -eq 124 ]; then
  echo "[live-test] the JVM live tests were STOPPED after $JVM_LIVE_TIMEOUT"
fi

# Say whether they actually RAN or merely skipped. Without this the log shows "BUILD SUCCESSFUL"
# either way, so the one question this whole tunnel exists to answer — did YouTube serve us? —
# could not be answered from the log at all.
# One XML per DEVICE, not per class — "TEST-<avd>-_app-.xml" — so match any of them rather
# than a filename carrying the class, which found nothing and said so.
RESULTS=$(find app/build/outputs/androidTest-results -name 'TEST-*.xml' 2>/dev/null | head -1)
if [ -z "$RESULTS" ]; then
  echo "[live-test] no instrumented result file found — cannot say whether those ran"
elif grep -q '<skipped' "$RESULTS"; then
  echo "[live-test] an instrumented live test SKIPPED — YouTube declined to serve this run"
else
  echo "[live-test] the instrumented live tests RAN for real against live YouTube"
fi

if [ "$INSTRUMENTED_STATUS" -ne 0 ] || [ "$JVM_STATUS" -ne 0 ]; then
  echo "[live-test] FAILED against live YouTube (instrumented=$INSTRUMENTED_STATUS jvm=$JVM_STATUS)."
  echo "[live-test] This means the app cannot fetch what it needs RIGHT NOW. It is not a flake to"
  echo "[live-test] wave through: on 2026-08-18 exactly this was reported as a skip and shipped."
  exit 1
fi
echo "[live-test] live YouTube served us, and the app could use what it sent"
