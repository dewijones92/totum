#!/bin/bash
# build.sh <apk>: the hands need no library, so the SDK's own tools make them in seconds and Gradle knows nothing of them.
set -eu
here=$(dirname "$(realpath "$0")")
out=$(realpath -m "$1")
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -1)
android=$ANDROID_HOME/platforms/android-34/android.jar
work=$(mktemp -d)
javac -nowarn --release 17 -cp "$android" -d "$work/classes" "$here/Hands.java"
"$tools/d8" --min-api 34 --lib "$android" --output "$work" $(find "$work/classes" -name '*.class')
"$tools/aapt2" link --manifest "$here/AndroidManifest.xml" -I "$android" --min-sdk-version 34 --target-sdk-version 34 \
    -o "$work/hands.apk"
(cd "$work" && zip -q hands.apk classes.dex)
"$tools/zipalign" -f 4 "$work/hands.apk" "$work/aligned.apk"
keytool -genkeypair -keystore "$work/key" -storepass android -keypass android -alias hands -keyalg RSA -validity 30 \
    -dname CN=hands > /dev/null 2>&1
"$tools/apksigner" sign --ks "$work/key" --ks-pass pass:android --out "$out" "$work/aligned.apk"
