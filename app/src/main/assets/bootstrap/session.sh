#!/system/bin/sh
# ReichArch session bootstrap.
#   session.sh <shell|code|mounts> [directory] [opencode-session-id]
R=/data/local/reicharch/rootfs
if [ -z "$R" ] || [ ! -d "$R" ]; then
    echo "session.sh: rootfs not found (R='$R')" >&2
    exit 1
fi
MODE=${1:-shell}
DIR=${2:-/home/reich}
SESSION=${3:-}

# Android's /dev, /dev/pts, /dev/shm and /sdcard live in shared peer groups: a
# bind mount joins the source's peer group and Android denies MS_PRIVATE on
# them (EPERM), so unmounting or over-mounting here propagates to Android and
# breaks PTY allocation in every app ("Cannot open /dev/ptmx"). Create the
# chroot mounts once, never stack a devpts/tmpfs on an existing /dev/pts or
# /dev/shm, and never unmount them.
is_mount() {
    awk -v t="$1" '$5==t {l=$0} END{exit l==""}' /proc/self/mountinfo
}

mkdir -p "$R/proc" "$R/sys" "$R/dev" "$R/mnt/sdcard" 2>/dev/null
is_mount "$R/proc" || mount -t proc proc "$R/proc" 2>/dev/null
is_mount "$R/sys" || mount -t sysfs sysfs "$R/sys" 2>/dev/null
# Bind Android's /dev (ptmx, null, pts, shm, binderfs) only when the rootfs has
# none of its own; once bound, /dev/pts and /dev/shm come with it.
if [ ! -c "$R/dev/null" ] || [ ! -c "$R/dev/ptmx" ]; then
    is_mount "$R/dev" || mount -o bind /dev "$R/dev" 2>/dev/null
fi
[ -c "$R/dev/null" ] || mknod -m 666 "$R/dev/null" c 1 3 2>/dev/null
[ -c "$R/dev/ptmx" ] || mknod -m 666 "$R/dev/ptmx" c 5 2 2>/dev/null
is_mount "$R/mnt/sdcard" || mount -o bind /sdcard "$R/mnt/sdcard" 2>/dev/null
# Android calls it /sdcard; keep that name working inside the chroot too.
[ -e "$R/sdcard" ] || ln -sfn mnt/sdcard "$R/sdcard" 2>/dev/null

# Projects live inside the rootfs. Keep the legacy "host-projects" name as an
# alias, but never bind a host tree into the chroot: on 2026-12-13 an rm on a
# disposable root followed such a bind and wiped the host project tree.
mkdir -p "$R/home/reich/projects" 2>/dev/null
if [ -d "$R/home/reich/host-projects" ] && [ ! -L "$R/home/reich/host-projects" ]; then
    umount -l "$R/home/reich/host-projects" 2>/dev/null
    rmdir "$R/home/reich/host-projects" 2>/dev/null
fi
[ -e "$R/home/reich/host-projects" ] || ln -sfn projects "$R/home/reich/host-projects" 2>/dev/null

# Absolute paths recorded by pre-migration sessions (/root was the old home and
# /root/Projects held the Kali project tree). Point them at the in-rootfs data
# so old chats can still open the files they reference.
alias_link() { # alias_link TARGET LINK
    if [ -d "$2" ] && [ ! -L "$2" ]; then
        mv "$2" "$2.root-backup-$(date +%s)" 2>/dev/null || return 0
    fi
    ln -sfn "$1" "$2" 2>/dev/null
}
mkdir -p "$R/root/.local/share" 2>/dev/null
alias_link /home/reich/projects "$R/root/Projects"
alias_link /home/reich/.local/share/opencode "$R/root/.local/share/opencode"
alias_link /home/reich/projects/opencode-discord "$R/root/opencode-discord"
chmod 711 "$R/root" 2>/dev/null

rm -f "$R/etc/resolv.conf" 2>/dev/null
printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > "$R/etc/resolv.conf" 2>/dev/null

# Follow the phone's timezone (Android keeps it in a property).
TZ_NAME=$(/system/bin/getprop persist.sys.timezone 2>/dev/null)
if [ -n "$TZ_NAME" ] && [ -f "$R/usr/share/zoneinfo/$TZ_NAME" ]; then
    ln -sf "/usr/share/zoneinfo/$TZ_NAME" "$R/etc/localtime" 2>/dev/null
    printf '%s\n' "$TZ_NAME" > "$R/etc/timezone" 2>/dev/null
fi

if [ "$MODE" = "mounts" ]; then
    exit 0
fi

# user + packages + prompt (idempotent)
chroot "$R" /usr/local/bin/reich-init >/dev/null 2>&1 || true
chroot "$R" /usr/bin/chown reich:reich /home/reich/projects 2>/dev/null || true

# /data is nosuid: put a suid doas on a tmpfs. Mount it once: stacking a new
# tmpfs per session leaks mounts and hides the previous doas copy.
mkdir -p "$R/run/reich" 2>/dev/null
if ! is_mount "$R/run/reich"; then
    mount -t tmpfs -o mode=755,suid tmpfs "$R/run/reich" 2>/dev/null \
        || mount -t tmpfs -o suid tmpfs "$R/run/reich" 2>/dev/null
fi
if [ -x "$R/usr/bin/doas" ]; then
    cp -f "$R/usr/bin/doas" "$R/run/reich/doas" 2>/dev/null
    chmod 4755 "$R/run/reich/doas" 2>/dev/null
fi

U=$(grep '^reich:' "$R/etc/passwd" | cut -d: -f3)
G=$(grep '^reich:' "$R/etc/passwd" | cut -d: -f4)

# services (sshd on 127.0.0.1:2222, crond if installed); non-fatal
chroot "$R" /usr/local/bin/reich-services start >/dev/null 2>&1 || true

# Anacron-style daily config snapshot: takes one if the last is >20h old.
chroot "$R" /usr/local/bin/reich-snapshot auto >/dev/null 2>&1 || true

if [ "$MODE" = "code" ]; then
    if [ -n "$SESSION" ]; then
        CMD="exec /usr/local/bin/opencode --session $SESSION"
    else
        CMD="exec /usr/local/bin/opencode"
    fi
else
    if [ -x "$R/usr/local/bin/reichsh" ]; then
        CMD="exec /usr/local/bin/reichsh"
    else
        CMD="exec /bin/bash -l"
    fi
fi

if [ -n "$U" ] && [ -x "$R/usr/bin/setpriv" ]; then
    exec /system/bin/chroot "$R" /usr/bin/setpriv --reuid="$U" --regid="$G" --init-groups \
        /usr/bin/env -i HOME=/home/reich USER=reich LOGNAME=reich SHELL=/bin/bash \
        TERM=xterm-256color LANG=en_US.UTF-8 COLORTERM=truecolor \
        PATH=/run/reich:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
        /bin/sh -c "cd '$DIR' 2>/dev/null || cd /home/reich; /usr/bin/script -qec '$CMD' /dev/null"
fi

exec /system/bin/chroot "$R" /usr/bin/env -i \
    HOME=/root USER=root SHELL=/bin/bash TERM=xterm-256color LANG=en_US.UTF-8 COLORTERM=truecolor \
    PATH=/run/reich:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
    /bin/sh -c "cd '$DIR' 2>/dev/null || cd /root; /usr/bin/script -qec '$CMD' /dev/null"
