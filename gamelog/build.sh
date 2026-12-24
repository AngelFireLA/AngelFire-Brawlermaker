#!/bin/sh
# Rebuilds core/src/main/resources/game/crashlog.bin after changing CrashLog.java. Needs javac and the Android SDK.
# It is a .dex file, but the Android build refuses those inside a library.
set -e
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"
tools=$(ls -d "$sdk"/build-tools/* | tail -1)
android="$sdk/platforms/android-35/android.jar"
out=$(mktemp -d)
javac -nowarn -Xlint:-options --release 8 -cp "$android" -d "$out" com/angelfirela/brawlermaker/game/CrashLog.java
java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 19 --lib "$android" --output "$out" "$out"/com/angelfirela/brawlermaker/game/*.class
cp "$out/classes.dex" ../core/src/main/resources/game/crashlog.bin
rm -r "$out"
