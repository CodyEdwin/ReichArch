# HANDOFF — ReichArch (state before reboot)

## Current state (2026-12-13 ~04:35)

- 0.2.0 debug build installed (`/sdcard/Download/ReichArch-0.2.0-debug.apk`).
- `session.sh` reverted to the **known-good** config: bind `/dev` + `/dev/pts`,
  nested `script` PTY, direct `exec` commands. It works in a clean mount
  namespace (verified: banner, prompt, `tty=/dev/pts/N`, opencode).
- This boot's mount namespace was polluted by PTY/mount experiments, so the
  running app cannot allocate a clean PTY (`script: ... No such device`).
  **Reboot once more**, then launch the app without any mount surgery.
- 0.2.0 release APK is corrupt/partial; rebuild with `scripts/release.sh`
  after reboot.

## Post-reboot checklist

1. Launch the app. Shell tab should start with a prompt and working `tty`.
2. Do **not** run `nsenter`/`mount`/`umount` on `/dev`, `/dev/pts`, `/dev/binderfs`.
3. Test: `＋` new tab (`~/projects`), resume list from `/`, rename, close,
   Paste/Copy, links.
4. Build the release APK (`scripts/release.sh`), verify with `apksigner`.
5. Continue with the OS itself (base packages, services, userland).

## Earlier notes

During work on 0.2.0 the app's PTY/devpts handling led to mount surgery in the
global namespace. Android's binderfs ended up with no `binder` device node, so
new processes (including `am`) cannot start. **Reboot the phone** to restore
binder; all data in `/data` and the Kali rootfs persists.

This happened a second time after the first reboot. Working theory: binding all
of `/dev` into the chroot also carries Android's `binderfs` submount into the
mounted tree, and repeated mounts/propagation leave an empty binderfs stacked
over the real one. Mitigation now in the tree:

- `session.sh` binds **individual device nodes** (`null zero full random urandom
  tty`, plus `/dev/pts` and `/dev/ptmx`) instead of all of `/dev`, and guards
  every mount with `is_mounted`.
- `session.sh mounts` mounts only (used before the opencode session listing).
- `opencodeSessions` reuses `session.sh mounts` instead of inline `/dev` mounts.

After the next reboot, install the freshly built APK **before** opening the
new-tab sheet (the installed pre-reboot APK still has the old inline mounts).

Do not run `nsenter ... umount/mount` on `/dev`, `/dev/pts` or `/dev/binderfs`
again.

## What is installed / built

- App `com.reicharch`, debug build **0.2.0** installed
  (`/sdcard/Download/ReichArch-0.1.0-debug.apk` is the 0.2.0 debug APK; the
  filename still says 0.1.0).
- Release keystore generated at `app/reicharch-release.keystore`
  (gitignored; password `reicharch-release`).
- `scripts/release.sh` builds and copies `ReichArch-0.2.0.apk` (not yet run
  successfully end-to-end).
- Source: `/root/Projects/reicharch` (Kali). Rootfs:
  `/data/local/reicharch/rootfs`. Session script (hot-editable):
  `/data/local/reicharch/session.sh`.

## Done in 0.2.0

- Multiple **Code tabs** (dynamic ids `code-*`), each with its own PTY,
  directory and optional opencode `--session` id.
- New-tab sheet: directory field, presets (Home / Projects / Host projects /
  SD card) and a **Resume** list populated from
  `opencode session list --format json`.
- Rename (long-press/double-click tab) and close (×) for code tabs.
- Workspace: `~/projects` (writable, owned by reich) and
  `~/host-projects` (bind of the Kali `Projects` tree).
- **Paste** / **Copy** buttons (clipboard bridge).
- `term.refresh()` auto-repaint after replay/tab switch (fixes half-drawn TUIs).
- Saved tab state in localStorage; foreground service keeps sessions alive.
- opencode auto-provisioning in Bootstrap: local binary first, else downloads
  `@opencode/cli-linux-arm64` from npm and installs to `/usr/local/bin`.
- tty/`stty` fixed via a nested PTY (`script`) in the chroot.
- Release config: versionCode 200, versionName 0.2.0, release signing,
  monochrome notification icon.

## After reboot — verify / finish

1. **Binder/PTY health**: launch the app; Shell tab should start.
2. If `forkpty failed` persists, check `/dev/pts` is devpts and
   `/dev/binderfs` has `binder`.
3. Test the tab features: `＋` → new tab in `~/projects`, resume list from `/`
   (the pre-reboot session), rename, close.
4. Run `scripts/release.sh` and install `ReichArch-0.2.0.apk`.
5. Update `scripts/build.sh` output name to use 0.2.0.
6. Optional: add a `PTY`/binder health check to the session script.
7. Next big goal: build the actual OS (base packages, services/userland),
   desktop later.

## Resume this conversation

The Kali opencode session DB is at `/root/.local/share/opencode/opencode.db`.
After reboot, in `/root/Projects/reicharch`:

```sh
opencode session list            # find the session
opencode --session <session-id>  # or just `opencode` and pick it
```
