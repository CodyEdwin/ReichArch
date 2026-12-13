#!/bin/sh
# Append one entry to LEDGER.md (append-only project history).
# Usage: ./scripts/note.sh "what changed and why"
set -e
HERE=$(cd "$(dirname "$0")/.." && pwd)

if [ $# -lt 1 ] || [ -z "$*" ]; then
    echo "usage: $0 \"what changed\"" >&2
    exit 1
fi

STAMP=$(date '+%Y-%m-%d %H:%M')
printf -- '- **%s** — %s\n' "$STAMP" "$*" >> "$HERE/LEDGER.md"
echo "ledger: $STAMP — $*"
