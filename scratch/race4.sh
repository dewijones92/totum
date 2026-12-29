#!/bin/bash
mkdir -p race; adb logcat -G 16M
for i in 1 2 3 4 5 6 7 8; do
  if [ "$1" = busy ]; then for k in 1 2 3 4; do adb shell 'timeout 400 sh -c "while :; do :; done"' > /dev/null 2>&1 & done; fi
  timeout 400 adb shell am instrument -w -r -e session $1$2$i -e class com.dewijones92.totum.recorder.RaceTest com.dewijones92.totum.test/com.dewijones92.totum.TotumTestRunner > race/run-$i.txt
  tail -n 3 race/run-$i.txt
  adb shell 'pkill -f "while :"' ; wait
done
adb pull /sdcard/Android/data/com.dewijones92.totum/files/race race/ | tail -n 1
for w in dialog own; do echo "RACE $1 $w: fine=$(grep -c "^$w-.* fine" race/race/lines.txt) lost=$(grep -c "^$w-.* LOST" race/race/lines.txt)"; done
grep LOST race/race/lines.txt; true
