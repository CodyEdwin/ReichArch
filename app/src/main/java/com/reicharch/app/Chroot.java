package com.reicharch.app;

/** Shell snippets that run as root: mounting, entering and configuring the chroot. */
final class Chroot {

    private Chroot() {
    }

    /**
     * Prefer the on-device script so mount/user changes apply on the next
     * Restart; fall back to the compiled-in copy if it was deleted.
     *
     * @param id      "shell" or a code-tab id ("code", "code-1", ...)
     * @param cwd     directory to start in (defaults to /home/reich)
     * @param session opencode session id to resume (code tabs only)
     */
    static String sessionCommand(String id, String cwd, String session) {
        String mode = isCode(id) ? "code" : "shell";
        String dir = safeDir(cwd);
        String ses = safeSession(session);
        StringBuilder args = new StringBuilder();
        args.append(' ').append(mode).append(' ').append(shq(dir));
        if (!ses.isEmpty()) {
            args.append(' ').append(ses);
        }
        return "if [ -f \"" + Paths.SESSION_SCRIPT + "\" ]; then exec /system/bin/sh \""
                + Paths.SESSION_SCRIPT + "\"" + args + "; fi\n" + sessionScript(mode, dir, ses);
    }

    static boolean isCode(String id) {
        return id != null && id.startsWith("code");
    }

    static String safeDir(String dir) {
        if (dir == null || dir.isEmpty() || dir.indexOf('\n') >= 0 || !dir.startsWith("/")) {
            return "/home/reich";
        }
        return dir;
    }

    static String safeSession(String session) {
        if (session == null) {
            return "";
        }
        return session.matches("[A-Za-z0-9_-]{1,80}") ? session : "";
    }

    /** POSIX single-quote escaping for embedding in a shell script. */
    static String shq(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** Unmounts everything the session mounted; safe to run repeatedly. */
    static String unmountScript() {
        String r = Paths.ROOTFS;
        return "for d in home/reich/projects mnt/sdcard dev/shm dev/pts dev sys proc; do "
                + "umount -l \"" + r + "/$d\" 2>/dev/null; done; true";
    }

    /** One-time rootfs setup after unpacking the Arch Linux ARM tarball. */
    static String configureScript() {
        String r = Paths.ROOTFS;
        return "R=" + r + "\n"
                + "mkdir -p \"$R/dev\" \"$R/dev/pts\" \"$R/proc\" \"$R/sys\"\n"
                + "mount -o bind /dev \"$R/dev\" 2>/dev/null\n"
                + "mount -o bind /dev/pts \"$R/dev/pts\" 2>/dev/null\n"
                + "mount -t proc proc \"$R/proc\" 2>/dev/null\n"
                + "mount -t sysfs sysfs \"$R/sys\" 2>/dev/null\n"
                + "rm -f \"$R/etc/resolv.conf\"\n"
                + "printf 'nameserver 1.1.1.1\\nnameserver 8.8.8.8\\n' > \"$R/etc/resolv.conf\"\n"
                + "echo reicharch > \"$R/etc/hostname\"\n"
                + "grep -q '^127.0.0.1' \"$R/etc/hosts\" || printf '127.0.0.1 localhost reicharch\\n' >> \"$R/etc/hosts\"\n"
                // pacman 7 sandboxes downloads via Landlock, which Android lacks.
                + "sed -i 's/^DownloadUser/#DownloadUser/' \"$R/etc/pacman.conf\" 2>/dev/null || true\n"
                // /proc in the chroot has no / mount entry, breaking the space check.
                + "sed -i 's/^CheckSpace/#CheckSpace/' \"$R/etc/pacman.conf\" 2>/dev/null || true\n"
                + "mkdir -p \"$R/usr/local/bin\" \"$R/etc/profile.d\" \"$R/home/reich\"\n"
                + "rm -f \"$R/etc/profile.d/70-systemd-shell-extra.sh\" \"$R/etc/profile.d/80-systemd-osc-context.sh\" "
                + "\"$R/etc/profile.d/gpm.sh\" \"$R/etc/profile.d/gpm.csh\"\n"
                + "chroot \"$R\" /usr/bin/pacman-key --init >/dev/null 2>&1 || true\n"
                + "chroot \"$R\" /usr/bin/pacman-key --populate archlinuxarm >/dev/null 2>&1 || true\n"
                + "touch \"$R/.reicharch-installed\"";
    }

    static String sessionScript(String mode, String cwd, String session) {        String r = Paths.ROOTFS;
        String target;
        if ("code".equals(mode)) {
            target = "exec /usr/local/bin/opencode" + (session.isEmpty() ? "" : " --session " + session);
        } else {
            target = "exec /bin/bash -l";
        }
        return "R=" + r + "\n"
                + "mkdir -p \"$R/proc\" \"$R/sys\" \"$R/dev\" \"$R/dev/pts\" \"$R/dev/shm\" \"$R/mnt/sdcard\" 2>/dev/null\n"
                + "mount -t proc proc \"$R/proc\" 2>/dev/null\n"
                + "mount -t sysfs sysfs \"$R/sys\" 2>/dev/null\n"
                + "mount -o bind /dev \"$R/dev\" 2>/dev/null\n"
                + "mount -o bind /dev/pts \"$R/dev/pts\" 2>/dev/null\n"
                + "mount -t tmpfs tmpfs \"$R/dev/shm\" 2>/dev/null\n"
                + "chmod 1777 \"$R/dev/shm\" 2>/dev/null\n"
                + "mount -o bind /sdcard \"$R/mnt/sdcard\" 2>/dev/null\n"
                + "rm -f \"$R/etc/resolv.conf\" 2>/dev/null\n"
                + "printf 'nameserver 1.1.1.1\\nnameserver 8.8.8.8\\n' > \"$R/etc/resolv.conf\" 2>/dev/null\n"
                + "chroot \"$R\" /usr/local/bin/reich-init >/dev/null 2>&1 || true\n"
                + "U=$(grep '^reich:' \"$R/etc/passwd\" | cut -d: -f3)\n"
                + "G=$(grep '^reich:' \"$R/etc/passwd\" | cut -d: -f4)\n"
                + "if [ -n \"$U\" ] && [ -x \"$R/usr/bin/setpriv\" ]; then\n"
                + "  exec /system/bin/chroot \"$R\" /usr/bin/setpriv --reuid=$U --regid=$G --init-groups "
                + "/usr/bin/env -i HOME=/home/reich USER=reich LOGNAME=reich SHELL=/bin/bash "
                + "TERM=xterm-256color LANG=C.UTF-8 COLORTERM=truecolor "
                + "PATH=/run/reich:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin "
                + "/bin/sh -c 'cd " + shq(cwd) + " 2>/dev/null || cd /home/reich; exec /usr/bin/script -qec \""
                + target + "\" /dev/null'\n"
                + "fi\n"
                + "exec /system/bin/chroot \"$R\" /usr/bin/env -i "
                + "HOME=/root USER=root SHELL=/bin/bash TERM=xterm-256color LANG=C.UTF-8 COLORTERM=truecolor "
                + "PATH=/run/reich:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin "
                + "/bin/sh -c 'cd " + shq(cwd) + " 2>/dev/null || cd /root; exec /usr/bin/script -qec \""
                + target + "\" /dev/null'";
    }
}
