# DECISIONS — architecture decision records

Short ADRs. Add a new one for any architectural choice; do not rewrite old ones.

## ADR-001 — Real chroot, not proot
Device is rooted (KernelSU). A real chroot gives native speed, working
`/proc`-dependent tools and real device nodes. proot remains a possible fallback
for unrooted devices.

## ADR-002 — Rootfs in `/data/local/reicharch`
Persistent, root-owned, exec-allowed. `/sdcard` is noexec. The rootfs is outside
app data so reinstalling the APK does not destroy the OS.

## ADR-003 — Unprivileged `reich` + `doas` on tmpfs
`/data` is mounted `nosuid`, so setuid binaries in the rootfs cannot elevate.
A tiny suid tmpfs at `/run/reich` with a `doas` copy provides working
escalation; a `sudo` shim forwards to `doas`.

## ADR-004 — Nested PTY (`script`) for the login shell
The app's PTY lives in a different devpts instance than the chroot's `/dev/pts`,
so `ttyname()` failed. Running bash/opencode under `script` inside the chroot
allocates a PTY from the chroot's devpts and fixes `tty`/`tmux` — when the mount
namespace is clean. Direct exec is the fallback if the namespace is polluted.

## ADR-005 — Foreground service + process-owned sessions
Sessions must survive Home/browser (opencode login). A `specialUse` foreground
service keeps the process alive; sessions live in static maps, not the Activity;
recent output is replayed on reattach and the terminals auto-repaint.

## ADR-006 — WebView + xterm.js, JNI `forkpty`
Avoids a huge native terminal emulator; gives ANSI/256-colour/Unicode and touch
UI quickly. Real PTY semantics come from `forkpty`, not a pipe.

## ADR-007 — Dynamic tabs instead of fixed Shell/Code
Each Code tab is a PTY with its own directory and optional opencode session;
tabs are persisted in `localStorage` and can be renamed/closed.

## ADR-008 — opencode provisioning
Ship no 266 MB binary in the APK. Prefer a local aarch64 binary; otherwise
download the npm `@opencode/cli-linux-arm64` tarball and install
`package/bin/opencode`.

## ADR-009 — Build the app from Kali, not inside ReichArch
The Android SDK/JDK/Gradle and the source currently live in Kali. Self-hosting
the build inside Arch needs ~2–3 GB and would be circular. Revisit later as an
explicit milestone.

**Superseded 2026-12-14/15** — the SDK/JDK/Gradle moved into the rootfs and the
build runs inside the chroot. Kali/NetHunter was removed; see ADR-043.

## ADR-010 — Memory system
`AGENTS.md` (contract, auto-loaded) + `STATE.md` (current truth) + append-only
`LEDGER.md` + ADRs + git history. Any change must append a ledger entry and
update state when behaviour changes.


## ADR-011 — DB-backed session resume
`opencode session list` filters by project id and returned `[]` despite sessions
in `session_v2`. The app queries the SQLite DB directly inside the chroot and
falls back to the CLI (PTY) only if that fails. No extra dependency: Arch's
`sqlite3` is already in the rootfs.


## ADR-012 — First-boot OS provisioning
`/usr/local/bin/reich-firstboot` brands the OS (`/etc/os-release`, motd, issue),
runs a full `pacman -Syu` (avoids partial-upgrade conflicts), installs a curated
package set, cleans the cache, and is idempotent via `/var/lib/*.done` markers.
It runs from `Bootstrap` after a fresh install and can be re-run with
`reich setup`.


## ADR-013 — Clean rootfs from packages
Instead of shipping the ALARM tarball, the OS is built with `pacman -r <newroot>`
into `/data/local/reicharch/rootfs-new`, then branded and provisioned. The old
rootfs is renamed to `rootfs-old` for rollback. opencode and the user's config/DB
are copied over; the new opencode service uses port **49376** to avoid the old
service. `/dev` is a tmpfs during provisioning because `/data` is `nodev`.


## ADR-014 — Service layer without systemd
A chroot has no PID 1, so `reich-services` supervises daemons: it starts sshd
on **127.0.0.1:2222** (phone-local; no remote exposure by default), generates
host/user keys on demand, and is invoked at each session start. Liveness is
checked via `/proc/<pid>` so unprivileged `reich` can query status. New services
should follow the same pattern (idempotent start, pidfile, log under /var/log).

## ADR-015 — Upgrade safety: branding re-apply + /etc snapshots
A rolling Arch rootfs is upgraded in place, so `pacman -Syu` can overwrite
ReichArch-owned files (`/etc/os-release`, `issue`, `motd`) and pacman quirks
(`DownloadUser`, `CheckSpace`). `reich upgrade` therefore always re-runs
`reich-firstboot --branding` afterwards and restarts services. Because there is
no init/systemd to provide atomic updates and full rootfs images are too large
for `/data`, the rollback unit is `/etc` + package lists: `reich snapshot`
writes `etc.tar.gz` and `pacman -Qqe` to `/var/backups/reich` (kept: 5).
`reich restore` is deliberately manual and confirmation-gated.

