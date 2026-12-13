package com.reicharch.app;

/** Fixed paths used by the app and by scripts inside the chroot. */
final class Paths {
    static final String ROOT = "/data/local/reicharch";
    static final String ROOTFS = ROOT + "/rootfs";
    static final String CACHE = ROOT + "/cache";
    static final String TARBALL = CACHE + "/arch.tar.gz";

    /** Hot-editable session script (see scripts/dev.sh). */
    static final String SESSION_SCRIPT = ROOT + "/session.sh";

    static final String DOWNLOAD_URL =
            "http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz";

    static final String VERSION = "0.0.12";

    private Paths() {
    }
}
