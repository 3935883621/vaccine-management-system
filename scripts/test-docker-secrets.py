"""Portable unit tests for the initializer that is embedded in the standalone YAML."""
import importlib.util
import io
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("initializer", ROOT / "deploy/docker/init-secrets.py")
initializer = importlib.util.module_from_spec(spec)
spec.loader.exec_module(initializer)


class CredentialTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.db = Path(self.directory.name) / "db"
        self.backend = Path(self.directory.name) / "backend"
        # Ownership is checked in the Linux container smoke test; unit tests need no root.
        self.ownership = patch.object(initializer.os, "chown", create=True)
        self.ownership.start()
        self.addCleanup(self.ownership.stop)

    def run_init(self, environment=None):
        with patch("sys.stdout", new_callable=io.StringIO) as output:
            initializer.initialize(self.db, self.backend, environment or {})
        return output.getvalue()

    def snapshot(self):
        return {p.relative_to(self.directory.name).as_posix(): p.read_bytes() for p in Path(self.directory.name).rglob("*") if p.is_file() and p.name != ".initialize.lock"}

    def test_standalone_compose_embeds_the_tested_initializer(self):
        compose=(ROOT / "compose.yaml").read_text(encoding="utf-8")
        embedded=compose.split("      - |\n",1)[1].split("\n\n  db:",1)[0]
        embedded="\n".join(line[8:] if line.startswith("        ") else line for line in embedded.splitlines())
        self.assertEqual(embedded.strip(),(ROOT / "deploy/docker/init-secrets.py").read_text(encoding="utf-8").strip())
        self.assertNotIn("build:",compose)
        self.assertNotIn("env_file:",compose)
        self.assertNotIn("${DB_PASSWORD:?",compose)

    def test_generates_separate_passwords_without_logging_secrets(self):
        output = self.run_init()
        values = self.snapshot()
        self.assertEqual(values["db/db-password"], values["backend/spring.datasource.password"])
        self.assertNotEqual(values["db/db-password"], values["db/root-password"])
        self.assertEqual(len(values["db/db-password"]), 48)
        self.assertEqual(len(values["backend/jwt.secret"]), 64)
        for value in values.values():
            self.assertNotIn(value.decode(), output)

    def test_restart_and_changed_seed_never_rotate_existing_secrets(self):
        self.run_init()
        original = self.snapshot()
        self.run_init({"INIT_DB_PASSWORD": "replacement", "INIT_DB_ROOT_PASSWORD": "replacement", "INIT_JWT_SECRET": "replacement"})
        self.assertEqual(original, self.snapshot())

    def test_partial_initialization_reuses_database_password(self):
        self.db.mkdir()
        (self.db / "db-password").write_text("already-created-password")
        self.run_init()
        self.assertEqual((self.backend / "spring.datasource.password").read_text(), "already-created-password")

    def test_explicit_legacy_seeds_are_supported(self):
        self.run_init({"INIT_DB_PASSWORD": "legacy-db-pass", "INIT_DB_ROOT_PASSWORD": "legacy-root-pass", "INIT_JWT_SECRET": "a" * 64})
        self.assertEqual((self.db / "db-password").read_text(), "legacy-db-pass")
        self.assertEqual((self.backend / "jwt.secret").read_text(), "a" * 64)

    def test_corrupt_existing_secret_is_not_silently_regenerated(self):
        self.db.mkdir()
        (self.db / "db-password").write_text("")
        with self.assertRaises(ValueError):
            self.run_init()
        self.assertEqual((self.db / "db-password").read_text(), "")

    def test_mismatched_volumes_are_rejected(self):
        self.db.mkdir()
        self.backend.mkdir()
        (self.db / "db-password").write_text("database-one")
        (self.backend / "spring.datasource.password").write_text("database-two")
        with self.assertRaises(ValueError):
            self.run_init()


if __name__ == "__main__":
    unittest.main(verbosity=2)
