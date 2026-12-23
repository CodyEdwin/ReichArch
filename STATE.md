# STATE — current truth

Last updated: 2026-12-23 (WebView renderer-loss recovery, lmkd overrides reverted, opencode tab focus/native tab state, OSC 52 clipboard + bracketed paste, xdg-open link bridge — app 0.0.112; earlier: recursive gallery — 0.0.110; LMK protection — 0.0.109; Code-tab IME input fix — 0.0.108).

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
| `/data/local/reicharch/rootfs` | ReichArch rootfs (packages + SDK/JDK/Gradle caches, ~14 GB) |
| `/data/local/reicharch/session.sh` | hot-editable session bootstrap |
| `/data/local/reicharch/cache` | downloads/scratch |
| `/home/reich` (inside) | user home; `~/projects` is the canonical project tree |
| `~/host-projects` (inside) | symlink to `~/projects` (legacy alias; no bind mount) |
| `~/.local/share/opencode` (inside) | opencode DB, shell output and logs; all host chats migrated |
| `/root/Projects`, `/root/.local/share/opencode`, `/root/opencode-discord` (inside) | compatibility symlinks for pre-migration session paths (`/root` is mode 711) |
| `/root/android-sdk` (inside) | Android SDK 35.0.1 + NDK 28.2 (moved from the host) |
| `/usr/lib/jvm` (inside) | OpenJDK 21 JDK + 25 JRE (moved); `/usr/bin/java` → 25, `/usr/bin/javac` → 21 wrapper |
| `~/.gradle` (inside) | Gradle 8.13 wrapper + dependency caches (moved) |
| `/mnt/sdcard` (inside) | bind of Android `/sdcard`, mounted once |
| `/sdcard` (inside) | symlink to `/mnt/sdcard` (Android naming) |
| `/usr/local/bin/opencode` | opencode v2.6.7 binary (253 MB, updated 2026-12-23; old v2.4.5 kept as `/usr/local/bin/opencode.2.4.5.bak`; running TUI/service keep old version until restarted) |
| `/run/reich/doas` | suid `doas` on tmpfs (workaround for `/data` nosuid) |
| `/var/backups/reich` (inside) | config snapshots (`etc.tar.gz` + package lists) |

The previous ALARM rootfs (`rootfs-old`) was deleted on 2026-12-13 after the
clean rootfs was verified.

Since 2026-12-14 the project trees, opencode history **and the build toolchain**
live **inside** the rootfs. The host keeps `/root/android-sdk`, `/root/.gradle`
and `/usr/lib/jvm` as symlinks back into the rootfs for compatibility, but its
Java launcher cannot resolve a JDK home through the `/data` symlink; run builds
inside the chroot (`./scripts/build.sh`, which pins `JAVA_HOME` to java-21).
`./gradlew :app:assembleDebug` was verified successfully inside the chroot.

The project trees and the opencode history live **inside** the rootfs.
`~/host-projects` is only a symlink alias for `~/projects`; no host bind is
used. The former Kali/NetHunter rootfs (`/data/local/nhsystem`, 13.6 GB) was
deleted on 2026-12-15 after migrating the data ReichArch still needs (root SSH
keys, gh config, shell history, the `runelite-automation` repo and RuneLite
settings). No code, script or symlink references it. The deletion was then
reverted: unmounting the rootfs's child mounts had also unmounted Android's own
`/dev/pts` (shared peer group) and broke PTY allocation in every terminal app,
so the NetHunter rootfs was reinstalled (~1.3 GB) as a safety net. App 0.0.92
no longer touches those shared mounts; the data was then removed again with
`scripts/purge-tree.py` (1.3 GB freed) and only empty mount stubs remain until
a reboot. See the incident below.

## Mount rules (learned the hard way)

- Android's `/dev`, `/dev/pts`, `/dev/shm`, `/dev/binderfs` and `/sdcard` are
  **shared** mounts. A bind of one of them joins the same peer group, and
  Android denies `MS_PRIVATE` on those mounts (`EPERM`), so unmounting one peer
  unmounts it for Android too. Unmounting the chroot's `/dev/pts` bind made
  `forkpty` fail with "Cannot open /dev/ptmx" in Termux, NetHunter and
  ReichArch at once.
- The chroot therefore mounts its pseudo-filesystems once and never unmounts
  them. A plain bind of `/dev` carries only the `/dev` tmpfs, **not** Android's
  `/dev/pts` or `/dev/shm` submounts (those are separate mounts on the device
  side). Inside the chroot's mount namespace `session.sh` (and
  `Chroot.mountSetup()`) therefore mounts private instances on the rootfs
  paths: `devpts -o newinstance,ptmxmode=0666,mode=0620,gid=5` at
  `$R/dev/pts` and a tmpfs (`mode=1777`) at `$R/dev/shm`, but only when the
  path is a plain directory (not an existing mount) and the containing mount
  is not shared (`shared:` absent from mountinfo; the `/dev` bind is a slave
  `master:2`). A mount under a slave/private mount stays in the chroot's
  namespace; a fresh devpts is never stacked on a shared `/dev/pts` bind,
  because mounting there propagates into Android's mount table too. Without a
  devpts in its namespace, opening `/dev/ptmx` fails with `ENODEV` and
  `script` reports `failed to create pseudo-terminal: No such device`.
- Never `rm -rf` a tree that contains these mounts, and never unmount them to
  "clean up". Use `scripts/purge-tree.py` (installed in the rootfs as
  `reich-purge-tree`): it deletes only files and directories on the same
  filesystem as the target and leaves every mount point alone. Run it as root
  from inside the chroot on `/proc/1/root/...`.

## App (com.reicharch, 0.0.112 debug installed)

- Two+ tabs: **Shell** and dynamic **Code** tabs (`code-*`), each a separate PTY.
- New Code tab sheet: directory field + presets (Home / Projects / Host projects
  / SD card) + resume list.
- Rename (long-press/double-click tab), close (×), state persisted in
  `localStorage` (`ra.tabState`/legacy `ra.tabs`+`ra.active`) and mirrored to
  Android SharedPreferences (`tab_state`) so the active Code tab survives
  WebView/renderer/activity restarts. Invalid active falls back to the last
  Code tab, not Shell; tab buttons are excluded from keyboard focus.
- Code tab starts `opencode` in `/home/reich` (or chosen dir); optional
  `--session <id>`.
- Paste / Copy buttons (clipboard bridge), OSC 52 clipboard read/write for
  opencode copy/paste commands, bracketed paste via `term.paste()`, 🔗 links
  sheet with Open/Copy and wrapped-URL reconstruction for opencode device login,
  clickable links. OpenCode link opens use `/usr/local/bin/xdg-open` → URL
  spool `/tmp/reich-open-url.d` → app watchdog `am start ACTION_VIEW`.
- On launch/return `MainActivity` focuses the active terminal and shows the
  soft keyboard. `WebViewClient.onRenderProcessGone` returns true and recreates
  the WebView after lmkd kills the isolated renderer; PTYs/opencode sessions
  stay alive in the app process (verified by SIGKILLing the renderer).
- Bundled JetBrains Mono Nerd Font; adjustable size.
- `term.refresh()` auto-repaint after replay/tab switch.
- Foreground service (`specialUse`) keeps sessions alive in background;
  scrollback replay on return; notification has Stop.
