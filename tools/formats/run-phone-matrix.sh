#!/usr/bin/env bash
# usage: run-phone-matrix.sh [CORPUS] [OUT] [ONLY]   (docs/features/format-support.md, "How to run it")
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
CORPUS=${1:-$HOME/claude-tasks/format-corpus}
OUT=${2:-$CORPUS}
ONLY=${3:-}
APK=$ROOT/core/playback/build/outputs/apk/androidTest/debug/playback-debug-androidTest.apk
SERIAL=${ANDROID_SERIAL:-emulator-5554}
AVD=totum-api35
PKG=com.dewijones92.totum.playback.test
REMOTE=/sdcard/Android/data/$PKG/files

say() { printf '%s %s\n' "$(date +%T)" "$*"; }
die() { say "run-phone-matrix: $*" >&2; exit 1; }

[ -f "$CORPUS/manifest.json" ] || die "no manifest.json in $CORPUS (run tools/formats/make-corpus.sh)"
[ -f "$APK" ] || die "no test APK at $APK (run ./gradlew :core:playback:assembleDebugAndroidTest)"

if [ -n "${PHONE_SERIAL:-}" ]; then
  SERIAL=$PHONE_SERIAL
  adb -s "$SERIAL" get-state >/dev/null 2>&1 || die "no device $SERIAL"
  say "running on the real device $SERIAL (PHONE_SERIAL was given); it needs about 400 MB free"
else
  exec 9>/tmp/totum-emulator.lock
  flock 9
  adb -s "$SERIAL" get-state >/dev/null 2>&1 || die "no device $SERIAL"
  name=$(adb -s "$SERIAL" emu avd name | head -1 | tr -d '\r')
  [ "$name" = "$AVD" ] || die "$SERIAL is '$name', not $AVD: not touching it"
fi

say "installing the test app (Totum itself is not touched)"
adb -s "$SERIAL" install -r -t "$APK" >/dev/null
runner=$(adb -s "$SERIAL" shell pm list instrumentation | tr -d '\r' | sed -n "s#^instrumentation:\($PKG/[^ ]*\) .*#\1#p" | head -1)
[ -n "$runner" ] || die "no instrumentation for $PKG after the install"

say "pushing the corpus to $REMOTE/format-corpus"
adb -s "$SERIAL" shell mkdir -p "$REMOTE/format-corpus"
for f in "$CORPUS"/*; do
  case "$(basename "$f")" in _work|*.md) continue ;; esac
  [ -f "$f" ] && adb -s "$SERIAL" push -q "$f" "$REMOTE/format-corpus/"
done

adb -s "$SERIAL" shell chmod -R a+rwX "$REMOTE/format-corpus"

RUN=$(date +%Y%m%dT%H%M%S)
extra=()
[ -n "$ONLY" ] && extra=(-e only "$ONLY")
[ -n "${PLAIN:-}" ] && extra+=(-e plain "$PLAIN")
say "run $RUN ${ONLY:+(only $ONLY) }: expect about 10 s a file, a heartbeat every 30 s; a decoder that kills the process is recorded and the run resumes"
adb -s "$SERIAL" logcat -c
attempt=0
while :; do
  attempt=$((attempt + 1))
  adb -s "$SERIAL" shell am instrument -w -r -e class com.dewijones92.totum.playback.AFormatMatrixOnThisDeviceTest \
    -e run "$RUN" "${extra[@]}" "$runner" > "$OUT/phone-matrix-instrument.log" 2>&1 &
  run=$!
  tick=0
  while kill -0 "$run" 2>/dev/null; do
    sleep 30
    tick=$((tick + 1))
    say "attempt $attempt, heartbeat $tick: $(adb -s "$SERIAL" logcat -d -s dewidebug:I | grep 'format-matrix \[' | tail -1 | sed 's/.*format-matrix //')"
  done
  wait "$run" || true
  tail -4 "$OUT/phone-matrix-instrument.log"
  if grep -q "Process crashed" "$OUT/phone-matrix-instrument.log" && [ "$attempt" -lt 20 ]; then
    say "the process died; its crash buffer goes to phone-matrix-crashes.log and the run resumes"
    adb -s "$SERIAL" logcat -d -b crash >> "$OUT/phone-matrix-crashes.log"
    continue
  fi
  break
done

for f in phone-matrix.json phone-matrix.md; do
  adb -s "$SERIAL" pull "$REMOTE/format-matrix/$RUN/$f" "$OUT/$f" >/dev/null
done
say "pulled phone-matrix.json and phone-matrix.md into $OUT"