## ADR-016 — Inherit Android environment at session start
Android owns DNS and the timezone, and a chroot does not see either by default.
`session.sh` therefore writes `/etc/resolv.conf` (1.1.1.1/8.8.8.8) and links
`/etc/localtime` to `/usr/share/zoneinfo/<getprop persist.sys.timezone>` on every
session start (falling back to UTC if the property or zone is missing). This
keeps timestamps and TLS/DNS behaviour consistent with the phone without
requiring systemd-timesyncd or a DHCP client in the chroot.

## ADR-017 — Scheduling: cronie plus anacron-style catch-up
Cron only ticks while the app process (and therefore the chroot) is alive, so a
pure cron daemon would silently miss days. Arch's `cronie` is installed and
supervised by `reich-services` for intra-day jobs, and `session.sh` additionally
runs `reich-snapshot auto` on every session start; that command is a no-op when
an automatic snapshot is younger than 20 hours. Automatic snapshots are kept
separately (newest 7) from manual/pre-upgrade snapshots (newest 5) so daily
churn cannot evict meaningful rollback points.

## ADR-018 — Watchdog instead of init
With no PID 1 there is nothing to restart a crashed daemon. `reich-services`
starts a detached `watch-loop` (setsid, pidfile `/run/reich-watch.pid`) that
checks sshd and crond every 30 seconds and re-runs the idempotent starters. It
stops with the app process, so it is a per-session watchdog, not a real init.
This keeps the "no systemd" rule without pretending to be one; a future init
would replace it wholesale.

## ADR-019 — Rootfs builds reuse the live pacman
`scripts/build-rootfs.sh` does not need a host pacman or a second toolchain: it
runs on the device as root, bind-mounts `/data/local/reicharch` into the live
rootfs at `/mnt/host`, and runs the live `pacman -r` into the new directory.
Because a chroot outside an app session has no `/dev`, the script either reuses
an existing session's `/dev` or mounts a private tmpfs `/dev` + `proc`/`sys`
inside the live root, unmounting them on exit (the reason gnupg first failed
with "Invalid crypto engine"). Base, full (branding/user/packages) and
`--opencode` builds are verified; the target can be resumed after a failure.

## ADR-020 — AUR helper with a local database, root builds
`reich-aur` indexes the AUR bulk metadata dump (`packages-meta-ext-v1.json.gz`,
~130k packages) into SQLite with a streaming parser (`python-ijson`), so search
and info work offline and installs can resolve dependencies without hammering
the RPC. PKGBUILDs are fetched as snapshot tarballs and parsed from `.SRCINFO`.
Android kernels lack SysV IPC, so `fakeroot` cannot start at all; makepkg also
refuses to run as root. Instead, the helper generates a private patched
`makepkg` (allows root, skips the fakeroot re-exec) and runs the build as root:
package files end up correctly root-owned, and no fakeroot is involved. This is
a deliberate trade-off (PKGBUILDs execute as root) documented for users; ARM
compatibility remains the main practical limit.

## ADR-021 — fakeroot-tcp instead of root builds
ADR-020 chose root builds because stock fakeroot needs SYSV IPC, which this
kernel lacks (`CONFIG_SYSVIPC is not set`; `msgget` returns ENOSYS even for
root). Upstream fakeroot supports a TCP IPC build (`--with-ipc=tcp`), the same
workaround used on WSL. `reich-aur` now builds that variant on first use into
`/usr/local` (prefix=/usr/local, libdir=/usr/local/lib/fakeroot), verifies
`fakeroot /bin/true`, and runs makepkg as the normal user. The patched-makepkg
root path is kept only as a fallback if the TCP build fails. This removes the
"PKGBUILDs run as root" caveat from normal use.

## ADR-022 — File-based logs, no syslog daemon
syslog-ng/rsyslog need a `/dev/log` socket. In this chroot `/dev` is a bind of
Android's global `/dev`, so creating that socket would write into the phone's
device tree, which the safety rules forbid. The OS therefore keeps per-service
log files (`reich-services.log`, `reich-firstboot.log`, `reich-aur.log`) with
size-based rotation and `reich logs`; sshd writes its own log via `-E`. This is
honest "partial" logging rather than risky mount surgery.

