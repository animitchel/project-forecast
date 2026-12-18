"""Verify Grype reports without logging raw scan content or container settings."""
import base64
import hashlib
import json
import re
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

# Reviewed platform configs for the multi-platform index in the Dockerfile.
INDEX = "sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328"
BASE = {
    "amd64": "sha256:71351f08f4be0e8675d0c8c35c7613b37a8e247e1a346e87ae06592cfa6e2b63",
    "arm64": "sha256:69e7693b7e20729cd21cdb936b66c8128533cfc143759aa5a8e450d575981d1c",
}
# Reviewed on both platforms, see docs/POSTGRES_SUPPLY_CHAIN_REVIEW.md (17 December 2026).
PRIORITY = "98242df9ae97f143e5982ba0c8f5c1cafa4e723715fd2581180f17d53648ce8b"
VERSION = "0.122.1"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def inspect(report, arch, expected, now):
    desc = report["descriptor"]
    db = desc["db"]["status"]
    built = datetime.fromisoformat(db["built"].replace("Z", "+00:00"))
    require(desc["version"] == VERSION and db["valid"] is True and
            timedelta(0) <= now - built <= timedelta(hours=48), "scanner or database invalid")
    target = report["source"]["target"]
    raw = base64.b64decode(target["config"], validate=True)
    config = json.loads(raw)
    require(target["imageID"] == expected == "sha256:" + digest(raw), "image identity mismatch")
    require(config["architecture"] == target["architecture"] == arch and
            config["os"] == target["os"] == "linux" and report["distro"]["name"] == "debian"
            and report["distro"]["version"].split(".")[0] == "13", "platform mismatch")
    pairs, priority = set(), set()
    fixable = False
    require(not report.get("ignoredMatches"), "unexpected exclusions")
    for match in report["matches"]:
        pkg, vuln = match["artifact"], match["vulnerability"]
        name, version, identifier = pkg["name"], pkg["version"], vuln["id"]
        severity, state = vuln["severity"], vuln["fix"]["state"]
        require(all(isinstance(s, str) and s for s in (name, version, identifier, state))
                and severity in {"Critical", "High", "Medium", "Low", "Negligible", "Unknown"},
                "invalid match")
        pairs.add((name, identifier))
        if severity in {"Critical", "High"}:
            priority.add(" ".join((name, version, identifier, severity)))
            fixable |= state == "fixed" or bool(vuln["fix"].get("versions"))
    require(pairs, "empty report requires review")
    return config, built, pairs, priority, fixable


def review(base, image, arch, image_id, recipe, now, baseline=PRIORITY):
    require(recipe.splitlines()[0] == "FROM postgres:18.7-trixie@" + INDEX, "base pin changed")
    parent, stamp, before, _, _ = inspect(base, arch, BASE[arch], now)
    child, built, after, priority, fixable = inspect(image, arch, image_id, now)
    require(stamp == built, "advisory database changed")
    layers = parent["rootfs"]["diff_ids"]
    require(layers and child["rootfs"]["diff_ids"][:-1] == layers, "unexpected image layers")
    command = " ".join(recipe.split("RUN ", 1)[1].replace(chr(92) + "\n", " ").split())
    history = " ".join(child["history"][-1]["created_by"].split())
    require(history.removesuffix(" # buildkit") == "RUN /bin/sh -c " + command,
            "patch history mismatch")
    fingerprint = digest("\n".join(sorted(priority)).encode())
    print(f"Database built {built.isoformat()} base={len(before)} remaining={len(after)} "
          f"removed={len(before-after)} added={len(after-before)} "
          f"advisories={len({i for _, i in after})} priority_pairs={len(priority)}")
    require(not after - before, "patch introduced matches")
    require(not fixable, "priority fix reported")
    require(fingerprint == baseline, "priority inventory changed")


if __name__ == "__main__":
    try:
        folder, arch, image_id = sys.argv[1:]
        recipe = Path("local/postgres/image/Dockerfile").read_text()
        reports = [json.loads((Path(folder) / name).read_bytes()) for name in ("base.json", "image.json")]
        review(*reports, arch, image_id, recipe, datetime.now(timezone.utc))
    except (ValueError, KeyError, TypeError, IndexError, AttributeError, OSError):
        sys.exit("Image verification failed. Review image pins, scan inputs and priority findings privately.")