- opencode provisioning at first install: local binary, else npm tarball
  (`@opencode/cli-linux-arm64`) — implemented, not yet tested on a fresh device.
- `sudo` compatibility shim → `doas`; `reich` helper (see below).
- **Native desktop viewer**: `DesktopActivity` uses `NativeDesktopView` +
  `NativeDesktopClient` over loopback **5901** (raw BGRA frames from
  `reich-display`; no RFB/VNC). Frames go into one ARGB_8888 bitmap with the
  BGRA→RGBA swap done by a colour matrix at draw time; touch drag = left drag,
  long press = right click, two-finger drag = scroll, Bluetooth/USB mouse
  hover/buttons/wheel, hardware keycodes with explicit XKB modifier masks.
  Input is written by a dedicated thread. Reconnects while the session starts.
- **Start menu + identity**: panel Start orb (terminal logo) opens a Windows
  7-style menu (`lib/reich_start_menu.py`, hosted by the panel) with programs +
  search, Places and a power menu; no background dim, closes via ✕, Escape,
  click/pointer leave, focus loss or the orb. Hacker theme: black `#08040f`,
  purple `#7b2cbf`, phosphor green `#3ddc84`. The terminal tab also toggles its
  Esc/Tab key bar with a three-finger downward swipe.

## OS layer

- **Branding**: `/etc/os-release` = ReichArch (Arch Linux ARM), motd, issue,
  `/etc/reicharch-version`, hostname `reicharch`. Re-applied by
  `reich-firstboot --branding` after upgrades.
- **User**: `reich` (uid 1000), `doas` + `sudo` shim.
- **Packages**: base + git, vim, htop, tmux, python, openssh, rsync, unzip/zip,
  man-db, ca-certificates, cronie, curl, iproute2, iputils, bind (from
  `reich-firstboot`), plus `xorg-xwayland` and `pcmanfm` for the desktop.
- **Locale**: `en_US.UTF-8` generated; sessions export `LANG=en_US.UTF-8`.
- **Desktop**: headless **reich-comp** (wlroots 0.20, 1280x800) is the
  default session. **reich-display** serves the app on `127.0.0.1:5901` with
  raw screencopy frames and accepts virtual pointer/keyboard events; wayvnc/RFB
  is no longer part of the session (the test harness may use wayvnc on 5902).
  `reichdesk start|stop|status` manages the compositor and the display bridge;
  `REICHDESK_COMPOSITOR=sway` keeps an experimental sway fallback. Input:
  touch, Bluetooth/USB mouse (hover, buttons, wheel), hardware keyboard with
  explicit modifiers, plus the soft-keyboard bar. Text input: reich-comp
  provides text-input-v3 + input-method-v2 and reich-display is the input
  method, so Wayland fields accept UTF-8 IME commits/deletes (verified with a
  GTK4 entry); clients without text-input-v3 use US keycodes/Backspace.
  Cursor: reich-comp draws the pointer as a topmost scene node (Xcursor theme
  shapes and client cursor surfaces at their hotspots), so it is part of every
  frame; the app's local touch ring was removed and M only toggles Android
  relative pointer capture. xdg-decoration server-side is active for Wayland
  apps (foot uses the themed cairo titlebar).
  **Window manager**: click-to-focus/raise, Alt+Tab MRU switcher, four
  workspaces (2×2 panel grid), maximize/snap/minimize/close, Alt+drag
  move/resize, edge resize, window/taskbar menus (on-top, sticky, workspace
  move, close), and XWayland for X11 apps. X11 windows get themed server-side
  titlebars (cairo, JetBrains Mono, minimize/maximize/close, drag,
  double-click maximize, off-screen clamp); Wayland apps that create an
  xdg-decoration object (foot, GTK) get the same themed server-side titlebar.
  **Shell**: `reich-shell` GTK4 layer-shell panel with the **Start orb +
  Windows 7-style Start menu**, workspace grid, taskbar, notifications +
  persisted history, clock/calendar, SNI tray, session menu and show-desktop.
  `reich-bg` draws the hacker wallpaper (purple glow, scanlines, green
  horizon). `reich-launch` (Super+D) and the Start menu share
  `lib/reich_apps.py` for .desktop scanning/launching.
  **Identity/theme**: the terminal mark (purple window, green `>_` prompt) lives
  in `assets/logo`, is installed to hicolor/pixmaps and mirrored as the
  Android launcher icon. Black/purple/green is applied to the panel, taskbar,
  menus, notifications, X11 titlebars, launcher, Start menu, Settings (dark
  mode + `@define-color` accent override) and the app chrome.
  **Desktop icons**: `reich-desktop` (transparent BOTTOM layer) with persisted
  grid, drag/group drag/drag-to-folder, rubber-band + rectangular selection,
  keyboard focus/Home/End/type-ahead, per-icon Open/Rename/Properties/Trash
  menus and desktop Arrange/Select All/New Folder/terminal/file-manager menus.
  **Settings**: shared `~/.config/reichdesk/ui.conf` (font, panel
  colors/height/position, wallpaper) with live reload. **Notifications**: the
  panel hosts `org.freedesktop.Notifications`, SNI tray + dbusmenu, Alt+Tab
  switcher and a layer-shell session menu.
  Remaining gaps: IME preedit/popup-surface rendering (text commits work),
  audio/volume (Android's audio HAL owns ALSA, EBUSY), lock screen (the
  `reich` account has no password), and multi-output.
- **pacman style**: `Color` + `ILoveCandy` (chocolate-bar progress) in
  `/etc/pacman.conf`, re-applied by `reich-firstboot --branding`.
- **Terminal theming**: 9 built-in themes + **251 base16 schemes**, searchable
  picker, full editor (UI chrome + all ANSI colors), custom theme save/delete,
  JSON import/export, cursor style/blink, persisted in `localStorage`. The shell
  prompt uses ANSI palette indexes, so it recolors with every theme.
- **Shell**: `reichsh` (interactive) implements the **rsh** language (`.rsh`):
  `let`, `fn`, `if`/`for`/`while`, closures, interpolation, structured pipelines
  (`ls("/etc") | where { |f| ... } | each { |f| ... }`). Builtins include
  where/each/map/sort/ls/cat/range/json/open/save; external commands run through
  bash. The prompt is ours: status, user@host, path, git branch+dirty, duration,
  clock and battery on the right, syntax highlighting, history suggestions,
  completion menu and a status toolbar. v0 uses bash as the execution backend;
  an own parser/job control is the next stage.
- **Shell config (rc)**: `/etc/rsh/rshrc`, `~/.rshrc`
  and `~/.config/rsh/rc.d/*.rsh`; builtins `alias`/`unalias`, `export`/`unset`,
  `source`, and live `prompt` settings (segments, time/battery/duration,
  symbol). Firstboot installs system aliases (`ll`, `la`, `lt`).
- **ls**: `rls` (Nerd Font icons, colors, grid/long/tree); `ls`, `ll`, `la`,
  `lt` are aliased in interactive shells. The Shell tab now runs `reichsh`.
