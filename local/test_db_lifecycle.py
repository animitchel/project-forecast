import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import test_db as db


class Lifecycle(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.store = Path(temp.name)
        old = os.umask(0o077)
        self.addCleanup(os.umask, old)
        self.project = "forecast-test-" + "a" * 24
        self.path = self.store / self.project
        self.calls = []
        self.targets = {}
        self.steps = []
        sock = patch.object(db.socket, "socket")
        sock.start().return_value.__enter__.return_value.getsockname.return_value = ("127.0.0.1", 55001)
        self.addCleanup(sock.stop)
        for mock in (patch.object(db, "STORE", self.store),
                     patch.object(db.secrets, "token_hex", return_value="a" * 24),
                     patch.object(db, "docker", self.docker),
                     patch.object(db.subprocess, "run", self.launch),
                     patch.dict(os.environ, COMPOSE_PROJECT_NAME="project-forecast-secure",
                                FORECAST_DB_URL="development", FORECAST_DB_ENV_FILE="database.env")):
            mock.start()
            self.addCleanup(mock.stop)

    def docker(self, kind, action, *args):
        if kind == "info":
            return "daemon"
        if action == "ls":
            self.assertIn("label=com.docker.compose.project=" + self.project, args)
            return self.targets.get(kind, "")
        self.calls.append((kind, action, *args))
        if action == "rm":
            self.assertEqual(self.targets.pop(kind), args[0])

    def launch(self, command, cwd, env, check):
        self.assertTrue(check)
        self.assertNotIn("FORECAST_DB_URL", env)
        self.assertEqual(env["COMPOSE_PROJECT_NAME"], self.project)
        file = Path(env["FORECAST_DB_ENV_FILE"])
        self.assertEqual(file, self.path / "database.env")
        file.touch()
        self.steps.append(command[-1])
        self.targets = dict(container=self.project + "-db-1", network=self.project + "_default",
                            volume=self.project + "_forecast-db-data")
        if command[-1] == getattr(self, "fail", None):
            raise subprocess.CalledProcessError(7, command)

    def failure(self):
        self.fail = "verify"
        with self.assertRaises(subprocess.CalledProcessError):
            db.run(False)
        self.assertEqual(self.calls, [("stop", self.project + "-db-1")])
        self.assertTrue((self.path / "database.env").exists())

    def test_full_success(self):
        db.run(True)
        self.assertEqual(self.steps, ["up", "verify", "migrate", "migrate", "demo", "browser"])
        self.assertFalse(self.targets)
        self.assertFalse(self.path.exists())

    def test_expiry(self):
        self.failure()
        db.prune()
        self.assertTrue(self.targets)
        os.utime(self.path / "failed", (1, 1))
        db.prune()
        self.assertFalse(self.path.exists())
        self.assertFalse(self.targets)

    def test_manual_cleanup_after_failed_start(self):
        self.fail = "up"
        with self.assertRaises(subprocess.CalledProcessError):
            db.run(False)
        db.remove(self.path)
        self.assertFalse(self.path.exists())

    def test_protected(self):
        for target in ("project-forecast-secure", "../database.env", self.project):
            with self.assertRaises((RuntimeError, FileNotFoundError)):
                db.remove(self.store / target)
        self.failure()
        (self.path / "failed").unlink()
        with self.assertRaises(FileNotFoundError):
            db.remove(self.path)
        (self.path / "failed").touch()
        (self.path / "database.env").unlink()
        (self.path / "database.env").symlink_to(self.path / "owner")
        with self.assertRaises(RuntimeError):
            db.remove(self.path)
        self.assertEqual(len(self.calls), 1)

    def test_foreign_volume(self):
        self.failure()
        self.targets["volume"] = "project-forecast-secure_forecast-db-data"
        with self.assertRaises(RuntimeError):
            db.remove(self.path)
        self.assertEqual(len(self.calls), 1)

    def test_teardown_error_retains_credentials(self):
        with patch.object(db, "remove", side_effect=RuntimeError):
            with self.assertRaises(RuntimeError):
                db.run(False)
        self.assertTrue((self.path / "failed").exists())
        self.assertTrue((self.path / "database.env").exists())


if __name__ == "__main__":
    unittest.main()
