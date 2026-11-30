"""Falsification and regression tests for scripts/entity_leak_guard.py.

BARCAN-TAG-06 doctrine: a green run is not proof of correctness, only a
failed attempt at falsification. These tests therefore deliberately inject
leaks and malformed registries and assert the guard goes red, instead of
only asserting it stays green on a clean tree.

No test depends on a plaintext blocked name existing inside the repository:
every blocked token is generated at runtime and only its SHA-256 digest is
written to the fixture registry.
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import sys
import tempfile
import unittest


REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "..")
)
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


guard = _load_guard()


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class GuardFalsificationTest(unittest.TestCase):
    """Attempt to break the guard; each test must make it fail loudly."""

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = self._tmp.name

    def _write(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def _write_registry(self, digests) -> str:
        registry_path = os.path.join(self.root, "blocked_hashes.json")
        with open(registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": list(digests)}, handle)
        return registry_path

    def test_injected_blocked_token_is_detected(self) -> None:
        """A blocked token planted in a fixture must produce a non-zero exit."""
        blocked_token = "Zq7InjectedBlockedToken"
        self._write("src/leaking_module.py", "VALUE = '%s'\n" % blocked_token)
        registry_path = self._write_registry([_sha256(blocked_token)])

        exit_code = guard.main(
            ["--root", self.root, "--registry", registry_path, "--quiet"]
        )

        self.assertNotEqual(exit_code, 0, "guard must fail on an injected leak")

    def test_report_names_only_hash_and_path(self) -> None:
        """The report must never echo the plaintext blocked name."""
        blocked_token = "Zq7InjectedBlockedToken"
        leaking_path = self._write(
            "src/leaking_module.py", "VALUE = '%s'\n" % blocked_token
        )
        registry_path = self._write_registry([_sha256(blocked_token)])

        blocked = guard.load_blocked_hashes(registry_path)
        report = guard.scan(self.root, blocked)
        rendered = guard.format_report(report)

        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, leaking_path)
        self.assertEqual(match.hash_prefix, _sha256(blocked_token)[:12])
        self.assertNotIn(blocked_token, rendered)
        self.assertIn(match.hash_prefix, rendered)
        self.assertIn(leaking_path, rendered)

    def test_clean_tree_passes(self) -> None:
        """Control case: with no leak present the guard exits zero."""
        self._write("src/clean_module.py", "VALUE = 'nothing_to_see'\n")
        registry_path = self._write_registry([_sha256("Zq7InjectedBlockedToken")])

        exit_code = guard.main(
            ["--root", self.root, "--registry", registry_path, "--quiet"]
        )

        self.assertEqual(exit_code, 0)

    def test_plaintext_registry_entry_is_rejected(self) -> None:
        """A registry holding a plaintext name must be refused, not loaded."""
        registry_path = self._write_registry(["Zq7InjectedBlockedToken"])

        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(registry_path)

    def test_missing_registry_is_a_config_error(self) -> None:
        """A missing registry is a usage/config error (exit 2), not a pass."""
        missing = os.path.join(self.root, "does_not_exist.json")

        exit_code = guard.main(["--root", self.root, "--registry", missing, "--quiet"])

        self.assertEqual(exit_code, 2)

    def test_malformed_registry_json_is_a_config_error(self) -> None:
        """Unparseable registry JSON must not be treated as an empty registry."""
        registry_path = os.path.join(self.root, "blocked_hashes.json")
        with open(registry_path, "w", encoding="utf-8") as handle:
            handle.write("{not valid json")

        exit_code = guard.main(
            ["--root", self.root, "--registry", registry_path, "--quiet"]
        )

        self.assertEqual(exit_code, 2)

    def test_binary_and_skipped_directories_are_not_scanned(self) -> None:
        """Leaks hidden in build output or VCS internals must not be scanned."""
        blocked_token = "Zq7InjectedBlockedToken"
        self._write("target/generated.py", "VALUE = '%s'\n" % blocked_token)
        self._write("node_modules/pkg/index.js", "const v = '%s';\n" % blocked_token)
        registry_path = self._write_registry([_sha256(blocked_token)])

        blocked = guard.load_blocked_hashes(registry_path)
        report = guard.scan(self.root, blocked)

        self.assertFalse(report.leaked)


if __name__ == "__main__":
    unittest.main()
