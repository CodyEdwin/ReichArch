# ReichArch OS status — what a full Linux system needs

This is the completeness audit. It is deliberately blunt: ReichArch is a real
Arch userland, but Android owns the kernel, boot, hardware and app sandbox. The
goal is to be explicit about what is *ours* to build and what is inherited.

Legend: **done** = implemented and verified; **partial** = works with caveats;
**missing** = not built yet; **n/a** = owned by Android/kernel.

## Core system

| Component | Status | Notes |
| --- | --- | --- |
| Kernel | n/a | Android 5.15 arm64; the chroot shares it. We cannot replace it. |
| Boot / init | partial | No PID 1. The app starts a PTY → `session.sh`; `reich-services` acts as a per-session supervisor. |
| Service manager | partial | sshd + crond start idempotently at session start; a detached watchdog restarts them within 30s if they die. No dependency ordering; systemd units are ignored. |
| Users / auth | done | root + `reich` (uid 1000), PAM, `doas` (suid on tmpfs) + `sudo` shim, `passwd`, ssh keys. |
| Package manager | done | pacman 7 + keyring + ARM repos; `reich install/search/clean`. |
| Updates | done | `reich upgrade`: snapshot → `pacman -Syu` → re-apply branding → restart services; `.pacnew` reporting. |
| Scheduling | done | cronie (`crond`) supervised by `reich-services`; daily snapshot at 03:30 **plus** anacron-style catch-up at session start (cron only ticks while the app runs). |
| Logging | partial | Per-service logs under `/var/log` with size rotation and `reich logs`. syslog-ng was evaluated and rejected: its `/dev/log` socket would live in Android's global `/dev`. |
| Time / timezone | done | Phone timezone inherited at session start; clock comes from Android (no NTP client). |
| Locale | done | `en_US.UTF-8` generated; sessions export `LANG=en_US.UTF-8`; `/etc/locale.conf` set. |
| DNS / network | done | `/etc/resolv.conf` written per session; shares Android's network namespace. |

## Storage and filesystems

| Component | Status | Notes |
| --- | --- | --- |
| Root filesystem | done | ext4 under `/data/local/reicharch/rootfs` (~14 GB with SDK/JDK/Gradle caches), persistent. |
| `/proc`, `/sys`, `/dev`, `/dev/pts`, `/dev/shm` | done | Mounted once by `session.sh` and never unmounted; `/dev` is a bind of Android's (no udev, no hotplug). A plain bind does not carry submounts, so `session.sh` mounts private devpts (`newinstance`) at `/dev/pts` and a private tmpfs at `/dev/shm` when they are plain directories under a non-shared mount. Android's mounts are shared, so unmounting a peer breaks PTYs device-wide. |
| `/sdcard` | done | Bind-mounted once at `/mnt/sdcard` and symlinked as `/sdcard`; read/write as user `reich` when Android's FUSE mount is healthy. |
| Host projects | done | `~/host-projects` is an alias symlink to `~/projects`; the Kali/NetHunter rootfs data was removed on 2026-12-15 (mount stubs may remain until reboot). |
| `fstab` / mount units | n/a | Mounts are session-scoped, not systemd units. |
| Swap / LVM / encryption | missing | Not implemented (Android storage is already encrypted). |
| Backups | done | `/etc` + package-list snapshots (daily + pre-upgrade) and `/home/reich` tarballs (newest 3, caches/host-projects excluded). |

## Userland

| Component | Status | Notes |
| --- | --- | --- |
| Shell & coreutils | done | bash, coreutils, util-linux, procps, grep/sed/awk, plus **reichsh/rsh** (our shell + language, v0) with bash-style rc files, aliases and a themed prompt. |
| Editors / tools | done | vim, less, htop, tmux, git, rsync, unzip/zip, man-db, python, openssh, bash-completion, curl/wget. |
| Networking tools | done | `iproute2` (`ip`, `ss`), `iputils` (`ping`), `bind` (`dig`) installed and verified. |
| Man pages / docs | done | man-db installed. |
| AUR helper | done (MVP) | `reich-aur`: local 130k-package DB refreshed weekly by cron, search/info/get/install/check/upgrade, paru-style colors. Unprivileged builds via a locally built fakeroot-tcp; root patched-makepkg fallback; ARM-incompatible recipes fail. |
| Terminfo | done | `xterm-256color` via ncurses. |
| Console | done | PTY driven by the app (xterm.js) with full theming (260 palettes, editor, import/export) and the reichsh prompt engine; no physical TTY/framebuffer console. |

## Security

| Component | Status | Notes |
| --- | --- | --- |
| Privilege separation | done | Shell runs as `reich`; root only via `sudo`/`doas`. |
| Remote exposure | done | sshd listens on `127.0.0.1:2222` only; keys/password are opt-in. |
| App sandbox | n/a | Android SELinux/seccomp still applies around the chroot. |
| Firewall | missing | No iptables/nftables management (Android owns the network stack). |
| Audit logs | missing | No auditd/journal; service logs only. |

## Hardware / platform

| Component | Status | Notes |
| --- | --- | --- |
| GPU / display | partial | Headless Wayland (sway default, our `reich-comp` preview, wayvnc, pixman) rendered by a native Java viewer; no DRM/Android-surface/GPU path yet. |
| Audio | missing | No ALSA/PulseAudio wiring. |
| Battery / thermal | n/a | Android manages the device. |
| USB / hotplug | n/a | No udev; only pre-existing device nodes are visible. |
| Bluetooth / radios | n/a | Android owns them. |

## Distribution

| Component | Status | Notes |
| --- | --- | --- |
| Branding | done | `/etc/os-release`, issue, motd, hostname, `/etc/reicharch-version`. |
| Reproducible image | done | `scripts/build-rootfs.sh` builds base (`--minimal`) or full (`--full`: branding, user, packages, cron job) into any target; full build verified at 1.1 GB. `--opencode` copies the binary and user data. |
| Installer | done | Bootstrap in the app (tarball → firstboot) for fresh devices; untested on a blank phone. |
| Release process | done | `build.sh` (debug) + `release.sh` (signed), version policy 0.0.N, ledger. |
| Documentation | done | `AGENTS.md`, `STATE.md`, `LEDGER.md`, ADRs, this audit. |

## Highest-value gaps, in order

1. **rsh v1** — once the language settles, replace the bash execution backend
   with an own parser/executor and add job control; then make reichsh the
   default Shell tab. GUI stays deferred until then.
2. **AUR depth** — ARM compatibility annotations, split-package/version edge
   cases, and a way to review PKGBUILDs before a root build.
3. **Desktop depth** — headless Wayland works; next is our own shell
   (`reich-shell`), our compositor (`reich-comp`), and soft-keyboard input.
   Native Android-surface/GPU integration is the long-term path.