- **AUR**: `reich-aur` (paru-like) with a local metadata DB of 130,105 packages
  (46 MB). Commands: `update`, `search`, `info`, `get`, `install`, `check`,
  `upgrade`, `stats`; aliases `-Ss -Si -S -G -Qua -Sua`. Refreshed weekly by
  cron. Colored output on a
  TTY. Builds run as the normal user with **fakeroot-tcp** (Arch's fakeroot is
  SYSV-only and this kernel has no SYSV IPC; `reich-aur` builds the TCP variant
  into `/usr/local` on first use). A root-mode patched makepkg remains only as
  a fallback. ARM-incompatible PKGBUILDs can still fail.
- **Services** (`reich-services`, no systemd): sshd on `127.0.0.1:2222` and
  cronie's `crond`, started at each session; pidfiles `/run/{sshd,crond}.pid`,
  log `/var/log/reich-services.log` with size-based rotation; `status` works
  unprivileged (checks `/proc/<pid>` and verifies the process name).
- **Scheduling**: `/etc/cron.d/reich-snapshot` runs `reich-snapshot auto` daily
  at 03:30; `/etc/cron.d/reich-aur` refreshes the AUR database weekly
  (Sunday 04:15, as user `reich`). Sessions also run the snapshot check at
  start (anacron-style), so a missed day is caught up when the app is opened.
  cron only ticks while the app process is alive.
- **Watchdog**: `reich-services` spawns a detached loop that re-checks sshd and
  crond every 30s and restarts them if they died (verified by killing sshd).
- **Health**: `reich doctor` checks branding, user, `/dev`, `/dev/pts`, DNS,
  pacman database/keyring/lock, disk, opencode, sshd.
- **Updates**: `reich upgrade` = snapshot → `pacman -Syu` → re-apply branding →
  restart services.
- **Snapshots**: `reich snapshot [label]` saves `/etc` + explicit/all package
  lists to `/var/backups/reich/<timestamp>-<label>`; `auto` snapshots are taken
  at most once per 20h. Retention: 7 automatic + 5 manual/pre-upgrade.
  `reich snapshots`, `reich restore NAME` (typed confirmation).
- **Home backup**: `reich backup [label]` tars `/home/reich` (3.3 MB; excludes
  `.cache` and the `host-projects` bind), newest 3 kept;
  `reich restore-home FILE` restores with typed confirmation.

## `reich` commands

`info`, `doctor`, `upgrade`/`update`, `install`, `search`, `clean`,
`status`, `snapshot`/`snapshots`/`restore`, `backup`/`restore-home`, `aur`, `sh`,
`setup`, `services`, `logs`, `ssh`, `ssh-passwd`, `projects`, `code`, `login`,
`root`, `help`.

## Repository

- Public: https://github.com/CodyEdwin/ReichArch (branch `main`).

## Versioning policy

- **Components (reichdesk, ReichArch OS tools)**: increment the patch
  (`0.27.1`, `0.27.2`, …) for incremental work/fixes; increment the minor
  (`0.28.0`) only when a milestone is reached. Never bump the major version.
- **Android app**: `0.0.x` increments by one per build (versionCode +1).

## Version / artifacts

- versionCode 300, versionName 0.0.100 (debug, debuggable).
- `Paths.VERSION` now comes from `BuildConfig.VERSION_NAME` (it had drifted to
  `0.0.26` and was what the desktop and HTTP headers reported).
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
  (sha256 ab8c50603d4eba00). Installed is 0.0.100 debug (in-place over 0.0.99;
  app data preserved); 0.0.29–0.0.100 add
  bootstrap assets (XWayland, taskbar panel, fonts, settings/config,
  reich-comp default session + binary, desktop auto-start, user logs, SNI tray
  and dbusmenu, desktop icon grid with drag/rename/trash, layer menus,
  Alt+Tab switcher, panel height, desktop model module, clock calendar, taskbar
  window menu, compositor window menu, XWayland pcmanfm override, XDG
  autostart, desktop multi-select, panel position, drag-to-folder, desktop
  keyboard focus, window-menu move/resize + keyboard, xdg popups).
- Release APK: `app/build/outputs/apk/release/app-release.apk`
  (sha256 4ee27cc98339, signed CN=ReichArch). A development-key-signed copy of
  the release build (`ReichArch-0.0.55-release-compat.apk`) is installed for
  in-place updates; the properly signed release requires uninstalling the
  debug-key build first.
- Live rootfs and the installed 0.0.100 APK assets carry reichdesk **0.32.6**
  (`reich-comp`, `reich-display`, `reich-shell`, `reich-start`, `reich_ui.py`,
  `reich_start_menu.py`, terminal logo, ReichArch icon theme) and the shared
  `reich_apps.py`. Bootstrap installs the icon theme + GTK settings.
- Copying to `/sdcard/Download` fails while the Android FUSE mount is
  unhealthy ("Transport endpoint is not connected"); APKs live in the build
  tree and are installed via `pm install`.

## Verification status

