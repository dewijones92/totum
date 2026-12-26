#!/bin/sh
P=com.dewijones92.totum
result=0
run() {
    ./gradlew --no-daemon "$1" -Pandroid.testInstrumentationRunnerArguments.class="$2" \
        -Pandroid.testInstrumentationRunnerArguments.shots=no-heads-ups
}
mkdir -p build/ci-logs/with build/ci-logs/without
run :app:connectedDebugAndroidTest "$P.playback.AHandOverKeepsTheNameTest,$P.playback.PreloadCommandReachesServiceTest" || result=1
cp -r app/build/outputs/androidTest-results app/build/outputs/connected_android_test_additional_output build/ci-logs/with/ || true
adb logcat -d > build/ci-logs/with/logcat.txt 2>/dev/null || true
adb logcat -c || true
sed -i 's/return NamedAsPlayed(source, mediaItem)/return source/' core/playback/src/main/kotlin/com/dewijones92/totum/playback/NextItemPreloader.kt
git diff --stat
if run :app:connectedDebugAndroidTest "$P.playback.AHandOverKeepsTheNameTest"; then echo "WITHOUT THE CURE: GREEN, which is wrong"; result=1; else echo "WITHOUT THE CURE: RED, as it should be"; fi
cp -r app/build/outputs/androidTest-results app/build/outputs/connected_android_test_additional_output build/ci-logs/without/ || true
adb logcat -d > build/ci-logs/without/logcat.txt 2>/dev/null || true
exit $result
