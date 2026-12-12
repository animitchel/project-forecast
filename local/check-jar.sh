#!/bin/sh
# Run from the checkout root. Only record mode may establish a baseline.
set -eu
jar=target/project-forecast-0.1.0-SNAPSHOT.jar
commit=$(git rev-parse --verify HEAD)
if [ "$commit" != "${GITHUB_SHA:?Missing workflow revision}" ]; then
    echo "Checkout differs from the workflow revision" >&2
    exit 1
fi
if [ ! -f "$jar" ] || [ ! -s "$jar" ] || [ -L "$jar" ] || [ -L target ]; then
    echo "Expected a nonempty backend JAR in target" >&2
    exit 1
fi
sum=$(shasum -a 256 "$jar")
identity="$commit:sha256:${sum%% *}"
case "${1:-}" in
    record) printf '%s\n' "$identity" ;;
    check)
        if [ "$identity" != "${EXPECTED_JAR:?Missing backend identity}" ]; then
            echo "Backend JAR identity changed" >&2
            exit 1
        fi ;;
    *) exit 2 ;;
esac
