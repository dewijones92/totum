#!/bin/bash
# The new tests on the phone, then the same with the cures taken out: those must fail.
set -u
P=com.dewijones92.totum
C="$P.downloads.TheBundledFfmpegRunsTest,$P.ui.AddByAddressDialogTest,$P.playback.ShortSoundTest,$P.homeserver.ThisDevicesAddressTest,$P.kids.AssetKidsVoiceTest"
A=-Pandroid.testInstrumentationRunnerArguments
timeout 1300 ./gradlew :app:connectedDebugAndroidTest --no-daemon $A.class=$C $A.shots=1
first=$?
mkdir -p phone-out; cp -r app/build/outputs/androidTest-results app/build/outputs/connected_android_test_additional_output phone-out/ 2>/dev/null
[ $first = 0 ] || { echo "the new code is red on the phone"; exit 1; }
rm -rf app/build/outputs/androidTest-results
python3 tools/scratch/old_ways.py phone
timeout 1100 ./gradlew :app:connectedDebugAndroidTest --no-daemon $A.class=$P.ui.AddByAddressDialogTest,$P.playback.ShortSoundTest
python3 tools/scratch/old_ways.py judge phone
