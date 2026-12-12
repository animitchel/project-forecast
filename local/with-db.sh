#!/bin/sh
# Generate local-only database credentials once, then run a command with them.
set -eu
umask 077
root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
file=${FORECAST_DB_ENV_FILE:-"$root/.forecast-local/database.env"}
if [ "$#" -eq 0 ]; then
    echo "Usage: local/with-db.sh COMMAND [ARG...]" >&2
    exit 2
fi
case "$1" in
    java|mvn|npm) "$root/local/check-runtimes.sh" "$1" >&2 ;;
esac
mkdir -p "$(dirname -- "$file")"
if [ ! -e "$file" ] && [ ! -L "$file" ]; then
    tmp=$(mktemp "$(dirname -- "$file")/.database.XXXXXX")
    trap 'rm -f "$tmp"' EXIT HUP INT TERM
    runtime=$(openssl rand -hex 32)
    migration=$(openssl rand -hex 32)
    admin=$(openssl rand -hex 32)
    {
        printf 'FORECAST_DB_PASSWORD=%s\n' "$runtime"
        printf 'FORECAST_MIGRATION_PASSWORD=%s\n' "$migration"
        printf 'FORECAST_DB_ADMIN_PASSWORD=%s\n' "$admin"
    } > "$tmp"
    unset runtime migration admin
    # Publish without replacing another concurrent setup's credentials.
    ln "$tmp" "$file" 2>/dev/null || [ -f "$file" ]
    rm -f "$tmp"
    trap - EXIT HUP INT TERM
fi
if [ -L "$file" ] || [ -z "$(find "$file" -prune -type f -user "$(id -u)" -perm 600 -print)" ]; then
    echo "Database credentials must be an owner-only regular file (0600)." >&2
    exit 1
fi
# Only accept our fixed keys and hex secrets; never execute file contents.
unset FORECAST_DB_PASSWORD FORECAST_MIGRATION_PASSWORD FORECAST_DB_ADMIN_PASSWORD
while IFS='=' read -r name value; do
    case "$value" in *[!0-9a-f]*|'') exit 1;; esac
    [ "${#value}" -eq 64 ] || exit 1
    case "$name" in
        FORECAST_DB_PASSWORD) FORECAST_DB_PASSWORD=$value ;;
        FORECAST_MIGRATION_PASSWORD) FORECAST_MIGRATION_PASSWORD=$value ;;
        FORECAST_DB_ADMIN_PASSWORD) FORECAST_DB_ADMIN_PASSWORD=$value ;;
        *) exit 1 ;;
    esac
done < "$file"
: "${FORECAST_DB_PASSWORD:?Missing runtime credential}"
: "${FORECAST_MIGRATION_PASSWORD:?Missing migration credential}"
: "${FORECAST_DB_ADMIN_PASSWORD:?Missing local administrator credential}"
[ "$FORECAST_DB_PASSWORD" != "$FORECAST_MIGRATION_PASSWORD" ] &&
    [ "$FORECAST_DB_PASSWORD" != "$FORECAST_DB_ADMIN_PASSWORD" ] &&
    [ "$FORECAST_MIGRATION_PASSWORD" != "$FORECAST_DB_ADMIN_PASSWORD" ] || exit 1
export FORECAST_DB_PASSWORD FORECAST_MIGRATION_PASSWORD FORECAST_DB_ADMIN_PASSWORD
exec "$@"
