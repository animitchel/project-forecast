import hashlib
import io
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from zipfile import BadZipFile, ZipFile

from inventory import inventory, main, PLUGINS, SAMPLES


class InventoryTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        for coordinate in PLUGINS:
            key, version = coordinate.rsplit(":", 1)
            self.add(key, True, version=version)
        for key in SAMPLES:
            self.add(key)
        self.library = self.add("fixture:transitive")

    def add(self, key, plugin=False, content=b"fixture", version="1"):
        group, artifact = key.split(":")
        folder = self.root.joinpath(*group.split("."), artifact, version)
        folder.mkdir(parents=True, exist_ok=True)
        path = folder / f"{artifact}-{version}.jar"
        with ZipFile(path, "w") as jar:
            jar.writestr("META-INF/maven/plugin.xml" if plugin else "file", content)
        return path

    def test_stable_inventory_includes_transitive_bytes(self):
        rows = inventory(self.root)
        self.assertEqual(len(rows), 10)
        self.assertEqual(sum(r["plugin"] for r in rows), 6)
        (self.root / "metadata.xml").touch()
        self.assertEqual(rows, inventory(self.root))
        self.add("fixture:transitive", content=b"changed")
        self.assertNotEqual(rows, inventory(self.root))

    def baseline(self):
        output = self.root / "reference.json"
        with redirect_stdout(io.StringIO()):
            main([str(self.root), str(output), "--inventory-only"])
        return hashlib.sha256(output.read_bytes()).hexdigest()

    def verify(self, expected):
        with redirect_stdout(io.StringIO()) as log:
            main([str(self.root), str(self.root / "observed.json"), "--expect-sha256", expected])
        self.assertNotIn("fixture:transitive", log.getvalue())
        self.assertIn("baseline matched", log.getvalue())

    def test_matching_baseline(self):
        self.verify(self.baseline())

    def test_added_jar(self):
        expected = self.baseline()
        self.add("fixture:extra")
        with self.assertRaisesRegex(SystemExit, "inventory changed"):
            self.verify(expected)

    def test_removed_jar(self):
        expected = self.baseline()
        self.library.unlink()
        with self.assertRaisesRegex(SystemExit, "inventory changed"):
            self.verify(expected)

    def test_changed_bytes_at_same_version(self):
        expected = self.baseline()
        self.add("fixture:transitive", content=b"new bytes")
        with self.assertRaisesRegex(SystemExit, "inventory changed"):
            self.verify(expected)

    def test_changed_version_with_identical_bytes(self):
        expected = self.baseline()
        self.library.replace(self.add("fixture:transitive", version="2"))
        with self.assertRaisesRegex(SystemExit, "inventory changed"):
            self.verify(expected)

    def test_invalid_or_missing_policy(self):
        output = self.root / "observed.json"
        for args in ([], ["--expect-sha256", ""], ["--expect-sha256", "z" * 64],
                     ["--expect-sha256", "a" * 63], ["--inventory-only", "--expect-sha256", "a" * 64]):
            with self.subTest(args=args), redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                main([str(self.root), str(output), *args])
            self.assertFalse(output.exists())

    def test_missing_plugin_descriptor(self):
        self.add("org.apache.maven.plugins:maven-compiler-plugin", version="3.14.1")
        with self.assertRaises(ValueError):
            inventory(self.root)

    def test_unreviewed_replacement(self):
        key = "org.apache.maven.plugins:maven-compiler-plugin"
        self.add(key, True, version="3.14.1").unlink()
        self.add(key, True, version="9.9")
        with self.assertRaises(ValueError):
            inventory(self.root)

    def test_additional_version_of_required_plugin(self):
        self.add("org.apache.maven.plugins:maven-compiler-plugin", True, version="9.9")
        with self.assertRaises(ValueError):
            inventory(self.root)

    def test_missing_test_dependency(self):
        self.add("org.junit.jupiter:junit-jupiter-api").unlink()
        with self.assertRaises(ValueError):
            inventory(self.root)

    def test_corrupt_jar(self):
        self.library.write_bytes(b"invalid")
        with self.assertRaises(BadZipFile):
            inventory(self.root)

    def test_repository_link(self):
        (self.root / "link").symlink_to(self.library)
        with self.assertRaises(ValueError):
            inventory(self.root)