## ADR-023 — reichsh and the rsh language
The long-term goal is our own shell, but a shell language is a large, separate
project. Stage 1 therefore ships **rsh**: a structured shell language with
real values (`let`, `fn`, `if`/`for`/`while`, lists/maps, closures, `{expr}`
interpolation) and pipelines over values (`ls("/etc") | where { |f| ... } |
each { |f| print(f) }`), while external commands are executed through bash so
the full Unix toolbox still works. The interactive front-end (`reichsh`) is
built on prompt_toolkit for ble.sh-class editing: syntax highlighting,
history autosuggestions, a completion menu, a status toolbar, and a prompt
engine with status/user/path/git/duration and a right prompt (clock, battery).
Stage 2 replaces the bash backend with an own parser/executor and job control,
at which point reichsh can become the default Shell tab.

## ADR-024 — Terminal theming: presets + base16 + editor
The terminal UI keeps a single theme object per theme: an `ui` map for app
chrome (CSS variables) and a `term` map for xterm's 16 ANSI colours, cursor and
selection. Nine curated themes ship in `index.html`; 251 base16 schemes are
generated into `themes-base16.js` from a pinned checkout of
`tinted-theming/base16-schemes` (`scripts/gen-base16.py`). The picker is
searchable, the editor exposes every colour with live preview, custom themes
are stored in `localStorage`, and JSON import/export allows sharing. Persisting
only a theme id/object keeps the WebView stateless across app restarts.
Prompt styles use ANSI palette indexes (not fixed hex), so selecting a theme
recolours the shell prompt too.

## ADR-025 — rsh rc files, not bashrc
rsh cannot execute bashrc (different language), so it has its own bash-like
startup chain: `/etc/rsh/rshrc`, `~/.rshrc`, then
`~/.config/rsh/rc.d/*.rsh`, loaded only for interactive shells. rc files are
rsh scripts. `alias`/`unalias`, `export`/`unset`, `source` and `prompt` are
builtins; aliases expand before command dispatch. `prompt` updates a runtime
map read on every prompt, so changes are live. Firstboot seeds the system file
with `ll`/`la`/`lt` and creates a commented user rc without overwriting it.

## ADR-026 — Desktop: headless sway + wayvnc + a Java native viewer
Android's SurfaceFlinger holds DRM master, so the chroot does not take the
phone display. The desktop is headless: sway (wlroots, pixman) at 1280x800 with
foot, and wayvnc on 127.0.0.1:5900 with security type **None** and **Raw**
encoding (localhost only). Weston's VNC backend was rejected because it only
offers NeatVNC auth (RA2/Apple), which would force a DES auth stack in the
client. noVNC-in-WebView was rejected as four layers of indirection. The app
therefore has a native **Java** viewer (`DesktopActivity` + `SurfaceView` +
minimal RFB client), launched from the 🖥 button; this is the first piece of
"our own app". A stdlib websocket proxy + noVNC remains as a browser fallback.
Next: `reich-shell` on wlr-layer-shell, then `reich-comp` to replace sway, then
an optional Android-surface backend.

## ADR-027 — Desktop input: native viewer owns touch, mouse, keys
The viewer is intentionally input-agnostic at the RFB layer: touch maps to a
left-button pointer, hardware mice send hover motion, button state (left,
middle, right) and wheel buttons 4/5, and hardware keys map to X11 keysyms.
wayvnc is started with `--render-cursor` so the remote cursor is part of the
framebuffer (the compositor draws it). A soft-keyboard bar (Esc, Tab, sticky
Ctrl/Alt, Backspace, Enter, Send) types Unicode keysyms over RFB. Pointer
capture/relative mouse and a custom on-screen cursor are future work, as is
replacing RFB with our compositor's native damage stream.

## ADR-028 — Our own shell/background, and the direct-scanout trap
The panel is `reich-shell`: a GTK4 client using `gtk4-layer-shell` (Layer.TOP,
top/left/right anchors, exclusive zone 30). Because Python's GTK is linked
after libwayland, layer-shell requires `LD_PRELOAD=/usr/lib/libgtk4-layer-shell.so`
or `is_supported()` is false. `reich-bg` is the same pattern at
Layer.BACKGROUND with a CSS gradient, replacing swaybg. wlroots' direct
scan-out of a full-screen background surface made wayvnc's screencopy return a
uniform grey frame (grim was correct), so `reichdesk` now sets
`WLR_SCENE_DISABLE_DIRECT_SCANOUT=1` and `WLR_NO_HARDWARE_CURSORS=1`.
Releasing is paused per user policy; only debug APKs are built.

## ADR-029 — Our launcher, and plain-View rendering
`reich-launch` is a GTK4 layer-shell overlay at Layer.OVERLAY with keyboard
mode EXCLUSIVE: it scans `/usr/share/applications` and the user directory,
filters on the search entry, launches on Enter (terminal apps wrapped in foot)
and closes on Esc. It replaces fuzzel. The desktop viewer now draws into a plain
hardware-accelerated `View`; SurfaceView (separate surface) and TextureView
(final onDraw) both produced a blank screen despite correct RFB pixels, while
the same content rendered into a bitmap snapshot correctly. A normal View is the
reliable path until we replace RFB with our own frame protocol.

