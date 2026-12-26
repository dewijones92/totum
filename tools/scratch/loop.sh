#!/bin/sh
# The photo page with 94 photos, the old rule and the new one. Who enters Compose's observer, and how often it breaks.
T=com.dewijones92.totum
OUT=build/ci-logs/loop; mkdir -p $OUT
adb install -r -g $(find app/build/outputs/apk/debug -name '*.apk' | head -1) || exit 1
adb install -r -g $(find app/build/outputs/apk/androidTest/debug -name '*.apk' | head -1) || exit 1
run() { adb shell am instrument -w -r -e shots no-heads-ups -e class "$1" $T.test/$T.TotumTestRunner < /dev/null; }
i=0; end=$(($(date +%s) + $1))
while [ $(date +%s) -lt $end ]; do
  i=$((i+1))
  for c in PhotosManyTimesV1Test PhotosManyTimesV2Test PhoneMediaScreenV1Test PhoneMediaScreenV2Test; do
    m=; case $c in Photos*) m='#thePhotosTabManyTimes';; esac
    adb logcat -c; s=$(date +%s); run "$T.ui.$c$m" > $OUT/run.txt 2>&1; took=$(($(date +%s)-s))
    adb logcat -d -v threadtime -s offmain > $OUT/offmain-$c-$i.txt
    r=$(grep -E "^OK|^Tests run|Process crashed" $OUT/run.txt | tr '\n' ' ')
    echo "$i $c ${took}s observe=$(grep -c OBSERVE $OUT/offmain-$c-$i.txt) apply=$(grep -c APPLY $OUT/offmain-$c-$i.txt) $(grep -o 'SPIN ended.*' $OUT/offmain-$c-$i.txt) | $r"
    case "$r" in OK*) ;; *) cp $OUT/run.txt $OUT/red-$c-$i.txt; grep -E "STATUS: (test|stack)=|Detected multithreaded|Exception" $OUT/run.txt | tail -12;; esac
  done
done
echo "rounds: $i, red: $(ls $OUT | grep -c '^red-')"
