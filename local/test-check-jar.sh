#!/bin/sh
set -eu
check="$PWD/local/check-jar.sh"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
git init -q
git -c user.name=Fixture -c user.email=test@example.invalid commit -qm fixture --allow-empty
GITHUB_SHA=$(git rev-parse HEAD)
export GITHUB_SHA
reject() {
    if sh "$check" "$1" 2>/dev/null; then
        echo "Expected rejection for $2" >&2
        exit 1
    fi
}
mkdir target
jar=target/project-forecast-0.1.0-SNAPSHOT.jar
reject record missing
: > "$jar"
reject record empty
printf abc > "$jar"
EXPECTED_JAR=$(sh "$check" record)
export EXPECTED_JAR
test "$EXPECTED_JAR" = "$GITHUB_SHA:sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
sh "$check" check
EXPECTED_JAR='' reject check 'missing baseline'
GITHUB_SHA=other reject record 'wrong revision'
printf xyz > "$jar"
reject check 'changed bytes'
mv "$jar" fixture
ln -s ../fixture "$jar"
reject record symlink
echo "Backend identity checks passed"