| Area | Status |
| --- | --- |
| Real chroot, pacman, user reich, doas/sudo | verified |
| tty via nested `script` | verified on a clean boot (`/dev/pts/N`) |
| FGS background persistence | verified (same PID after Home/browser) |
| Multi-tab create/rename/close/cwd | verified |
| Paste/Copy | verified |
| Links sheet + full device URL | verified |
| opencode TUI + DeepSeek model | verified |
| Resume list | verified — DB-backed via chroot `sqlite3` (`session_v2`), CLI fallback |
| OS branding + base packages | verified — `/etc/os-release` = ReichArch, git/vim/htop/tmux/python/openssh installed |
| Clean rootfs build | verified — built with `pacman -r` (base + packages), user `reich` (uid 1000), opencode port 49376 |
| Service layer | verified — sshd on 127.0.0.1:2222; SSH key login tested; `reich services status` unprivileged |
| `reich doctor` | verified — all checks ok (incl. `.pacnew`, timezone, cron, snapshot) on device |
| Timezone / DNS sync | verified — `date` shows `America/New_York` (EST), resolv.conf written per session |
| Networking tools | verified — `ip`, `ping` (loopback), `dig` (resolves github.com) |
| Locale | verified — `LANG=en_US.UTF-8`, `locale charmap` = UTF-8 |
| Snapshot / restore | verified — 3.2 MB `/etc` snapshot, restore kept sudo/branding functional |
| Daily snapshot + cron | verified — cronie `crond` supervised, per-minute job fired, `auto` skips when recent |
| Service watchdog | verified — killed sshd, watchdog restarted it within 30s |
| Home backup / restore | verified — 3.3 MB tarball excludes host bind; restore works |
| Reproducible rootfs build | verified — `scripts/build-rootfs.sh` built base (687 MB) and full (1.1 GB: branding, uid 1000, cron job, packages) into `rootfs-test`, then removed |
| AUR database | verified — `reich aur update` imported 130,105 packages in 17s (46 MB SQLite) |
| AUR build/install | verified — `reich aur install pfetch` built unprivileged via fakeroot-tcp and installed 1.11.0-1 |
| fakeroot-tcp | verified — built from upstream source with `--with-ipc=tcp`; `fakeroot /bin/true` and normal `makepkg` succeed |
| `reich status` | verified — disk, updates, AUR DB age, services, last snapshot/home backup |
| Weekly AUR refresh | verified — the exact cron command runs `reich-aur update` as user `reich` |
| rsh language | verified — let/fn/if/for, interpolation, structured + external pipelines |
| reichsh interactive | verified — colored prompt, git/status, battery, right prompt, toolbar |
| rls | verified — icons/colors/grid/long/tree/symlinks; aliased in profile |
| Component repos | published: rls, rsh, reich-aur, reich-os (each AGENTS+CHANGELOG) |
| Terminal themes | verified — 260 themes, search, editor (36 colors), save/import/export, persistence |
| rsh rc system | verified — system aliases load, `prompt symbol` changes live, rc.d sourced |
| Native desktop transport | verified — `reich-display` serves whole BGRA frames on 5901; frames match grim; the app renders them in `NativeDesktopView`; wayvnc/RFB removed from the session |
| Native desktop input | verified through the app — tap/drag, long-press taskbar menu, typing filters the Start menu, Escape closes it; Bluetooth mouse paths implemented |
| Desktop text input / IME | verified — GTK4 `Gtk.Entry` under reich-comp received `Hello, `, `héllo wörld ✓` and a delete via bridge types 9/10 + text-input-v3/input-method-v2; protocol clean, keycode fallback kept for non-text-input clients |
| Compositor cursor | verified — arrow present in raw BGRA frames at requested coordinates and moves; cursor nodes reject input so hit-testing reaches windows (GTK button click at 700,330 fired via bridge after 0.32.3 fix) |
| Eclipse (Wayland) | verified — launched from shell/session env; workspace chooser 900x620 with Launch visible, clicked via bridge, main IDE window mapped (`eclipse-workspace - Eclipse IDE`); pcmanfm.desktop no longer leaks GDK_BACKEND=x11 |
| X11 dialogs / splash | verified — Eclipse under XWayland: splash borderless 452x302 (unmanaged window type), workspace chooser honors pre-map ConfigureRequest 1011x384 and maps 1011x410 |
| GTK titlebar buttons | verified — dconf button-layout `appmenu:minimize,maximize,close` + settings.ini decoration layout; pcmanfm, Firefox, Eclipse show min/max/close; maximize fills workarea and minimize hides to taskbar via bridge clicks |
| Wheel scroll direction | verified — `scroll_direction=normal|natural` in ui.conf; GTK4 scroll probe sees wheel +1 notch as -1 in Normal and +1 in Natural after live SIGUSR1; settings Input tab present; config load/save tests pass |
| Wayland server-side decoration | verified — foot uses decor.c titlebar (mint buttons), not its own CSD |
| Terminal scrollback search | verified in WebView via CDP — "Android" gives 2 matches, next/prev 1/2 ↔ 2/2, 3 decorations drawn, close hides bar; Home/End buttons present |
| Start menu | verified — terminal orb opens the compact menu (no dim); closes via ✕, Escape, click/pointer leave, focus loss and the orb; typing filters programs |
| Start menu (C) | verified — resident `reich-start` daemon; panel click → new frame ~35 ms (30 fps cap), steady toggle ~15 ms, Escape/click-outside ~15 ms; search/Enter launches apps |
| Restart | verified — 0.0.94: after a restart the Shell tab starts `reichsh` with no stale "[shell exited immediately]" text; exits from the replaced session are ignored; code tab resumed its opencode session |
| SD card | verified — Android `/sdcard` is bind-mounted once at `/mnt/sdcard` (11 stacked layers removed) and exposed as a `/sdcard` symlink; read/write as `reich` works (`Download/` lists) |
| NetHunter independence | code fixed in 0.0.92 — no path, probe or script references `/data/local/nhsystem`; the chroot no longer unmounts (or over-mounts) Android's shared `/dev`, `/dev/pts`, `/dev/shm` or `/sdcard`; PTY allocation verified in the chroot |
| Safe nhsystem removal | data removed 2026-12-15 with `scripts/purge-tree.py` (32 115 files, 0 errors, 2.4 s; 1.3 GB freed, free space 18 → 19.2 GB); its 9 mount stubs keep pinning empty directories until a reboot; PTYs, `/dev` and the four NetHunter apps stayed intact |
| Desktop file drops | partial — compositor DnD (pointer grab, drag icon, offers) and the desktop text/uri-list target are implemented; Engrampa's XdndDirectSave drag-out is X11-only (upstream #423), so it cannot drop onto the Wayland desktop |
| Wheel scrolling | verified — wheel notches reach the client as `axis_discrete`; Firefox scrolls (page moved a full screen), foot scrollback scrolls, Android synthetic wheel reaches the helper |
| Firefox / GTK3 launch | verified — Firefox 162 launches from the Start menu and renders; the panel no longer leaks `LD_PRELOAD=libgtk4-layer-shell.so` to apps |
| Desktop audio | verified — session starts PipeWire + a null sink, helper hello/stream at 48 kHz stereo, app AudioTrack connected with an active track; test tone captured from the sink monitor |
| Wayland server-side decorations | verified — foot uses the themed titlebar: double-click maximize/restore, left-half snap, right-edge resize, right-click window menu; X11 unchanged |
| Opaque window frame | verified — clicks in foot's cell-rounded right/bottom strip hit the window; no wallpaper bleed |
| Dark GTK theming | verified — Pcmanfm (XWayland) renders Adwaita-dark with ReichArch purple/green icons; dconf sync reapplies after a fresh desktop start |
| Themed terminal | verified — foot uses the dark palette, green prompt, dark CSD titlebar and 15pt font |
| Wallpaper / stray decor | verified — smooth gradient, no scanline banding; no duplicate titlebar from unmapped X11 helpers |
| Runtime output sizing | verified — `output 1280 720` live-resizes reich-comp (grim 1280x720), windows clamp, `output 1534 720` restores; `REICHDESK_OUTPUT` supported for portable Arch |
| App live resize | verified — with the app connected, external 1280x720 letterboxes live; back/reopen sends 1534x720 and the desktop refills |
| Phone-sized desktop | verified — output 1534x720 (app view) with no letterbox; panel/window layout adapts; screenshots confirm |
| Mouse freedom / opt-in cursors | verified — default has no pointer capture and Android's cursor can leave; the bottom-right M toggle shows the composited I-beam cursor and a "mouse capture on" state; the M/KB/✕ overlay is hidden until the pointer reaches the bottom-right 48 dp hot corner, then pops up at that corner and releases capture so mouse/touch can use it (0.0.103) |
| Full cursors | verified — compositor renders Adwaita/client cursors into frames: default arrow, terminal I-beam, horizontal resize arrow on X11 edges, 4-way fleur on titlebars; 30 fps motion captures |
| Pointer capture | verified — Android `input mouse` triggers `pointer capture true`; system arrow hidden; compositor I-beam visible in the app over the terminal |
| Drag-to-edge snapping | verified — left/right releases become half-workarea windows, top release maximizes; titlebar double-click maximizes both X11 and CSD windows |
| Pointer freeze (CSD drag) | fixed in 0.30.4/0.0.73 — client-requested move/resize now delivers its grab release and decrements `pointer_down`; button mask + watchdog prevent a stuck implicit grab. Verified by dragging Settings/foot CSD bars then clicking tabs/panel (direct + app) |
| Start menu keyboard | fixed in 0.30.1 — `EXCLUSIVE` must be set before realization; keys now reach the menu on open (verified by typing/Escape) |
| Input drain | fixed in 0.30.1 — frames are written after draining input and pending input is drained on write failure; short-lived key clients no longer lose events |
| Identity/theme | verified — terminal logo as Start orb/header/app icon; black/purple/green panel, menus, X11 titlebars, Settings and app chrome |
| Three-finger key bar | verified in the page via injected DOM touches — each downward three-finger swipe toggles `#keys` (hidden → shown → hidden); a ROM screenshot gesture may still intercept real swipes |
| Own shell | verified — `reich-shell` renders the Start orb, workspace grid, taskbar, clock/battery, notifications; `reich-bg` hacker wallpaper |
| Own launcher | verified — `reich-launch` lists Foot/Foot Client/Server, search + Enter, themed purple selection |
| Own compositor (render) | verified — `reich-comp` draws layer-shell panel/background + xdg windows; native display frames match grim |
| Own compositor (input) | verified — native virtual pointer/keyboard reach the compositor and focused clients; modifiers work (`A`, `^C`, `!`) |
| Compositor harness | verified — `comp-harness.sh` + wayvnc on 5902 isolates reich-comp from the shipped session |
| Hardware Enter/Tab/Esc | fixed in 0.0.28 — control keys were sent as Android unicode (LF/0x09/0x08) and dropped by wayvnc; now 0xff0d/0xff09/0xff08/0xff1b (harness-confirmed keycode 28 for Return) |
| Focus stroke | fixed in 0.0.28 — `DesktopView` disables Android's default focus highlight |
| XWayland + pcmanfm | verified — pcmanfm (X11) maps over XWayland in reich-comp, accepts keyboard focus/typing, click raises/focuses |
| X11 focus/raise | verified — clicking an X11 window activates it (X focus) and raises its scene tree; Wayland windows share the same path |
| Window management | verified — Super+Left snap, Super+2/3 workspaces, Super+M maximize/restore, Super+Q close, Alt+Tab MRU cycle, Alt+drag move, Alt+right-drag resize (foot + pcmanfm, native display) |
| Panel IPC + taskbar | verified — reich-shell shows real workspace buttons and task buttons; clicking a task raises/focuses the window; workspace click switches and clears the taskbar; sway fallback retained |
| X11 menus | verified — pcmanfm's File menu maps as an override-redirect window at the correct position; clicking "New Window" opened a second managed window |
| xdg-popups | implemented — popup scene trees, commit/reposition, workarea unconstrain, nested popups; no Wayland app with menus in the rootfs yet, so the path is compile-verified only |
| Panel focus retention | verified — clicking the taskbar/panel keeps keyboard focus in the app (typed into foot after a panel click) |
| Minimize/restore | verified — Super+H minimizes, taskbar click restores (scene node re-enabled) |
| CSD window move | verified — dragging foot's client-side titlebar moves the window via xdg request_move |
| WM/IPC hardening | 0.10.x — panel-aligned 30 px workarea, stable creation-order taskbar, nonblocking IPC clients, xdg unmap/X11 dissociate lifecycle, client move/resize/max/min requests |
| X11 titlebars | verified — cairo/JetBrains Mono title, minimize/maximize/close buttons, titlebar drag, double-click maximize/restore, ≥120 px on-screen clamp |
| Desktop font | verified — JetBrains Mono Nerd Font installed in the rootfs and used by titlebars/panel/launcher; Bootstrap provisions the TTFs + fc-cache for fresh installs |
| Icon size | verified — `icon_size` 28–56 (Settings 32–52) re-renders desktop icons live at 56 and 32 px without moving cells |
| Settings/theme | verified — reich-settings opens from the panel, writes ui.conf, panel/background/titlebar fonts and accent colors reload live; open/apply/reopen without crashes |
| Fullscreen | verified — Super+F covers the panel above the overlay layer, content fills the output, exit restores geometry/maximized state |
| Session bus/notifications | verified — private dbus-daemon, org.freedesktop.Notifications host renders/ closes cards over D-Bus (GetCapabilities/Notify/CloseNotification) |
| Show desktop/session menu | verified — panel toggle minimizes/restores all windows via IPC; session menu exposes Settings/Restart/Close |
| System tray (SNI) | verified — watcher owns org.kde.StatusNotifierWatcher; a test SNI item rendered its IconPixmap and received Activate + ContextMenu; items are removed on bus-name vanish |
| Alt+Tab switcher | verified — compositor cairo card lists MRU windows, highlights the target, hides on Alt release/click; works above windows/fullscreen |
| Desktop icons | verified — transparent bottom layer shows ~/Desktop on a persisted grid (desktop-icons.json); drag moves, dropping on an occupied cell swaps; per-icon Open/Rename/Trash menu; desktop menu with Arrange by Name/terminal/file manager/settings; double-click opens pcmanfm; stays below normal windows |
| Modifier state | verified — compositor now forwards live modifiers and includes them on keyboard enter (was passing the keyboard pointer as modifiers). Uppercase typing in foot and Ctrl+click work; previously garbage/no Ctrl |
| Desktop keyboard | verified — ON_DEMAND focus on click but not at startup; Ctrl+click additive, Ctrl+A, Delete trashes selection, F2 opens rename, Escape clears; clicking foot restores typing |
| Desktop Home/End/type-ahead | verified — Home→Projects, End→charlie, `b`→bravo, `c`→charlie; the missing visible focus-ring CSS was restored; reichdesk 0.28.10 |
| Desktop new folder | verified — created/renamed `demo` through the menu, auto-selected rename text, icon at (0,1), JSON persisted; removing it pruned the placement; reichdesk 0.28.11 |
| Desktop .desktop launchers | verified — Foot Test opened a foot window, Gio Test and a Terminal=true Touch Test created marker files, NoDisplay Hidden Test stayed hidden; reichdesk 0.28.12 |
| Desktop drag-to-folder | verified — dropping one or several icons on a directory moves the files, drops their grid entries and reloads; dropping on files still swaps |
| Icon properties | verified — per-icon card shows name/type/symlink target/location/size(+item count)/modified/permissions/owner; Close/Escape; rebuilt per open |
| Desktop range selection | verified — Shift+Down twice selected aaa–ccc, Shift+Up shrank the block to aaa–bbb; `rect_range()` is unit-tested; reichdesk 0.28.3 |
| XDG popup parent move | verified — GTK4 popover clamps at the right edge and follows the parent through an Alt+drag with the popover open; unconstrain box translated to toplevel space; reichdesk 0.28.4 |
| Always on Top | verified — two pcmanfm windows; the on-top window stayed above the focused window; toggling off let the focused window come forward; reichdesk 0.28.5 |
| Sticky windows | verified — sticky window stayed visible on Workspace 2 and in the taskbar; unstickying removed it from Workspace 2/taskbar and it returned on Workspace 1; reichdesk 0.28.14 |
| Taskbar on-top/sticky | verified — the taskbar menu shows Always on Top/Remove from Top and Always on Visible Workspace/Only on This Workspace with state-aware labels; on-top raises, sticky keeps the window/taskbar across workspaces; reichdesk 0.28.15 |
| Move to Workspace | verified — pcmanfm moved to Workspace 2 via the menu, switched with the panel, saw `* Workspace 2`, then moved back to Workspace 1; reichdesk 0.28.6 |
| Notification history | verified — bell count, persisted 50-entry history card, Clear, DND suppresses the card but records history, normal cards after DND off; reichdesk 0.28.13 |
| Window edge snapping | verified — Desktop snapped to Projects' right edge (x=600), workarea right (x=680), left (x=0) and bottom (y=400) via compositor IPC geometry; reichdesk 0.28.7 |
| Resize edge snapping | verified — IPC geometry: resize to workarea 1280x770, right edge to the foot window right (1090), bottom to its bottom (695); reichdesk 0.28.8 |
| Edge-drag resize | verified — plain left drag on the bottom-right edge gave 603x403, the left edge snapped to the foot window (x=190, w=413), the bottom edge gave h=573; reichdesk 0.28.9 |
| Terminal scroll/repaint | implemented — OpenCode scrolls the transcript with PageUp/PageDown, and the accessory bar sends those sequences; TUI raw backlog replay is skipped and a SIGWINCH toggle forces a clean repaint on attach; app 0.0.61 |
| In-app image viewer | verified — 🖼 opens a 3-column recursive gallery: all nested images under `~/Pictures/ReichArch` and `/tmp/opencode` (plus top-level `/data/local/reicharch` screenshots) sorted by capture mtime, with lazy per-item atomic cache fetch keyed by source path; a spinner shows during the first scan; tap opens a contain-fit pinch/pan viewer with horizontal swipe, ‹ › buttons and an n/total counter; app 0.0.110 |
| Desktop multi-select | verified — rubber band selects intersecting icons; group drag shifts the selection (collision with outsiders falls back to the dragged tile); right-click trashes N selected items; Select All/Arrange work |
| Desktop rename | verified — modal layer card, Enter applies, Escape cancels; empty/slash/hidden/existing names rejected with an inline error; directory watcher still reloads after external changes |
| Tray menus | verified — SNI dbusmenu rendered as layer cards (icons, toggles, separators, disabled rows, nested submenus); Event("clicked") delivered; items without a menu fall back to ContextMenu |
| Implicit pointer grab | verified — dragging a desktop icon across the terminal keeps motion/release on the desktop surface; fixes dropped drags. Layer unmap now clears keyboard focus and returns it to the previous window |
| Panel position | verified — `panel_position=top/bottom` sets the anchored edge, compositor workarea, desktop grid reserve and menu side; a live SIGHUP re-execs the panel and switches both ways without a session restart |
| Panel height | verified — panel 30↔38 px live via ui.conf/SIGHUP; compositor workarea follows on SIGUSR1; Settings spin 24–48 |
| Clock calendar | verified — clock is a flat button; click opens a layer card under it with Gtk.Calendar month/year navigation, today highlighted; hides on leave/before the session menu |
| XDG autostart | verified — a visible `~/.config/autostart` entry executed at session start and a `Hidden=true` entry was skipped; user entries override system ones by file name |
| Window menu | verified — right-click on an X11 titlebar shows Maximize/Restore, Always on Top/Remove from Top, Always on Visible Workspace/Only on This Workspace, Minimize, Move, Resize, Workspace 1..4 (current marked), Close; Move/Resize are sticky (follow without a button, click commits, Escape restores); Up/Down navigate with wrap, Enter/Space activate, Escape closes, first row selected on open; actions, outside/Escape dismissal and hover work; right/middle no longer drag. pcmanfm is forced to XWayland for server-side decor |
| Workarea clamp | verified — moves keep the titlebar inside the top/bottom panel workarea; resizes stop at the workarea edge |
| Taskbar window menu | verified — right-click task shows Activate/Maximize·Restore/Minimize/Close; minimize dims the task and restores from the taskbar; max/restore fills the workarea |
| Audio | working — PipeWire null sink `reich_sink` (Android owns the real ALSA PCM); `reich-audio` streams the monitor on :5902 and the app plays it via AudioTrack. Playback only: no mic capture, no desktop volume UI (Android media volume). |
| App desktop auto-start | verified — starting `DesktopActivity` brings up reich-comp + reich-display + panel + desktop; the native client retries while it starts |
| Chroot devpts repair | verified — 0.0.107: after a reboot the plain `/dev` bind left the chroot with no devpts in its namespace (`script: failed to create pseudo-terminal: No such device`; opening `/dev/ptmx` returned ENODEV). `session.sh` / `Chroot.mountSetup()` mount private devpts (`newinstance,ptmxmode=0666,mode=0620,gid=5`) at `$R/dev/pts` and a tmpfs (`mode=1777`) at `$R/dev/shm` only when those are plain directories under a non-shared mount. Verified in the chroot namespace: `script` and `pty.openpty()` as reich → `/dev/pts/N`, Android's `/dev/pts` mount and ptys unchanged |
| Session menu | verified — layer-shell card below the power button (Settings/Restart/Close), hides on leave/action; no parentless-popup crash |
| Panel position | verified — `panel_position=top/bottom` sets the anchored edge, compositor workarea, desktop grid reserve and menu side; a live SIGHUP re-execs the panel and switches both ways without a session restart |
| Panel height | verified — panel 30↔38 px live via ui.conf/SIGHUP; compositor workarea follows on SIGUSR1; Settings spin 24–48 |
| Clock calendar | verified — clock is a flat button; click opens a layer card under it with Gtk.Calendar month/year navigation, today highlighted; hides on leave/before the session menu |
| XDG autostart | verified — a visible `~/.config/autostart` entry executed at session start and a `Hidden=true` entry was skipped; user entries override system ones by file name |
| Window menu | verified — right-click on an X11 titlebar shows Maximize/Restore, Always on Top/Remove from Top, Always on Visible Workspace/Only on This Workspace, Minimize, Move, Resize, Workspace 1..4 (current marked), Close; Move/Resize are sticky (follow without a button, click commits, Escape restores); Up/Down navigate with wrap, Enter/Space activate, Escape closes, first row selected on open; actions, outside/Escape dismissal and hover work; right/middle no longer drag. pcmanfm is forced to XWayland for server-side decor |
| Workarea clamp | verified — moves keep the titlebar inside the top/bottom panel workarea; resizes stop at the workarea edge |
| Taskbar window menu | verified — right-click task shows Activate/Maximize·Restore/Minimize/Close; minimize dims the task and restores from the taskbar; max/restore fills the workarea |
| Audio | working — PipeWire null sink `reich_sink` (Android owns the real ALSA PCM); `reich-audio` streams the monitor on :5902 and the app plays it via AudioTrack. Playback only: no mic capture, no desktop volume UI (Android media volume). |
| App desktop auto-start | verified — starting `DesktopActivity` brings up reich-comp + reich-display + panel + desktop; the native client retries while it starts |
| Chroot devpts repair | verified — 0.0.107: after a reboot the plain `/dev` bind left the chroot with no devpts in its namespace (`script: failed to create pseudo-terminal: No such device`; opening `/dev/ptmx` returned ENODEV). `session.sh` / `Chroot.mountSetup()` mount private devpts (`newinstance,ptmxmode=0666,mode=0620,gid=5`) at `$R/dev/pts` and a tmpfs (`mode=1777`) at `$R/dev/shm` only when those are plain directories under a non-shared mount. Verified in the chroot namespace: `script` and `pty.openpty()` as reich → `/dev/pts/N`, Android's `/dev/pts` mount and ptys unchanged |
| xdg popups | verified — a GTK4 MenuButton/popover renders, selects and closes on Escape; outside clicks are grabbed (clicking the panel dismisses the popover without activating the panel control); pre-init unconstrain crash fixed; focus restored to the parent |
| Popup safety | parentless xdg popups (GTK layer-surface tooltips/popovers) are ignored with a log instead of crashing; layer-shell clients must not use GTK tooltips/popovers (they block GTK waiting for a configure) and use layer cards / no tooltips instead; `reichdesk/tests/layer_shell_test.py` guards `reich-shell`, `reich_tray`, `reich-desktop`, `reich-launch`, `reich-bg` and `reich-start` (reichdesk 0.32.7) |
| Layer-shell freeze recovery | verified — hovering panel/tray/desktop controls >1 s no longer blocks (`wchan do_sys_poll`); Start menu opens via real panel click, power layer card opens, Escape closes the card only, ✕ closes the menu, desktop right-click menu opens, and Terminal launches a new xdg window from the Start menu (app 0.0.104 / reichdesk 0.32.7) |
| GTK menu popup configure loop | verified — xdg popup commits only move the scene node; initial/map/parent-move/reposition schedule one constrain configure. WAYLAND_DEBUG: one `xdg_popup.configure` per popup (was thousands/sec); File → click desktop → File reopens visibly; File/Edit/View/Java/Gradle/Help all open, close and reopen repeatedly (app 0.0.105 / reichdesk 0.32.8) |
| Initial maximize at map | fixed — xdg `requested.maximized`/`requested.fullscreen` pending before map are applied in `xdg_view_map()` so clients calling `gtk_window_maximize()` before present open maximized and their CSD maximize/restore button stays in sync; `view_decor()` removes xdg/x11 decoration pointer aliasing (app 0.0.106 / reichdesk 0.32.9) |
| Lifecycle regressions | fixed — unmap-before-destroy view removed on destroy (registered flag); xdg toplevel listeners removed on toplevel destroy (no wlroots assertion) |
| Desktop limits | `screencap` is broken on this ROM (missing libjpeg-alpha); no native Android surface yet |
| pacman colors / ILoveCandy | verified — `pacman-conf` reports both; search/info colored on a TTY |
| `reich upgrade` | verified — snapshot → `pacman -Syu` → branding → service restart |
| First-boot provisioning | implemented; run on this device; wired into Bootstrap for fresh installs |
| Fresh-install opencode provisioning | not tested on a blank device |
| Release build | verified (apksigner verify=0) |
| In-rootfs workspace migration | verified 2026-12-14 — 8 project trees byte-identical (sha256), 20 chats listed for `/home/reich/projects` and exportable, git commit/push from inside the chroot works. Host trees removed after verification; `host-projects` is a symlink |

