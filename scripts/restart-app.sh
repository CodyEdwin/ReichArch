#!/bin/sh
# Relaunch ReichArch in the foreground so the user never has to reopen it
# manually after an install or restart.
#
# Usage:
#   scripts/restart-app.sh                # just bring the app back
#   scripts/restart-app.sh path/to.apk    # install -r, then bring it back
set -e
HERE=$(cd "$(dirname "$0")/.." && pwd)
ADB=${ADB:-adb}
SERIAL=${ANDROID_SERIAL:-127.0.0.1:5555}
ACT=com.reicharch/.app.MainActivity

if [ -n "${1:-}" ]; then
    APK=$1
    [ -f "$APK" ] || APK="$HERE/$1"
    "$ADB" -s "$SERIAL" install -r "$APK"
fi

"$ADB" -s "$SERIAL" shell am start -n "$ACT" >/dev/null 2>&1
echo "relaunched $ACT"
