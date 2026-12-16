# ReichArch

Arch Linux ARM running as a **real chroot** on Android, in its own app — a
small, self-contained "Termux for a full OS", with opencode built in.

```
┌────────────────────────────── Android ──────────────────────────────┐
│  ReichArch APK (com.reicharch)                                      │
│   • WebView + xterm.js terminal (JetBrains Mono Nerd Font)          │
│   • JNI forkpty() ──► su -c (KernelSU)                              │
│                          │                                          │
│                          ├─ mounts proc/sys/dev/devpts                │
│                          ├─ /usr/local/bin/reich-init  (as root)    │
│                          └─ setpriv → reich ──► shell / opencode    │
│                                        │                            │
│  /data/local/reicharch/rootfs  ◄───────┘  (Arch Linux ARM)          │
└─────────────────────────────────────────────────────────────────────┘
```

## Status

0.0.5 — working end-to-end on a rooted Android 16 device (KernelSU):

- Real PTY, chroot, pacman, unprivileged user `reich`, working `sudo`/`doas`
- OS built from Arch packages (not the ALARM tarball), ReichArch-branded
- Shell tab + any number of Code tabs (each its own PTY, directory, session)
- opencode TUI, DeepSeek model, login persisted
- Paste/Copy, clickable links, 🔗 sheet with full URL reconstruction
- Foreground service keeps sessions alive when the app is backgrounded
- Service layer without systemd: sshd on `127.0.0.1:2222`, cronie, watchdog
- `reich status` dashboard; `reich backup` for `/home/reich`; `/etc`
  snapshots + daily auto snapshot; weekly AUR DB refresh
- Standard userland: `ip`/`ss`, `ping`, `dig`, `curl`, `en_US.UTF-8` locale
- Native Wayland desktop (reich-comp + reich-display, raw-frame Java viewer, 🖥 starts
  the session when needed, mouse/keyboard + soft keyboard, own
  panel/background/launcher/desktop icons)
- Our own compositor `reich-comp` (wlroots scene graph; layer-shell, xdg-shell,
  screencopy, virtual pointer/keyboard, XWayland; default `reichdesk` session,
  `REICHDESK_COMPOSITOR=sway` fallback)
- Full terminal theming: 260 palettes (base16 included), editor, import/export
- `reichsh` + `rsh`: our shell and structured language (rc files, aliases,
  prompt engine,
  highlighting, suggestions) — bash-backed execution for now
- `reich aur`: paru-like AUR helper with a local 130k-package database
  (`search/info/get/install/check/upgrade`), colored output
- `reich doctor` health checks, `reich upgrade` (snapshot → upgrade → rebrand),
  `/etc` snapshots and restore
- Workspace: `~/projects` (writable); `~/host-projects` is an alias symlink

## Project memory (read this first)

This repo is built so any human or AI can pick it up safely:

| File | Purpose |
| --- | --- |
| [`AGENTS.md`](AGENTS.md) | Binding instructions; auto-loaded by OpenCode |
| [`STATE.md`](STATE.md) | Current truth: paths, features, known issues, next steps |
| [`LEDGER.md`](LEDGER.md) | Append-only history of every change and incident |
| [`docs/DECISIONS.md`](docs/DECISIONS.md) | ADRs / rationale |
| [`docs/OS-STATUS.md`](docs/OS-STATUS.md) | Full-OS completeness audit and gap list |
| [`docs/REPOS.md`](docs/REPOS.md) | Component repositories and sync policy |
| `git log` | File-level history |

Any change must append to the ledger (`./scripts/note.sh "..."`) and update
`STATE.md` when behaviour changes.

## Component repositories

The OS is split into focused projects, each with its own `AGENTS.md`,
`CHANGELOG.md` and source tree:

