# STATE — current truth

Last updated: 2026-12-13 (after the 0.2.0 feature work).

This file is updated **in place**. History lives in `LEDGER.md`; rationale in
`docs/DECISIONS.md`.

## What ReichArch is

Arch Linux ARM (aarch64) running as a real chroot on Android, inside its own
app ("Termux for a full OS"). A WebView/xterm terminal drives a native PTY →
KernelSU `su` → `chroot` → unprivileged user `reich`. opencode runs in a second
tab for coding inside the OS.

## Runtime layout

| Path | Meaning |
| --- | --- |
| `/data/local/reicharch/rootfs` | clean ReichArch rootfs (built from packages) |
| `/data/local/reicharch/rootfs-old` | previous ALARM rootfs (rollback copy) |
| `/data/local/reicharch/session.sh` | hot-editable session bootstrap |
| `/data/local/reicharch/cache` | downloads/scratch |
| `/home/reich` (inside) | user home; `~/projects` writable; `~/host-projects` = Kali Projects bind |
| `/usr/local/bin/opencode` | opencode binary (266 MB, provisioned) |
| `/run/reich/doas` | suid `doas` on tmpfs (workaround for `/data` nosuid) |

## App (com.reicharch, 0.2.0 debug installed)

- Two+ tabs: **Shell** and dynamic **Code** tabs (`code-*`), each a separate PTY.
- New Code tab sheet: directory field + presets (Home / Projects / Host projects
  / SD card) + resume list.
- Rename (long-press/double-click tab), close (×), state persisted in
  `localStorage` (`ra.tabs`, `ra.active`).
- Code tab starts `opencode` in `/home/reich` (or chosen dir); optional
  `--session <id>`.
- Paste / Copy buttons (clipboard bridge), 🔗 links sheet with Open/Copy and
  wrapped-URL reconstruction for opencode device login, clickable links.
- Bundled JetBrains Mono Nerd Font; adjustable size.
- `term.refresh()` auto-repaint after replay/tab switch.
- Foreground service (`specialUse`) keeps sessions alive in background;
  scrollback replay on return; notification has Stop.
- opencode provisioning at first install: local binary, else npm tarball
  (`@opencode/cli-linux-arm64`) — implemented, **not yet tested end-to-end**.
- `sudo` compatibility shim → `doas`; `reich` helper (`info/update/install/
  search/clean/projects/code/login/root`).

## Repository

- Public: https://github.com/CodyEdwin/ReichArch (branch `main`).

## Version / artifacts

- versionCode 201, versionName 0.0.1.
- Debug APK: `/sdcard/Download/ReichArch-0.2.0-debug.apk` (when `/sdcard` is
  healthy) and `app/build/outputs/apk/debug/app-debug.apk`.
- Release APK built and verified: `app/build/outputs/apk/release/app-release.apk`
  (sha256 1af613ca87b0…, signed CN=ReichArch). Debug: `app-debug.apk`
  (sha256 34f69d64aa7b…). `/sdcard` copy fails while its FUSE mount is unhealthy.

## Verification status

| Area | Status |
| --- | --- |
| Real chroot, pacman, user reich, doas | verified |
| tty via nested `script` | verified on a clean boot (`/dev/pts/N`) |
| FGS background persistence | verified (same PID after Home/browser) |
| Multi-tab create/rename/close/cwd | verified |
| Paste/Copy | verified |
| Links sheet + full device URL | verified |
| opencode TUI + DeepSeek model | verified |
| Resume list | verified — DB-backed via chroot `sqlite3` (`session_v2`), CLI fallback |
| OS branding + base packages | verified — `/etc/os-release` = ReichArch, git/vim/htop/tmux/python/openssh installed |
| Clean rootfs build | verified — built with `pacman -r` (base + packages), user `reich` (uid 1000), opencode port 49376 |
| Service layer | verified — `reich-services` starts sshd on 127.0.0.1:2222; SSH key login tested |
| First-boot provisioning | implemented; run on this device; wired into Bootstrap for fresh installs |
| Fresh-install opencode provisioning | not tested |
| Release build | pending |

## Incidents

- 2026-12-13: deleting `rootfs-old` traversed a bind of `/root/Projects` and
  removed the local projects (mobilefps-*, copper-atlas, runelite-mobile).
  ReichArch and runelite-mobile were restored from GitHub; the others were
  local-only. See `AGENTS.md` for the rule.

## Known issues / cautions

- `opencode session list` can return `[]` while `session_v2` in
  `~/.local/share/opencode/opencode.db` still holds sessions; the app now lists
  the DB directly with the rootfs `sqlite3` and falls back to the CLI.
- Do not touch global `/dev` mounts; see `AGENTS.md`. Binder loss requires a
  reboot.
- `/sdcard` can show "Transport endpoint is not connected" in the Kali view
  after mount churn; verify from the app/chroot.
- Rootfs is a snapshot from the ALARM tarball; partial upgrades can conflict
  (openssl/libcrypto). Prefer `pacman -Syu`.

## Next steps (planned)

1. Finish resume: session picker backed by the DB (or a manual session-id field).
2. Test fresh-install opencode + first-boot provisioning end-to-end.
3. Userland/update strategy (services beyond sshd, cron, logging).
4. Desktop (Xvfb/VNC) later.
5. GUI (Xvfb/VNC) — explicitly deferred.

## Build & dev commands

```sh
./scripts/build.sh            # native lib + debug APK
./scripts/release.sh          # signed release APK
./scripts/dev.sh              # push UI + session.sh, restart app (no rebuild)
./scripts/provision-opencode.sh [binary]
./scripts/note.sh "..."       # append to LEDGER.md
```

## AI workflow

Read `AGENTS.md`. Append to `LEDGER.md` after every change; update this file
when behaviour/paths change; add ADRs to `docs/DECISIONS.md`.
