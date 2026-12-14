#!/bin/sh
# Builds the debug APK and drops it on the mounted SD card.
set -e
HERE=$(cd "$(dirname "$0")/.." && pwd)
cd "$HERE"

export JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-arm64}
export PATH="$JAVA_HOME/bin:$PATH"

sh scripts/build-native.sh

./gradlew :app:assembleDebug --no-daemon "$@"

VER=$(sed -n "s/.*versionName '\([^']*\)'.*/\1/p" app/build.gradle | head -1)
APK="$HERE/app/build/outputs/apk/debug/app-debug.apk"
. "$HERE/scripts/paths.sh"
OUT="$(download_dir "$HERE")/ReichArch-$VER-debug.apk"
cp "$APK" "$OUT" 2>/dev/null || echo "warning: could not copy to $OUT"

echo
sha256sum "$APK"
ls -lh "$OUT" 2>/dev/null || true
sh scripts/note.sh "Build: debug $VER $(sha256sum "$APK" | cut -c1-12)"
