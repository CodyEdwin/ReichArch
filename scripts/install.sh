#!/bin/sh
# Installs the freshly built APK through the root manager.
set -e
APK=${1:-/sdcard/Download/ReichArch-0.1.0-debug.apk}

if [ ! -f "$APK" ]; then
    echo "error: $APK not found" >&2
    exit 1
fi

env -i /system/bin/sh -c "su -c 'pm install -r \"$APK\"'"
