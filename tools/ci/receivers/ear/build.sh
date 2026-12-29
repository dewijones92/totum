#!/bin/bash
# Builds the small app that hears what other apps play on an Android emulator: build.sh <where the apk goes>
set -eu
cd "$(dirname "$0")"
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -1)
android=$(ls -d "$ANDROID_HOME"/platforms/android-*/android.jar | sort -V | tail -1)
made=$(mktemp -d)
javac -nowarn --release 11 -cp "$android" -d "$made/classes" ./*.java
"$tools/d8" --lib "$android" --min-api 33 --output "$made" "$made"/classes/totum/ear/*.class
"$tools/aapt2" link -I "$android" --manifest AndroidManifest.xml -o "$made/bare.apk"
(cd "$made" && zip -q bare.apk classes.dex)
"$tools/zipalign" -f 4 "$made/bare.apk" "$made/ear.apk"
keytool -genkeypair -keystore "$made/key.p12" -storepass fortests -alias a -keyalg RSA -validity 99 -dname CN=ear 2> /dev/null
"$tools/apksigner" sign --ks "$made/key.p12" --ks-pass pass:fortests "$made/ear.apk"
mv "$made/ear.apk" "$1"
