#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
chmod +x "$ROOT/tools/validate_commit.sh" "$ROOT/.githooks/commit-msg" "$ROOT/.githooks/pre-commit" "$ROOT/.githooks/pre-push" 2>/dev/null || true

if [ -x "$ROOT/.githooks/commit-msg" ] && [ -x "$ROOT/.githooks/pre-commit" ] && [ -x "$ROOT/.githooks/pre-push" ]; then
    git -C "$ROOT" config core.hooksPath .githooks
    echo "Installed strict Obscura git hooks (core.hooksPath = .githooks)."
else
    # Shared/FUSE mounts strip +x bits; install thin executable wrappers on POSIX $HOME
    WRAPPER_DIR="$HOME/.config/obscura-githooks"
    BASH_BIN="$(command -v bash)"
    mkdir -p "$WRAPPER_DIR"
    for hook in commit-msg pre-commit pre-push; do
        cat > "$WRAPPER_DIR/$hook" <<EOF
#!$BASH_BIN
exec "$BASH_BIN" "$ROOT/.githooks/$hook" "\$@"
EOF
        chmod +x "$WRAPPER_DIR/$hook"
    done
    git -C "$ROOT" config core.hooksPath "$WRAPPER_DIR"
    echo "Installed strict Obscura git hooks via POSIX wrappers (core.hooksPath = $WRAPPER_DIR)."
fi