## Incidents

- 2026-12-20: after a phone reboot every Shell/Code tab died immediately with
  `script: failed to create pseudo-terminal: No such device` (and the UI
  restarted it in a loop). 0.0.93 had replaced the old devpts setup with a
  plain `mount -o bind /dev "$R/dev"` and assumed `/dev/pts` and `/dev/shm`
  came with it; a plain bind carries only the `/dev` tmpfs, not its submounts.
  Before the reboot the pre-0.0.93 devpts mount was still in the chroot's
  mount namespace, which hid the bug. Repaired live in the chroot namespace by
  mounting a private `devpts -o newinstance,ptmxmode=0666,mode=0620,gid=5` at
  `$R/dev/pts` and a tmpfs at `$R/dev/shm` (parent `/dev` bind is a slave
  `master:2`, so nothing propagated; Android's `/dev/pts` mount and ptys were
  verified unchanged). 0.0.107 adds the same guarded mounts to `session.sh`
  and `Chroot.mountSetup()`.
- 2026-12-15: the first Kali/NetHunter removal broke terminals. Before deleting
  `/data/local/nhsystem` (13.6 GB) the data ReichArch still needs was copied
  into the rootfs (`/root/.ssh`, `/root/.config/gh`, shell history,
  `~/git/runelite-automation` 226 MB, RuneLite settings), then **every child
  mount was unmounted** (sdcard/system/proc/sys/dev*) and the tree was deleted
  with plain `rm -rf`. Free space went 3.9 GB → 18 GB, but ~3 minutes later
  Termux, NetHunter's terminal and both ReichArch tabs failed with
  `java.lang.RuntimeException: Cannot open /dev/ptmx`; `forkpty` threw inside
  `TerminalSession`, which the UI reported as an "illegal" error. Cause: the
  rootfs's `/dev` and `/dev/pts` mounts were `shared:2`/`shared:3` peers of
  Android's own mounts, so unmounting them propagated and removed Android's
  `/dev/pts`. `mount --make-private` is denied (`EPERM`) on those mounts, and
  mounting a fresh devpts on the shared bind also propagates, so the mounts
  must simply never be unmounted or over-mounted. The rootfs was reinstalled
  (~1.3 GB) to restore PTYs; 0.0.92 removes the app's own `unmountScript()`
  cleanup (it unmounted `/dev`, `/dev/pts`, `/dev/shm`, `/proc`, `/sys` on
  Stop — the same failure waiting to happen) and makes the session bootstrap
  mount-once-only. The sparse 5.1 GB GOG `.rar` in the old root was an all-zero,
  incomplete download (8.5 MB on disk) and was discarded. The app's opencode
  provisioning no longer probes the Kali binary.