## ADR-030 — Our compositor: reich-comp, scene graph + wayvnc virtual input
Sway was the bootstrap compositor; `reich-comp` is the replacement. It is a
wlroots 0.20 scene-graph compositor written from scratch (tinywl 0.20 cannot
build because `wlr_matrix.h` was removed, so its output code is not reused).
Milestone 1 covers xdg-shell toplevels, wlr-layer-shell, screencopy (wayvnc)
and xdg-output on one fixed 1280x800 headless output. Rendering is
damage-driven: the scene commits from the output frame handler, and the first
frame is scheduled explicitly; there is no 60 Hz timer.

Input arrives through `wlr_virtual_keyboard_v1`/`wlr_virtual_pointer_v1` from
wayvnc: absolute pointer coordinates are warped through `wlr_cursor`, focus is
hit-tested with `wlr_scene_node_at`, and key/modifier events are forwarded to
the focused surface. Keyboard listeners are removed on the device destroy
signal; removing them later trips `wlr_keyboard_finish`'s assertion when a
viewer disconnects. The compositor does not spawn clients: the session script
owns the panel, background and terminal (one process per concern).

It is opt-in (`REICHDESK_COMPOSITOR=reich-comp`) until window management
(raise/focus stacking, move, close), xdg-popups, server-side decorations and
text-input/IME exist; sway remains the default so the shipped desktop does not
regress. `comp-harness.sh` runs it on port 5901 with `input-test` to verify
input without touching the live session.

## ADR-031 — Replace wayvnc/RFB with an in-chroot bridge and shared memory
VNC was the fastest way to prove the desktop, but it is not the product: RFB
adds a handshake, per-rect encoding and a ~30 fps cap, and the Java client only
decodes Raw. The replacement keeps the same headless compositor but changes
the transport: `reich-bridge` (inside the chroot) captures on damage with
wlr-screencopy, writes the pixels into a shared-memory buffer, and sends small
damage/input messages over a Unix socket. The app creates the shared buffer
(Android `MemoryFile`) and passes its fd once; frames cost no socket traffic,
and input events go back over the same channel using wlr virtual pointer and
keyboard (the path already verified with wayvnc).

This avoids SurfaceFlinger/DRM entirely, needs no bionic wlroots port, and
keeps the compositor in its own process. VNC stays available for development
and for clients on other devices, but `DesktopActivity` will talk to the
bridge. A native Android Surface/EGL path is deferred until a compositor can
run in-process; it is not required for a responsive desktop.

## ADR-032 — XWayland for pcmanfm, and click-to-focus as the first WM action
The approved file manager, pcmanfm, is GTK/X11-only, so `reich-comp` now
creates an XWayland server (eager, because lazy startup would deadlock the
DISPLAY handshake) and manages X11 surfaces: associate/dissociate wlr_surface
for the scene node, centre managed windows, honour override-redirect geometry,
activate X surfaces on keyboard focus, and destroy the scene tree with the
window. The compositor publishes `$XDG_RUNTIME_DIR/reich-comp.display` and the
session exports DISPLAY before launching the panel and launcher, so X11 apps
started from Apps work.

Clicking a window now raises its toplevel tree and focuses it, for both
Wayland and X11 windows. This is the first window-management behaviour and is
required to use pcmanfm with a terminal open. A full XFCE-like WM (interactive
move/resize, maximize/minimize, alt-tab, workspaces, taskbar) is a separate
milestone and needs explicit approval before implementation.

## ADR-033 — Window management belongs in reich-comp; the panel talks over IPC
The window manager is the compositor: focus, stacking, workspaces, geometry and
grabs are state of the same wlroots scene, so splitting them into a separate
process would duplicate ownership and add a protocol between two things that
must stay in lockstep. `reich-comp` therefore implements the xfwm4 role:
unified Wayland/X11 view model, MRU focus stack, four workspaces, maximize,
directional snap, minimize/close, Alt+Tab, Alt+drag move and Alt+right-drag
resize, and fixed Super shortcuts. Click hit-testing walks a scene node to the
toplevel tree so CSD shadows and subsurfaces resolve to the window.

The panel is a separate process (one concern per process) and receives state
over a line-based Unix socket instead of a Wayland protocol. On every change
the compositor pushes a complete snapshot (`state`, `window`, `end`) and the
panel sends `activate`, `close` or `workspace` commands. Snapshots are small
(few windows), eliminate incremental-state bugs, and let the panel be written
in GTK/Python without a Wayland client library. The listener is nonblocking:
accepting in a loop on a blocking socket froze the compositor's event loop.
`reich-shell` keeps a swaymsg fallback so the same binary works under both
compositors, and retries the socket after a compositor restart.

