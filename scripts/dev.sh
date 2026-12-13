#!/bin/sh
# Fast dev loop: push the terminal UI + session script and restart the app.
# No Gradle build and no APK reinstall.
set -e
HERE=$(cd "$(dirname "$0")/.." && pwd)
PKG=com.reicharch
ACT="$PKG/com.reicharch.app.MainActivity"
APP=/data/data/$PKG
DEST="$APP/files/dev/terminal"

mkdir -p "$DEST"
cp -R "$HERE"/app/src/main/assets/terminal/. "$DEST"/

OWNER=$(stat -c '%u:%g' "$APP")
chown -R "$OWNER" "$APP/files"
chmod -R u+rwX,go+rX "$DEST"
chcon --reference="$APP" -R "$APP/files" 2>/dev/null || true

install -m755 "$HERE/app/src/main/assets/bootstrap/session.sh" /data/local/reicharch/session.sh
install -m755 "$HERE/app/src/main/assets/bootstrap/reich-init" /data/local/reicharch/rootfs/usr/local/bin/reich-init
install -m755 "$HERE/app/src/main/assets/bootstrap/reich" /data/local/reicharch/rootfs/usr/local/bin/reich
install -m644 "$HERE/app/src/main/assets/bootstrap/profile.sh" /data/local/reicharch/rootfs/etc/profile.d/reicharch.sh
install -m755 "$HERE/app/src/main/assets/bootstrap/reichdesk" /data/local/reicharch/rootfs/usr/local/bin/reichdesk
install -m755 "$HERE/app/src/main/assets/bootstrap/reichdesk-ws" /data/local/reicharch/rootfs/usr/local/bin/reichdesk-ws
install -m755 "$HERE/app/src/main/assets/bootstrap/reichdesk-status" /data/local/reicharch/rootfs/usr/local/bin/reichdesk-status
install -m755 "$HERE/app/src/main/assets/bootstrap/reich-shell" /data/local/reicharch/rootfs/usr/local/bin/reich-shell
install -m755 "$HERE/app/src/main/assets/bootstrap/reich-bg" /data/local/reicharch/rootfs/usr/local/bin/reich-bg
install -m755 "$HERE/app/src/main/assets/bootstrap/reich-launch" /data/local/reicharch/rootfs/usr/local/bin/reich-launch

# drop any leftover session shells from previous restarts
ps -A -o pid,args | awk '$2=="/bin/bash" && $3=="-l" {print $1}' | while read -r p; do
    kill -9 "$p" 2>/dev/null || true
done

env -i /system/bin/sh -c "su -c 'am force-stop $PKG; am start -n $ACT'" >/dev/null

echo "UI       -> $DEST"
echo "session  -> /data/local/reicharch/session.sh"
echo "helpers  -> rootfs/usr/local/bin/{reich,reich-init}"
echo "restarted $PKG"
