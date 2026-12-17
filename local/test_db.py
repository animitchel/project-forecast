"""Run local verification against an owned, disposable Compose project."""
import argparse
import os
from pathlib import Path
import re
import secrets
import socket
import stat
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[1]
STORE = ROOT / ".forecast-local" / "tests"
PROJECT = re.compile(r"forecast-test-[0-9a-f]{24}")
DAY = 86400


def require(condition):
    if not condition:
        raise RuntimeError("Refusing unsafe or unverified test database target")


def private(path, directory=False):
    info = path.lstat()
    require(info.st_uid == os.getuid() and not info.st_mode & 0o077)
    if directory:
        require(stat.S_ISDIR(info.st_mode))
    else:
        require(stat.S_ISREG(info.st_mode) and info.st_nlink == 1)


def docker(*args):
    return subprocess.check_output(["docker", *args], text=True).strip()


def identity(path):
    daemon = docker("info", "--format", "{{.ID}}")
    require(daemon and daemon != "<no value>")
    return f"{path.name} {daemon}\n"


def validate(path):
    require(path.parent == STORE and PROJECT.fullmatch(path.name))
    private(path, True)
    for child in path.iterdir():
        require(child.name in {"owner", "failed", "database.env", "port"})
        private(child)
    require((path / "owner").read_text() == identity(path))


def resources(name):
    found = []
    for kind, suffix, field in (("container", "-db-1", "Names"),
                                ("volume", "_forecast-db-data", "Name"),
                                ("network", "_default", "Name")):
        options = ["-a"] if kind == "container" else []
        names = docker(kind, "ls", *options, "--filter", "label=com.docker.compose.project=" + name,
                       "--format", "{{." + field + "}}").splitlines()
        if names:
            require(names == [name + suffix])
            found.append((kind, names[0]))
    return found


def remove(path, successful=False):
    validate(path)
    if not successful:
        private(path / "failed")
    for kind, target in resources(path.name):
        if kind == "container" and successful:
            docker("stop", target)
        # Never force removal of a running debug container or an attached volume.
        docker(kind, "rm", target)
    require(not resources(path.name))
    for filename in ("database.env", "port", "failed", "owner"):
        (path / filename).unlink(missing_ok=True)
    path.rmdir()
    print("Removed", path.name)


def prune():
    for path in STORE.iterdir():
        if PROJECT.fullmatch(path.name):
            private(path, True)
            marker = path / "failed"
            if marker.exists():
                private(marker)
                if time.time() - marker.stat().st_mtime >= DAY:
                    remove(path)


def run(full):
    name = "forecast-test-" + secrets.token_hex(12)
    path = STORE / name
    owner = identity(path)
    require(not resources(name))
    path.mkdir(mode=0o700)
    (path / "owner").write_text(owner)
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = str(sock.getsockname()[1])
    (path / "port").write_text(port)
    env = {k: v for k, v in os.environ.items()
           if not k.startswith(("COMPOSE_", "FORECAST_DB_", "SPRING_DATASOURCE_",
                                "SPRING_FLYWAY_", "SPRING_APPLICATION_JSON"))}
    env.update(COMPOSE_PROJECT_NAME=name, COMPOSE_DISABLE_ENV_FILE="1",
               FORECAST_DB_PORT=port, FORECAST_DB_ENV_FILE=str(path / "database.env"))
    print("Disposable project", name, flush=True)
    steps = ["up", "verify"]
    if full:
        steps.extend(["migrate", "migrate", "demo", "browser"])
    try:
        for step in steps:
            subprocess.run([str(ROOT / "local/with-db.sh"), step], cwd=ROOT, env=env, check=True)
        remove(path, successful=True)
    except (Exception, KeyboardInterrupt):
        print(f"Check {name} privately. After debugging run python3 local/test_db.py clean {name}",
              file=sys.stderr)
        validate(path)
        try:
            for kind, target in resources(name):
                if kind == "container":
                    docker("stop", target)
        finally:
            (path / "failed").touch()
        raise


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="action", required=True)
    commands.add_parser("run").add_argument("--full", action="store_true")
    commands.add_parser("clean").add_argument("project")
    commands.add_parser("prune")
    args = parser.parse_args()
    os.umask(0o077)
    for directory in (STORE.parent, STORE):
        directory.mkdir(mode=0o700, exist_ok=True)
        private(directory, True)
    if args.action == "clean":
        require(PROJECT.fullmatch(args.project))
        remove(STORE / args.project)
    else:
        prune()
        if args.action == "run":
            run(args.full)


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