## ADR-034 — Server-side X11 titlebars in a decor module; JetBrains Mono policy
X11 clients expect the window manager to draw decorations; without them the
desktop cannot offer close/minimize/maximize buttons or a draggable titlebar,
which breaks the XFCE-like workflow (Wayland toolkits bring their own CSD).
`compositor/decor.c` renders a 26 px titlebar into a CPU `wlr_buffer` with
cairo (title text plus minimize/maximize/close glyphs), displayed as a scene
buffer. The X11 view becomes a frame tree with a content subtree offset below
the titlebar; geometry, maximize/snap and configure calls operate on the frame
while the client sees only the content size. Titlebar presses are consumed by
the compositor (button actions, drag, double-click maximize); drags clamp so at
least 120 px of the frame and the titlebar stay on-screen. The decor tree is
owned per view and destroyed before the frame; Wayland windows keep CSD.

The desktop font is fixed to **JetBrains Mono Nerd Font** (same as the
terminal) across titlebars, panel, launcher and swaybar. It is installed in the
rootfs fontconfig tree and provisioned by Bootstrap. The settings app will
introduce per-user font customization later; components must not invent their
own families.

## ADR-035 — A shared appearance file, a settings app, and a private session bus
Appearance is one small key=value file (`~/.config/reichdesk/ui.conf`) instead
of per-component configuration: the C compositor reads it for titlebar font,
the Python panel/background/launcher read it through `lib/reich_ui.py`, and
`reich-settings` writes it atomically. Panel and background reload on SIGHUP;
the compositor reloads its decoration font on SIGUSR1; the launcher reads the
file per launch. This keeps font/color/wallpaper customization in one place
without JSON or a D-Bus settings daemon, and the file is trivially inspectable.

XFCE-like services need a session bus. `reichdesk` reuses an inherited
`DBUS_SESSION_BUS_ADDRESS` or starts a private `dbus-daemon --session` and
exports it to the compositor and session clients. `reich-shell` owns
`org.freedesktop.Notifications` and renders notification cards in a
layer-shell overlay (body/markup; CloseNotification/GetCapabilities). The bus
is stopped last so clients shut down cleanly. System tray (StatusNotifier),
lock screen, IME composition and audio remain explicit future work rather than
half-implemented services.

## ADR-036 — StatusNotifier tray as a separate module
The tray is a separate `lib/reich_tray.py` module: the panel only provides a
Gtk.Box, while the module owns `org.kde.StatusNotifierWatcher`, proxies items,
converts SNI IconPixmap (ARGB32 network order) to GdkPixbuf, and forwards
Activate/ContextMenu. Registration is deferred to an idle callback: building
the item proxy synchronously inside the Register method deadlocks clients that
are still blocked in their Register call and cannot answer property reads.
Items are watched by bus name and removed when they vanish. A full dbusmenu
popup renderer is deliberately future work; right click still asks the item to
show its own menu via ContextMenu.

## ADR-037 — Desktop icons as a transparent bottom layer, not pcmanfm --desktop
PCManFM's desktop mode paints its own opaque wallpaper, which would cover the
configured gradient and duplicate reich-bg. Instead `reich-desktop` is a
transparent GTK4 layer-shell surface on Layer.BOTTOM: above reich-bg, below
normal windows and the panel. It lists ~/Desktop with themed icons, supports
single-click selection and double-click launch (directories via pcmanfm, files
via the default handler), watches the directory, and reloads on SIGHUP with the
shared font/color config. Desktop right-click menus, drag/rename and grid
persistence are explicit future work.

## ADR-038 — Tray menus are layer cards, rebuilt per open
StatusNotifier items that expose `com.canonical.dbusmenu` are rendered by
`lib/reich_tray.py` as OVERLAY layer cards; Gtk.Popover is unusable on a layer
surface (parentless xdg popup). Each open calls AboutToShow then GetLayout and
rebuilds the card rows; nested submenus are separate cards positioned from the
parent row, and Event("clicked") is sent asynchronously before closing. Items
without a menu fall back to the SNI ContextMenu request. LayoutUpdated,
keyboard navigation and an outside-click grab remain future work (ADR-036 is
extended, not replaced).

## ADR-039 — Desktop icon grid is a pure model plus layer UI
Icon positions live in `lib/reich_desktop_model.py` (stdlib only) and persist in
`~/.config/reichdesk/desktop-icons.json`; the GTK layer only renders cells.
Dropping on an occupied cell swaps icons, matching xfdesktop's mental model.
Tiles are plain Gtk.Box widgets with explicit click/drag/right-click
controllers because a Gtk.Button claims the press and swallows the drag. Menus
and the rename box are layer cards; the rename card is constructed per use
because GTK does not reliably re-establish the entry focus chain on a
remapped layer window. Keys typed before that card is focused are ignored
rather than buffered, to avoid corrupted names. One placement map is used for
all outputs; multi-select, rubber-band and properties are future work.

