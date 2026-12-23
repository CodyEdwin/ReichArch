# Changelog

Only the last version component increments (0.0.1, 0.0.2, ...).

## 0.0.112

- Request `WebView.RENDERER_PRIORITY_IMPORTANT` for the attached WebView so
  Android prefers keeping the renderer alive under memory pressure; the
  `onRenderProcessGone` recovery from 0.0.111 remains the fallback when lmkd
  still kills it.
- Debug-only build.

## 0.0.111

- **Stop random app restarts when Android kills the WebView renderer.**
  Under memory pressure lmkd killed the isolated WebView renderer, and
  `WebViewClient`'s default `onRenderProcessGone` response killed the whole
  `com.reicharch` process (exit reason SIGNALED/9), destroying every PTY and
  making the app appear to restart randomly. `MainActivity` now overrides
  `onRenderProcessGone`, returns `true`, and rebuilds the WebView while keeping
  the foreground service, PTYs and opencode sessions alive. Verified by
  SIGKILLing the live renderer: app PID stayed alive, WebView recreated, Code
  tab remained active/focused and keyboard returned.
- **Reverted harmful lmkd persist overrides.** The old `scripts/lmk-tune.sh`
  values (`persist.lmk.*_min_adj=1000`, disabled Moto/minfree/heaviest
  strategies) made lmkd kill foreground apps/launcher/IME in a chain. Removed
  every override live and rewrote `scripts/lmk-tune.sh` to delete them and
  reload lmkd stock settings without stopping lmkd.
- **OpenCode tab stays active/focused on launch and return.** Tab state is now
  mirrored to Android SharedPreferences (`tabState`/`saveTabState`) and restored
  if WebView storage is unavailable; invalid/missing active tab prefers the last
  Code tab over Shell; tab buttons are removed from keyboard focus; and opening
  the app/returning to it focuses the active terminal and shows the keyboard.
- **Clipboard works with opencode.** xterm.js now handles OSC 52 clipboard
  writes (including OpenCode copy commands) and queries by bridging to Android's
  clipboard; the Paste button uses `term.paste()` so bracketed paste/multiline
  paste works with OpenCode's TUI.
- **Links open from opencode.** Added `/usr/local/bin/xdg-open` helper (synced
  from the APK on app start/fresh install) that spools http/https/mailto URLs;
  the root watchdog launches Android `ACTION_VIEW` intents. Verified a URL from
  the chroot opened in Cromite with query string intact and the app came back
  focused.
- Added `OpenUrlHelperTest` (xdg-open queueing/scheme filtering/quoting) plus
  existing GalleryIndex tests; 10 unit tests pass.
- Debug-only build.

## 0.0.110

- **Gallery now searches nested folders recursively.** The in-app image viewer
  scans `~/Pictures/ReichArch` and all of `/tmp/opencode` at any depth (plus
  top-level `/data/local/reicharch` screenshots) with a NUL-delimited root-shell
  manifest, so images in nested folders such as `/tmp/opencode/preview/` or
  `/tmp/opencode/release-v0.2.x/` appear in the gallery. It supports png, jpg,
  jpeg, webp, gif, bmp, heic and heif.
- **On-demand caching with collision-free keys.** Cache files are named from a
  SHA-256 prefix of the canonical source path, so same-named images in different
  subfolders no longer overwrite each other. Visible thumbnails and full-screen
  selections are copied atomically (`.part` + `mv`) through a small worker batch;
  all recursive entries appear in the grid immediately and load as scrolled.
  Legacy `rN_*` cache entries are cleaned up once.
- Added JUnit tests for manifest parsing, nested scanning, cache keys, quoting
  and atomic copy behaviour (`GalleryIndexTest`, 6 tests).
- Debug-only build.

## 0.0.109

- **Stop the app process being killed by Android's low-memory killer.**
  Under memory pressure (for example while several chroot C++ test builds are
  compiling in background sessions), `lowmemorykiller` killed the foreground
  `com.reicharch` process repeatedly (exit-info reason LOW_MEMORY, RSS
  50–258 MB, load average ~28 on a 3.6 GB device). `ReichService.protectProcess()`
  now starts a tiny root watchdog via KernelSU `su` that restores
  `/proc/<pid>/oom_score_adj` to `-900` every second while the app process is
  alive (exiting automatically when it dies), because Android's OomAdjuster
  otherwise rewrites the score during lifecycle changes. Called from
  `MainActivity.onCreate()` and `ReichService.onCreate()/onStartCommand()`.
- **Reverted lmkd-stop boot hooks after bootloop/lag incident.** Stopping
  `lmkd` entirely (post-fs-data/service.d scripts + KernelSU module) broke
  boot: system_server blocks retrying `lmkd` connections and boot animation
  never completes; while running, no memory reclaim caused severe swap thrash
  under heavy chroot clang builds. Removed `reich_no_lmk_kill`, service.d and
  post-fs-data.d scripts, guard watchdogs and persisted override props; lmkd
  runs normally again. Safe alternative: `scripts/lmk-tune.sh` only sets
  `persist.lmk.*` victim thresholds to 1000 and disables moto/heaviest/minfree
  strategies, leaving lmkd running to reclaim cached apps while protecting
  foreground/FGS processes.
- Debug-only build.

## 0.0.108

