#!/usr/bin/env python3
"""Delete the NetHunter/Kali rootfs data without touching its mount points.

/usr/local/bin/reich-purge-tree <dir>

Android's /dev, /dev/pts, /dev/shm, /dev/binderfs and /sdcard are shared
mounts; unmounting a bind of them removes them for Android too and breaks PTY
allocation device-wide. So this removes only regular files, symlinks and
directories that live on the same filesystem as <dir>, and leaves anything
that is a mount point alone. Run it as root, from inside the ReichArch chroot:

    doas /usr/local/bin/reich-purge-tree /proc/1/root/data/local/nhsystem

/proc/1/root is Android's real root as seen from the chroot's /proc.
"""

import errno
import os
import sys
import time

MAX_REPORT = 10


def main(argv):
    if len(argv) != 2:
        sys.stderr.write("usage: %s DIR\n" % argv[0])
        return 2
    root = os.path.abspath(argv[1])
    if not os.path.isdir(root):
        sys.stderr.write("not a directory: %s\n" % root)
        return 2
    dev = os.stat(root).st_dev

    errors = 0
    files = 0
    dirs = []

    def fail(exc, path):
        nonlocal errors
        errors += 1
        if errors <= MAX_REPORT:
            print("error: %s: %s" % (path, exc.strerror or exc), flush=True)

    started = time.time()
    for dirpath, dirnames, filenames in os.walk(root, topdown=True, onerror=fail):
        # Never descend into a mount point: its device differs from the tree.
        keep = []
        for name in dirnames:
            path = os.path.join(dirpath, name)
            try:
                if os.lstat(path).st_dev == dev:
                    keep.append(name)
            except OSError as exc:
                fail(exc, path)
        dirnames[:] = keep
        dirs.append(dirpath)

        for name in filenames:
            path = os.path.join(dirpath, name)
            try:
                st = os.lstat(path)
                if st.st_dev != dev:
                    continue
                os.unlink(path)
                files += 1
            except OSError as exc:
                fail(exc, path)
        if files and files % 5000 == 0:
            print("removed %d files" % files, flush=True)

    # Parents were appended before children, so reverse order removes leaves first.
    for dirpath in reversed(dirs):
        if dirpath == root:
            continue
        try:
            os.rmdir(dirpath)
        except OSError as exc:
            if exc.errno not in (errno.ENOTEMPTY, errno.EBUSY):
                fail(exc, dirpath)

    print("done: %d files, %d dirs in %.1fs, %d errors"
          % (files, len(dirs), time.time() - started, errors), flush=True)
    return 0 if errors == 0 else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
