"""Inventory the isolated repository used for one Maven clean verify."""
import argparse
import hashlib
import json
import os
import re
from pathlib import Path
from zipfile import BadZipFile, ZipFile

PLUGINS = {
    "org.apache.maven.plugins:maven-clean-plugin:3.5.0",
    "org.apache.maven.plugins:maven-resources-plugin:3.3.1",
    "org.apache.maven.plugins:maven-compiler-plugin:3.14.1",
    "org.apache.maven.plugins:maven-surefire-plugin:3.5.6",
    "org.apache.maven.plugins:maven-jar-plugin:3.4.2",
    "org.springframework.boot:spring-boot-maven-plugin:4.0.10",
}
SAMPLES = {"com.eatthepath:java-otp", "org.postgresql:postgresql",
           "org.junit.jupiter:junit-jupiter-api"}


def inventory(root):
    if root.is_symlink() or not root.is_dir():
        raise ValueError("Expected a repository directory")
    rows = []
    plugins = set()
    libraries = set()
    for path in sorted(root.rglob("*")):
        if path.is_symlink():
            raise ValueError("Unexpected repository link")
        if path.suffix != ".jar":
            continue
        parts = path.relative_to(root).parts
        if len(parts) < 4 or not path.is_file():
            raise ValueError("Invalid artifact path")
        *group, artifact, version, name = parts
        prefix = f"{artifact}-{version}"
        if name != prefix + ".jar" and not name.startswith(prefix + "-"):
            raise ValueError("Artifact name mismatch")
        key = ".".join(group) + ":" + artifact
        with ZipFile(path) as jar:
            if not jar.namelist() or jar.testzip() is not None:
                raise ValueError("Invalid archive")
            plugin = "META-INF/maven/plugin.xml" in jar.namelist()
        if name == prefix + ".jar":
            if plugin:
                plugins.add(f"{key}:{version}")
            else:
                libraries.add(key)
        rows.append({"coordinate": f"{key}:{version}", "file": name,
                     "plugin": plugin, "sha256": hashlib.sha256(path.read_bytes()).hexdigest()})
    required = {item.rsplit(":", 1)[0] for item in PLUGINS}
    observed = {item for item in plugins if item.rsplit(":", 1)[0] in required}
    if observed != PLUGINS or not SAMPLES <= libraries:
        raise ValueError("Required inputs missing")
    return rows


def main(argv=None):
    parser = argparse.ArgumentParser()
    parser.add_argument("repository", type=Path)
    parser.add_argument("output", type=Path)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--expect-sha256", help="Reviewed digest for this build profile")
    mode.add_argument("--inventory-only", action="store_true", help="Generate a private comparison")
    args = parser.parse_args(argv)
    if not args.inventory_only and not re.fullmatch("[0-9a-f]{64}", args.expect_sha256):
        parser.error("Expected a lowercase SHA-256 digest")
    os.umask(0o077)
    try:
        rows = inventory(args.repository)
        data = json.dumps({"schema": 1, "jars": rows}, sort_keys=True).encode()
        with args.output.open("xb") as output:
            output.write(data)
    except (ValueError, OSError, BadZipFile, RuntimeError) as error:
        raise SystemExit(f"Maven inventory failed ({type(error).__name__}). Review privately.") from None
    digest = hashlib.sha256(data).hexdigest()
    print(f"Maven JARs={len(rows)} plugin_descriptors={sum(row['plugin'] for row in rows)} "
          f"inventory_sha256={digest}")
    if not args.inventory_only:
        if digest != args.expect_sha256:
            raise SystemExit("Maven inventory changed. Compare private inventories before updating CI.")
        print("Maven inventory baseline matched")


if __name__ == "__main__":
    main()