- 2026-12-14: migrated all projects (476 MB) and the full opencode history
  (20 chats) into the rootfs (`~/projects`, `~/.local/share/opencode`). Verified
  byte-for-byte with sha256 manifests and by exporting the migrated sessions;
  only then removed the host trees with `rm -rf --one-file-system`. The host
  `/data` path is a symlink into `/proc/1/root`, so `git`/Python `getcwd()`
  fails there when run from the Kali host; run git inside the chroot. The old
  `host-projects` bind is gone.
- 2026-12-13: deleting `rootfs-old` with `rm -rf` followed the
  `home/reich/host-projects` bind mount and removed the Kali-side projects
  (`mobilefps-*`, `copper-atlas`, `runelite-mobile`). ReichArch and
  runelite-mobile were restored from GitHub; the others had no remote. Rule
  added to `AGENTS.md` (never `rm -rf` across mounts; unmount children or use
  `--one-file-system`). See `LEDGER.md`.

## Known issues / cautions

- **Wayland CSD / decoration**: xdg-decoration is active server-side (foot
  uses the themed cairo titlebar, verified 0.32.2). Clients that ignore
  xdg-decoration or use CSD-only surfaces still draw their own headerbar.
- **Compositor cursor**: rendered by reich-comp as the topmost scene node
  (0.32.2), verified in bridge frames. Client cursor surfaces rendered via
  wlr_scene_surface; cursor animations (multi-frame xcursors) use frame 0.
