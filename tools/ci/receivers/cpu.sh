#!/bin/bash
# What joining costs on the emulator, with the ffmpeg of the APK: cpu.sh <a folder of TsLive>
set -u
cd "$1" || exit 0
head -15 cpu.sh | sed 's/\$/\\$/g' > fifteen.sh
adb shell mkdir -p /data/local/tmp/j
adb push "$GITHUB_WORKSPACE/app/src/main/jniLibs/x86_64/libffmpeg.so" /data/local/tmp/j/ffmpeg > /dev/null
adb push fifteen.sh /data/local/tmp/j/ > /dev/null
for f in $(grep -oE '[va][0-9]+\.mp4' fifteen.sh | sort -u); do adb push "$f" /data/local/tmp/j/ > /dev/null; done
adb shell "cd /data/local/tmp/j && chmod 755 ffmpeg && wc -l fifteen.sh && time sh fifteen.sh; ls -l o.ts; time ./ffmpeg -version > /dev/null"
