#!/bin/sh
# Builds the signed release APK.
set -e
HERE=$(cd "$(dirname "$0")/.." && pwd)
cd "$HERE"

export JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-arm64}
export PATH="$JAVA_HOME/bin:$PATH"

sh scripts/build-native.sh

./gradlew :app:assembleRelease --no-daemon "$@"

VER=$(sed -n "s/.*versionName '\([^']*\)'.*/\1/p" app/build.gradle | head -1)
APK="$HERE/app/build/outputs/apk/release/app-release.apk"
. "$HERE/scripts/paths.sh"
OUT="$(download_dir "$HERE")/ReichArch-$VER.apk"
cp "$APK" "$OUT" 2>/dev/null || echo "warning: could not copy to $OUT"

echo
sha256sum "$APK"
ls -lh "$OUT" 2>/dev/null || true
sh scripts/note.sh "Build: release $VER $(sha256sum "$APK" | cut -c1-12)"
