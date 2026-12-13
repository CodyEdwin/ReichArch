# ReichArch login banner (sourced from /etc/profile.d)
if [ -n "$PS1" ]; then
    printf '\033[1;38;5;39mReichArch\033[0m \033[90mArch Linux ARM %s — "reich help" for commands\033[0m\n' "$(uname -m)"
    if [ "$PWD" = "/" ]; then
        cd "$HOME" 2>/dev/null || true
    fi
fi

# rls (our ls) in interactive shells
if command -v rls >/dev/null 2>&1; then
    alias ls='rls'
    alias ll='rls -l'
    alias la='rls -la'
    alias lt='rls --tree'
fi