## ADR-040 — Compositor implements implicit pointer grab and layer unmap focus
Wayland requires pointer motion/release to stay on the surface that received a
button press until release. `reich-comp` now tracks client-visible button state
and keeps delivering motion to the pressed surface (surface-local coordinates)
even when the cursor crosses a window; otherwise desktop icon drags were
cancelled by the terminal. After the final release it refreshes hover. Layer
surfaces also clear keyboard/pointer focus on unmap and return keyboard focus to
the top window: hiding a re-shown EXCLUSIVE card (launcher, rename) previously
left clients without a fresh wl_keyboard enter. Pointer grabs are only for
client-visible presses; compositor moves/resizes still use the separate grab.

## ADR-041 — Desktop auto-start from the app, with devpts repair
DesktopActivity probes 127.0.0.1:5900 and, when down, runs the session mounts,
then `reichdesk start` detached as user `reich` through `su`; the RFB view
retries instead of failing fast. A host tmpfs on /dev/pts (or Android's
ptmxmode=000 devpts) made foot fail with "failed to open PTY"; `session.sh`
mounts a private devpts on the rootfs path only (never the global /dev/pts)
when the ptmx node is missing. Bootstrap now installs `reich-comp` and the
desktop model module so app upgrades carry the compositor fixes.

## ADR-042 — Projects and OpenCode data live in the rootfs (no host bind)
The Kali host tree is disposable and a previous `rm -rf` already followed the
`home/reich/host-projects` bind and destroyed host projects. The canonical
workspace is therefore `/home/reich/projects` **inside** the rootfs, and the
opencode database/history is `/home/reich/.local/share/opencode`. `session.sh`
removes any stale bind and creates `host-projects` as a symlink instead.
Because pre-migration sessions reference `/root/Projects` and
`/root/.local/share/opencode`, the rootfs keeps those as symlinks (with `/root`
mode 711) so old chats can still open the files they cite. The host keeps
`/root/Projects` and `/root/opencode-discord` symlinked back into the rootfs
only for compatibility. All 20 historical chats were migrated by copying a
consistent sqlite snapshot, remapping `session_v2.directory` to
`/home/reich/projects`, and verifying each with `opencode session export`.
Consequence: a rootfs reinstall loses history unless it is backed up; the host
tree is no longer a source of truth.

The build toolchain moved with it: `/root/android-sdk` (SDK + NDK),
`/usr/lib/jvm` (OpenJDK 25 JRE and 21 JDK) and `~/.gradle` (Gradle 8.13 wrapper
and caches) now live in the rootfs; the host keeps symlinks for compatibility.
`scripts/build.sh` pins `JAVA_HOME` to the Java 21 JDK because the 25 directory
is a JRE and Gradle rejects it as a toolchain without `javac`. A full
`:app:assembleDebug` succeeded inside the chroot, including aapt2/D8 and the
SDK path override in `gradle.properties`.

## ADR-043 — ReichArch has no NetHunter/Kali dependency
The app and desktop must run from the rootfs alone. On 2026-12-15 the
NetHunter rootfs (`/data/local/nhsystem`) was deleted after migrating the SSH
keys, gh config, shell history, `runelite-automation` and RuneLite settings.
Bootstrap no longer probes the Kali opencode binary; the only local source is
the staged copy under `Paths.ROOT`, otherwise it downloads the npm tarball.
This keeps fresh installs reproducible on any device without NetHunter.

## ADR-044 — Never unmount or over-mount Android's shared mounts
Android mounts `/dev`, `/dev/pts`, `/dev/shm`, `/dev/binderfs` and `/sdcard`
as shared mounts. A bind mount of one of them joins the same peer group
(`shared:2`, `shared:3`, …), and Android's SELinux/KernelSU context makes
`mount --make-private` fail with `EPERM`, so the peer relationship cannot be
broken from the app. Unmounting the chroot's `/dev/pts` bind therefore
unmounted Android's `/dev/pts` and every `forkpty` on the device started
failing with "Cannot open /dev/ptmx" (Termux, NetHunter and both ReichArch
tabs). Mounting a new devpts *on top of* the shared bind propagates the same
way.

Decision: the chroot mounts `/proc`, `/sys` and `/sdcard` once, binds `/dev`
only when the rootfs has no usable `/dev` of its own, and never unmounts or
stacks anything on those paths. (Correction, ADR-051: a plain bind of `/dev`
does **not** bring `/dev/pts`, `/dev/shm` or binderfs with it; private devpts
and `/dev/shm` instances are mounted on the rootfs paths under the guards in
ADR-051.) `Chroot.unmountScript()` stays a no-op even though the UI's Stop
action calls it, and `bootstrap/session.sh` uses `mountinfo` guards so a
restart cannot stack duplicate mounts. Cleanup of external trees such as the
NetHunter rootfs must delete data only (`find -xdev` or
`rm -r --one-file-system`), leaving the mount stubs behind; a reboot clears
them.

