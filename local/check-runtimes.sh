#!/bin/sh
set -eu
root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
mode=${1:-all}

check_version() {
    if [ "$2" != "$3" ]; then
        echo "$1 requires $2, found ${3:-unknown}. Check JAVA_HOME and PATH (see README)." >&2
        exit 1
    fi
    printf '%s %s\n' "$1" "$3"
}

case "$mode" in
    java|mvn|npm|all) ;;
    *) echo "Usage: $0 [java|mvn|npm|all]" >&2; exit 2 ;;
esac

expected=$(cat "$root/.java-version")
check_version Java "$expected" "$(java --version | awk 'NR == 1 {print $2}')"
if [ "$mode" = mvn ] || [ "$mode" = all ]; then
    info=$(mvn -B --version)
    check_version 'Maven JVM' "$expected" "$(printf '%s\n' "$info" | awk -F '[ ,]+' '/^Java version:/ {print $3}')"
fi
if [ "$mode" = npm ] || [ "$mode" = all ]; then
    check_version Node "$(cat "$root/.nvmrc")" "$(node -p 'process.versions.node')"
fi
