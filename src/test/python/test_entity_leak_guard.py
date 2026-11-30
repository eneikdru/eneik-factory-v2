"""Falsification tests for scripts/entity_leak_guard.py (BARCAN-TAG-06).

These tests deliberately break the input so the gate is proven to fail when it
must, not merely proven to pass on a clean tree (Popper D008).

Invariants asserted here:
  * An injected blocked token produces a non-zero exit code.
  * The report names only the hash prefix and the file path - never plaintext.
  * A registry containing a plaintext name is refused (exit code 2).
  * A clean tree exits 0.

No plaintext blocked name is ever committed: every fixture is generated inside
a temporary directory at test time and the registry is written from the digest
of that generated token.
"""

from __future__ import annotations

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


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    """Prove the guard fails when it must."""

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = self._tmp.name
        self.registry_path = os.path.join(self.root, "blocked_hashes.json")
        # A token that exists only inside this test run; never committed.
        self.blocked_token = "Zq7InjectedBlockedToken9x"
        self.blocked_digest = guard.sha256_hex(self.blocked_token)
        self._write_registry([self.blocked_digest])

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _write_registry(self, entries) -> None:
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": entries}, handle)

    def _write(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def test_injected_blocked_token_yields_non_zero_exit(self) -> None:
        self._write("src/leaking_module.py", "value = '%s'\n" % self.blocked_token)
        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )
        self.assertEqual(1, exit_code)

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        self._write("src/leaking_module.py", "value = '%s'\n" % self.blocked_token)
        report = guard.scan(
            self.root, guard.load_blocked_hashes(self.registry_path)
        )
        self.assertTrue(report.leaked)
        rendered = guard.format_report(report)
        self.assertNotIn(self.blocked_token, rendered)
        self.assertIn(self.blocked_digest[: guard.HASH_PREFIX_LEN], rendered)
        self.assertIn("leaking_module.py", rendered)
        for match in report.matches:
            self.assertEqual(self.blocked_digest[: guard.HASH_PREFIX_LEN], match.hash_prefix)
            self.assertTrue(match.path.endswith("leaking_module.py"))

    def test_clean_tree_exits_zero(self) -> None:
        self._write("src/clean_module.py", "value = 'nothing_to_see_here'\n")
        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )
        self.assertEqual(0, exit_code)

    def test_plaintext_registry_entry_is_refused(self) -> None:
        self._write_registry([self.blocked_token])
        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )
        self.assertEqual(2, exit_code)

    def test_missing_registry_is_refused(self) -> None:
        missing = os.path.join(self.root, "does-not-exist.json")
        exit_code = guard.main(
            ["--root", self.root, "--registry", missing, "--quiet"]
        )
        self.assertEqual(2, exit_code)

    def test_malformed_registry_json_is_refused(self) -> None:
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            handle.write("{not valid json")
        exit_code = guard.main(
            ["--root", self.root, "--registry", self.registry_path, "--quiet"]
        )
        self.assertEqual(2, exit_code)

    def test_json_report_contains_no_plaintext(self) -> None:
        self._write("src/leaking_module.py", "value = '%s'\n" % self.blocked_token)
        report = guard.scan(
            self.root, guard.load_blocked_hashes(self.registry_path)
        )
        serialised = json.dumps(report.as_dict(), sort_keys=True)
        self.assertNotIn(self.blocked_token, serialised)
        self.assertTrue(report.as_dict()["leaked"])


if __name__ == "__main__":
    unittest.main()
