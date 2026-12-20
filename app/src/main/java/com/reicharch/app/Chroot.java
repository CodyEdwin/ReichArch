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

    /**
     * The chroot's mounts are intentionally left in place.
     *
     * /dev and /mnt/sdcard are bind mounts in Android's shared peer groups:
     * unmounting them propagates to Android's own /dev and /storage mounts and
     * breaks PTY allocation (forkpty fails with "Cannot open /dev/ptmx") for
     * every app. The private devpts and /dev/shm instances are reused on the
     * next session. None of these mounts holds user data.
     */
    static String unmountScript() {
        return "true";
    }

    /**
     * Mounts the chroot's pseudo-filesystems without ever unmounting them.
     *
     * Android's /dev, /dev/pts, /dev/shm and /sdcard live in shared peer
     * groups: a bind mount joins the source's peer group, and Android denies
     * MS_PRIVATE on those mounts (EPERM), so an unmount or an over-mount on a
     * shared mount propagates to Android itself and breaks PTY allocation
     * ("Cannot open /dev/ptmx") in every app.
     *
     * A plain bind of /dev carries only the /dev tmpfs, not Android's
     * /dev/pts and /dev/shm submounts. Without a devpts in the chroot's mount
     * namespace opening /dev/ptmx fails with ENODEV, so private devpts/tmpfs
     * instances are mounted on the rootfs paths when those are plain
     * directories under a mount that is not shared (a slave or private mount
     * cannot propagate into Android's namespace).
     */
    static String mountSetup(String r) {
        return "R=" + r + "\n"
                + "is_mount() { awk -v t=\"$1\" '$5==t {l=$0} END{exit l==\"\"}' /proc/self/mountinfo; }\n"
                + "under_shared_mount() { awk -v p=\"$1\" 'function prefix(m){return m==\"/\"||p==m||index(p,m\"/\")==1} {if(!prefix($5))next; if(length($5)>best){best=length($5); shared=0; for(i=7;i<=NF&&$i!=\"-\";i++) if($i ~ /^shared:/) shared=1}} END{exit shared?0:1}' /proc/self/mountinfo; }\n"
                + "is_fs_mount() { awk -v t=\"$1\" -v fs=\"$2\" '$5==t {for(i=7;i<=NF;i++) if($i==\"-\"){if($(i+1)==fs)ok=1; break}} END{exit ok?0:1}' /proc/self/mountinfo; }\n"
                + "mkdir -p \"$R/proc\" \"$R/sys\" \"$R/dev\" \"$R/dev/pts\" \"$R/dev/shm\" \"$R/mnt/sdcard\" 2>/dev/null\n"
                + "is_mount \"$R/proc\" || mount -t proc proc \"$R/proc\" 2>/dev/null\n"
                + "is_mount \"$R/sys\" || mount -t sysfs sysfs \"$R/sys\" 2>/dev/null\n"
                + "if [ ! -c \"$R/dev/null\" ] || [ ! -c \"$R/dev/ptmx\" ]; then\n"
                + "  is_mount \"$R/dev\" || mount -o bind /dev \"$R/dev\" 2>/dev/null\n"
                + "fi\n"
                + "[ -c \"$R/dev/null\" ] || mknod -m 666 \"$R/dev/null\" c 1 3 2>/dev/null\n"
                + "[ -c \"$R/dev/ptmx\" ] || mknod -m 666 \"$R/dev/ptmx\" c 5 2 2>/dev/null\n"
                + "if [ ! -e \"$R/dev/pts/ptmx\" ] && ! is_mount \"$R/dev/pts\" && ! under_shared_mount \"$R/dev/pts\"; then\n"
                + "  mount -t devpts -o rw,nosuid,noexec,relatime,mode=0620,ptmxmode=0666,gid=5,newinstance devpts \"$R/dev/pts\" 2>/dev/null\n"
                + "fi\n"
                + "if ! is_fs_mount \"$R/dev/shm\" tmpfs && ! is_mount \"$R/dev/shm\" && ! under_shared_mount \"$R/dev/shm\"; then\n"
                + "  mount -t tmpfs -o rw,nosuid,nodev,mode=1777 tmpfs \"$R/dev/shm\" 2>/dev/null\n"
                + "  chmod 1777 \"$R/dev/shm\" 2>/dev/null\n"
                + "fi\n"
                + "is_mount \"$R/mnt/sdcard\" || mount -o bind /sdcard \"$R/mnt/sdcard\" 2>/dev/null\n"
                + "[ -e \"$R/sdcard\" ] || ln -sfn mnt/sdcard \"$R/sdcard\" 2>/dev/null\n";
    }

    /** One-time rootfs setup after unpacking the Arch Linux ARM tarball. */
    static String configureScript() {
        String r = Paths.ROOTFS;
        return mountSetup(r)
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

    static String sessionScript(String mode, String cwd, String session) {
        String r = Paths.ROOTFS;
        String target;
        if ("code".equals(mode)) {
            target = "exec /usr/local/bin/opencode" + (session.isEmpty() ? "" : " --session " + session);
        } else {
            target = "exec /bin/bash -l";
        }
        return mountSetup(r)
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