- **Three-finger gesture**: the page handler is verified, but some Android ROMs
  reserve a three-finger swipe for screenshots; if the system takes it, the
  key bar toggle will not fire.
- **Pointer capture** is best-effort: Android may refuse synthetic mouse
  events; the physical mouse hover grants it. The M/KB/✕ overlay is hidden
  by default and appears at the bottom-right corner when the pointer reaches
  the 48 dp corner hot zone; showing it releases capture so the mouse can
  click the buttons, and capture re-arms after the overlay hides. Touch
  corner taps also open it (3 s auto-hide).
- **Output size** defaults to 1534x720; runtime `output W H` / `REICHDESK_OUTPUT`
  now covers other surfaces and the portable Arch build. The 70 px right strip
  in screenshots is the device cutout area outside the app window.
- **Low-memory survival (0.0.109)**: the Android low-memory killer was
  killing `com.reicharch` as `LOW_MEMORY` whenever concurrent chroot builds
  (e.g. multiple `cc1plus` jobs, load ~28, MemAvailable <100 MB) pushed the
  3.6 GB device into swap thrash. `ReichService.protectProcess()` runs a tiny
  root watchdog (`su -c 'while kill -0 PID; do echo -900 >
  /proc/PID/oom_score_adj; sleep 1; done'`) while the process lives, restoring
  the negative score that OomAdjuster otherwise rewrites. Keep concurrent
  heavy builds reasonable, but a foreground ReichArch now survives them.
  **Never stop lmkd** — a 2026-12-21 attempt (`reich_no_lmk_kill` KernelSU
  module + service.d/post-fs-data.d scripts calling `ctl.stop lmkd`) caused
  bootloops ("Starting Android" stuck; ActivityManager spams failed lmkd
  connections at 12 s post-boot and boot animation never finishes) and severe
  swap-thrash lag while running (no reclaim under heavy chroot clang builds).
  Those scripts/module/overrides were removed and lmkd restored. A later
  2026-12-23 recurrence showed the `persist.lmk.*_min_adj=1000` + disabled
  Moto/minfree/heaviest overrides themselves caused lmkd to kill foreground
  apps, launcher and IME in a chain under pressure; all persist overrides were
  deleted live and `scripts/lmk-tune.sh` now only clears them and triggers
  `lmkd.reinit` without stopping lmkd. Stock lmkd may kill the isolated WebView
  renderer (oom adj 201) under severe external build pressure; the app now
  recovers the WebView instead of dying. The underlying memory hogs were other
  OpenCode sessions running Gradle/clang builds.
