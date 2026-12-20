# AGENTS.md — binding instructions for any AI working on ReichArch

This file is loaded automatically by OpenCode (and should be read by any other
agent). **Follow it before touching anything.**

## Read first (in this order)

1. `STATE.md` — current truth: paths, features, known issues, next steps.
2. The last ~60 lines of `LEDGER.md` — recent history and incidents.
3. `docs/DECISIONS.md` — why the architecture is what it is.
4. `README.md` — user-facing overview.
5. `CHANGELOG.md` — per-release summary.

## Language policy

- **JVM/Android code is Java only. Never Kotlin.** This is a hard user
  requirement for every project.
- Shell glue is POSIX sh or bash; tooling is Python 3 stdlib where practical.
- C/JNI only where the platform requires it (PTY, native viewer if needed).

## Quality bar

- **ALWAYS BE AS MODULAR AS POSSIBLE.** This is a standing user requirement for
  everything: split code by responsibility (transport, capture, input, state,
  rendering, UI), keep module interfaces small and explicit, prefer many small
  files over one large file, and make each piece independently testable. If a
  change starts blurring responsibilities, refactor before continuing. Do not
  ask again; apply this by default.
- **Correctness beats speed.** No dangling listeners/pointers, no unchecked
  allocations or file/socket operations, no unbounded loops, no reliance on
  undefined ordering.
- **Build clean.** Compile with warnings (`-Wall -Wextra` for C); fix warnings
  rather than silencing them. Run tests before claiming success.
- **No debug hacks in shipped paths.** Temporary diagnostics must be labelled
  and removed or gated; never leave snapshot/telemetry code in production
  behaviour without a reason.
- **State limitations explicitly.** If a milestone skips inputs, popups,
  multi-output, etc., write it in the code comment, README and STATE.
- **Small, reviewable changes.** Prefer a clean design over a clever one.

## Build policy

- **Build inside the chroot.** The SDK, JDK and Gradle caches live there
  (`/root/android-sdk`, `/usr/lib/jvm`, `~/.gradle`); `scripts/build.sh` pins
  `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64`. A full
  `:app:assembleDebug` was verified in the chroot on 2026-12-14. The host's
  copies are symlinks and its Java launcher is not usable through `/data`.
- **Debug builds only** while the user is actively developing. Do not run
  `scripts/release.sh`; build with `scripts/build.sh` and install the debug APK.
  Cut a signed release only when the user asks for one.

## Non-negotiable rules

- **Never edit or delete past `LEDGER.md` entries.** It is append-only.
- **After every change**, append an entry:
  ```sh
  ./scripts/note.sh "what changed and why (files, commands, results)"
  ```
- **If behaviour, paths, features, or limitations change**, update `STATE.md`
  in the same session.
- **If you make an architectural choice**, add an ADR to `docs/DECISIONS.md`.
- **If you cut a release**, update `CHANGELOG.md`.
- **Version policy** (see `../reichide/VERSIONING.md`, the shared ReichArch
  SemVer profile): `MAJOR.MINOR.PATCH` — PATCH for fixes/quality/docs only,
  MINOR (reset PATCH to 0) for a new user-visible capability or milestone,
  MAJOR for breaking user-visible changes or 1.0. Android `versionCode` stays
  monotonic (+1 per build) and is independent of the SemVer name. The app's
  `0.0.100` run is closing; the next feature milestone is `0.1.0`.
- **Record incidents** (data loss risks, broken boot, mount damage, reverts)
  in the ledger immediately, with what was tried and what fixed it.
- Prefer committing to git with a descriptive message. The ledger is for
  narrative; `git log` is the file-level truth.

## Component repositories

ReichArch vendors several standalone projects (`rls`, `rsh`, `reich-aur`,
`reich-os`). Those repositories are canonical: make changes there first, with
tests and a CHANGELOG entry, then sync the vendored copy here. Every project
must keep an `AGENTS.md` with architecture, build/test commands, history and
roadmap, and must stay modular (small modules, comments where the why matters).

## Hard safety constraints (learned the hard way)

