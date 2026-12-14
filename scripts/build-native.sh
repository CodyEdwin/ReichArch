#!/bin/sh
# Builds libreichpty.so with the on-device NDK.
#
# Note: the NDK shipped on this device was extracted from a tarball that
# contained absolute symlinks into /sdcard, so its sysroot can be missing.
# In that case we fall back to the bionic headers from Termux's prefix.
set -e
HERE=$(cd "$(dirname "$0")/.." && pwd)
NDK=${NDK:-/root/android-sdk/ndk/28.2.13676358}
PRE="$NDK/toolchains/llvm/prebuilt/linux-aarch64"
CC="$PRE/bin/aarch64-linux-android26-clang"

if [ ! -x "$CC" ]; then
    echo "error: NDK clang not found at $CC" >&2
    echo "set NDK=/path/to/ndk and retry" >&2
    exit 1
fi

OUT="$HERE/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$OUT"

SYSROOT="$PRE/sysroot"
if [ -f "$SYSROOT/usr/include/jni.h" ]; then
    "$CC" --sysroot="$SYSROOT" -O2 -fPIC -shared \
        -Wall -Wextra -Wno-unused-parameter \
        -o "$OUT/libreichpty.so" "$HERE/app/src/main/jni/reichpty.c"
else
    SYS=""
    for cand in "${REICH_SYSROOT:-}" \
                /tmp/opencode/ndk-sysroot/data/data/com.termux/files \
                /data/data/com.termux/files; do
        if [ -n "$cand" ] && [ -f "$cand/usr/include/jni.h" ]; then
            SYS="$cand"
            break
        fi
    done
    if [ -z "$SYS" ]; then
        if [ -f "$OUT/libreichpty.so" ] && \
           [ "$OUT/libreichpty.so" -nt "$HERE/app/src/main/jni/reichpty.c" ]; then
            echo "note: NDK sysroot incomplete; using prebuilt libreichpty.so" >&2
            exit 0
        fi
        echo "error: NDK sysroot is missing and no bionic header tree was found." >&2
        echo "hint: export REICH_SYSROOT=/path/to/termux/files" >&2
        exit 1
    fi
    echo "note: using bionic headers from $SYS"
    TMP=$(mktemp -d)
    trap 'rm -rf "$TMP"' EXIT
    # lld needs something to link -lc against; a stub is enough because the
    # library is resolved against Android's real libc at load time.
    printf 'int reicharch_libc_stub;\n' > "$TMP/stub.c"
    "$CC" -shared -nostdlib -Wl,-soname,libc.so -o "$TMP/libc.so" "$TMP/stub.c"
    "$CC" --sysroot="$SYS" -isystem "$PRE/include" -O2 -fPIC -shared -nostdlib \
        -L"$TMP" -Wl,--no-as-needed -lc \
        -Wall -Wextra -Wno-unused-parameter \
        -o "$OUT/libreichpty.so" "$HERE/app/src/main/jni/reichpty.c"
fi

echo "built $OUT/libreichpty.so"
