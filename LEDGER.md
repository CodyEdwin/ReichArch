# LEDGER — append-only history

Rules: append only, newest at the bottom. One entry per meaningful change.
Use `./scripts/note.sh "message"`. Never rewrite or delete entries.

Format: `- **YYYY-MM-DD HH:MM** — what changed; files/commands; result.`

---

## 2026-12-13 — bootstrap and 0.2.0 (retroactive summary)

- **2026-12-13 01:05** — Confirmed device: aarch64 Android 16, root via
  KernelSU, Termux present, `/sdcard` noexec, ~4 GB free. Decided: real chroot,
  APK-first, rootfs at `/data/local/reicharch`, CLI.
- **01:06** — Downloaded ALARM aarch64 tarball (791 MiB), extracted to
  `/data/local/reicharch/rootfs` (2.1 GB). Verified `chroot` boots.
- **01:10** — Scaffolded `/root/Projects/reicharch` modelled on
  `runelite-mobile` (Gradle 8.13, AGP 8.6.1, arm64 `aapt2` override, JDK 21,
  on-device SDK at `/root/android-sdk`).
- **01:12** — Fixed pacman in the chroot: removed systemd `resolv.conf`
  symlink, patched `DownloadUser` (no Landlock) and `CheckSpace` (`/proc` has no
  `/` mount entry). Keyring populated; `pacman -S` works.
- **01:15** — Wrote the app: WebView + xterm.js, `libreichpty.so` (forkpty /
  read / write / resize / waitpid), `TerminalSession`, `Chroot` scripts,
  bootstrap installer. APK ~116 KB initially.
- **01:17** — `libreichpty.so` failed `dlopen: cannot locate symbol "free"`:
  the NDK sysroot is broken (symlinks into deleted `/sdcard`). Built against
  Termux bionic headers with `-nostdlib`, then added a stub `-lc` so the DSO
  carries `DT_NEEDED libc.so`.
- **01:20** — App installs via `pm install` as root; verified WebView bridge,
  PTY, chroot and prompt. Removed `/data` nosuid problem by moving `doas` to a
  suid tmpfs at `/run/reich`.
- **01:25** — Created user `reich` (uid 1001) and `reich-init` (idempotent
  session setup). Login banner and `[reich@reicharch ~]` prompt; kernel hostname
  is "kali" (NetHunter), so the prompt hardcodes "reicharch".
- **01:30** — Fixed `tty: ttyname error` by running the login shell under
  `script` (nested PTY) inside the chroot; verified `/dev/pts/N`, `stty size`.
- **01:36** — Added a foreground service (`ReichService`, `specialUse`) and
  process-owned sessions with scrollback replay, so leaving the app no longer
  kills opencode/logins.
- **01:40** — Added 🔗 links sheet (Open/Copy), clipboard Paste/Copy buttons,
  and URL stitching/reconstruction for opencode's wrapped device-login URL.
- **01:43** — Bundled JetBrains Mono Nerd Font (Regular/Bold, OFL); refit after
  `document.fonts.ready`.
- **01:45** — Integrated opencode: binary provisioned to
  `/usr/local/bin/opencode`, Code tab, port 49375 to avoid the host's service,
  DeepSeek model login completed by the user.
- **01:50** — Fixed half-rendered TUIs after replay with `term.refresh()`
  (auto-repaint on tab switch and after backlog replay).
- **01:55** — Added host workspace: `~/projects` (writable) and
  `~/host-projects` (bind of Kali `Projects`).
- **02:00** — 0.2.0 feature work: dynamic Code tabs, new-tab sheet with
  directory presets, rename/close, persisted tab state, `sudo` shim,
  release keystore/config, notification icon.
- **02:05** — Multiple incidents while debugging PTY/devpts: mount surgery in
  the global namespace removed Android's `binder` device; `am`/`pm` stopped
  working. Rebooting restored binder. **Lesson:** never nsenter/mount/umount
  global `/dev`, `/dev/pts`, `/dev/binderfs`.
- **02:20** — Reverted `session.sh` to the known-good bind-`/dev` + nested
  `script` configuration; removed experiments that broke device nodes.
- **02:25** — Resume list investigation: `opencode session list` returns `[]`
  even though `session_v2` in `~/.local/share/opencode/opencode.db` contains
  `ses_d92d25ec8ffeOMROPOiIWYLbd7` (directory `/`). Likely project-id filtering.
- **02:30** — Added project memory: `AGENTS.md`, `STATE.md`, `LEDGER.md`,
  `docs/DECISIONS.md`, `scripts/note.sh`; seeded git history.
- **2026-12-13 04:49** — Added project memory system (AGENTS/STATE/LEDGER/DECISIONS), README rewrite, MIT license, CHANGELOG, patch-only version policy (0.0.1), dynamic APK names + build ledger entries.
- **2026-12-13 04:55** — Published the repository publicly at https://github.com/CodyEdwin/ReichArch (source, memory docs, scripts).
- **2026-12-13 05:02** — Build: debug 0.0.1 a89419b33b05
- **2026-12-13 05:03** — Build: release 0.0.1 84538f5881f5
- **2026-12-13 05:03** — Installed debug 0.0.1 (versionCode 201); release 0.0.1 built and apksigner-verified; /sdcard copy blocked by FUSE state.
- **2026-12-13 05:13** — Build: debug 0.0.1 a89419b33b05
- **2026-12-13 05:15** — Build: debug 0.0.1 3558d0531bdf
- **2026-12-13 05:16** — Resume picker fixed: query opencode session_v2 via chroot sqlite3 (no Bun/PTY), CLI fallback; verified resuming ses_d92d… into a Code tab.
- **2026-12-13 05:17** — Build: release 0.0.1 727e54d82268
- **2026-12-13 05:24** — Build: debug 0.0.1 73ffae9fa7dc
- **2026-12-13 05:29** — Build: debug 0.0.1 616aeac20d51
- **2026-12-13 05:33** — Build: debug 0.0.1 df28bc4e9b3c
- **2026-12-13 05:37** — Build: debug 0.0.2 e6ba3d12fa87
- **2026-12-13 05:38** — OS milestone: brand ReichArch (os-release/motd/issue), full pacman upgrade + packages (git,vim,htop,tmux,python,openssh,…) via reich-firstboot; wired into Bootstrap; reich setup. Fixed fdsan double-close and FGS start crash. 0.0.2 built.
- **2026-12-13 05:39** — Build: release 0.0.2 9f3e67addb50
- **2026-12-13 05:46** — Clean ReichArch rootfs built from packages (pacman -r), branded, user+opencode migrated, service port 49376; swapped in; old ALARM rootfs kept as rootfs-old. 0.0.3.
- **2026-12-13 05:47** — Build: debug 0.0.3 177ac20af2c4
- **2026-12-13 05:48** — Build: release 0.0.3 fdfaa1fa7e68

- **2026-12-13 05:55** — INCIDENT: `rm -rf rootfs-old` descended into the
  `home/reich/host-projects` bind mount and deleted `/root/Projects`:
  `mobilefps-{app,engine,game,tools}`, `copper-atlas`, `runelite-mobile`.
  Restored from GitHub: ReichArch (`575176d`) and runelite-mobile. The
  mobilefps/copper projects had no remote and are unrecoverable. New rule:
  unmount binds before deleting; use `rm -rf --one-file-system`.
