#!/bin/sh
set -eu
umask 077
unset FORECAST_DB_PASSWORD FORECAST_MIGRATION_PASSWORD FORECAST_DB_ADMIN_PASSWORD
root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
file=${FORECAST_DB_ENV_FILE:-"$root/.forecast-local/database.env"}
jar="$root/target/project-forecast-0.1.0-SNAPSHOT.jar"
control() {
    docker compose -f "$root/compose.control.yaml" "$@"
}
[ "$#" -eq 1 ] || { echo "Expected one database operation" >&2; exit 2; }
case "$1" in
    up) ;;
    stop) control stop db; exit ;;
    status) control ps -q db; exit ;;
    ci-down)
        [ "${GITHUB_ACTIONS:-}" = true ] && [ "${COMPOSE_PROJECT_NAME:-}" = "forecast-ci-${GITHUB_RUN_ID:?}-${GITHUB_RUN_ATTEMPT:?}" ] || exit 2
        control down --volumes --remove-orphans
        exit ;;
    demo|web|close-expired|migrate) "$root/local/check-runtimes.sh" java >&2 ;;
    verify) "$root/local/check-runtimes.sh" mvn >&2 ;;
    browser) "$root/local/check-runtimes.sh" npm >&2 ;;
    *) echo "Unsupported database operation" >&2; exit 2 ;;
esac
if [ "$1" = up ] && [ ! -e "$file" ] && [ ! -L "$file" ]; then
    mkdir -p "$(dirname -- "$file")"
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
while IFS='=' read -r name value || [ -n "$name$value" ]; do
    case "$value" in *[!0-9a-f]*|'') exit 1;; esac
    [ "${#value}" -eq 64 ] || exit 1
    case "$name" in
        FORECAST_DB_PASSWORD) [ -z "${FORECAST_DB_PASSWORD+set}" ] || exit 1; FORECAST_DB_PASSWORD=$value ;;
        FORECAST_MIGRATION_PASSWORD) [ -z "${FORECAST_MIGRATION_PASSWORD+set}" ] || exit 1; FORECAST_MIGRATION_PASSWORD=$value ;;
        FORECAST_DB_ADMIN_PASSWORD) [ -z "${FORECAST_DB_ADMIN_PASSWORD+set}" ] || exit 1; FORECAST_DB_ADMIN_PASSWORD=$value ;;
        *) exit 1 ;;
    esac
done < "$file"
: "${FORECAST_DB_PASSWORD:?Missing runtime credential}"
: "${FORECAST_MIGRATION_PASSWORD:?Missing migration credential}"
: "${FORECAST_DB_ADMIN_PASSWORD:?Missing local administrator credential}"
[ "$FORECAST_DB_PASSWORD" != "$FORECAST_MIGRATION_PASSWORD" ] &&
    [ "$FORECAST_DB_PASSWORD" != "$FORECAST_DB_ADMIN_PASSWORD" ] &&
    [ "$FORECAST_MIGRATION_PASSWORD" != "$FORECAST_DB_ADMIN_PASSWORD" ] || exit 1
case "$1" in
    up)
        export FORECAST_DB_PASSWORD FORECAST_MIGRATION_PASSWORD FORECAST_DB_ADMIN_PASSWORD
        docker compose -f "$root/compose.yaml" --progress plain up --build -d --wait db
        unset FORECAST_DB_PASSWORD FORECAST_MIGRATION_PASSWORD FORECAST_DB_ADMIN_PASSWORD
        # Verify the actual administrator password is rejected over TCP inside the
        # container. Never pass it through the host test suite or command line.
        control exec -T db sh -eu -c '
            export LC_ALL=C PGPASSWORD="${POSTGRES_PASSWORD:?}"
            if result=$(psql -X -w -h 127.0.0.1 -U forecast_admin -d forecast \
                    -v VERBOSITY=verbose -c "select 1" 2>&1); then
                exit 1
            fi
            case "$result" in *"no pg_hba.conf entry"*forecast_admin*) ;; *) exit 1 ;; esac
        ' || { echo "Administrator TCP denial check failed" >&2; exit 1; }
        ;;
    migrate)
        export FORECAST_MIGRATION_PASSWORD
        exec java -jar "$jar" --forecast.migrate-only
        ;;
    demo|web|close-expired)
        case "$1" in
            demo) option=--forecast.demo=true ;;
            web) option=--spring.profiles.active=local-web ;;
            close-expired) option=--forecast.close-expired=true ;;
        esac
        export FORECAST_DB_PASSWORD
        exec java -jar "$jar" --spring.flyway.enabled=false "$option"
        ;;
    verify)
        cd "$root"
        export FORECAST_DB_PASSWORD FORECAST_MIGRATION_PASSWORD
        exec mvn -B -ntp clean verify
        ;;
    browser)
        cd "$root/web"
        export FORECAST_DB_PASSWORD FORECAST_MIGRATION_PASSWORD
        exec npm test
        ;;
esac
