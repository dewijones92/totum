#!/bin/bash
set -euo pipefail
export PATH=$PATH:/home/dewi/code/android-sdk/platform-tools

[ "$#" -ge 1 ] || { echo "usage: $0 <test class FQN>... (see docs/how-to/emulator.md)" >&2; exit 2; }

DEV=${ANDROID_SERIAL:-emulator-5554}
PKG=com.dewijones92.totum
RUNNER=$PKG.test/$PKG.TotumTestRunner
SIZE=320x640
DENSITY=160
TIMEOUT_S=${TIMEOUT_S:-900}
CLASSES=$(IFS=,; echo "$*")
LOG=$(mktemp /tmp/small-screen-itest.XXXXXX.log)

say() { echo "[$(date +%H:%M:%S)] small-screen-itest: $*"; }
adbd() { adb -s "$DEV" "$@"; }
signin_size() {
  adbd shell "run-as $PKG stat -c%s shared_prefs/youtube_account.xml 2>/dev/null || echo missing" | tr -d '\r'
}
screen() {
  echo "$(adbd shell wm size | tr -d '\r' | tr '\n' ' ')/ $(adbd shell wm density | tr -d '\r' | tr '\n' ' ')"
}

if [ "${TOTUM_EMULATOR_LOCK_HELD:-0}" != 1 ]; then
  exec 9>/tmp/totum-emulator.lock
  say "waiting up to 600 s for /tmp/totum-emulator.lock"
  flock -w 600 9 || { say "could not take the emulator lock; another session is using it"; exit 2; }
fi

AVD=$(adbd emu avd name | tr -d '\r' | sed -n 1p)
[ "$AVD" = "totum-api35" ] || { say "device $DEV is AVD '$AVD', not totum-api35; refusing"; exit 2; }
PACKAGES=$(adbd shell pm list packages | tr -d '\r')
grep -qx "package:$PKG" <<<"$PACKAGES" || { say "$PKG is not installed; the orchestrator installs it first"; exit 2; }
grep -qx "package:$PKG.test" <<<"$PACKAGES" || { say "$PKG.test is not installed; the orchestrator installs it first"; exit 2; }

BEFORE=$(signin_size)
say "AVD=$AVD serial=$DEV classes=$CLASSES log=$LOG"
say "youtube_account.xml before: $BEFORE bytes"
say "screen before: $(screen)"
for p in "$PKG" "$PKG.test"; do
  say "$p $(adbd shell dumpsys package "$p" | tr -d '\r' | sed -n 's/^ *\(lastUpdateTime=.*\)$/\1/p' | sed -n 1p)"
done

HEARTBEAT_PID=""
CHANGED=0
cleanup() {
  rc=$?
  trap - EXIT INT TERM
  [ -z "$HEARTBEAT_PID" ] || kill "$HEARTBEAT_PID" 2>/dev/null || true
  if [ "$CHANGED" = 1 ]; then
    adbd shell wm size reset || say "WARNING: wm size reset failed; run: adb -s $DEV shell wm size reset"
    adbd shell wm density reset || say "WARNING: wm density reset failed; run: adb -s $DEV shell wm density reset"
    say "screen after: $(screen)"
  fi
  AFTER=$(signin_size || echo unknown)
  say "youtube_account.xml after: $AFTER bytes (before: $BEFORE)"
  if [ "$AFTER" != "$BEFORE" ]; then
    say "SIGN-IN FILE CHANGED: run tools/emulator/restore-youtube-signin.sh and tell Dewi"
    [ "$rc" -ne 0 ] || rc=3
  fi
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

CHANGED=1
adbd shell wm size "$SIZE"
adbd shell wm density "$DENSITY"
say "screen now: $(screen)"

START=$(date +%s)
( while sleep 30; do say "still running, $(( $(date +%s) - START )) s of $TIMEOUT_S s, log $(wc -c < "$LOG") bytes"; done ) &
HEARTBEAT_PID=$!

set +e
timeout "$TIMEOUT_S" adb -s "$DEV" shell am instrument -w -r -e class "$CLASSES" "$RUNNER" > "$LOG" 2>&1
RUN_RC=$?
set -e
say "am instrument exited $RUN_RC after $(( $(date +%s) - START )) s"

awk '
  /^INSTRUMENTATION_STATUS: class=/ { cls = substr($0, index($0, "=") + 1) }
  /^INSTRUMENTATION_STATUS: test=/ { name = substr($0, index($0, "=") + 1) }
  /^INSTRUMENTATION_STATUS_CODE: / {
    code = $2
    if (code == 0) { ok++ }
    else if (code == -1 || code == -2) { bad++; print "  FAILED " cls "#" name }
    else if (code == -3) { skipped++ }
  }
  END { printf "  passed=%d failed=%d skipped=%d\n", ok, bad, skipped }
' "$LOG"
grep -E '^(OK \(|FAILURES|Tests run:)|Process crashed|INSTRUMENTATION_FAILED' "$LOG" | sed 's/^/  /' || true

if [ "$RUN_RC" -ne 0 ]; then say "run did not finish cleanly (exit $RUN_RC), see $LOG"; exit 1; fi
if grep -qE '^INSTRUMENTATION_STATUS_CODE: -[12]$|Process crashed|INSTRUMENTATION_FAILED' "$LOG"; then say "FAILED, see $LOG"; exit 1; fi
grep -qE '^OK \(' "$LOG" || { say "no 'OK (n tests)' line; treating as failed, see $LOG"; exit 1; }
say "PASSED at $SIZE @ $DENSITY dpi"
