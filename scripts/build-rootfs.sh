#!/system/bin/sh
# Build a ReichArch rootfs from Arch packages.
#
# Runs on Android as root. It uses the *live* rootfs's pacman (keyring and
# mirrorlist) to install into a new directory, so it never touches the running
# system. All mounts are created inside our own tree and cleaned up on exit.
#
#   build-rootfs.sh --name rootfs-test --minimal
#   build-rootfs.sh --name rootfs-new --full [--opencode]
#
# --minimal   base only (quick validation)
# --full      base + curated packages + branding via reich-firstboot
# --opencode  copy /usr/local/bin/opencode and its user data (full only)
# --dry-run   print the steps, change nothing
# --force     replace an existing target (only if it has no mounts)
# --resume    continue an existing target, skip the base install
set -eu

HOST=/data/local/reicharch
CURRENT=$HOST/rootfs
NAME=rootfs-new
NEW=$HOST/$NAME
LIVE_MNT=$CURRENT/mnt/host
MODE=full
COPY_OPENCODE=0
DRY=0
FORCE=0
RESUME=0

die() { echo "build-rootfs: $*" >&2; exit 1; }
say() { echo "== $*"; }

run() {
    if [ "$DRY" -eq 1 ]; then echo "+ $*"; else "$@"; fi
}

while [ $# -gt 0 ]; do
    case "$1" in
        --name) NAME=${2:-}; shift 2 ;;
        --minimal) MODE=minimal; shift ;;
        --full) MODE=full; shift ;;
        --opencode) COPY_OPENCODE=1; shift ;;
        --dry-run) DRY=1; shift ;;
        --force) FORCE=1; shift ;;
        --resume) RESUME=1; shift ;;
        -h|--help)
            sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'
            exit 0 ;;
        *) die "unknown argument: $1" ;;
    esac
done

[ -n "$NAME" ] || die "empty --name"
NEW=$HOST/$NAME
[ "$(id -u)" -eq 0 ] || die "must run as root"
[ -x "$CURRENT/usr/bin/pacman" ] || die "live rootfs has no pacman: $CURRENT"
[ -d "$CURRENT/mnt" ] || exit 1

cleanup() {
    # Unmount only paths we created, deepest first.
    for m in dev/pts dev/shm dev proc sys; do
        umount -l "$LIVE_MNT/$NAME/$m" 2>/dev/null || true
        umount -l "$NEW/$m" 2>/dev/null || true
    done
    umount -l "$LIVE_MNT" 2>/dev/null || true
    # Host runtime mounts (only the ones we made ourselves).
    [ "${HOST_DEV:-0}" -eq 1 ] && umount -l "$CURRENT/dev/pts" 2>/dev/null || true
    [ "${HOST_DEV:-0}" -eq 1 ] && umount -l "$CURRENT/dev/shm" 2>/dev/null || true
    [ "${HOST_DEV:-0}" -eq 1 ] && umount -l "$CURRENT/dev" 2>/dev/null || true
    [ "${HOST_PROC:-0}" -eq 1 ] && umount -l "$CURRENT/proc" 2>/dev/null || true
    [ "${HOST_SYS:-0}" -eq 1 ] && umount -l "$CURRENT/sys" 2>/dev/null || true
}

is_mounted() { mount | grep -F " $1 " >/dev/null 2>&1; }

# pacman runs chrooted into the live rootfs. Outside an app session that root
# has no /dev or /proc, which breaks gnupg ("Invalid crypto engine"). Reuse the
# session mounts when present, otherwise create a private runtime and take it
# down afterwards. Never touch Android's global /dev.
ensure_host_runtime() {
    if [ "$DRY" -eq 1 ]; then
        say "host runtime: would create a private /dev if no session is running (dry-run)"
        return 0
    fi
    if is_mounted "$CURRENT/dev"; then
        say "host runtime: using existing /dev mount"
    else
        say "host runtime: creating private /dev for the build"
        run mount -t tmpfs tmpfs "$CURRENT/dev"
        run mkdir -p "$CURRENT/dev/pts" "$CURRENT/dev/shm"
        run mknod -m 666 "$CURRENT/dev/null" c 1 3
        run mknod -m 666 "$CURRENT/dev/zero" c 1 5
        run mknod -m 666 "$CURRENT/dev/random" c 1 8
        run mknod -m 666 "$CURRENT/dev/urandom" c 1 9
        run mknod -m 666 "$CURRENT/dev/tty" c 5 0
        run mount -t devpts devpts "$CURRENT/dev/pts"
        run mount -t tmpfs tmpfs "$CURRENT/dev/shm"
        HOST_DEV=1
    fi
    if ! is_mounted "$CURRENT/proc"; then
        run mount -t proc proc "$CURRENT/proc"
        HOST_PROC=1
    fi
    if ! is_mounted "$CURRENT/sys"; then
        run mount -t sysfs sysfs "$CURRENT/sys"
        HOST_SYS=1
    fi
}
trap cleanup EXIT INT TERM

if [ -e "$NEW" ] && [ "$DRY" -eq 0 ]; then
    if [ "$RESUME" -eq 0 ]; then
        [ "$FORCE" -eq 1 ] || die "target exists: $NEW (use --force or --resume)"
        cleanup
    if mount | grep -F " $NEW" >/dev/null 2>&1; then
        die "refusing to delete $NEW while mounts are present"
    fi
    if mount | grep -F " $LIVE_MNT/$NAME" >/dev/null 2>&1; then
        die "refusing to delete $NEW while bind mounts are present"
    fi
        rm -rf "$NEW"
    fi
fi

