#!/usr/bin/env bash
# usage: run-phone-route-matrix.sh [CORPUS] [OUT]   (docs/features/format-support.md, "On this phone")
set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
CORPUS=${1:-$HOME/claude-tasks/format-corpus}
OUT=${2:-$CORPUS}
APP=$ROOT/app/build/outputs/apk/debug/app-debug.apk
TEST=$ROOT/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
SERIAL=${ANDROID_SERIAL:-emulator-5554}
AVD=totum-api35
PKG=com.dewijones92.totum
RUNNER=$PKG.test/$PKG.TotumTestRunner
VIDEOS=/sdcard/Download/format-corpus
PHOTOS=/sdcard/Pictures/format-corpus

say() { printf '%s %s\n' "$(date +%T)" "$*"; }
die() { say "run-phone-route-matrix: $*" >&2; exit 1; }

[ -f "$CORPUS/manifest.json" ] || die "no manifest.json in $CORPUS"
[ -f "$APP" ] || die "no app APK at $APP"
[ -f "$TEST" ] || die "no test APK at $TEST"

if [ -n "${PHONE_SERIAL:-}" ]; then
  SERIAL=$PHONE_SERIAL
  adb -s "$SERIAL" get-state >/dev/null 2>&1 || die "no device $SERIAL"
  say "running on the real device $SERIAL (PHONE_SERIAL was given)"
else
  exec 9>/tmp/totum-emulator.lock
  flock 9
  adb -s "$SERIAL" get-state >/dev/null 2>&1 || die "no device $SERIAL"
  name=$(adb -s "$SERIAL" emu avd name | head -1 | tr -d '\r')
  [ "$name" = "$AVD" ] || die "$SERIAL is '$name', not $AVD: not touching it"
fi

say "the signed-in check before anything: $(adb -s "$SERIAL" shell run-as $PKG ls -l shared_prefs/youtube_account.xml 2>&1 | head -1)"
say "installing the app and the test app with -r (data kept)"
adb -s "$SERIAL" install -r -t "$APP" >/dev/null
adb -s "$SERIAL" install -r -t "$TEST" >/dev/null

say "pushing the corpus: photos to $PHOTOS, everything else to $VIDEOS"
adb -s "$SERIAL" shell mkdir -p "$VIDEOS" "$PHOTOS"
for f in "$CORPUS"/*; do
  base=$(basename "$f")
  [ -f "$f" ] || continue
  case "$base" in
    *.md|*.json|*.log) continue ;;
    *.jpg|*.jpeg|*.png|*.webp|*.gif|*.avif|*.heic) adb -s "$SERIAL" push -q "$f" "$PHOTOS/" ;;
    *) adb -s "$SERIAL" push -q "$f" "$VIDEOS/" ;;
  esac
done

say "asking MediaStore to scan the volume"
adb -s "$SERIAL" shell content call --uri content://media/ --method scan_volume --arg external_primary | head -2

say "running the lookup: it waits for the scan to settle (up to 4 min), then about 1 s a file"
adb -s "$SERIAL" logcat -c
adb -s "$SERIAL" shell am instrument -w -r -e class com.dewijones92.totum.phonemedia.AFormatMatrixOnThisPhoneTest "$RUNNER" \
  > "$OUT/phone-route-instrument.log" 2>&1 &
run=$!
tick=0
while kill -0 "$run" 2>/dev/null; do
  sleep 20
  tick=$((tick + 1))
  say "heartbeat $tick: $(adb -s "$SERIAL" logcat -d -s dewidebug:I | grep 'format-matrix phone-route' | tail -1 | cut -c1-160)"
done
wait "$run" || true
tail -4 "$OUT/phone-route-instrument.log"

REMOTE=/sdcard/Android/data/$PKG/files/format-matrix/phone-route/phone-route-matrix.json
adb -s "$SERIAL" pull "$REMOTE" "$OUT/phone-route-matrix.json" >/dev/null
say "pulled phone-route-matrix.json into $OUT; the signed-in check after: $(adb -s "$SERIAL" shell run-as $PKG ls -l shared_prefs/youtube_account.xml 2>&1 | head -1)"
