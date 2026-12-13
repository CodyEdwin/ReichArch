#!/usr/bin/env python3
"""Generate app/src/main/assets/terminal/themes-base16.js from a base16-schemes checkout.

Usage: scripts/gen-base16.py /path/to/base16-schemes \
           app/src/main/assets/terminal/themes-base16.js

Schemes: https://github.com/tinted-theming/base16-schemes
"""
import glob
import json
import os
import re
import sys


def parse(path):
    data = {}
    for line in open(path, encoding="utf-8"):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        m = re.match(r"^(\w+):\s*(.*)$", line)
        if not m:
            continue
        key, val = m.group(1), m.group(2)
        val = val.split("#", 1)[0].strip().strip('"\'')
        data[key] = val
    return data


def main(src, out):
    schemes = {}
    for path in sorted(glob.glob(os.path.join(src, "*.yaml"))):
        d = parse(path)
        if not all("base%02X" % i in d for i in range(16)):
            continue
        slug = os.path.basename(path)[:-5]
        b = ["#" + d["base%02X" % i] for i in range(16)]
        term = {
            "background": b[0],
            "foreground": b[5],
            "cursor": b[5],
            "cursorAccent": b[0],
            "selectionBackground": b[2],
            "black": b[0],
            "red": b[8],
            "green": b[11],
            "yellow": b[10],
            "blue": b[13],
            "magenta": b[14],
            "cyan": b[12],
            "white": b[5],
            "brightBlack": b[3],
            "brightRed": b[9],
            "brightGreen": b[1],
            "brightYellow": b[2],
            "brightBlue": b[4],
            "brightMagenta": b[6],
            "brightCyan": b[15],
            "brightWhite": b[7],
        }
        schemes["base16-" + slug] = {"name": d.get("scheme", slug), "term": term}

    body = json.dumps(schemes, indent=0, ensure_ascii=False)
    with open(out, "w", encoding="utf-8") as f:
        f.write("/* Generated from https://github.com/tinted-theming/base16-schemes\n")
        f.write(" * %d schemes. Do not edit by hand; run scripts/gen-base16.py. */\n" % len(schemes))
        f.write("window.BASE16_THEMES = " + body + ";\n")
    print("wrote %d schemes -> %s" % (len(schemes), out))


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("usage: gen-base16.py SCHEMES_DIR OUTPUT_JS")
    main(sys.argv[1], sys.argv[2])