- **2026-12-13 06:03** — Build: debug 0.0.4 34f69d64aa7b
- **2026-12-13 06:05** — Build: release 0.0.4 1af613ca87b0
- **2026-12-13 06:05** — Service layer: reich-services supervisor + sshd on 127.0.0.1:2222, start-at-session, reich services/ssh/ssh-passwd; SSH key login verified. Release keystore regenerated after the incident. 0.0.4 built.
- **2026-12-13 06:10** — Build: debug 0.0.5 739d10995c8e
- **2026-12-13 06:11** — Build: release 0.0.5 dc0b5ad7edfd
- **2026-12-13 06:12** — 0.0.5: reich doctor (health checks), reich upgrade (snapshot -> pacman -Syu -> rebrand -> restart services), reich snapshot/snapshots/restore (/etc rollback under /var/backups/reich), reich-services logs+rotation+unprivileged status. Deleted rootfs-old. Verified on device; debug 739d10995c8e, release dc0b5ad7edfd.
- **2026-12-13 06:13** — Build: debug 0.0.5 baaba8989e4e
- **2026-12-13 06:14** — Build: release 0.0.5 cdd6d527f3ad
- **2026-12-13 06:14** — 0.0.5 addendum: pacnew detection in doctor/upgrade, pending update count in reich info; rebuilt debug baaba8989e4e, release cdd6d527f3ad.
- **2026-12-13 06:17** — Build: debug 0.0.6 322c98949d04
- **2026-12-13 06:18** — Build: release 0.0.6 f6a0566b39ee
- **2026-12-13 06:18** — 0.0.6: inherit Android timezone at session start (date now EST), doctor timezone check; debug 322c98949d04, release f6a0566b39ee.
- **2026-12-13 06:36** — Build: debug 0.0.7 845db975af93
- **2026-12-13 06:37** — Build: release 0.0.7 f7e67e1ad9fc
- **2026-12-13 06:38** — 0.0.7: cronie (supervised) + daily snapshot cron at 03:30 with anacron-style session catch-up; auto retention 7 / manual 5; doctor checks crond + last auto; docs/OS-STATUS.md audit. debug 845db975af93, release f7e67e1ad9fc.
- **2026-12-13 06:41** — Build: debug 0.0.8 13f13db3667d
- **2026-12-13 06:42** — Build: release 0.0.8 906cbb6f0646
- **2026-12-13 06:43** — 0.0.8: standard networking tools (iproute2/iputils/bind/curl), en_US.UTF-8 locale generated + LANG set, doctor locale check; OS-STATUS updated. debug 13f13db3667d, release 906cbb6f0646.
- **2026-12-13 06:58** — Build: debug 0.0.9 b262d610005a
- **2026-12-13 06:59** — Build: release 0.0.9 74e5e0203908
- **2026-12-13 06:59** — 0.0.9: service watchdog (restarts sshd/crond every 30s), home backups (reich backup/restore-home, 3.3MB, excludes host bind), doctor/status coverage. AUR helper added to roadmap. debug b262d610005a, release 74e5e0203908.
- **2026-12-13 07:11** — Build: debug 0.0.10 bfa0c2c8a6b5
- **2026-12-13 07:12** — Build: release 0.0.10 386c48ae29e3
- **2026-12-13 07:13** — 0.0.10: scripts/build-rootfs.sh reproducible rootfs builder (minimal/full/resume/opencode), private /dev runtime for gnupg; verified base 687MB + full 1.1GB, then removed test root. debug bfa0c2c8a6b5, release 386c48ae29e3.
- **2026-12-13 07:42** — Build: debug 0.0.11 266e40f8e90e
- **2026-12-13 07:44** — Build: release 0.0.11 112996dd4b07
- **2026-12-13 07:45** — 0.0.11: reich-aur paru-like helper + local AUR DB (130,105 pkgs/46MB, ijson import 17s), colored search/info, pacman Color+ILoveCandy, root makepkg patch because no SysV IPC/fakeroot; pfetch 1.11.0-1 built+installed. debug 266e40f8e90e, release 112996dd4b07.
- **2026-12-13 07:58** — Build: debug 0.0.12 0ffbb1de701b
- **2026-12-13 07:59** — Build: release 0.0.12 a2611ee25d33
- **2026-12-13 08:00** — 0.0.12: fakeroot-tcp built from upstream source (--with-ipc=tcp) into /usr/local; kernel has no SYSV IPC (CONFIG_SYSVIPC off, msgget ENOSYS), Arch fakeroot is SYSV-only. reich-aur now builds unprivileged as user; root patched makepkg is fallback only. Verified fakeroot/makepkg/pfetch. debug 0ffbb1de701b, release a2611ee25d33.
- **2026-12-13 08:07** — Build: debug 0.0.13 64f9f15b0f2d
- **2026-12-13 08:08** — Build: release 0.0.13 c730f1b39ae9
- **2026-12-13 08:22** — Build: debug 0.0.14 342ee6157655
- **2026-12-13 08:24** — Build: release 0.0.14 bb927ee2fffa
- **2026-12-13 08:34** — Build: debug 0.0.15 76d119293342
- **2026-12-13 08:35** — Build: release 0.0.15 ecfcbaecd084
- **2026-12-13 08:35** — 0.0.15: rls (icons/colors/grid/long/tree, ls/ll/la/lt aliases), Shell tab now reichsh; split into component repos rls/rsh/reich-aur/reich-os (each AGENTS+CHANGELOG); vendored reich-aur .SRCINFO/vercmp fixes. debug 76d119293342, release ecfcbaecd084.
- **2026-12-13 08:59** — Build: debug 0.0.16 760c41996b0d
- **2026-12-13 09:00** — Build: release 0.0.16 8ec1164f10e8
- **2026-12-13 09:01** — Build: debug 0.0.16 940c907dd440
- **2026-12-13 09:02** — Build: release 0.0.16 ae3c5ccf1eb3
- **2026-12-13 09:04** — Build: debug 0.0.16 ff4599862058
- **2026-12-13 09:04** — Build: release 0.0.16 3189bf6195b2
- **2026-12-13 09:05** — 0.0.16: full terminal theming (9 presets + 251 generated base16 schemes, searchable picker, 36-color live editor, custom save/delete, JSON import/export, cursor style/blink, persistence); prompt follows palette via ANSI; rsh rc system with canonical ~/.rshrc + /etc/rsh/rshrc + rc.d, alias/unalias/export/unset/source/prompt. Installed debug 0.0.16 (ff4599862058), release 3189bf6195b2; verified bundled UI (android_asset), 251 base16, rc aliases.
- **2026-12-13 09:28** — Build: debug 0.0.16 23a22887c1aa
- **2026-12-13 09:32** — Build: debug 0.0.17 5c40b8f2262e
- **2026-12-13 09:33** — Build: release 0.0.17 27149b02e7d8
- **2026-12-13 09:34** — 0.0.17: native Java Wayland desktop viewer (DesktopActivity + RfbClient + SurfaceView), sway+wayvnc headless (None auth/Raw, 1280x800, foot), reichdesk start/stop/status, firstboot packages. Java-only policy recorded in all AGENTS. Verified DesktopActivity top-resumed and SurfaceView ~29fps; debug 5c40b8f2262e, release 27149b02e7d8.
- **2026-12-13 09:37** — Build: debug 0.0.17 b8ebeea178ba
- **2026-12-13 09:39** — Build: debug 0.0.17 1d68afdf5a59
- **2026-12-13 09:45** — Build: debug 0.0.18 38f2c5e21744
- **2026-12-13 09:46** — Build: release 0.0.18 3b2a2a4a0654
- **2026-12-13 09:47** — 0.0.18: native desktop input (hardware mouse hover/buttons/wheel, keyboard), soft-keyboard bar (Esc/Tab/Ctrl/Alt/backspace/enter/send), wayvnc -r remote cursor, swaybar panel with reichdesk-status clock/battery; reichdesk-status provisioned. debug 38f2c5e21744, release 3b2a2a4a0654.
- **2026-12-13 10:00** — Build: debug 0.0.18 2d24da6b8a31
- **2026-12-13 10:01** — Build: debug 0.0.19 364fc875d81c
- **2026-12-13 10:02** — Build: release 0.0.19 458255273a68
- **2026-12-13 10:03** — 0.0.19 hotfix: NetworkOnMainThreadException on desktop mouse hover; RFB pointer/key messages queued to a writer thread. Verified DesktopActivity top-resumed, touch/key accepted, 32fps; no fresh crash. debug 364fc875d81c, release 458255273a68.
- **2026-12-13 10:06** — Build: debug 0.0.20 0c1f9db772dc
- **2026-12-13 10:07** — Build: release 0.0.20 8929d6181706
- **2026-12-13 10:07** — 0.0.20: visible mouse pointer (removed TYPE_NULL); wayvnc -r remote cursor confirmed; Activity top-resumed. debug 0c1f9db772dc, release 8929d6181706.
- **2026-12-13 10:20** — Build: debug 0.0.21 e71848f5ddc7
- **2026-12-13 10:21** — 0.0.21: our own GTK4 layer-shell panel (reich-shell: workspaces/clock/battery/Apps) + reich-bg gradient; sway keybindings; WLR_SCENE_DISABLE_DIRECT_SCANOUT=1 fixes wayvnc grey captures (grim worked). Debug-only build e71848f5ddc7.
- **2026-12-13 10:25** — Build: debug 0.0.22 2617585848d6
- **2026-12-13 10:30** — Build: debug 0.0.23 e82ec6e97104
- **2026-12-13 10:35** — Build: debug 0.0.24 0cd6ae86fdb8
- **2026-12-13 10:37** — Build: debug 0.0.25 54d969433261
- **2026-12-13 10:40** — Build: debug 0.0.26 11cd00d51249
- **2026-12-13 10:42** — 0.0.26: our own launcher reich-launch (GTK4 layer-shell, .desktop scan, Super+D/Apps, replaces fuzzel); fixed blank native viewer by using a plain hardware-accelerated View (SurfaceView/TextureView were blank); debug-only 11cd00d51249.
- **2026-12-13 11:30** — Build: debug 0.0.27 a1fd741d1930
- **2026-12-13 11:31** — reich-comp milestone: wlroots scene compositor now takes wayvnc virtual pointer/keyboard input (absolute warp, hit-tested focus, key/modifier forwarding, clean detach per viewer connection), damage-driven frames, output/listener lifetimes, and an opt-in session (`REICHDESK_COMPOSITOR=reich-comp reichdesk restart`). Added `input-test` + `comp-harness.sh` (port 5901); verified panel/background/window rendering and pointer+key routing over RFB. Compositor no longer spawns clients. reichdesk 0.5.0 pushed/tagged (deb0efe + tag v0.5.0). App 0.0.27 debug a1fd741d1930 built (bootstrap asset sync; not installed).
- **2026-12-13 11:49** — Build: debug 0.0.28 f90c3514e620
- **2026-12-13 11:50** — Fixed hardware desktop keys: Android `getUnicodeChar()` returned LF/0x09/0x08 for Enter/Tab/Backspace, which wayvnc dropped; control keys now map to 0xff0d/0xff09/0xff08/0xff1b before the Unicode fallback (keypad Enter and forward-delete too). Disabled Android's default focus highlight on `DesktopView` (green stroke around the desktop). Terminal focus is restored on app resume/visibility so toolbar focus cannot swallow Enter. Harness verified Return → keycode 28. Debug 0.0.28 f90c3514e620 built (not installed). Documented the RFB→shared-memory bridge plan (ADR-031).
- **2026-12-13 12:05** — XWayland + pcmanfm: reich-comp creates an eager XWayland server, manages X11 surfaces (associate/dissociate scene nodes, centre managed windows, override-redirect geometry, X focus activation, destruction with scene tree), and publishes the display name for the session. Click-to-focus/raise added for X11 and Wayland windows. Installed xorg-xwayland + pcmanfm in the rootfs; verified pcmanfm maps and accepts typing over RFB. reichdesk 0.6.0 tagged (8a97c0e + v0.6.0). Debug app 0.0.29 to be built for the bootstrap asset sync.
- **2026-12-13 12:02** — Build: debug 0.0.29 f2eb6281800b
- **2026-12-13 12:45** — XFCE-like window management in reich-comp: unified Wayland/X11 views, click focus/raise, MRU Alt+Tab, 4 workspaces, maximize/snap/minimize/close, Super shortcuts, Alt+drag move and Alt+right-drag resize; node-based hit-testing resolves CSD shadows. Panel IPC (nonblocking listener, state snapshots, activate/close/workspace) feeds a real reich-shell taskbar and workspace switcher, full-width panel, sway fallback. reichdesk 0.7.0 (37fa3fd) and 0.8.0 (ee056dc) tagged/pushed. App 0.0.30 to be built for asset sync.
- **2026-12-13 12:40** — Build: debug 0.0.30 1d6cef34d1df
- **2026-12-13 12:52** — reich-comp 0.9.0: xdg-popup support (scene trees under parent window/popup, commit/reposition, workarea unconstrain, nested popups). X11 override-redirect menus verified with pcmanfm (File menu, New Window opened a second window). reichdesk 0.9.0 acdbd84 tagged/pushed; no app asset change (0.0.30 remains current debug build).
- **2026-12-13 13:05** — reichdesk 0.10.x correctness pass: 30 px panel workarea, panel clicks no longer steal keyboard focus, stable creation-order taskbar, minimize-restore scene-node fix, xdg unmap/X11 dissociate lifecycle, nonblocking IPC clients (stalled panel dropped), xdg move/resize/maximize/minimize and X11 move/resize/maximize/minimize requests, state-aware xdg maximize. Verified panel focus retention, minimize→taskbar restore, CSD titlebar drag, task order, menus. X11 windows remain undecorated (SSD titlebars next). Tags v0.10.0 90aa889, v0.10.1 5124ff3.
- **2026-12-13 13:27** — Build: debug 0.0.31 6c20e6e142fa
- **2026-12-13 13:30** — reichdesk 0.11.0: X11 server-side titlebars in a modular decor.c (cairo, JetBrains Mono title, min/max/close glyphs, focus colors, drag, double-click maximize, off-screen clamp) with content offset geometry. JetBrains Mono Nerd Font installed in the rootfs and used by titlebars/panel/launcher/swaybar; Bootstrap now provisions the TTFs + fc-cache. Verified titlebar buttons, drag, double-click, clamp. App 0.0.31 debug 6c20e6e142fa built (asset/font provisioning; not installed).
- **2026-12-13 13:33** — reichdesk 0.11.1: NULL-safe decor API (failed titlebar allocation cannot crash focus/size/title updates). Tag v0.11.1 c8cf769.
- **2026-12-13 14:04** — Build: debug 0.0.32 2981d40745b5
- **2026-12-13 14:10** — reichdesk 0.12.0: fullscreen (above panel, restore), reich-settings + shared ui.conf and live theme reload (font/colors/wallpaper; titlebar SIGUSR1), private session dbus + org.freedesktop.Notifications host, show-desktop and session-menu panel actions. Fixed unmap-before-destroy use-after-free (registered flag) and xdg toplevel listener destroy assertion. App 0.0.32 debug 2981d40745b5 built (settings/config/font bootstrap assets; not installed). Tag v0.12.0 ce7ed81.
- **2026-12-13 14:52** — Build: debug 0.0.33 1a1d3b57359a
- **2026-12-13 14:55** — reichdesk 0.13.0: reich-comp is now the default `reichdesk start|restart` session; sway remains via REICHDESK_COMPOSITOR=sway. App 0.0.33 debug 1a1d3b57359a built and installed on the device.
- **2026-12-13 14:57** — Build: debug 0.0.34 cb791ada7e3c
- **2026-12-13 15:00** — Flipped the live/default desktop to reich-comp: reichdesk 0.13.0 defaults to our session, 0.13.1 moves client logs into the user runtime dir. Restarted the live session on 5900 (panel/foot/notifications/XWayland :1); verified settings from the panel gear and a D-Bus notification in the real user session. App 0.0.34 debug cb791ada7e3c built and installed. Sway fallback remains via REICHDESK_COMPOSITOR=sway.
- **2026-12-13 15:20** — reichdesk 0.13.2: layer surfaces configure from the client commit and reconfigure once on map, fixing fixed-size/dynamic layer surfaces (notification stack). Experimental Alt+Tab switcher overlay removed rather than shipped broken; Alt+Tab remains instant cycling. Live session restarted on the latest compositor/panel; no app asset change (0.0.34 remains).
- **2026-12-13 15:42** — Build: debug 0.0.35 4220d0ae8cf8
- **2026-12-13 15:45** — reichdesk 0.14.0: StatusNotifier (SNI) tray module (watcher, IconPixmap/IconName, Activate/ContextMenu, deferred registration, bus-name lifetime). Verified with a test SNI service (icon + both actions). App 0.0.35 debug 4220d0ae8cf8 built and installed; live session panel now includes the tray.
- **2026-12-13 15:55** — reichdesk 0.15.0: compositor-rendered Alt+Tab switcher (switcher.c, cairo card, MRU list, target highlight, hide on Alt release/click). Verified with two windows over RFB; live session restarted on the new compositor. No app asset change (0.0.35 installed).
- **2026-12-13 15:58** — Build: debug 0.0.36 195da37b1bd9
- **2026-12-13 16:00** — reichdesk 0.16.0: transparent desktop icon layer (reich-desktop, BOTTOM layer, ~/Desktop icons, double-click launch, directory watch, config reload). Verified over RFB: icon over gradient, double-click opened pcmanfm below normal windows. App 0.0.36 debug 195da37b1bd9 built and installed.
- **2026-12-13 16:10** — Build: debug 0.0.37 f6c1eb2637b4
- **2026-12-13 16:12** — reichdesk 0.16.1: session menu converted to a layer-shell card (GTK popovers on layer surfaces create parentless xdg popups), NULL-parent popup crash guard, desktop right-click popover removed. App 0.0.37 debug f6c1eb2637b4 built and installed; live session restarted on the latest compositor/panel/desktop layer.
- **2026-12-13 22:38** — Build: debug 0.0.38 6a8c0130263c
- **2026-12-13 22:40** — reichdesk 0.17.0: desktop right-click menu as a layer-shell card (Open Terminal/File Manager/Settings/Reload). App 0.0.38 debug 6a8c0130263c built and installed; live session refreshed with the latest compositor/panel/desktop layer.
- **2026-12-13 22:42** — Build: debug 0.0.39 576483c425c0
- **2026-12-13 22:44** — reichdesk 0.18.0: configurable panel height (ui.conf, Settings spin, shell live resize on SIGHUP, compositor workarea on SIGUSR1). Verified 38↔30 px live. App 0.0.39 debug 576483c425c0 built and installed.
- **2026-12-13 22:48** — Build: debug 0.0.40 606e883d9b44
- **2026-12-13 22:52** — Build: debug 0.0.40 3bbfebe95823
- **2026-12-13 23:15** — Build: debug 0.0.41 b1b01ceb1cfa
- **2026-12-13 23:20** — reichdesk 0.19.0: SNI dbusmenu context menus as layer-shell cards (labels/icons/toggles/separators/disabled/nested submenus, Event clicks, ContextMenu fallback; rebuilt per open). Verified with a fake SNI+dbusmenu provider. App 0.0.41 debug b1b01ceb1cfa built and installed.
- **2026-12-13 23:46** — reichdesk 0.20.0: desktop icon grid model (`lib/reich_desktop_model.py`, persisted placements, column-major fill, swap on collision, atomic save), drag via plain tiles, per-icon Open/Rename/Trash menu, Arrange by Name, modal rename card with validation. Compositor: implicit pointer grab (drags no longer cancelled when crossing windows), hover refresh after release, layer-unmap focus clearing (re-shown EXCLUSIVE cards get fresh keyboard enter). Verified drag/swap persistence, rename success + duplicate error, trash, watcher, arrange, double-click pcmanfm, terminal focus after cards.
- **2026-12-13 23:47** — INCIDENT: GitHub pushes fail on this network: TLS is intercepted by a Ubiquiti UDR certificate (`CN=UDR`), so `git push` cannot verify github.com; SSH also fails. Local commits/tags exist (reichdesk v0.20.0) and must be pushed when the network path is fixed. No data loss.
- **2026-12-13 23:49** — Build: debug 0.0.42 a63f6da1cd50
- **2026-12-13 23:50** — Build: debug 0.0.42 a63f6da1cd50
- **2026-12-13 23:50** — App 0.0.42 debug a63f6da1cd50 built and installed. 0.0.42 ships reichdesk 0.20.0 assets plus the reich-comp binary and reich_desktop_model.py; Bootstrap installs both. Added tests/desktop_model_test.py and extended tests/syntax.sh (passes).
- **2026-12-13 23:52** — Verified app-side desktop auto-start end-to-end: stopped the session, launched `com.reicharch/.app.DesktopActivity` via root `am`, and reich-comp/panel/desktop/foot/wayvnc came up in ~4.5 s with no manual command; desktop grid position persisted.
- **2026-12-13 23:53** — Note: reichdesk v0.20.0 + tests commits and all ReichArch commits are local; GitHub pushes remain blocked by the UDR TLS interception on this network.
- **2026-12-14 00:01** — Build: debug 0.0.43 d87b43ecad34
- **2026-12-14 00:00** — reichdesk 0.21.0: panel clock is a flat button opening a layer-shell Gtk.Calendar card (month/year nav, hides on leave); taskbar right-click window menu (Activate/Maximize·Restore/Minimize/Close) with new `minimize`/`togglemax` compositor IPC. Verified calendar and minimize/restore/maximize live. App 0.0.43 debug d87b43ecad34 built and installed; both repos pushed.
- **2026-12-14 00:15** — Build: debug 0.0.44 c3d232b23051
- **2026-12-14 00:12** — reichdesk 0.22.0: compositor-rendered window menu on X11 titlebars (windowmenu.c CPU buffer above the scene; Maximize/Restore, Minimize, Close; hover; Escape/outside-click dismiss). Titlebar controls now react only to the left button; right/middle-click no longer starts a move. Forced pcmanfm onto XWayland (desktop launcher + packaged .desktop) so it gets server-side decor. Verified max/restore, minimize, close, move (press-drag), dismissal.
- **2026-12-14 00:15** — App 0.0.44 debug c3d232b23051 built and installed; Bootstrap installs the refreshed reich-comp and the pcmanfm XWayland .desktop override. Both repos pushed through reichdesk v0.22.0.
- **2026-12-14 00:46** — Build: debug 0.0.45 183c3336f92f
- **2026-12-14 00:45** — reichdesk 0.23.0: XDG autostart (user config overrides /etc/xdg by filename; Hidden, OnlyShowIn/NotShowIn=XFCE, X-GNOME-Autostart-enabled, field-code stripping, Terminal=true via foot, setsid). Verified visible entry ran and Hidden entry skipped. App 0.0.45 debug 183c3336f92f built and installed; repos pushed.
- **2026-12-14 01:05** — Build: debug 0.0.46 4224b5e45fe5
- **2026-12-14 01:04** — reichdesk 0.24.0: desktop rubber-band multi-select via press/motion/release (CSS band widget, no pycairo; no sequence conflict with icon drags), multi-item trash + Select All, group drag with collision fallback, and absolute pointer drag tracking (widget-relative offsets stopped accumulating when the tile followed the cursor). Verified band selection, group drag persistence, multi/single trash, arrange, single drag/swap. App 0.0.46 debug 4224b5e45fe5 built and installed; repos pushed.
- **2026-12-14 01:20** — Build: debug 0.0.47 be4a6453c5b7
- **2026-12-14 01:20** — reichdesk 0.25.0: panel_position=top|bottom (Settings dropdown; compositor workarea, desktop icon rows/reserve and menu anchoring follow). Live switch re-execs the panel because layer-shell anchors cannot change on a mapped surface; verified bottom↔top live. Fixed a latent override-redirect X11 decor buffer that left a stray "Window" bar at the origin when the panel moved. Calendar/session cards now hide each other and expire after 25 s.
- **2026-12-14 01:20** — Audio attempt: /dev/snd exists and aplay sees the MTK card, but Android's audio HAL owns the PCM (`EBUSY`), and a static PipeWire sink fails to start (set_hw_params EINVAL); PipeWire/WirePlumber startup and the volume UI were reverted. Documented as blocked. App 0.0.47 debug be4a6453c5b7 built and installed; repos pushed.
- **2026-12-14 01:41** — Build: debug 0.0.48 ca947b5401f1
- **2026-12-14 01:40** — reichdesk 0.26.0: desktop drag-to-folder for single/multi selections (rename with shutil.move fallback; grid entries removed) and a read-only per-icon Properties card (type/target/location/size/items/modified/permissions/owner) with Close/Escape. Verified both and cleaned test files. App 0.0.48 debug ca947b5401f1 built and installed; repos pushed.
- **2026-12-14 01:51** — Build: debug 0.0.49 59c99ca2b4c1
- **2026-12-14 01:50** — reichdesk 0.27.0: fixed compositor modifier forwarding (was passing the keyboard pointer to notify_modifiers; now live `keyboard->modifiers`, also sent on enter/virtual-keyboard reattach) — Ctrl/Shift now reach clients. Desktop layer uses ON_DEMAND keyboard focus granted on click (not at startup); added Ctrl+click additive selection, Ctrl+A, Delete-to-trash, F2 rename and Escape. Verified uppercase in foot, Ctrl+A, Ctrl+click toggle, Delete, F2 rename, focus return to foot. App 0.0.49 debug 59c99ca2b4c1 built and installed; repos pushed.
- **2026-12-14 02:10** — Build: debug 0.0.50 2ced5b63c6cd
- **2026-12-14 02:10** — reichdesk 0.27.1 (patch per new policy): window menu Move/Resize re-enabled as sticky compositor grabs (window follows without a button, next click commits, Escape restores); move/resize clamped to the panel-aware workarea. Verified move, resize, commit, cancel and clamping. App 0.0.50 debug 2ced5b63c6cd built and installed; repos pushed. Versioning policy recorded: patch for incremental work, minor at milestones (app stays 0.0.x/build).
- **2026-12-14 02:20** — Build: debug 0.0.51 eb4082ffcce5
- **2026-12-14 02:25** — Build: debug 0.0.52 47954e8565be
- **2026-12-14 02:45** — Build: debug 0.0.53 0e2a2f6035a1
- **2026-12-14 02:45** — reichdesk 0.28.0 milestone: xdg popups fixed. The compositor previously aborted on the first real popup (unconstrain before `xdg_surface.initialized`); positioning now happens on map/reposition, grab popups take keyboard focus on map and restore the parent on destroy, and wlroots pointer grabs are honoured (clicking the panel dismisses without activating it). Verified with a GTK4 MenuButton/Popover: render, item selection, Escape, outside click. App 0.0.53 debug 0e2a2f6035a1 built and installed; repos pushed. Also fixed notification cards (`self.app` missing) and added persisted Do Not Disturb earlier in the session.
- **2026-12-14 02:48** — Build: debug 0.0.54 e9bce496c1f6
- **2026-12-14 02:48** — reichdesk 0.28.1: configurable desktop icon size (ui.conf 28–56, Settings spin 32–52) applied live on SIGHUP; verified 56/32. App 0.0.54 debug e9bce496c1f6 built and installed; repos pushed.
- **2026-12-14 02:58** — Build: debug 0.0.55 1bea8d42e8db
- **2026-12-14 02:58** — reichdesk 0.28.2: keyboard navigation for the compositor window menu (Up/Down wrap, Enter/Space activate, Escape close, first row pre-selected). Verified sticky Move via Down×2+Enter and Minimize via Down+Enter. App 0.0.55 debug 1bea8d42e8db built and installed; repos pushed.
- **2026-12-14 03:06** — Build: release 0.0.55 4ee27cc98339
- **2026-12-14 03:10** — Signed release 0.0.55 cut at the user's request: app-release.apk sha256 4ee27cc98339 (CN=ReichArch), copied to /sdcard/Download/ReichArch-0.0.55.apk. Because the installed debug build uses the development key, also re-signed the release build with that key (ReichArch-0.0.55-release-compat.apk) and installed it in place: versionName 0.0.55, non-debuggable, MainActivity resumed, app data preserved. The proper release requires an uninstall first.
- **2026-12-14 03:28** — Workspace migration: moved all 8 project trees (476 MB) and the full opencode history (20 chats) from the Kali host into /home/reich/projects and ~/.local/share/opencode. Verified with sha256 manifests and opencode session export (all 20). Removed host trees with rm -rf --one-file-system; host /root/Projects and /root/opencode-discord now symlink into the rootfs. session.sh no longer binds host-projects (symlink alias) and creates /root aliases for old session paths. Updated STATE, AGENTS, DECISIONS ADR-042, CHANGELOG.
- **2026-12-13 22:30** — Switched into the rootfs environment: this OpenCode session now runs as reich with cwd /home/reich/projects. Final DB sync verified (20 sessions, all directory /home/reich/projects), aliases (/home/reich/host-projects, /root/Projects, /root/.local/share/opencode, /root/opencode-discord) resolve, all git repos clean at their pushed HEADs, gh credentials work inside the chroot. Android SDK/JDK/Gradle remain on the Kali host and are documented as the next toolchain task.
- **2026-12-14 03:36** — Toolchain migration: moved /root/android-sdk (SDK+NDK), /usr/lib/jvm (OpenJDK 25 JRE + 21 JDK) and /root/.gradle (Gradle 8.13 + 1.1G caches) into the rootfs; host paths are symlinks. Fixed the Debian JDK layout by moving /etc/java-2{1,5}-openjdk and adding /usr/bin/javac (java-21). Verified Gradle 8.13 and a full :app:assembleDebug BUILD SUCCESSFUL inside the chroot. Updated STATE/AGENTS/DECISIONS/CHANGELOG.
- **2026-12-14 03:40** — Build tooling: added scripts/paths.sh and made build.sh/release.sh write APKs to the mounted SD card (/sdcard or /mnt/sdcard) instead of assuming /sdcard, which does not exist inside the chroot. Syntax checked; committed and pushed.
- **2026-12-13 22:42** — Session now runs inside the chroot as reich (cwd /home/reich/projects). The server restart interrupted the final DB swap after it completed: 20 chats listed for /home/reich/projects, current session ses_d93127bfcffe6KR6gA4NCy7xtN intact. Verified /root aliases, shell-output path, JDK 21/25 + Gradle 8.13, gh push, and the in-chroot debug APK. Backup DBs retained; the host database is now stale.
- **2026-12-14 03:54** — reichdesk 0.28.3: desktop Shift+arrow rectangular range selection (fixed anchor, reversing shrinks), pure rect_range() helper + tests. Verified live via RFB: Shift+Down x2 selected aaa-ccc, Shift+Up shrank to aaa-bbb. Assets synced; .pyc artifacts untracked.
- **2026-12-14 04:05** — 0.0.56 debug built in-rootfs via Gradle (prebuilt libreichpty.so; build-native now keeps it when the NDK sysroot is incomplete). Installing over 0.0.55 release-compat to reset the terminal/WebView after low-memory churn.
- **2026-12-14 04:11** — 0.0.56 debug installed over 0.0.55 (adb streamed install, DEBUGGABLE, MainActivity resumed, data preserved). Diagnosed the input garble/app reload loop: only 136 MB RAM free, WebView renderer being killed; root cause was the inactive 'Java Root Explorer' Code tab auto-resuming its agent and rebuilding reich-root-explorer. Interrupted that session via POST /api/session/<id>/interrupt, killed the Gradle build/daemon, stopped the desktop stack and stale host service; available memory back to ~1 GB. Recommend closing unused tabs.
- **2026-12-14 04:23** — Terminal input: disabled IME autocorrect/spellcheck/autocomplete on xterm's hidden textarea, added enterkeyhint, deduped PTY resize events and debounced keyboard resize; added an explicit Enter key to the accessory bar. Loaded via the app's dev-UI override (no APK rebuild) and confirmed the page is used. Typing stress test arrived clean; Enter can still be consumed by IME composition, hence the button. Committed for the next build.
- **2026-12-14 04:27** — 0.0.57 debug built and installed in place; removed /data/data/com.reicharch/files/dev so the APK asset is authoritative. Logcat confirms onPageFinished file:///android_asset/terminal/index.html; versionName 0.0.57 DEBUGGABLE, terminal entered, TUI resumed, ~1.3 GB available.
- **2026-12-14 04:44** — reichdesk 0.28.4: xdg popups re-constrain on parent move/resize; unconstrain box translated to toplevel space, per-popup idle coalescing. Verified with a GTK4 popover at the right edge and while Alt+dragging the parent. App 0.0.58 debug adds the in-app image viewer (🖼): 3-column gallery from ~/Pictures/ReichArch, /tmp/opencode and /data/local/reicharch, newest capture first, pinch/pan full view; verified 60 images. Timestamps on curated copies now preserved with cp -p.
- **2026-12-14 04:49** — App 0.0.59 debug: image viewer swipe left/right + arrow buttons + n/total counter, full-screen refresh pause, newest-30-per-source copy limit. Built/installed in place; swipe and buttons verified.
- **2026-12-14 04:52** — reichdesk 0.28.5: Always on Top in the X11 window menu (sticky stacking, MRU re-raise, keyboard row). Verified with two pcmanfm windows: on-top stayed above the focused window; toggle-off brought the focused window forward. Asset synced; live rootfs runs 0.28.5.
- **2026-12-14 05:05** — App 0.0.61 debug: terminal PgUp/PgDn accessory keys; TUI backlog replay skipped and a SIGWINCH toggle forces a clean repaint after WebView reloads (fixes scrambled TUI). reichdesk 0.28.6: Move to Workspace 1..4 in the X11 window menu, current workspace marked; off-by-one in the 0-based mapping caught and fixed. Verified move to WS2, switch, marker, and return to WS1.
- **2026-12-14 05:09** — reichdesk 0.28.7: window edge snapping while moving (workarea + visible windows, closest per axis, 10px). Verified via IPC geometry: x=600 to Projects' edge, x=680 right, x=0 left, y=400 bottom. IPC window lines now carry x/y/w/h. Asset synced; live rootfs 0.28.7.
- **2026-12-14 05:15** — reichdesk 0.28.8: resize-edge snapping for grabbed left/right/top/bottom edges (workarea + windows, closest per axis, opposite edge preserved, min re-applied). Verified via IPC: workarea 1280x770, right 1090 (foot), bottom 695. Asset synced; live rootfs 0.28.8.
- **2026-12-14 05:24** — reichdesk 0.28.9: plain edge-drag resizing for server-decorated X11 windows (6px left/right/bottom + corners, buttons prioritized, max/fullscreen excluded). Verified via IPC: bottom-right 603x403, left edge snapped to 190/413, bottom 573. Terminal scroll confirmed: OpenCode's documented transcript scroll keys are PageUp/PageDown, which the 0.0.61 accessory bar sends.
- **2026-12-14 05:31** — reichdesk 0.28.10: desktop Home/End (visual grid order, Shift extends range), type-ahead (case-folded prefix, 900ms buffer, pointer reset), and the missing `.icon.focus` CSS restored. Verified via RFB screenshots: Home→Projects, End→charlie, b→bravo, c→charlie. Test icons removed; asset synced.
- **2026-12-14 05:35** — reichdesk 0.28.11: desktop New Folder action (unique Untitled Folder N, select + rename card, rename entry select-all). Verified creation/renaming to `demo`, icon at (0,1), JSON persistence, and placement pruning after removal. Test folders cleaned; JSON back to Projects only.
- **2026-12-14 05:36** — App 0.0.62 debug built/installed in place; bundles reichdesk 0.28.11 assets (compositor 0.28.9 + desktop 0.28.11). versionName 0.0.62, TUI resumed; APK and live rootfs assets now match.
- **2026-12-14 05:40** — reichdesk 0.28.12: desktop .desktop launcher icons (app name/icon, NoDisplay/Hidden filter, double-click launch; Terminal=true via foot; Gio launch otherwise; Exec field codes + Path). Verified Foot Test window, Gio/Terminal marker files, hidden entry absent. Test launchers/markers removed; placements pruned.
- **2026-12-14 05:58** — App 0.0.63 installed: image viewer contain-fit (1280x800 in 1468x581, scale 0.726; zoom relative to fit; double-tap toggles) and bundles reichdesk 0.28.13 (notification history/UI), 0.28.12 (desktop launchers) and 0.28.9 (compositor). Notification history verified: bell/count, persisted card, Clear, DND suppression with history, normal cards after DND off.
- **2026-12-14 06:09** — reichdesk 0.28.14: sticky windows (Always on Visible Workspace) honored by view_sync/focus/top-visible, explicit workspace move unsticks; taskbar refresh signature now includes workspace+sticky (fixed a stale taskbar after moving/unstickying). Verified sticky on WS2 + taskbar, unstick removed both, returned on WS1. App 0.0.64 debug bundles 0.28.14; image-fit debug log removed; installed. Docs and assets synced.
- **2026-12-14 06:22** — App 0.0.65: gallery loading spinner (indeterminate ProgressBar + 'Loading images…') during the first scan. reichdesk 0.28.15: taskbar right-click Always on Top/Visible Workspace with state-aware labels and ontop/sticky IPC; verified on foot/pcmanfm tabs. App 0.0.66 bundles 0.28.15; installed.
- **2026-12-14 08:01** — Native desktop + hacker identity + Win7 Start menu. reichdesk 0.29.0: reich-display (screencopy frames + virtual input on 5901) replaces wayvnc/RFB; 0.30.0: Start orb/menu, terminal logo concept, purple/black/green theme; 0.30.1: compact non-dimming menu with ✕/Escape/outside/orb close and keyboard fix, plus input-drain ordering in reich-display; 0.30.2: chosen terminal logo + circular orb. App 0.0.71 debug (versionCode 271, sha256 87aef5d5b78de155) installed. Verified through the app: native frames, menu open/close paths, typing filters the menu, Escape, theme, launcher icon; three-finger downward toggle verified in the page via CDP DOM touches. GitHub push blocked by a Ubiquiti UDR self-signed certificate on the network; local commits/tags are intact.
- **2026-12-14 08:16** — reichdesk 0.30.3: ReichArch purple/green icon theme (folder/home/terminal/file-manager/gear/refresh/exit/power/grid/search; SVG + 48/256 fallbacks) with GTK3/4 dark settings; verified Start-menu Places and desktop icons. App 0.0.72 debug (versionCode 272, sha256 87b9a412f3119167) bundles the theme in Bootstrap (index + ten SVGs + GTK settings, icon cache, home ownership); installed. Repos pushed.
- **2026-12-14 08:37** — Critical pointer freeze fixed (reichdesk 0.30.4): CSD headerbar drags request a move after the press was delivered; the grab release was swallowed, leaving `pointer_down` stuck and the implicit pointer grab active (keyboard worked, clicks did nothing). The grab now delivers the release, decrements the count, refreshes focus, swallows menu-commit releases, and a physical-button mask/watchdog drops stale grabs. Verified by dragging Settings and foot CSD bars directly and through the app, then clicking tabs and the orb. App 0.0.73 debug (versionCode 273, sha256 a39b2cd0d8206834) bundles the fixed compositor; installed. Repos pushed.
- **2026-12-14 09:04** — Cursors and window snapping (reichdesk 0.30.5/app 0.0.75): Adwaita xcursor manager + seat request_set_cursor, client I-beam/hand cursors, X11 edge resize arrows and fleur titlebar, screencopy overlay cursor, 30fps forced motion frames (measured ~25fps at 156Hz input). Drag-to-edge snapping: top=maximize, left/right=half; titlebar double-click verified for X11 and CSD. App requests Android pointer capture (system arrow hidden; relative motion/buttons/scroll) and shows the compositor cursor; verified `pointer capture true` and I-beam over the terminal. Debug APK installed. Repos pushed.
- **2026-12-14 09:29** — Phone-sized desktop and mouse freedom (reichdesk 0.30.6/app 0.0.77): output 1534x720 fills the app view (no letterbox); cursor overlay is app-controlled (protocol type 8), default off so the Android pointer can leave; bottom-right compact M/KB/✕ overlay no longer covers the panel; opt-in M mode composites real cursors; scroll during capture fixed. Verified desktop size/greeting, no default capture, opt-in I-beam/capture state, overlay placement. Repos pushed.
- **2026-12-14 10:01** — Runtime output sizing (reichdesk 0.30.7/app 0.0.79): REICHDESK_OUTPUT + IPC `output WxH` resize the headless output, clamp windows/refill maximized/cursor, repaint; reich-display forwards viewer type 7; app sends its surface size and handles live frame-size changes without reconnect. Verified 1534→1280→1534 via grim, app letterbox on the external 1280 output, and reconnect restoring 1534. Debug APK installed; repos pushed.
- **2026-12-14 10:24** — Visual theme fix (reichdesk 0.30.8/app 0.0.80): GTK theme/font now come from dconf (Adwaita+prefer-dark, ReichArch icons, JetBrains Mono 12) seeded at session start; foot CSD titlebar/palette themed via foot.ini; unmapped X11 helper decor no longer paints a stray titlebar at the output origin (view hidden until map); removed wallpaper scanline overlay + horizon line; UI font 15px, panel 40px; stale session-bus detection. Verified Pcmanfm/foot dark + readable, icons, no stray strip, double-click maximize/restore. Debug APK built/installed; pushed.\n- **2026-12-14 10:50** — Wayland server-side decorations (reichdesk 0.30.9/app 0.0.81): zxdg_decoration_manager_v1 forces SERVER_SIDE (deferred until the xdg surface is initialized); content subtree offset by DECOR_HEIGHT, popups included; titlebar drag/edge resize/double-click/menu/edge snap work for Wayland; opaque per-window background fixes cell-rounded transparent gaps and hit-testing; override-redirect windows excluded. Verified on foot + X11 Pcmanfm. Debug APK built/installed; repos pushed.\n- **2026-12-14 11:06** — Desktop audio (reichdesk 0.31.0/app 0.0.83): PipeWire/WirePlumber/pipewire-pulse + null sink reich_sink (Android owns ALSA), default sink + PULSE env; reich-audio captures the monitor and serves S16LE 48k stereo on :5902; app plays via AudioTrack with lifecycle start/stop. Verified helper hello/stream and an active AudioTrack on device. Debug APK installed; repos pushed.\n- **2026-12-14 11:15** — Fix apps launched from the desktop crashing (reichdesk 0.31.1/app 0.0.84): the panel/desktop's GTK4 layer-shell LD_PRELOAD leaked into GTK3 apps (Firefox aborted with 'gdk_display_manager_get() was called before gtk_init()'). reich_apps.launch()/start menu sanitize the child env; reich-shell/desktop/bg drop LD_PRELOAD at startup. Verified Firefox 162 launches from the Start menu and paints. Debug APK installed; pushed.\n- **2026-12-14 13:06** — Drag and drop (reichdesk 0.31.3/app 0.0.88): compositor accepts pointer drags (wlr_seat_start_pointer_drag), renders drag icons, tracks drop focus, removes teardown listeners (avoided wlroots assertions); desktop accepts text/uri-list drops and copies into ~/Desktop. Engrampa drag-out uses XdndDirectSave (X11-only, upstream #423) so it cannot drop onto a Wayland desktop; verified drag start/icon/offer delivery and clean rejection. Debug APK installed; pushed.\n- **2026-12-14 13:10** — Output-resize relayout (reichdesk 0.31.4/app 0.0.89): layer-shell surfaces (panel, background, desktop icons) are reconfigured with the new output size, so portrait/landscape rotations move the panel to the bottom and fill the screen. Verified 720x1534 portrait via IPC then restored 1534x720. Debug APK built/installed; pushed.\n- **2026-12-14 15:32** — C Start menu (reichdesk 0.32.0/app 0.0.90): startmenu/reich-start.c (GTK4 + gtk4-layer-shell) resident daemon with socket toggle; Python panel sends toggle only; same look/behavior (search, keyboard, places, power, Escape/leave/focus-loss close). Measured ~15 ms steady toggle, ~35 ms start-button click→frame, ~15 ms close. Also killed a runaway root fuser on the PCM device (85% CPU for 14h) that contributed to freezes. Debug APK installed; pushed.\n- **2026-12-15 16:06** — Removed the NetHunter/Kali dependency: Bootstrap.provisionOpencode no longer probes /data/local/nhsystem; migrated root SSH keys, gh config, shell history, runelite-automation and RuneLite settings into the rootfs; deleted /data/local/nhsystem (13.6 GB) after unmounting its children. Free space 3.9 GB -> 18 GB; session, binder and pm verified healthy. App 0.0.91.
- **2026-12-15 16:33** — Incident + fix: the 2026-12-15 NetHunter removal broke every terminal because nhsystem/kali-arm64/dev and dev/pts were shared:2/shared:3 peers of Android's /dev and /dev/pts, so unmounting them propagated and removed Android's /dev/pts (crash buffer: java.lang.RuntimeException: Cannot open /dev/ptmx in com.termux and com.offsec.nhterm; ReichArch reported it as a session start error). mount --make-private returns EPERM on those mounts and mounting a devpts on the shared bind also propagates. App 0.0.92: Chroot.unmountScript() is a no-op (it used to umount dev/pts/shm/dev/proc/sys on Stop), mountSetup() mounts proc/sys/dev/sdcard once with mountinfo guards and never stacks devpts/tmpfs on the existing /dev/pts or /dev/shm; session.sh mirrors it; new SessionScript hash-stamps /data/local/reicharch/session.sh so an old copy cannot reintroduce it; Paths.VERSION now reads BuildConfig.VERSION_NAME (was stuck at 0.0.26). Verified in the chroot: python pty.openpty -> /dev/pts/2, chroot script -> tty ok. App 0.0.93: removed 11 stacked /sdcard binds (master:49, safe), left one at /mnt/sdcard and added /sdcard -> mnt/sdcard; read/write as reich ok. Removed the reinstalled nhsystem data with new scripts/purge-tree.py (skips mount points by st_dev): 32115 files, 0 errors, 2.4 s, free space 18 -> 19.2 GB; its 9 mount stubs remain attached and harmless (a reboot clears them), Android /dev, PTYs and the four NetHunter apps intact. Docs corrected: STATE, AGENTS, CHANGELOG, OS-STATUS, ADR-044.
- **2026-12-15 16:46** — 0.0.94: fixed the misleading restart state seen after pressing Restart on 0.0.93. Closing a session for a restart fires onExit after the replacement is registered, so MainActivity painted '[shell exited immediately: 1]' + the root hint into the terminal of the new live session, and 'quick' used the shared STARTS map that the new session had already overwritten. onExit now ignores sessions that were closed/replaced (SESSIONS.remove(id, s) == false), the startedAt time lives on SessionCallback, and STARTS is gone. Verified on device: launched 0.0.94, tapped Shell, logcat shows 'starting shell session 80x24' with no exit, reichsh pid alive, code tab PTY alive (first pty data 266 bytes); killed the orphaned pre-restart opencode TUI so only one client holds the session.
- **2026-12-15 17:12** — App 0.0.95 / reichdesk 0.32.1: desktop text input/IME. reich-comp's new compositor/textinput.c exposes zwp_text_input_manager_v3 + zwp_input_method_manager_v2, sends enter/leave on keyboard focus, forwards surrounding_text/content_type/change_cause to the input method, and applies commit_string/preedit/delete + done back to the focused text input. reich-display is now the input method (display/textinput.c) tracking the done() serial; wire protocol gained type 9 (<=12 UTF-8 bytes per message) and type 10 (delete before/after) with US-keycode/Backspace fallback when no text-input field is focused. Vendored input-method-unstable-v2.xml because wayland-protocols 1.50 only ships v1; fixed signature after wlroots rejected done(serial) and emits commit with NULL data. Android DesktopActivity now diffs the EditText against what was sent and streams UTF-8 inserts/deletes through the bridge; backspace button uses type 10. Verified with a GTK4 Gtk.Entry: 'Hello, ', 'héllo wörld ✓' and delete arrived exactly, logs clean; binaries installed in the live rootfs and copied to bootstrap assets. Both APK 0.0.95 (sha256 7574c5ce79e9517d) and desktop binaries installed.
- **2026-12-15 17:25** — App 0.0.96 / reichdesk 0.32.2: compositor-rendered cursor, verified server-side decorations, terminal search. wlroots 0.20 scene output does not composite software cursors (screencopy overlay_cursor had no effect), so new compositor/cursor.c draws the pointer as a topmost scene node: xcursor theme images loaded via wlr_xcursor_manager into a custom wlr_buffer, client wl_pointer.set_cursor surfaces via wlr_scene_surface, positioned at cursor-hotspot and raised above menus on shape changes. Verified in raw bridge frames: arrow appears at 500,250 and 1000,600 and moves. Also moved text-input enter after keyboard enter (fixes foot ime::enter warning). xdg-decoration already forces SERVER_SIDE and is confirmed active for foot (screenshot shows decor.c mint buttons/titlebar, not foot CSD). App: removed local touch ring/cursorOverlay usage, M now only toggles Android pointer capture; terminal gained scrollback search using vendored @xterm/addon-search 0.16.0 (MIT) with Find bar, count, next/prev, Escape/Ctrl+Shift+F, highlighted matches, plus Home/End keys; xterm allowProposedApi needed for search decorations. Verified search via WebView CDP: 'Android' -> 1/2 -> 2/2 -> 1/2, 3 decorations, closes clean. APK 0.0.96 sha256 4beb6ad7813fe5c1 installed; reich-comp refreshed in rootfs and bootstrap assets.
- **2026-12-15 17:31** — 0.0.97 / reichdesk 0.32.3: fixed desktop clicks doing nothing. The topmost cursor scene buffer added in 0.32.2 was returned by wlr_scene_node_at() at the pointer position, so surface_at() returned no surface and pointer focus was NULL; windows and the panel received no motion/buttons. cursor.c now sets point_accepts_input to a callback returning false on both the theme cursor buffer and client-cursor wlr_scene_surface buffers, so hit-testing falls through to the surface underneath. Verified with a GTK4 Button mapped under reich-comp: bridge click at 700,330 fired clicked; cursor still renders/moves. reich-comp installed live, copied to bootstrap assets, APK 0.0.97 sha256 aa324a23b9af3ec4 installed.
