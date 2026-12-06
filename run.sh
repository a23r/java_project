#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

resolve_maven() {
    # 1. Maven Wrapper in project root
    if [ -x "$SCRIPT_DIR/mvnw" ]; then
        printf '%s\n' "$SCRIPT_DIR/mvnw"
        return 0
    fi

    # 2. Maven on PATH
    if command -v mvn >/dev/null 2>&1; then
        command -v mvn
        return 0
    fi

    # 3. MAVEN_HOME / M2_HOME
    if [ -n "${MAVEN_HOME:-}" ] && [ -x "${MAVEN_HOME}/bin/mvn" ]; then
        printf '%s\n' "${MAVEN_HOME}/bin/mvn"
        return 0
    fi
    if [ -n "${M2_HOME:-}" ] && [ -x "${M2_HOME}/bin/mvn" ]; then
        printf '%s\n' "${M2_HOME}/bin/mvn"
        return 0
    fi

    # 4. Homebrew locations (macOS / Linuxbrew)
    local candidate
    for candidate in /opt/homebrew/bin/mvn /usr/local/bin/mvn; do
        if [ -x "$candidate" ]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done

    # 5. IntelliJ IDEA bundled Maven (macOS & Linux)
    local prev_nullglob
    prev_nullglob="$(shopt -p nullglob || true)"
    shopt -s nullglob

    local idea_paths=(
        /Applications/IntelliJ\ IDEA*.app/Contents/plugins/maven*/lib/maven3/bin/mvn
        "$HOME"/Applications/IntelliJ\ IDEA*.app/Contents/plugins/maven*/lib/maven3/bin/mvn
        /opt/idea*/plugins/maven*/lib/maven3/bin/mvn
        "$HOME"/.local/share/JetBrains/Toolbox/apps/intellij-idea*/plugins/maven*/lib/maven3/bin/mvn
        "$HOME"/.local/share/JetBrains/Toolbox/apps/intellij-idea*/*/plugins/maven*/lib/maven3/bin/mvn
        /snap/intellij-idea-*/current/plugins/maven*/lib/maven3/bin/mvn
    )

    eval "$prev_nullglob"

    for candidate in "${idea_paths[@]}"; do
        if [ -x "$candidate" ]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done

    return 1
}

MVN_CMD="$(resolve_maven || true)"
if [ -z "$MVN_CMD" ]; then
    cat >&2 <<'EOF'
[ERROR] Apache Maven was not found.
Install Maven 3.9+ and add it to PATH:
  - macOS:  brew install maven
  - Ubuntu: sudo apt install maven
  - Fedora: sudo dnf install maven
  - Arch:   sudo pacman -S maven
Or set MAVEN_HOME / M2_HOME, or install IntelliJ IDEA.
EOF
    exit 1
fi

exec "$MVN_CMD" javafx:run "$@"
