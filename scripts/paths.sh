#!/bin/sh
# Shared output locations. Inside the rootfs the SD card is /mnt/sdcard; on the
# host it is /sdcard. Fall back to the repo if neither is mounted.

download_dir() {
    if [ -d /sdcard/Download ]; then
        printf '%s\n' /sdcard/Download
    elif [ -d /mnt/sdcard/Download ]; then
        printf '%s\n' /mnt/sdcard/Download
    else
        printf '%s\n' "${1:-.}"
    fi
}
