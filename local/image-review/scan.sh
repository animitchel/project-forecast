#!/usr/bin/env bash
set -euo pipefail
umask 077
case "$1" in
  amd64) checksum=f1ba7e2917ee1395618de20a98da0aa7c0fb1788927797651047c50502a37538 ;;
  arm64) checksum=819e5be3d9516432fedb7b6b56df7306c3a16607606dfc05826eefbb00e471da ;;
  *) exit 2 ;;
esac
arch=$1
image=$2
[[ "$image" =~ ^sha256:[0-9a-f]{64}$ ]]
[[ $(git rev-parse HEAD) == "${GITHUB_SHA:?}" ]]
recipe=local/postgres/image/Dockerfile
git diff --exit-code --quiet HEAD -- "$recipe"
ref=$(awk 'NR==1 {print $2}' "$recipe")
[[ "$ref" =~ ^postgres:18\.7-trixie@sha256:[0-9a-f]{64}$ ]]
docker pull --platform "linux/$arch" "$ref" >/dev/null
base=$(docker image inspect --format '{{.Id}}' "$ref")
[[ "$base" =~ ^sha256:[0-9a-f]{64}$ ]]
echo "commit=$GITHUB_SHA linux/$arch base=$base image=$image"
sha256sum "$recipe"

work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
file="grype_0.122.1_linux_${arch}.tar.gz"
curl --fail --silent --show-error --location --proto '=https' --retry 3 \
  "https://github.com/anchore/grype/releases/download/v0.122.1/$file" -o "$work/archive"
echo "$checksum  $work/archive" | sha256sum --check --status
tar -xzf "$work/archive" -C "$work" grype
export GRYPE_DB_CACHE_DIR="$work/db" GRYPE_CHECK_FOR_APP_UPDATE=false
export GRYPE_DB_VALIDATE_BY_HASH_ON_START=true
(
  cd "$work"
  ./grype db update >update.log 2>&1 || { echo 'Advisory update failed'; exit 1; }
  export GRYPE_DB_AUTO_UPDATE=false
  ./grype "docker:$base" -o json >base.json 2>base.log || { echo 'Base scan failed'; exit 1; }
  ./grype "docker:$image" -o json >image.json 2>image.log || { echo 'Image scan failed'; exit 1; }
)
db=$(python3 - "$work/db/6/import.json" <<'PY'
import json, re, sys, urllib.parse
with open(sys.argv[1]) as f:
    url = urllib.parse.urlsplit(json.load(f)["source"])
checksum = urllib.parse.parse_qs(url.query).get("checksum", [])
if (url.scheme != "https" or url.hostname != "grype.anchore.io" or
        len(checksum) != 1 or not re.fullmatch("sha256:[0-9a-f]{64}", checksum[0])):
    sys.exit("Missing advisory archive checksum")
print(checksum[0])
PY
)
echo "Grype 0.122.1 archive=$checksum database=$db"
python3 -B local/image-review/review.py "$work" "$arch" "$image"
echo "database=$db" >> "${GITHUB_OUTPUT:?}"
