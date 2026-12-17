#!/bin/sh
# Exercise the launcher without reading developer credentials or starting services.
set -eu
root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export FORECAST_DB_ENV_FILE="$tmp/database.env" LOG="$tmp/log"
export JAVA_VERSION="$(cat "$root/.java-version")" NODE_VERSION="$(cat "$root/.nvmrc")"
export FORECAST_DB_PASSWORD=inherited FORECAST_MIGRATION_PASSWORD=inherited FORECAST_DB_ADMIN_PASSWORD=inherited
export PATH="$tmp:$PATH"
cat > "$tmp/tool" <<'TOOL'
#!/bin/sh
set -eu
scope="${FORECAST_DB_PASSWORD+R}${FORECAST_MIGRATION_PASSWORD+M}${FORECAST_DB_ADMIN_PASSWORD+A}"
case "$*" in
    --version) [ -z "$scope" ]; echo "openjdk $JAVA_VERSION" ;;
    '-B --version') [ -z "$scope" ]; echo "Java version: $JAVA_VERSION" ;;
    '-p process.versions.node') [ -z "$scope" ]; echo "$NODE_VERSION" ;;
    *) echo "${0##*/}:$scope" >> "$LOG" ;;
esac
TOOL
chmod 700 "$tmp/tool"
for tool in java mvn node npm docker; do ln -s tool "$tmp/$tool"; done
check() {
    : > "$LOG"
    "$root/local/with-db.sh" "$1"
    [ "$(cat "$LOG")" = "$2" ] || { echo "Wrong credential scope for $1" >&2; exit 1; }
}
reject() {
    : > "$LOG"
    if "$root/local/with-db.sh" "$@" 2>/dev/null || [ -s "$LOG" ]; then
        echo "Unexpected invocation for $1" >&2
        exit 1
    fi
}
reject demo
reject env
reject up extra
GITHUB_ACTIONS=false reject ci-down
check up 'docker:RMA
docker:'
check migrate java:M
for operation in demo web close-expired; do check "$operation" java:R; done
check verify mvn:RM
check browser npm:RM
check status docker:
check stop docker:
file=$FORECAST_DB_ENV_FILE
cp "$file" "$tmp/good"
chmod 644 "$file"
reject demo
chmod 600 "$file"
head -n 2 "$tmp/good" > "$file"
reject verify
cat "$tmp/good" "$tmp/good" > "$file"
reject up
cp "$tmp/good" "$file"
printf 'INVALID' >> "$file"
reject demo
echo 'FORECAST_DB_PASSWORD=bad' > "$file"
reject browser
rm "$file"
ln -s "$tmp/good" "$file"
reject migrate
echo 'Database launcher scope checks passed'
python3 -B "$root/local/test_db_lifecycle.py"
