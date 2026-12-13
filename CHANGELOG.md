# Changelog

Only the last version component increments (0.0.1, 0.0.2, ...).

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
