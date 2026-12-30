#!/bin/bash
adb logcat -G 16M
A=-Pandroid.testInstrumentationRunnerArguments
P=com.dewijones92.totum.playback
./gradlew --no-daemon :core:playback:connectedDebugAndroidTest $A.class=$P.HowLongAJumpIsSilentTest,$P.TheTailIsScannedForSpeechTest,$P.BoostingAudioProcessorTest
r=$?
adb logcat -d > jumps.logcat
grep -E "JUMP|scan:" jumps.logcat
adb logcat -c
./gradlew --no-daemon :app:connectedDebugAndroidTest $A.shots=no-heads-ups $A.class=$P.EachSongKeepsItsOwnLevelTest,$P.GaplessCrossoverTest,com.dewijones92.totum.ui.player.TheBoostTileSaysWhatTheTvGetsTest
s=$?
adb logcat -d > songs.logcat
grep dewidebug songs.logcat | grep -E "\[boost\]|\[loudness\]|\[queue\]" | head -120
exit $((r + s))