- [rls](https://github.com/CodyEdwin/rls) — `ls` with Nerd Font icons
- [rsh](https://github.com/CodyEdwin/rsh) — the `rsh` language + `reichsh`
- [reich-aur](https://github.com/CodyEdwin/reich-aur) — paru-like AUR helper
- [reichdesk](https://github.com/CodyEdwin/reichdesk) — headless Wayland desktop
  and the native viewer
- [reichide](https://github.com/CodyEdwin/reichide) — native C/GTK4 + Java-engine
  Java IDE (Gradle, jdtls LSP, terminal, OpenCode ACP agent)
- [reich-os](https://github.com/CodyEdwin/reich-os) — services, firstboot,
  snapshots, session bootstrap, rootfs builder

See [`docs/REPOS.md`](docs/REPOS.md) for the map and sync policy.

## Version policy

Only the **last** component increments: `0.0.1`, `0.0.2`, `0.0.3`, … Never bump
the major/minor parts. `versionCode` increases by 1 per release.

## Layout

```
app/src/main/
  java/com/reicharch/app/   MainActivity, ReichService, TerminalSession,
                            Pty, Chroot, Bootstrap, RootShell
  jni/reichpty.c            forkpty/read/write/resize/wait
  assets/terminal/          xterm.js UI, fonts
  assets/bootstrap/         reich-init, reich, reich-services, reich-snapshot,
                            reich-firstboot, reich-aur, reichsh, session.sh, profile.sh
scripts/                    build.sh, release.sh, dev.sh, build-rootfs.sh
  build.sh                  native lib + debug APK
  release.sh                signed release APK
  dev.sh                    push UI + session.sh, restart app (no rebuild)
  provision-opencode.sh     copy a local aarch64 opencode binary
  note.sh                   append to LEDGER.md
```

## Build (on-device, inside the chroot)

```sh
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64
./scripts/build.sh      # debug APK  → /sdcard/Download/ReichArch-<ver>-debug.apk
./scripts/release.sh    # release APK → /sdcard/Download/ReichArch-<ver>.apk
```

The SDK lives at `/root/android-sdk` (`local.properties`), AGP 8.6.1 + Gradle
8.13, with `android.aapt2FromMavenOverride` pointing at the arm64 `aapt2`.
The NDK sysroot is broken in this SDK; `build-native.sh` falls back to Termux
bionic headers and links a stub `libc.so` so the DSO has `DT_NEEDED libc.so`.

## Run

1. Install the APK, launch, grant superuser access.
2. Shell tab opens as `reich`. `sudo`/`doas` work; `reich help` lists helpers.
3. `＋` creates a Code tab in a chosen directory (or resumes a session).
4. Long-press a tab to rename; `×` closes it; state survives restarts.

Runtime paths:

```
/data/local/reicharch/rootfs        Arch Linux ARM
/data/local/reicharch/session.sh    hot-editable session bootstrap
/home/reich/projects                writable workspace
/home/reich/host-projects           alias symlink to ~/projects
```

## Developer loop

```sh
./scripts/dev.sh    # sync UI + session.sh and restart the app; no APK rebuild
```

UI changes are picked up from `/data/data/com.reicharch/files/dev/terminal`
with a DEV badge. Session changes take effect on Restart. Only Java/JNI changes
need `build.sh`.

## Known issues

- Resume list can be empty: `opencode session list` filters by project id while
  sessions still exist in `~/.local/share/opencode/opencode.db`.
- Nested-PTY `tty` needs a clean mount namespace; polluted namespaces break it.
- Fresh-install opencode provisioning is implemented but untested.
- No systemd; daemons are started per session by `reich-services`.
- Always upgrade with `reich upgrade` (full `pacman -Syu`), never partial.
- GUI/X11 is deferred.

## Safety

Never mount/umount or `nsenter` global `/dev`, `/dev/pts` or `/dev/binderfs`;
doing so previously removed Android's binder device and required reboots. See
`AGENTS.md`.

## License

App code: MIT (add a LICENSE before publishing). Bundled JetBrains Mono Nerd
Font: OFL (`app/src/main/assets/terminal/fonts/OFL.txt`).