say "target: $NEW ($MODE)"
run mkdir -p "$NEW"/dev/pts "$NEW"/dev/shm "$NEW"/proc "$NEW"/sys \
    "$NEW"/etc/pacman.d "$NEW"/var/lib/pacman "$NEW"/var/cache/pacman/pkg \
    "$NEW"/usr/local/bin "$NEW"/root "$NEW"/home

say "bind $HOST into the live rootfs"
run mkdir -p "$LIVE_MNT"
run mount -o bind "$HOST" "$LIVE_MNT"
T=$LIVE_MNT/$NAME

ensure_host_runtime

# Device nodes must live on a tmpfs: /data is mounted nodev.
say "device and kernel filesystems"
run mount -t tmpfs tmpfs "$T/dev"
run mkdir -p "$T/dev/pts" "$T/dev/shm"
run mknod -m 666 "$T/dev/null" c 1 3
run mknod -m 666 "$T/dev/zero" c 1 5
run mknod -m 666 "$T/dev/random" c 1 8
run mknod -m 666 "$T/dev/urandom" c 1 9
run mknod -m 666 "$T/dev/tty" c 5 0
run mount -t devpts devpts "$T/dev/pts"
run mount -t tmpfs tmpfs "$T/dev/shm"
run mount -t proc proc "$T/proc"
run mount -t sysfs sysfs "$T/sys"

say "seed pacman config, keyring, DNS"
run cp "$CURRENT/etc/pacman.conf" "$T/etc/pacman.conf"
run cp "$CURRENT/etc/pacman.d/mirrorlist" "$T/etc/pacman.d/mirrorlist"
run mkdir -p "$T/etc/pacman.d/gnupg"
run cp -a "$CURRENT/etc/pacman.d/gnupg/." "$T/etc/pacman.d/gnupg/"
run sh -c "printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > '$T/etc/resolv.conf'"

PAC_ROOT=/mnt/host/$NAME
pac() { chroot "$CURRENT" /usr/bin/pacman -r "$PAC_ROOT" --noconfirm "$@"; }

if [ "$RESUME" -eq 1 ] && [ -x "$NEW/usr/bin/pacman" ]; then
    say "resume: base already present, skipping"
else
    say "install base"
    run pac --needed -Sy base
fi

if [ "$MODE" = "full" ]; then
    say "install ReichArch helpers"
    # Prefer the repo checkout that contains this script.
    SRC=${REICH_SRC:-$(cd "$(dirname "$0")/.." 2>/dev/null && pwd || true)}
    if [ -n "${SRC:-}" ] && [ -d "$SRC/app/src/main/assets/bootstrap" ]; then
        for f in reich reich-firstboot reich-services reich-snapshot reich-aur reichsh rls reichdesk reichdesk-ws reichdesk-status reich-shell reich-bg reich-launch; do
            run cp "$SRC/app/src/main/assets/bootstrap/$f" "$T/usr/local/bin/$f"
        done
        run chmod 755 "$T/usr/local/bin/reich" "$T/usr/local/bin/reich-firstboot" \
            "$T/usr/local/bin/reich-services" "$T/usr/local/bin/reich-snapshot" \
            "$T/usr/local/bin/reich-aur" "$T/usr/local/bin/reichsh" "$T/usr/local/bin/rls" \
            "$T/usr/local/bin/reichdesk" "$T/usr/local/bin/reichdesk-ws" \
            "$T/usr/local/bin/reichdesk-status" "$T/usr/local/bin/reich-shell" \
            "$T/usr/local/bin/reich-bg" "$T/usr/local/bin/reich-launch"
        run mkdir -p "$T/etc/profile.d"
        run cp "$SRC/app/src/main/assets/bootstrap/profile.sh" "$T/etc/profile.d/reicharch.sh"
        run ln -sf reichsh "$T/usr/local/bin/rsh"
    else
        echo "warning: no bootstrap sources; run with REICH_SRC=/path/to/repo" >&2
    fi

    if [ "$DRY" -eq 0 ]; then
        say "create user reich (uid 1000)"
        chroot "$T" useradd -m -u 1000 -s /bin/bash reich 2>/dev/null || true
        say "brand + provision packages (reich-firstboot)"
        chroot "$T" env PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
            /usr/local/bin/reich-firstboot || die "firstboot failed (see $T/var/log/reich-firstboot.log)"
    fi

    if [ "$COPY_OPENCODE" -eq 1 ] && [ -x "$CURRENT/usr/local/bin/opencode" ]; then
        say "copy opencode + user data"
        run cp "$CURRENT/usr/local/bin/opencode" "$T/usr/local/bin/opencode"
        run mkdir -p "$T/home/reich/.config/opencode" "$T/home/reich/.local/share/opencode"
        run cp -a "$CURRENT/home/reich/.config/opencode/." "$T/home/reich/.config/opencode/"
        run cp -a "$CURRENT/home/reich/.local/share/opencode/." "$T/home/reich/.local/share/opencode/"
        if [ "$DRY" -eq 0 ] && [ -f "$T/home/reich/.config/opencode/service.json" ]; then
            command -v python3 >/dev/null 2>&1 && python3 - "$T/home/reich/.config/opencode/service.json" <<'PY'
import json, sys
p = sys.argv[1]
try:
    d = json.load(open(p))
except Exception:
    d = {}
d["port"] = 49376
open(p, "w").write(json.dumps(d))
PY
        fi
        run chown -R 1000:1000 "$T/home/reich"
    fi
fi

say "done: $NEW"
[ "$DRY" -eq 0 ] && du -sh "$NEW" 2>/dev/null || true
