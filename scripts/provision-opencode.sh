#!/bin/sh
# Copies an opencode binary into the ReichArch rootfs.
# Usage: scripts/provision-opencode.sh [/path/to/opencode]
set -e
HERE=$(cd "$(dirname "$0")/.." && pwd)
SRC=${1:-/root/.opencode/bin/opencode}
DEST=/data/local/reicharch/rootfs/usr/local/bin/opencode

if [ ! -x "$SRC" ]; then
    echo "usage: $0 /path/to/opencode (aarch64 Linux binary)" >&2
    exit 1
fi

install -m755 "$SRC" "$DEST"
echo "installed $DEST"
"$DEST" --version 2>/dev/null || true