- **IME/text-input**: text-input-v3 + input-method-v2 are implemented (0.32.1)
  and verified for commits and deletes (incl. non-ASCII) with a GTK4 entry.
  Preedit strings and IME popup surfaces are forwarded/accepted but not yet
  rendered or positioned by reich-comp; typing without a text-input-v3 field
  still uses hardware keycodes or the US-layout character path.
- Terminal input (0.0.57, hardened 0.0.108): the APK asset disables IME
  autocorrect/spellcheck/autocomplete composition, sends one PTY resize per
  grid change, debounces keyboard resize, and has an explicit **↵** key.
  Since 0.0.108 Android WebView IME input is owned by capture-phase listeners
  on the terminal wrapper: composition is buffered and committed once on
  `compositionend`, soft-keyboard delete/newline `inputType`s are mapped, and
  xterm's keyCode-229 textarea-diff fallback is disabled. This prevents
  WebView/Gboard from sending both the fallback diff and composition/input for
  one keystroke (duplicated/shuffled characters). Hardware keydown shortcuts
  still go through xterm.js.
- OpenCode chat scrolling (0.0.101): opencode enables mouse reporting and the
  alternate screen; swiping over a mouse-aware TUI now emits xterm SGR wheel
  events per vertical finger drag. Shells keep native scrollback touch scroll.
  The accessory bar PgUp/PgDn keys also remain OpenCode's documented scroll
  bindings. After an Activity/WebView recreation with the PTY still alive,
  code terminals re-assert the opencode TUI modes (alt screen, mouse/SGR,
  bracketed paste) before redraw so swiping still works (0.0.102).
- Inactive Code tabs keep their OpenCode TUI and agent alive. If the app
  reopens on an old tab, that agent can start a long build in the background
  (this filled RAM and made the WebView reload/garbled input on 2026-12-14).
  Close unused tabs with ×. Stop a runaway turn with
  `opencode api POST /api/session/<id>/interrupt` (Basic auth from
  `~/.local/state/opencode/service.json`).
- Replacing `opencode.db` while `opencode serve --service` is running leaves
  the service on the old file handle (`session export` returns 404). Kill the
  chroot service after a DB swap, or use `opencode --standalone`.
- `opencode session list` can return `[]` while `session_v2` in
  `~/.local/share/opencode/opencode.db` still holds sessions; the app lists the
  DB directly with the rootfs `sqlite3` and falls back to the CLI.
- Do not touch global `/dev`, `/dev/pts`, or `/dev/binderfs` mounts; see
  `AGENTS.md`. Binder loss requires a reboot.
- `/sdcard` can show "Transport endpoint is not connected" in the Android
  host view after mount churn; verify from the app/chroot.
- The rootfs is rolling-release Arch; always use `reich upgrade`
  (`pacman -Syu`), never partial installs of libc-linked packages.
- `reich restore` overwrites `/etc`; it is a manual rollback tool, not a
  full-system image restore.
- AUR builds run unprivileged via fakeroot-tcp; if that build ever fails, the
  helper falls back to a patched makepkg running as root. Many x86_64-only
  PKGBUILDs will not build on aarch64.

## Next steps (planned)

1. Desktop: **native transport, text-input/IME and the compositor-rendered
   cursor are done** (0.32.1/0.32.2), xdg-decoration verified server-side.
   Next: preedit/popup surface rendering, audio/volume, lock screen,
   multi-output.
2. Native surface (long term): Android Surface/EGL only if a bionic wlroots
   port becomes practical; never touch DRM master/SurfaceFlinger.
3. Sync the modular `rsh` and `reich-aur` packages into ReichArch (install
   `lib/<pkg>` + launcher) instead of the vendored single files.
4. rsh v1: own parser/executor (drop the bash delegation), job control, ble.sh
   parity (region ops, menus).
5. Fresh-device end-to-end test of Bootstrap (tarball → firstboot → opencode).
3. GUI (Xvfb/VNC/X11) — explicitly deferred until the CLI OS is stable.
4. Package selection: decide the curated default set for releases.
5. AUR: an ARM-compatibility index (which PKGBUILDs build on aarch64) and
   dependency/version edge cases for split packages.
6. Rebuild with `scripts/build-rootfs.sh --full --name rootfs-new` and swap
   when a from-scratch image is wanted.
7. Logging: syslog-ng was evaluated and rejected (it needs `/dev/log` in
   Android's global `/dev`); file-based logs + rotation remain the design.

## Build & dev commands

Run these **inside the chroot** as user `reich` (the host no longer has a
working JDK launcher after the toolchain move):

```sh
./scripts/build.sh            # native lib + debug APK
./scripts/release.sh          # signed release APK
./scripts/dev.sh              # push UI + session.sh, restart app (no rebuild)
./scripts/build-rootfs.sh --full --name rootfs-new   # reproducible OS build
./scripts/provision-opencode.sh [binary]
./scripts/note.sh "..."       # append to LEDGER.md
```

## AI workflow

Read `AGENTS.md`. Append to `LEDGER.md` after every change; update this file
when behaviour/paths change; add ADRs to `docs/DECISIONS.md`.
