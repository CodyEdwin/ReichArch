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
| Service manager | partial | sshd + crond start idempotently at session start. No dependency ordering, no crash restart, systemd units are ignored. |
| Users / auth | done | root + `reich` (uid 1000), PAM, `doas` (suid on tmpfs) + `sudo` shim, `passwd`, ssh keys. |
| Package manager | done | pacman 7 + keyring + ARM repos; `reich install/search/clean`. |
| Updates | done | `reich upgrade`: snapshot → `pacman -Syu` → re-apply branding → restart services; `.pacnew` reporting. |
| Scheduling | done | cronie (`crond`) supervised by `reich-services`; daily snapshot at 03:30 **plus** anacron-style catch-up at session start (cron only ticks while the app runs). |
| Logging | partial | Per-service logs under `/var/log` with size rotation; no syslog daemon. |
| Time / timezone | done | Phone timezone inherited at session start; clock comes from Android (no NTP client). |
| Locale | partial | `C.UTF-8` only; no generated locales (e.g. `en_US.UTF-8`). |
| DNS / network | done | `/etc/resolv.conf` written per session; shares Android's network namespace. |

## Storage and filesystems

| Component | Status | Notes |
| --- | --- | --- |
| Root filesystem | done | ext4 under `/data/local/reicharch/rootfs` (~1.4 GB), persistent. |
| `/proc`, `/sys`, `/dev`, `/dev/pts`, `/dev/shm` | done | Mounted by `session.sh`; `/dev` is a bind of Android's (no udev, no hotplug). |
| `/sdcard` | partial | Bind-mounted read/write when Android's FUSE mount is healthy. |
| Host projects | done | Kali `Projects` bound read-only-ish at `~/host-projects` (writable, but see incident). |
| `fstab` / mount units | n/a | Mounts are session-scoped, not systemd units. |
| Swap / LVM / encryption | missing | Not implemented (Android storage is already encrypted). |
| Backups | partial | `/etc` + package-list snapshots (daily + pre-upgrade). Home directories are not backed up. |

## Userland

| Component | Status | Notes |
| --- | --- | --- |
| Shell & coreutils | done | bash, coreutils, util-linux, procps, grep/sed/awk. |
| Editors / tools | done | vim, less, htop, tmux, git, rsync, unzip/zip, man-db, python, openssh, bash-completion, curl/wget. |
| Networking tools | partial | `curl`/`wget` present; no `ip`, `ss`, `ping`, `dig` by default. |
| Man pages / docs | done | man-db installed. |
| Terminfo | done | `xterm-256color` via ncurses. |
| Console | done | PTY driven by the app (xterm.js); no physical TTY/framebuffer console. |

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
| GPU / display | missing | No X11/Wayland (explicitly deferred). |
| Audio | missing | No ALSA/PulseAudio wiring. |
| Battery / thermal | n/a | Android manages the device. |
| USB / hotplug | n/a | No udev; only pre-existing device nodes are visible. |
| Bluetooth / radios | n/a | Android owns them. |

## Distribution

| Component | Status | Notes |
| --- | --- | --- |
| Branding | done | `/etc/os-release`, issue, motd, hostname, `/etc/reicharch-version`. |
| Reproducible image | partial | Built with `pacman -r` from a scripted flow; not yet a single reproducible build command. |
| Installer | done | Bootstrap in the app (tarball → firstboot) for fresh devices; untested on a blank phone. |
| Release process | done | `build.sh` (debug) + `release.sh` (signed), version policy 0.0.N, ledger. |
| Documentation | done | `AGENTS.md`, `STATE.md`, `LEDGER.md`, ADRs, this audit. |

## Highest-value gaps, in order

1. **Networking tools** (`iproute2`, `iputils`, `bind`/`dig`) — expected in any
   Linux box and cheap to add.
2. **Locale generation** — many tools assume `en_US.UTF-8` exists; `C.UTF-8`
   mostly works but is not the same.
3. **Service resilience** — supervisor could restart sshd/crond if they die
   while a session is open (no init means no automatic restart today).
4. **Home backup** — `/etc` is covered; `~` (projects, opencode data) is not.
5. **Reproducible rootfs build script** — codify the `pacman -r` flow currently
   done by hand, so the OS can be rebuilt from the repo.
6. **GUI** — Xvfb/VNC or Wayland later; explicitly deferred until the CLI OS is
   complete.
