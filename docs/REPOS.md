# Repositories

ReichArch is split into focused projects. Each has its own `AGENTS.md`,
`CHANGELOG.md`, tests and source tree; each is modular where it makes sense.

| Project | Repository | Vendored into ReichArch at |
| --- | --- | --- |
| **ReichArch** (app + OS glue) | https://github.com/CodyEdwin/ReichArch | — |
| **rls** (ls with icons) | https://github.com/CodyEdwin/rls | `app/src/main/assets/bootstrap/rls` |
| **rsh** (shell + language) | https://github.com/CodyEdwin/rsh | `app/src/main/assets/bootstrap/reichsh` |
| **reich-aur** (AUR helper) | https://github.com/CodyEdwin/reich-aur | `app/src/main/assets/bootstrap/reich-aur` |
| **reichdesk** (Wayland desktop + viewer) | https://github.com/CodyEdwin/reichdesk | `app/src/main/assets/bootstrap/reichdesk`, `.../reichdesk-ws` |
| **reichide** (native C/GTK4 + Java-engine IDE) | https://github.com/CodyEdwin/reichide | desktop application (installed separately; not vendored) |
| **reich-os** (system tools) | https://github.com/CodyEdwin/reich-os | `app/src/main/assets/bootstrap/{reich,reich-firstboot,reich-services,reich-snapshot,reich-init,session.sh,profile.sh}`, `scripts/build-rootfs.sh` |

## Policy

- The standalone repositories are **canonical**. Changes land there first,
  with tests and a CHANGELOG entry, then get synced into ReichArch.
- Every project keeps an `AGENTS.md` describing architecture, build/test
  commands, release history and roadmap.
- Prefer small modules and comments over monoliths. `rsh` and `reich-aur` are
  already packages (`rsh/lang.py` + prompt/repl/cli; `reich_aur/core.py` + cli).
- `rls` is intentionally a single zero-dependency script (installability), but
  its functions are separated by concern.

## Sync

Current vendored copies are snapshots. Until a generated single-file sync is
scripted, port upstream changes by hand and note them in `LEDGER.md`. The
`rsh`/`reich-aur` packages are expected to replace their vendored single-file
copies in a future release (install `lib/<pkg>` + launcher).