## ADR-045 — Touch swipes become terminal wheel events for mouse-aware TUIs
OpenCode's TUI enables mouse reporting (?1000/?1002/?1003 plus SGR ?1006) and
switches to the alternate screen. xterm.js intentionally skips its touch
scrollback handlers while mouse reporting is active and has no scrollback in
the alternate buffer, so finger swipes on the phone did nothing. The terminal
page now scans PTY output for those DEC private modes (chunk-boundary safe)
and, for a vertical single-finger swipe over a mouse-aware terminal, emits
SGR (or legacy X10) wheel sequences at the touched cell. Normal shells keep
xterm's native scrollback touch handling; three-finger keybar toggling and
taps are unaffected.

## ADR-046 — Re-assert TUI terminal modes after WebView recreation
Code PTYs outlive the Activity/WebView (foreground service sessions), but a
fresh xterm starts in normal screen with mouse reporting off. Android forces a
repaint with a SIGWINCH size toggle, which restores pixels but not the TUI's
one-time DECSETs, leaving redraw in normal scrollback with no mouse input.
For running code tabs (always opencode) the terminal page now writes the
opencode mode sequence (?1049h, ?2004h, ?1000/?1002/?1003h, ?1006h) on the
fresh terminal before replay/redraw, and rescans those modes for swipe wheel
forwarding. Shell tabs do not get TUI modes.

## ADR-047 — Retractable bottom-right pointer overlay

The desktop control strip (M/KB/✕) used to sit permanently over the lower
right of the desktop, and while Android pointer capture was active its buttons
were touch-only. The strip is now GONE until the pointer enters a 48 dp hot
corner at the bottom-right of `NativeDesktopView`; a pure `CornerHotspot`
tracks inside/outside transitions and `NativeDesktopView` reports them to
`DesktopActivity` while also suppressing desktop motion/click forwarding for
the corner gesture. The strip is anchored bottom-end with a 6 dp inset so an
exact corner click does not hit the close button. Showing the strip calls
`setPointerOverlayVisible(true)`, releasing pointer capture so the physical
mouse can click the buttons; hiding it clears the flag so the next desktop
movement may re-capture if M is still active. Mouse leaving the strip/corner
hides immediately; touch corner gestures schedule a 3 s hide and reset the
corner latch so the next corner tap works. A short 250 ms guard ignores
synthetic hover events emitted while capture is released.