- **Fix duplicated/shuffled characters when typing in Code tabs on Android
  soft keyboards.** xterm.js's hidden textarea relies on both a keyCode-229
  textarea-diff fallback and composition/input events; WebView/Gboard can
  deliver both for the same keystroke, racing each other into the PTY. The
  terminal asset now owns Android IME input with capture-phase listeners on
  the terminal wrapper (running before xterm's target listeners), buffers
  composition and sends only the committed text once, maps soft-keyboard
  delete/forward-delete/newline input, and disables xterm's keyCode-229 diff
  fallback. Hardware keydown shortcuts still go through xterm.js.
- Debug-only build.

## 0.0.107

- **Fix Shell/Code tabs dying with `script: failed to create pseudo-terminal:
  No such device` after a reboot.** Since 0.0.93 the bootstrap bound Android's
  `/dev` with a plain bind and assumed `/dev/pts` and `/dev/shm` came with it.
  A plain bind carries only the `/dev` tmpfs, not its submounts; before the
  reboot the old devpts mount was still around, but a fresh boot left the
  chroot without a devpts in its mount namespace, so opening `/dev/ptmx`
  failed with `ENODEV` and every session exited immediately. `session.sh` and
  `Chroot.mountSetup()` now mount private instances (`devpts -o
  newinstance,ptmxmode=0666,mode=0620,gid=5` at `$R/dev/pts`, tmpfs
  `mode=1777` at `$R/dev/shm`) when those paths are plain directories and the
  containing mount is not shared (`shared:` in mountinfo). A slave/private
  mount cannot propagate into Android's namespace, so Android's own shared
  `/dev/pts` and `/dev/shm` are never over-mounted or unmounted.
- Debug-only build.

## 0.0.106

- **Initial maximize honoured at xdg map time (reichdesk 0.32.9).** GTK apps
  that call `gtk_window_maximize()` before presenting are now mapped with the
  pending maximized/fullscreen state applied, instead of dropping the request
  and leaving the titlebar maximize button out of sync. Also adds
  `view_decor()` for safe per-kind decoration lookup in titlebar hit-testing.
- Refreshed `bootstrap/reich-comp`.
- Debug-only build.

## 0.0.105

- **Desktop menus stay usable after closing (reichdesk 0.32.8).** Fixed an
  `reich-comp` xdg-popup configure loop: popup commits re-ran positioner
  constraints, scheduling a configure on every commit and flooding GTK menus
  with configure/ack/commit cycles. Placement (every commit) and constraint
  scheduling (initial/map/parent move/reposition only) are now separate, so
  GTK menus reopen reliably after closing (including closing by clicking the
  desktop) across File/Edit/View/Java/Gradle/Help.
- Refreshed `bootstrap/reich-comp`.
- Debug-only build.

## 0.0.104

- **Desktop freeze fix (reichdesk 0.32.7).** GTK4 tooltips and `Gtk.Popover`
  on a wlr-layer-shell surface create a parentless xdg popup; `reich-comp`
  ignores it and GTK then blocks its main loop waiting for a configure, so
  hovering panel/tray/desktop controls could freeze the panel (Start menu no
  longer opened) or the desktop layer permanently. Removed tooltips from
  `reich-shell`, `reich_tray`, `reich-desktop` and `reich-start`; the Start
  menu power `GtkPopover` is now a layer-shell card. Added a regression guard
  (`reichdesk/tests/layer_shell_test.py`).
- Refreshed `bootstrap/reich-shell`, `bootstrap/reich-desktop`,
  `bootstrap/reich_tray.py` and `bootstrap/reich-start`.
- Debug-only build.

## 0.0.103

- **Retractable bottom-right desktop controls.** The M / KB / ✕ desktop
  overlay is hidden by default. Moving the pointer (mouse or touch) into a
  48 dp hot corner at the absolute bottom-right of the desktop pops it up in
  that corner (6 dp inset so a corner click does not land on ✕). Mouse leave
  hides it immediately; touch gestures auto-hide after 3 s and reset the
  corner latch so the next corner tap reopens it. Showing the overlay during
  mouse capture releases Android pointer capture so the mouse can press the
  controls; mouse capture auto-resumes on the next desktop movement.
  Pure `CornerHotspot` transition/geometry helper keeps detection testable.
- Debug-only build.

## 0.0.102

- **Fix OpenCode chat scrolling after Activity/WebView recreation.** The
  persistent PTY kept running opencode, but the fresh xterm lost the TUI's
  one-time DECSET modes (alternate screen, mouse reporting, SGR mouse,
  bracketed paste), so redraw showed the chat in normal scrollback with no
  touch wheel handling. Code terminals now re-assert those modes before
  replay/redraw; swipe scrolling continues to work after recreation.

## 0.0.101

- **Touch scrolling in the OpenCode chat panel.** Full-screen TUIs enable
  terminal mouse reporting + the alternate screen; xterm.js disables touch
  scrollback in that state, so swiping over the OpenCode chat did nothing.
  The terminal page now tracks mouse/SGR modes from PTY output and translates
  vertical one-finger swipes into SGR wheel events at the touched cell, so
  swipe up/down scrolls the OpenCode transcript. Normal-shell scrollback keeps
  xterm's native touch handling.
- Debug-only build.

## 0.0.100

- **Settings → Input: mouse-wheel scroll direction.** Choose Normal
  (traditional: wheel up scrolls up) or Natural (Apple macOS style), stored as
  `scroll_direction` in the desktop `ui.conf` (default Normal), with a live
  Apply via SIGUSR1 to reich-display (reichdesk 0.32.6).
- Refreshed `bootstrap/reich-display`, `bootstrap/reich-settings` and
  `bootstrap/reich_ui.py`.
- Debug-only build.

## 0.0.99

- **Minimize and maximize buttons on GTK client-side titlebars.** The GNOME
  gsettings schema default for `button-layout` is `appmenu:close`, so GTK
  CSD headerbars (pcmanfm, Firefox, Eclipse, ...) only showed an X.
  `reichdesk` now writes `appmenu:minimize,maximize,close` to dconf at session
  start and the GTK3/GTK4 settings assets set
  `gtk-decoration-layout=menu:minimize,maximize,close` (reichdesk 0.32.5).
  Verified pcmanfm/Firefox/Eclipse headerbars show all three buttons and
  maximize/minimize clicks work. Restart already-running apps to pick it up.
- Refreshed `bootstrap/reichdesk`, `bootstrap/gtk3-settings.ini`,
  `bootstrap/gtk4-settings.ini`.
- Debug-only build.

## 0.0.98

- **Eclipse runs again; workspace chooser sized correctly and splash has no
  titlebar.** `pcmanfm.desktop` no longer forces `GDK_BACKEND=x11`: that env
  leaked to every app opened from the file manager, so Eclipse ran on
  XWayland. pcmanfm now runs natively on Wayland (dark CSD) and Eclipse uses
  its Wayland backend (workspace chooser 900x620, main IDE window opens;
  Launch clicked through the bridge, verified).
- For apps that still use XWayland, reichdesk 0.32.4 fixes compositor-side
  sizing: X11 `ConfigureRequest` sizes are honored before and after map
  (SWT's 200x200 placeholder → 1011x384 chooser), and unmanaged window types
  (splash, menus, docks, tooltips, notifications) get no titlebar/taskbar.
  X11 Eclipse splash is borderless; bootstrap `reich-comp` refreshed.
- Debug-only build.

## 0.0.97

- **Fix: clicking the desktop did nothing after the cursor change.** The
  compositor's new topmost cursor node was returned by hit-testing instead of
  the window/panel under it, so pointer focus was NULL; cursor buffers now
  reject input (reichdesk 0.32.3). Verified with a GTK4 button click through
  the bridge; clickable desktop restored.
- Debug-only build.

## 0.0.96

- **Compositor-drawn cursor in the desktop.** reichdesk 0.32.2 renders the
  pointer (theme/client cursor shapes + hotspot) into every desktop frame, so
  the app no longer draws its local touch ring and no longer needs the
  cursor-overlay message; the M button now only toggles Android relative
  pointer capture. Verified on the bridge: the arrow is present in captured
  frames at the requested coordinates and moves.
- **Terminal scrollback search.** New Find bar (Find button in the key bar or
  Ctrl+Shift+F) with match count, next/previous wrapping, Escape/✕ close and
  highlighted matches via the vendored xterm `addon-search` 0.16.0 (MIT).
  Verified in the WebView through CDP: "Android" finds 2 matches, next/prev
  move 1/2 ↔ 2/2, decorations are rendered and close resets the bar.
- **Key bar**: added Home / End; xterm now enables `allowProposedApi` for the
  search decorations; `bootstrap/reich-comp` refreshed.
- Debug-only build.

## 0.0.95

- **Desktop text input / IME.** reich-comp now provides text-input-v3 and
  input-method-v2 (reichdesk 0.32.1); reich-display acts as the input method
  and the desktop keyboard bar sends the IME field's diff (UTF-8 text and
  deletes) to the focused field. Non-ASCII and soft-keyboard composition work
  in GTK/foot/Wayland clients; clients without text-input-v3 keep the US
  keycode path. Verified against a GTK4 entry with `héllo wörld ✓`.
- Desktop binary assets refreshed (`bootstrap/reich-comp`,
  `bootstrap/reich-display`).
- Debug-only build.

## 0.0.94

- **Restart no longer makes a live tab look broken.** Closing a session for a
  Restart fires its exit callback after the replacement session exists, so the
  terminal printed "[shell exited immediately: 1]" above the new prompt (and the
  "grant root access" hint) even though the new shell was running. Exits of
  sessions that were deliberately closed or replaced are now ignored, and the
  "exited immediately" window is measured from each session's own start time
  instead of a shared map that the replacement had already overwritten.
- Debug-only build.

## 0.0.93

- **SD card is usable inside the chroot.** `/sdcard` is bind-mounted at
  `/mnt/sdcard` once and exposed as `/sdcard` (symlink) so Android's usual path
  works for shell tools and apps; read/write as user `reich` verified.
- The old bootstrap re-bound `/sdcard` on every session start, leaving 11
  stacked mounts over `/mnt/sdcard`; the `mountinfo` guard keeps exactly one.
- Debug-only build.

## 0.0.92

- **Fixed terminal start-up when Android's shared mounts are involved.** The
  chroot used to bind `/dev/pts` from Android and unmount `/dev`, `/dev/pts`,
  `/dev/shm`, `/proc` and `/sys` on Stop. Those mounts are peers of Android's
  own (`shared:2`, `shared:3`, …) and `MS_PRIVATE` is denied, so the unmount
  propagated and removed Android's `/dev/pts`; every `forkpty` then failed
  with "Cannot open /dev/ptmx" (this is what broke the Shell and OpenCode tabs
  right after the NetHunter rootfs was removed).
- The session bootstrap now mounts `/proc`, `/sys`, `/dev` and `/sdcard` once,
  guards every mount with a `mountinfo` check, never stacks devpts/tmpfs on an
  existing `/dev/pts`/`/dev/shm`, and never unmounts. `Chroot.unmountScript()`
  is a no-op for the same reason.
- `SessionScript` keeps the hot-editable `/data/local/reicharch/session.sh` in
  sync with the APK asset (hash-stamped, hand edits preserved), so an old copy
  cannot reintroduce the shared-mount code.
- `Paths.VERSION` now reads `BuildConfig.VERSION_NAME`; the reported version
  had been stuck at `0.0.26` for 65 builds.
- Debug-only build.

## 0.0.91

- **Removed the NetHunter/Kali dependency.** Bootstrap no longer probes the
  Kali opencode binary; the only local source is the staged copy under
  `Paths.ROOT`, otherwise it downloads the npm tarball.
- The Kali rootfs (`/data/local/nhsystem`, 13.6 GB) was deleted on the device
  after migrating root SSH keys, gh config, shell history, the
  `runelite-automation` repo and RuneLite settings into the ReichArch rootfs.
  Free space rose from 3.9 GB to 18 GB, but unmounting the rootfs's child
  mounts also removed Android's `/dev/pts`, breaking every terminal app; the
  rootfs was reinstalled and the safe removal is pending (see 0.0.92).
- Debug-only build.

## 0.0.90

- **Faster Start menu**: the Start menu is now a resident C GTK4 daemon
  (`reich-start`, socket-driven) instead of a Python widget rebuilt in the
  panel. Steady-state open is ~15 ms (full click→frame ~35 ms); same look,
  search, keyboard navigation and close behavior.
- Bootstrap installs `reich-start` and the updated panel/session scripts.
- Debug-only build.

## 0.0.89

- Portrait/landscape rotations now relayout the desktop: the panel moves to
  the bottom and the background/icon layer resize with the output instead of
  keeping the previous geometry.
- Bootstrap compositor synced with reichdesk 0.31.4.
- Debug-only build.

## 0.0.88

- **Drag and drop onto the desktop**: the compositor now accepts client drags,
  shows the drag icon and routes drops; the desktop icon layer accepts
  standard file drops (`text/uri-list`) and copies files/folders into
  `~/Desktop`, refreshing the icons.
- Limit: Engrampa drags out with `XdndDirectSave` (X11-only), so it cannot
  drop onto a Wayland desktop (upstream Engrampa issue #423). Extract to the
  desktop or drag from Thunar/Pcmanfm instead.
- Bootstrap assets synced with reichdesk 0.31.3 (compositor, desktop layer).
- Debug-only build.

## 0.0.87

- **Fix: mouse wheel scrolling did nothing in Firefox** (and other clients
  that ignore continuous-only axis events). Wheel input now sends discrete
  wheel notches (48 px per notch) alongside the continuous axis; touch and
  two-finger scrolling stay continuous. High-resolution wheels that report
  fractional values fall back to one notch. Firefox, foot and GTK scroll.
- Bootstrap assets synced with reichdesk 0.31.2 (display bridge, session
  script).
- Debug-only build.

## 0.0.84

- **Fix: Firefox (and other GTK3 apps) launched from the desktop crashed.**
  The panel's GTK4 layer-shell `LD_PRELOAD` leaked into launched apps; they
  aborted with `gdk_display_manager_get() was called before gtk_init()` and
  never appeared. The Start menu/launcher now launch with a sanitized
  environment and the host scripts drop the preload after startup.
- Bootstrap assets synced with reichdesk 0.31.1 (panel, desktop icons,
  background, app discovery).
- Debug-only build.

## 0.0.83

- **Desktop audio playback.** The app connects to the session's `reich-audio`
  helper (127.0.0.1:5902) and plays the stream through an AudioTrack
  (48 kHz stereo S16). Starts/stops with the desktop activity and retries
  quietly while the session boots; Android's media volume controls it.
- Bootstrap installs the `reich-audio` helper and the updated session script
  (PipeWire null sink `reich_sink`, default sink, PULSE env).
- Debug-only build.

## 0.0.81

- Wayland apps now use the desktop's **server-side titlebar**: consistent
  themed decorations with drag, edge resize, right-click window menu,
  double-click maximize/restore and drag-to-edge snapping (foot verified).
- Window backgrounds are opaque and fully clickable even when a client rounds
  its surface (foot) or keeps transparent margins; no wallpaper bleed-through.
- Synced bootstrap assets with reichdesk 0.30.9 (compositor).
- Debug-only build.

## 0.0.80

- **Consistent dark windows.** GTK apps are now dark with the ReichArch
  purple/green icons (GTK reads theme/font from dconf; the desktop seeds
  Adwaita + prefer-dark + the UI font at session start). The terminal
  (foot) gets a dark theme-matched CSD titlebar instead of the white default,
  a larger font, and a green prompt.
- **No glitchy wallpaper banding**: the 1px/3px scanline overlay and the teal
  horizon line are gone; smooth purple gradient.
- **No stray titlebar**: unmapped X11 helper windows no longer paint a
  duplicate titlebar strip across the top of the screen.
- Larger default desktop font (15px) and panel (40px) for phone readability.
- Bootstrap assets synced with reichdesk 0.30.8 (compositor, reich-bg,
  reichdesk, reich_ui, foot.ini, icon index, gtk settings, profile/bashrc).

## 0.0.79

- Dynamic desktop resolution: the viewer sends its surface size to the
  compositor on connect/window-size changes, so the desktop fills any phone or
  tablet instead of a compile-time size.
- Live frame-size changes are handled without reconnecting: the bitmap and
  buffers are rebuilt and the view relayouts (external resize 1280x720 tested;
  reconnect restores the surface size).
- Debug-only build.

## 0.0.77

- Phone-sized desktop: the compositor output is 1534x720, so the viewer shows
  the full desktop with no letterbox.
- Mouse freedom by default: cursor/pointer capture is opt-in via the compact
  **M** button at the bottom-right (touch to toggle). Off = Android's pointer
  behaves normally and can leave the viewer; on = Android's pointer is hidden
  (when capture is granted) and the composited desktop cursor with real shapes
  is shown.
- The Android overlay (M / KB / ✕) moved to the bottom-right and compacted so
  it no longer covers the desktop panel.
- Fixed scroll forwarding while pointer capture is active; relative motion,
  buttons and wheel share one path. Debug-only build.

## 0.0.75

- Full desktop cursors: the compositor renders the real cursor (Adwaita theme,
  client I-beam/hand cursors, resize arrows, 4-way move) into the native frames.
- Windows-style snapping: drag a window to the top edge to maximize, left/right
  edges for half-screen; titlebar double-click maximizes/restores. X11 and CSD
  windows verified.
- The viewer requests Android pointer capture so the system arrow is hidden and
  the composite cursor is authoritative; relative mouse motion, buttons and
  scroll are forwarded. Falls back to absolute hover if capture is refused.
- Frames are capped at ~30 fps while the cursor moves.
- Debug-only build.

## 0.0.74

- Bundles reichdesk 0.30.4: fixes the global pointer freeze after dragging a
  client-side-decorated window (Settings/GTK headerbar, foot CSD titlebar).
  The compositor now delivers the grab's release, decrements `pointer_down`,
  and has a physical-button guard/watchdog. Verified direct and through the
  app.
- Debug-only build.

## 0.0.72

- Bootstrap installs the ReichArch purple/green icon theme (index + ten SVG
  icons) and the GTK3/GTK4 dark + icon-theme settings, then refreshes the icon
  cache and fixes home ownership. Fresh installs now match the live theme.
- Debug-only build.

## 0.0.71

- New terminal mark (chosen direction): purple terminal window with a green
  `>_` prompt, used as the Start orb, Start-menu avatar and Android launcher
  icon (circular orb variant included).
- Start menu: no background dim, compact card, reliable close via ✕, Escape,
  click/pointer leave, focus loss and the orb; keyboard input now focuses the
  menu before it is mapped.
- reich-display: write frames after draining input and drain pending input on a
  failed write, so a key sent on a short-lived connection is not lost.
- Debug-only build.

## 0.0.70

- Hacker-style retro theme: black/deep-purple surfaces with purple and
  phosphor-green accents across the panel, taskbar, window titlebars, menus,
  launcher, Start menu, notifications, wallpaper (glow + scanlines + horizon)
  and Settings. The desktop accent default is now `#7b2cbf`.
- Terminal tab matches the theme (black/purple/green bar, keys, progress and
  xterm palette); Android status/navigation bars are near-black.
- Start menu is hosted by the panel process (created once, hidden/shown) so the
  orb always opens it; the standalone `reich-start` wrapper reuses the same
  `reich_start_menu` module.
- Three-finger downward swipe in the terminal toggles the Esc/Tab accessory
  bar (refits the terminal).
- Debug-only build.

## 0.0.69

- Retro purple/black/green ReichArch logo (`assets/logo` in reichdesk):
  start-orb icon, Start menu branding and the Android launcher icon.
- Windows 7-style Start menu (`reich-start`) opened from the panel orb; the
  Apps button and brand label are gone. Shared .desktop scanning now lives in
  `lib/reich_apps.py` (used by reich-launch and reich-start).
- OpenCode tab: a three-finger downward swipe toggles the Esc/Tab accessory
  bar; the terminal refits to the reclaimed space.
- Removed the dead RFB viewer classes; the native bridge is the only desktop
  transport. Bootstrap installs reich-start, reich_apps.py and the logo PNGs.
- Debug-only build.

## 0.0.68

- Fix: input is written by a dedicated thread; Android blocks socket writes on
  the UI thread (NetworkOnMainThreadException killed the viewer on the first
  hardware key event).
- Bundles `reich-display` and the session script in the bootstrap assets so
  fresh installs get the native bridge; `Bootstrap` installs the binary 0755.

## 0.0.67

- Native desktop viewer: replaces RFB/wayvnc with the raw frame + input bridge
  (`reich-display`, TCP 5901). Whole BGRA frames, damage-driven capture, an
  outbox that never lets a slow viewer block input, and reconnect support.
- Input: touch (drag = left drag, long press = right click, two-finger drag =
  scroll), Bluetooth/USB mouse hover, buttons and scroll, and hardware keyboard
  keycodes with explicit XKB modifier masks (Shift/Ctrl/Alt/Super).
- Debug-only build.

## 0.0.66

- Bundles reichdesk 0.28.15: taskbar right-click on-top/sticky entries with
  state-aware labels and IPC commands.
- Debug-only build.

## 0.0.65

- Image viewer: an indeterminate spinner with "Loading images…" shows during the
  first gallery scan/copy instead of a blank, seemingly stuck screen.
- Debug-only build.

## 0.0.64

- Bundles reichdesk 0.28.14: sticky windows ("Always on Visible Workspace")
  and the taskbar workspace/sticky refresh fix.
- Debug-only build.

## 0.0.63

- Image viewer: full-screen images now contain-fit the window (centred,
  whole image visible) with zoom/pan relative to the fit scale; a double tap
  toggles between fit and 2x.
- Bundles reichdesk 0.28.13 (notification history) and 0.28.12 (desktop
  launchers).
- Debug-only build.

## 0.0.62

- Debug build bundling reichdesk 0.28.11: workspace move, move/resize/edge-drag
  snapping and resizing, desktop Home/End, type-ahead, visible focus ring, and
  New Folder. Assets now match the live rootfs.
- Debug-only build.

## 0.0.61

- Terminal: PgUp/PgDn keys in the accessory bar; TUI sessions no longer replay
  a truncated raw backlog after a WebView reload (it left the alternate screen
  mangled), and receive a short SIGWINCH toggle to force a clean repaint.
- Debug-only build.

## 0.0.60

- Debug build bundling reichdesk 0.28.5 (Always on Top in the X11 window menu)
  and the 0.28.4 popup parent-move fix.
- Debug-only build.

## 0.0.59

- Image viewer navigation: swipe left/right (or use the ‹ › buttons) to move
  between images, with a "n / total" counter. Full-screen list refresh pauses
  while viewing so indices stay stable. The gallery copies only the newest 30
  images per source on each poll.
- Debug-only build.

## 0.0.58

- **In-app image viewer**: a 🖼 button in the terminal bar opens a 3-column
  gallery of recent screenshots from `~/Pictures/ReichArch`, `/tmp/opencode`
  and `/data/local/reicharch`. It refreshes every 2.5 s via a short root-shell
  copy, samples thumbnails, and opens a pinch/pan/double-tap full-screen view.
- Debug-only build.

## 0.0.57

- Debug build with the terminal input hardening baked into the APK: IME
  autocorrect/spellcheck/autocomplete off on the textarea, one PTY resize per
  grid change, debounced keyboard resize, and an explicit **↵** key.
- Debug-only build; installed in place over 0.0.56.

## 0.0.56

- Debug build on the migrated rootfs: synced reichdesk 0.28.3 (Shift+arrow
  desktop range selection), the in-rootfs projects/OpenCode history and the
  moved SDK/JDK/Gradle toolchain.
- Debug-only build; installed in place over the 0.0.55 release-compat (same
  development signing key).

## Unreleased

- Moved all project trees and the complete OpenCode history into the rootfs.
  `session.sh` no longer bind-mounts the Kali `Projects` tree; `host-projects`
  is a symlink, and `/root/Projects` / `/root/opencode-discord` are compatibility
  symlinks. All 20 chats were remapped to `/home/reich/projects` and verified
  with `opencode session export`.
- Moved the Android SDK/NDK, JDK and Gradle caches into the rootfs and verified
  a full debug APK build there (`./gradlew :app:assembleDebug`, BUILD
  SUCCESSFUL). Host paths are symlinks; build inside the chroot.
- `scripts/build.sh` and `scripts/release.sh` now use `scripts/paths.sh` to
  find the SD card (`/sdcard` or `/mnt/sdcard`), so in-chroot builds land where
  the app can install them.
- Synced reichdesk 0.28.3: Shift+arrow rectangular range selection on the
  desktop (unit-tested model helper; grow/shrink verified live).
- Synced reichdesk 0.28.4: xdg popups re-constrain when their parent window
  moves or resizes (translated toplevel-space box, coalesced idle).
- Synced reichdesk 0.28.5: Always on Top in the X11 window menu, with sticky
  stacking and keyboard navigation.
- Synced reichdesk 0.28.6: Move to Workspace 1..4 from the X11 window menu,
  with the current workspace marked.
- Synced reichdesk 0.28.7: window edge snapping to the workarea and adjacent
  windows while moving; IPC window snapshots include geometry.
- Synced reichdesk 0.28.8: resize-edge snapping to the workarea and adjacent
  windows, preserving the opposite edge.
- Synced reichdesk 0.28.9: plain edge-drag resizing for X11 server-decorated
  windows (6 px borders, corners, titlebar buttons keep priority).
- Synced reichdesk 0.28.10: desktop Home/End, type-ahead, and the restored
  visible keyboard focus ring.
- Synced reichdesk 0.28.11: desktop New Folder action with auto-rename and
  select-all.
- Synced reichdesk 0.28.12: .desktop launcher icons on the desktop with
  NoDisplay filtering and Terminal/Exec handling.
- Synced reichdesk 0.28.13: panel notification history bell with persistence,
  Clear, and DND synchronization.
- Synced reichdesk 0.28.14: sticky windows (Always on Visible Workspace) and
  the taskbar workspace/sticky refresh fix.
- Synced reichdesk 0.28.15: taskbar on-top/sticky entries, state-aware labels,
  and the `ontop`/`sticky` IPC commands.
- Terminal input hardening: disable Android IME autocorrect/spellcheck/
  autocomplete composition on the hidden textarea, dedupe PTY resize
  notifications (one per actual grid change), debounce keyboard resize, and add
  an explicit **↵** key to the accessory bar. Verified through the dev-UI
  override without reinstalling.

## 0.0.55

- Signed **release** APK cut on request: `app-release.apk`
  (sha256 4ee27cc98339, CN=ReichArch). A second copy signed with the
  development key (`ReichArch-0.0.55-release-compat.apk`) allows an in-place
  update over the installed debug app without losing app data; both are in
  `/sdcard/Download`.

- Synced reichdesk 0.28.2: keyboard navigation for the X11 window menu
  (arrows/Enter/Escape, first-row selection).
- Debug-only build.

## 0.0.54

- Synced reichdesk 0.28.1: configurable desktop icon size with live SIGHUP.
- Debug-only build.

## 0.0.53

- Synced reichdesk 0.28.0: working xdg popups (no pre-init configure crash),
  popup keyboard focus/restore and wlroots pointer grabs honoured; verified
  with a GTK4 MenuButton/Popover.
- Debug-only build.

## 0.0.52

- Synced reichdesk 0.27.3: Settings → Autostart list with user-override
  toggles (system files untouched).
- Debug-only build.

## 0.0.51

- Synced reichdesk 0.27.2: desktop arrow-key focus navigation with a visible
  focus ring, Space/Enter/F2 targeting, case-folded focus order.
- Debug-only build.

## 0.0.50

- Synced reichdesk 0.27.1: window menu Move/Resize as sticky grabs
  (click-to-commit, Escape restores), workarea-clamped moves and resizes.
- Debug-only build.

## 0.0.49

- Synced reichdesk 0.27.0: compositor modifier-state fix (Ctrl/Shift now reach
  clients; modifiers sent on keyboard enter), desktop ON_DEMAND keyboard focus
  with Ctrl+click/Ctrl+A/Delete/F2/Escape.
- Debug-only build.

## 0.0.48

- Synced reichdesk 0.26.0: desktop drag-to-folder for single and multi
  selections, plus a read-only per-icon Properties card.
- Debug-only build.

## 0.0.47

- Synced reichdesk 0.25.0: configurable top/bottom panel (Settings dropdown,
  compositor workarea, desktop grid reservation, menus above a bottom panel,
  live switch via panel re-exec); override-redirect X11 decor fix; calendar/
  session card auto-hide.
- Debug-only build.

## 0.0.46

- Synced reichdesk 0.24.0: desktop rubber-band multi-select, group drag with
  collision fallback, multi-item trash and Select All; absolute pointer drag
  tracking.
- Debug-only build.

## 0.0.45

- Synced reichdesk 0.23.0: XDG autostart support (`~/.config/autostart` and
  `/etc/xdg/autostart`, user override, Hidden/OnlyShowIn/Terminal handling).
- Debug-only build.

## 0.0.44

- Synced reichdesk 0.22.0: compositor-rendered window menu
  (Maximize/Restore/Minimize/Close) on X11 titlebars, left-button-only
  titlebar controls, and forced XWayland pcmanfm for server-side decorations.
- Bootstrap installs the pcmanfm `.desktop` override and the refreshed
  `reich-comp` binary.
- Debug-only build.

## 0.0.43

- Synced reichdesk 0.21.0: panel clock calendar popup and taskbar right-click
  window menu (Activate/Maximize·Restore/Minimize/Close); refreshed
  `reich-comp` with the minimize/togglemax IPC commands.
- Debug-only build.

## 0.0.42

- Synced reichdesk 0.20.0: desktop icon grid with persisted drag/swap,
  per-icon Open/Rename/Trash menu, Arrange by Name, and a grid model module.
- Bootstrap now installs `reich_desktop_model.py` and the `reich-comp` binary,
  so upgrades carry the compositor's implicit pointer grab and layer-unmap
  focus fixes.
- Debug-only build.

## 0.0.41

- Synced reichdesk 0.19.0: tray right-click dbusmenu popups as layer cards
  (icons, toggles, separators, nested submenus, action events; rebuilt per
  open).
- Debug-only build.

## 0.0.40

- Desktop auto-start: opening the desktop probes 127.0.0.1:5900 and, when it
  is down, applies the chroot mounts and runs `reichdesk start` detached as the
  `reich` user; the RFB view retries (1.5 s, up to 20 attempts) while the
  compositor and wayvnc come up.
- Synced reichdesk 0.18.1: terminal starts in `$HOME`; `session.sh` mounts a
  private devpts when the chroot's `ptmx` is missing, fixing `foot: failed to
  open PTY` after an app-side start.
- Debug-only build.

## 0.0.39

- Synced reichdesk 0.18.0: configurable panel height (Settings spin, live shell
  resize, compositor workarea).
- Debug-only build.

## 0.0.38

- Synced reichdesk 0.17.0: desktop right-click menu (layer-shell) and layered
  session menu; crash guards retained.
- Debug-only build.

## 0.0.37

- Synced reichdesk 0.16.1: layer-shell session menu and parentless-popup crash
  guard; desktop context-menu popover removed.
- Debug-only build.

## 0.0.36

- Synced reichdesk 0.16.0: transparent desktop icon layer (`reich-desktop`)
  with double-click launch, started by the session; settings reload includes
  it. Bootstrap installs the new script.
- Debug-only build.

## 0.0.35

- Synced reichdesk 0.14.0: StatusNotifier (SNI) system tray module and panel
  tray box. Bootstrap installs `reich_tray.py` with the shared config library.
- Debug-only build.

## 0.0.34

- Synced reichdesk 0.13.1: session client logs live in the user runtime dir
  (no stale `/tmp` permission failures).
- Debug-only build (bootstrap session script).

## 0.0.33

- Synced reichdesk 0.13.0: `reichdesk start|restart` now runs our `reich-comp`
  desktop by default (WM, titlebars, taskbar, notifications, settings,
  XWayland). `REICHDESK_COMPOSITOR=sway` keeps the old session as a fallback.
- Debug-only build (bootstrap session script).

## 0.0.32

- Synced reichdesk 0.12.0: settings app (`reich-settings`), shared
  `reich_ui.py` config library, full-width notification host, session bus,
  show-desktop/session panel actions, fullscreen.
- Bootstrap installs `reich_ui.py` under `/usr/local/lib/reichdesk`, the
  settings app and its `.desktop` entry, alongside the updated panel scripts.
- Debug-only build.

## 0.0.31

- Synced reichdesk 0.11.0: X11 server-side titlebars (renderer lives in the
  compositor, not shipped in the APK) and the JetBrains Mono Nerd Font policy
  in the panel/launcher/session defaults.
- Bootstrap now installs the bundled JetBrains Mono Nerd Font into the rootfs
  fontconfig tree and refreshes the cache, so GTK/cairo desktop clients use the
  same font as the terminal.
- Debug-only build (app code: Bootstrap font provisioning).

## 0.0.30

- Synced the reichdesk 0.8.0 panel: `reich-shell` now reads window/workspace
  state from `reich-comp` over its Unix socket and renders a taskbar (activate
  with left click, close with middle click) plus real workspace buttons, with
  a sway fallback. Full-width panel. App code unchanged.
- Debug-only build.

## 0.0.29

- Synced the reichdesk 0.6.0 session script: `reich-comp` now runs XWayland
  and the session exports `DISPLAY`, so pcmanfm and other X11 apps launched
  from the panel work. App code unchanged.
- Debug-only build.

## 0.0.28

- **Hardware Enter/Tab/Esc/Backspace fixed on the desktop**: control keys are
  mapped before Android's Unicode fallback. `getUnicodeChar()` returns LF for
  Enter, 0x09 for Tab and 0x08 for Backspace; wayvnc drops those as invalid
  keysyms, so only printable characters worked. They now send 0xff0d/0xff09/
  0xff08/0xff1b (plus keypad Enter and forward-delete).
- **No more green focus stroke**: `DesktopView` disables Android's default
  focus highlight, which wrapped the whole desktop screen.
- **Terminal focus restored on resume**: returning from the desktop no longer
  leaves focus on the toolbar button (which swallowed Enter in the app's
  terminal); the active terminal is re-focused via `window.reichFocus`.
- Debug-only build.

## 0.0.27

- Synced the reichdesk 0.5.0 session script: `REICHDESK_COMPOSITOR=reich-comp`
  starts our wlroots compositor (panel, background, terminal, wayvnc) as an
  opt-in preview; sway remains the default.
- Debug-only build (bootstrap asset change; app code unchanged).

## 0.0.26

- **Our own launcher**: `reich-launch` (GTK4 layer-shell) scans `.desktop`
  files, filters, launches with Enter, closes with Esc; `Super+D` and the
  panel's Apps button. fuzzel no longer required.
- Fixed the native viewer's blank presentation: replaced SurfaceView/TextureView
  with a plain hardware-accelerated `View`; the desktop now displays.
- Debug-only build (no release).

## 0.0.21

- **Our own desktop shell**: `reich-shell` (GTK4 + `gtk4-layer-shell`) with
  sway workspaces, clock, battery and an Apps/fuzzel launcher.
- **Our own background**: `reich-bg` layer-shell gradient, replacing swaybg.
- Fixed wayvnc's grey capture by disabling wlroots direct scan-out
  (`WLR_SCENE_DISABLE_DIRECT_SCANOUT=1`).
- Sway keybindings (Super+Return/D/Q/F, workspaces 1–5), gaps and borders.
- Debug-only build per new policy; no signed release.

## 0.0.20

- The Android mouse pointer is visible again (removed the TYPE_NULL pointer
  icon); wayvnc `-r` still composites the compositor cursor.
- Verified `DesktopActivity` stays top-resumed with wayvnc `-r`.

## 0.0.19

- Fixed the desktop force-close: RFB pointer/key messages now go through a
  queued writer thread instead of the UI thread (`NetworkOnMainThreadException`
  on mouse hover).
- Verified: `DesktopActivity` stays top-resumed, touch/key input is accepted,
  and the SurfaceView renders at ~32 fps.

## 0.0.18

- Native desktop input: hardware mouse hover/left/middle/right/wheel, hardware
  keyboard, and a soft-keyboard bar (Esc, Tab, sticky Ctrl/Alt, Backspace,
  Enter, Send).
- wayvnc renders the remote cursor (`-r`).
- Desktop panel: swaybar with a custom `reichdesk-status` (clock + battery).
- `reichdesk-status` added to Bootstrap/rootfs provisioning.

## 0.0.17

- Native Wayland desktop viewer in the app: `DesktopActivity`, a Java RFB
  client over `SurfaceView`, launched by 🖥. No WebView/noVNC in the path.
- Desktop stack: headless **sway** + **wayvnc** (1280x800, foot, None auth,
  Raw, localhost) managed by `reichdesk start|stop|status`.
- `reichdesk-ws` (stdlib websocket↔VNC) + noVNC kept as a browser fallback.
- firstboot installs sway/wayvnc/foot; desktop scripts added to Bootstrap and
  the rootfs builder.
- **Java-only policy** recorded in every `AGENTS.md` (no Kotlin).

## 0.0.16

- Full terminal theming: 9 built-in themes + **251 base16 schemes** (generated
  from tinted-theming/base16-schemes), searchable picker, live editor for every
  UI and ANSI colour, custom theme save/delete, JSON import/export, cursor
  style/blink, persisted across restarts.
- Shell prompt uses ANSI palette indexes, so it follows the selected theme.
- rsh rc system: `/etc/rsh/rshrc`, `~/.rshrc`,
  `rc.d/*.rsh`; `alias`/`unalias`, `export`/`unset`, `source`, and live
  `prompt` settings. Firstboot installs system aliases and a user rc template.
- `scripts/gen-base16.py` regenerates the theme collection.

## 0.0.15

- `rls`: own ls with Nerd Font icons, colors, grid/long/tree; `ls`, `ll`, `la`,
  `lt` aliases; published at github.com/CodyEdwin/rls.
- The Shell tab now starts `reichsh` (bash remains available).
- ReichArch split into documented component repos (`rls`, `rsh`, `reich-aur`,
  `reich-os`), each with `AGENTS.md` + `CHANGELOG.md`; see `docs/REPOS.md`.
- Vendored `reich-aur` fixes: `.SRCINFO` keys are stripped, portable `vercmp`
  fallback for non-pacman hosts.

## 0.0.14

- `reichsh`: our interactive shell, running the new **rsh** language. Prompt
  engine (status, user@host, path, git branch/dirty, duration; right prompt
  with clock and battery), syntax highlighting, history autosuggestions,
  completion menu, and a status toolbar via prompt_toolkit.
- rsh language v0: `let`, `fn`, `if`/`for`/`while`, lists/maps, closures,
  interpolation, builtin + external pipelines (`where`, `each`, `map`, `sort`,
  `ls`, `cat`, `range`, `json`, `open`, `save`, ...), redirections and `;`.
- `rsh`/`reich sh` launchers; assets and firstboot wired; `python-prompt_toolkit`
  added to the default packages.
- bash remains the Shell tab default until rsh v1 (own parser + job control).

## 0.0.13

- `reich status`: one-screen overview (disk, pending pacman updates, AUR DB age,
  services/watchdog, last automatic snapshot, last home backup).
- Weekly AUR database refresh via `/etc/cron.d/reich-aur` (Sunday 04:15, run as
  user `reich`), plus `reich doctor` warns when the DB is older than 14 days.
- Evaluated syslog-ng and rejected it: its `/dev/log` socket would touch
  Android's global `/dev`; file-based logs + rotation remain the design.
- `reich help` updated with the new commands.

## 0.0.12

- AUR builds are unprivileged again: `fakeroot-tcp` is built from upstream
  source on first use (`--with-ipc=tcp`, installed under `/usr/local`), because
  Arch's fakeroot is SYSV-only and the kernel has no SYSV IPC.
- `reich-aur` verifies `fakeroot /bin/true` and uses normal `makepkg` as the
  user; the patched root build is only a fallback.
- Verified: `fakeroot /bin/true` succeeds, `makepkg` builds pfetch as `reich`,
  and `reich aur install pfetch` reinstalls it.

## 0.0.11

- `reich-aur`: paru-like AUR helper (`update`, `search`, `info`, `get`,
  `install`, `check`, `upgrade`, `stats`; aliases `-Ss -Si -S -G -Qua -Sua`)
  with a local SQLite database of 130,105 AUR packages (46 MB), imported from
  the metadata dump in 17s via `python-ijson`.
- Paru-style colored output (magenta `aur/`, bold names, green versions, dim
  vote/popularity) plus `Color` and `ILoveCandy` in `pacman.conf`.
- Builds work without fakeroot (impossible on Android): a private patched
  makepkg runs the packaging pass as root. Verified with `pfetch` 1.11.0-1.
- `reich aur ...` wrapper, doctor checks for ILoveCandy and the AUR DB, and
  `python-ijson` added to first-boot provisioning.

## 0.0.10

- `scripts/build-rootfs.sh`: reproducible rootfs builder (`--minimal` base,
  `--full` branding/user/packages, `--resume`, `--opencode`, `--dry-run`).
  Uses the live rootfs's pacman and keyring, with a private `/dev` runtime so
  gnupg works outside app sessions.
- Verified end-to-end: base 687 MB, full 1.1 GB with ReichArch branding,
  uid 1000 user, cron snapshot job, and the curated package set.

## 0.0.9

- Service watchdog: a detached loop restarts sshd/crond within 30s if they die
  (no init), shown in `reich services status` and `reich doctor`.
- Home backups: `reich backup` tars `/home/reich` (3.3 MB, excludes `.cache`
  and the `host-projects` bind), keeps 3, `reich restore-home` with confirmation.
- Snapshot listing includes home tarballs; doctor reports them.
- AUR helper + database added to the long-term roadmap (after reproducible
  builds).

## 0.0.8

- Standard networking tools: `iproute2` (`ip`, `ss`), `iputils` (`ping`),
  `bind` (`dig`), plus `curl`.
- Generated `en_US.UTF-8`; sessions export `LANG=en_US.UTF-8` and
  `/etc/locale.conf` is set (was `C.UTF-8` only).
- `reich doctor` checks the locale.
- `docs/OS-STATUS.md` gaps narrowed: networking and locale are now done.

## 0.0.7

- cronie is now part of the default package set and is supervised by
  `reich-services` alongside sshd.
- Daily snapshot job (`/etc/cron.d/reich-snapshot`, 03:30) plus an
  anacron-style catch-up check at session start; `reich snapshot auto` skips if
  a snapshot is younger than 20h.
- Snapshot retention split: newest 7 automatic, newest 5 manual/pre-upgrade.
- `reich doctor` reports crond and the last automatic snapshot.
- Added `docs/OS-STATUS.md`, a full-OS completeness audit with gap list.
- Fixed the snapshot lock so `reich snapshots` works as an unprivileged user.

## 0.0.6

- Session bootstrap now follows the phone's timezone (`persist.sys.timezone` →
  `/etc/localtime`, `/etc/timezone`) instead of running in UTC.
- `reich doctor` reports the active timezone.

## 0.0.5

- `reich doctor`: health checks for branding, user, `/dev` and `/dev/pts`, DNS,
  pacman database/keyring/lock, disk space, opencode, and sshd.
- `reich upgrade` (and alias `update`): snapshot `/etc` + package lists, run
  `pacman -Syu`, re-apply ReichArch branding, restart services.
- `reich snapshot|snapshots|restore`: `/etc` rollback points under
  `/var/backups/reich` (5 kept), typed confirmation before restore.
- `reich-services`: log rotation, `logs` command, uptime in status; status
  works without root.
- `reich info` shows pending update count; `reich doctor` and `reich upgrade`
  report `.pacnew` files.
- Deleted the old ALARM rootfs (`rootfs-old`) after the clean rootfs was
  verified.
- Fixed `reich projects` indentation and made root escalation consistent.

## 0.0.4

- Service supervisor without systemd: `reich-services` + sshd on
  `127.0.0.1:2222`, started per session.
- `reich services|ssh|ssh-passwd` helpers; SSH key login verified.
- Release keystore regenerated after the Projects incident (signature changed).

## 0.0.3

- ReichArch is now built from Arch packages (`pacman -r`) instead of the ALARM
  tarball: base + git/vim/htop/tmux/python/openssh/rsync, branded, user `reich`.
- Migrated opencode (binary, auth/DB) to the new rootfs; service moved to port
  49376.
- Previous rootfs kept at `/data/local/reicharch/rootfs-old` for rollback.

## 0.0.2

- First-boot OS provisioning: ReichArch branding (`/etc/os-release`, motd,
  issue), full system upgrade, curated packages (git, vim, htop, tmux, python,
  openssh, rsync, …), `reich setup` to re-run.
- DB-backed opencode session resume (chroot `sqlite3`, CLI fallback).
- Fixed fdsan double-close crash in `TerminalSession`.
- Fixed `ForegroundServiceStartNotAllowedException`: service starts from
  `onResume` and failures can no longer kill the process.

## 0.0.1

- Real Arch Linux ARM chroot on Android (KernelSU root), rootfs at
  `/data/local/reicharch/rootfs`.
- Native PTY (`forkpty`) with xterm.js UI and bundled JetBrains Mono Nerd Font.
- Unprivileged user `reich`; `doas` via suid tmpfs and a `sudo` shim.
- Shell tab plus dynamic Code tabs (directory + opencode session), rename/close,
  persisted state.
- opencode integration (TUI, login, model), provisioning from npm tarball.
- Paste/Copy, clickable links, full device-URL reconstruction for login.
- Foreground service, session persistence, scrollback replay, auto-repaint.
- Workspace: `~/projects`, `~/host-projects`.
- Resume picker reads opencode's session DB (`session_v2`) and starts
  `opencode --session <id>`.
- Project memory: AGENTS.md, STATE.md, LEDGER.md, docs/DECISIONS.md.