- **Never `rm -rf` a directory that may contain mount points.** GNU rm descends
  into bind mounts. On 2026-12-13 deleting `rootfs-old` followed the
  `home/reich/host-projects` bind and wiped `/root/Projects` (mobilefps-*,
  copper-atlas, runelite-mobile). Unmount every child first, or use
  `rm -rf --one-file-system`. Prefer never binding host source trees into
  disposable roots.
- **Do not run `nsenter`, `mount`, `umount`, or `setns` against global
  `/dev`, `/dev/pts`, or `/dev/binderfs`.** Stacked binderfs mounts previously
  killed Android's binder, requiring device reboots.
- Rebooting the phone kills the agent's environment. Ask the user; never reboot
  on your own.
- The Android host namespace and the app's `su` namespace are different;
  mounts are not always shared. Verify inside the same namespace you will use.
- `pm`/`am` need binder. If binder nodes are missing (`/dev/binderfs` empty),
  stop and ask for a reboot; do not attempt to recreate binder devices.
- The rootfs is `/data/local/reicharch/rootfs`; do not delete it.
- **Everything now lives in the rootfs.** Project trees are
  `/home/reich/projects` and opencode history is
  `/home/reich/.local/share/opencode`. Never re-introduce a host bind for
  `/home/reich/host-projects` (it is a symlink alias).
- **NetHunter/Kali is optional and currently only a safety net.**
  `/data/local/nhsystem` was deleted on 2026-12-15, then reinstalled (~1.3 GB)
  because unmounting its child mounts broke Android's PTYs. ReichArch code must
  not add a path, probe, binary source or script that depends on it. To free
  the space again, delete **data only** with `scripts/purge-tree.py`
  (`reich-purge-tree` in the rootfs), which skips every mount point; never
  unmount them.
- **Never unmount or over-mount Android's shared mounts** (`/dev`, `/dev/pts`,
  `/dev/shm`, `/dev/binderfs`, `/sdcard`). Binds of them join the same peer
  group and `MS_PRIVATE` is denied (`EPERM`), so an unmount propagates and
  breaks PTY allocation (`Cannot open /dev/ptmx`) in every app. Mount the
  chroot's pseudo-filesystems once and leave them. A plain bind of `/dev` does
  **not** carry `/dev/pts` or `/dev/shm`; `session.sh` mounts private instances
  (devpts `newinstance`, tmpfs) on the rootfs paths when they are plain
  directories under a non-shared mount (slave/private), never over an existing
  mount and never under a `shared:` mount.
- On the Android host, `/data` is a symlink to `/proc/1/root/data`; `getcwd()`
  fails there for git/Python even after `cd`. Run git from inside the chroot.
- The release keystore (`app/reicharch-release.keystore`) is gitignored and
  must never be committed.

## Restarting the app (standing user rule)

- **Never leave the app killed after an install or restart.** After every
  `adb install -r` (which stops the app) or any time the app needs a restart,
  immediately bring it back to the foreground so it resumes this session and
  the user does not have to reopen it:
  `./scripts/restart-app.sh app/build/outputs/apk/debug/app-debug.apk`
  (or `./scripts/restart-app.sh` to just `am start -n
  com.reicharch/.app.MainActivity`). Verify the activity/tab is up (logcat
  `onCreate` / `first pty data`) before continuing.
- The app's own Restart button reuses the same Code session; the agent's
  `opencode serve --service` process outlives the activity, so this is safe.

## Verification before you finish

Run the checks relevant to your change (see `STATE.md` → "Verification"):

```sh
./scripts/build.sh                 # debug APK
./scripts/release.sh               # signed release (when needed)
# on-device smoke test:
#   launch app, Shell tab, tty, id, ls ~/projects
#   new tab, rename, close, Paste/Copy, links
```

Then append a ledger entry that includes the test result.

## Current known traps

- `opencode session list` filters by a project id and can return `[]` even when
  sessions exist in `~/.local/share/opencode/opencode.db` (`session_v2` table).
- Nested-PTY (`script`) gives a correct `tty`, but only with a clean mount
  namespace; polluted namespaces cause `script: ... No such device`.
- `toybox mount -o bind <file>` silently falls back to a loop device — use
  directory binds or `mknod`.