## ADR-048 — No GTK tooltips or popovers on layer-shell surfaces
GTK4's Wayland backend implements tooltips and `Gtk.Popover` as xdg popups
whose parent must be an xdg toplevel. A `wlr-layer-shell` surface is not an
xdg toplevel, so the compositor receives a parentless xdg popup and ignores
it (it cannot be placed). GTK then blocks the client's main loop in a nested
`wl_display_dispatch_queue` waiting for the popup configure that never comes,
permanently freezing `reich-shell`, `reich-desktop` or `reich-start`.
Layer-shell clients therefore do not set tooltips (`set_tooltip_text`,
`gtk_widget_set_tooltip_text`) and never create `Gtk.Popover`/`Gtk.MenuButton`
widgets; menus and cards are separate `Gtk.Window`s initialized with
gtk4-layer-shell (`reich-start`'s power menu uses one). `reichdesk`'s
`tests/layer_shell_test.py` (run by `tests/syntax.sh`) scans every layer-shell
client for these APIs so a hover-only freeze cannot regress silently.


## ADR-049 — Split xdg popup placement from constraint scheduling
`reich-comp` previously called `popup_position()` from `popup_commit()`; that
helper both moved the scene node and called `wlr_xdg_popup_unconstrain_from_box()`.
Unconstraining schedules an xdg configure, the client commits the configured
geometry, and the next commit scheduled another configure — an endless loop
that flooded GTK popups (e.g. the IDE menu bar) with configure events and left
menus failing to reopen after dismissal. Popup placement (`popup_place`, every
commit) and constraint scheduling (`popup_constrain`, once on initial
commit/map via a `configured` flag, plus parent move/resize and explicit popup
reposition) are now separate. Popup commits only update the scene node; no new
configure is scheduled from them.

## ADR-050 — Honour pending xdg maximize/fullscreen at map time
GTK4 apps such as ReichIDE request maximize before `gtk_window_present()`, so
`request_maximize` fires while the xdg surface is still unmapped. The listener
ignored unmapped views, the compositor mapped the client at the default
900×620 geometry, and the client's own maximized state then diverged from the
compositor configure — leaving the titlebar maximize button acting as a no-op
restore request. `xdg_view_map()` now applies `toplevel->requested.maximized`
(or fullscreen) after registering the view. Decorations are resolved through a
single `view_decor()` helper instead of aliasing `xdg_view` as `x11_view` in
titlebar hit-testing.

## ADR-051 — Private devpts and /dev/shm inside the chroot's mount namespace
A plain `mount -o bind /dev "$R/dev"` carries only the `/dev` tmpfs; Android's
`/dev/pts` (devpts, `ptmxmode=000`) and `/dev/shm` are separate submounts and
do not appear in the chroot's mount namespace. Opening `/dev/ptmx` looks up
`/dev/pts` in the caller's namespace, so without a devpts there it fails with
`ENODEV` (`script: failed to create pseudo-terminal: No such device`) and
every Shell/Code tab exits immediately. This was latent from 0.0.93 until the
2026-12-20 reboot cleared the old devpts mount.

Decision: after the `/dev` bind, `session.sh` and `Chroot.mountSetup()` mount
private instances at the rootfs paths — `devpts -o
rw,nosuid,noexec,relatime,mode=0620,ptmxmode=0666,gid=5,newinstance` on
`$R/dev/pts`, and `tmpfs -o rw,nosuid,nodev,mode=1777` on `$R/dev/shm` — but
only when the path is a plain directory (not already a mount; an existing
devpts with a `ptmx` node is left alone) and the containing mount is not
shared (no `shared:` in its mountinfo optional fields). The chroot's `/dev`
bind is a slave (`master:2`) of Android's shared `/dev`, so mounts created
under it stay in the chroot's namespace and cannot propagate to Android. The
private devpts uses `newinstance` so its PTYs are independent of Android's
pty namespace. Android's own `/dev`, `/dev/pts` and `/dev/shm` are never
mounted, over-mounted or unmounted.

## ADR-052 — Recursive gallery manifest with lazy per-item cache fetch
The image gallery previously ran a top-level shell glob (`ls -t "$d"/*.png ...`)
per root and copied the newest 30 files by basename, so nested folders under
`/tmp/opencode` were invisible and same-named files in different folders
collided in the cache. The gallery now runs a root-shell manifest scan:
`find` over `~/Pictures/ReichArch` and `/tmp/opencode` recursively, with
NUL-delimited `mtime<TAB>path` records between markers, plus a shallow
`-maxdepth 1` scan of `/data/local/reicharch` (recursing there would descend
into the rootfs and duplicate every image). Pure Java `GalleryIndex` helpers
(unit-tested) build the scan/copy scripts, parse the manifest, and map each
canonical source path to a SHA-256-prefixed cache filename. All manifest
entries appear in the grid immediately in mtime order; a small background
worker copies only missing visible/full-screen items in batches via `.part` +
atomic `mv`, so opening the gallery does not copy 2,000+ files or hundreds of
MB at once. Future polling still uses a cheap `find` manifest and never
re-copies cached items.

## ADR-053 — WebView renderer recovery, native tab state, OSC 52 and xdg-open bridge
Android's WebView runs its renderer in an isolated process with a high OOM
score. When lmkd killed that renderer, the default `WebViewClient` contract
killed the entire `com.reicharch` process (even though the PTYs live in the
app process), which looked like random app restarts. `MainActivity` now
overrides `onRenderProcessGone()`, returns `true`, and recreates the WebView;
the foreground service, PTYs and opencode sessions survive. The WebView also
requests `RENDERER_PRIORITY_IMPORTANT` to avoid avoidable renderer kills. Tab state is
mirrored to SharedPreferences because the WebView storage can be unavailable
during a renderer restart; invalid active state prefers the last Code tab and
tab buttons are removed from keyboard focus so typing cannot activate Shell.
The app focuses the active terminal and requests the soft keyboard on launch,
resume and bridge-ready.

Clipboard support for opencode uses the terminal standard: xterm.js
`registerOscHandler(52)` decodes OSC 52 clipboard writes into Android's
`ClipboardManager` and answers `?` queries with the current clipboard; Paste uses
`term.paste()` to honor bracketed paste. For links, opencode's opener launches
`xdg-open`; a rootfs helper spools only http/https/mailto URLs into
`/tmp/reich-open-url.d`, and the existing root service watchdog drains the queue
and runs `/system/bin/am start --user 0 -a android.intent.action.VIEW -d "$url"`.
The app syncs the `xdg-open` asset to `/usr/local/bin/xdg-open` on start and
fresh install.

The previous `lmk-tune` persist overrides (`persist.lmk.*_min_adj=1000`,
disabled Moto/minfree/heaviest strategies) were removed after they caused
foreground/launcher/IME kill chains; `scripts/lmk-tune.sh` now only deletes
those overrides and triggers `lmkd.reinit`, never stopping lmkd (boot safety).
