#!/usr/bin/env python3
"""Falsification and regression tests for scripts/entity_leak_guard.py.

These tests deliberately inject a blocked hash token into a seeded leaking
tree and assert that the guard fails (non-zero exit) and that its report
names only the hash prefix and file path, never a plaintext name.

Run with:
    python3 -m unittest scripts.test_entity_leak_guard -v
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(HERE)
GUARD = os.path.join(HERE, "entity_leak_guard.py")

# A synthetic blocked token used only inside the test fixture. It is never
# committed to the repository's real registry; the test writes its own
# temporary registry containing only the SHA-256 digest of this token.
INJECTED_TOKEN = "zzq-injected-blocked-token-9f3a"


def _sha256_hex(value: str) -> str:
    import hashlib

    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _run_guard(root: str, registry: str, extra_args=None):
    args = [sys.executable, GUARD, "--root", root, "--registry", registry]
    if extra_args:
        args.extend(extra_args)
    return subprocess.run(args, capture_output=True, text=True)


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    """Prove the gate fails when it must, not only passes when nothing is wrong."""

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.tmpdir = self._tmp.name
        self.registry_path = os.path.join(self.tmpdir, "blocked_hashes.json")
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump(
                {"blocked_hashes": [_sha256_hex(INJECTED_TOKEN)]},
                handle,
            )

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _write(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.tmpdir, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def test_injected_blocked_token_causes_non_zero_exit(self) -> None:
        self._write("src/leaky.py", "value = '%s'\n" % INJECTED_TOKEN)

        result = _run_guard(self.tmpdir, self.registry_path)

        self.assertNotEqual(
            0,
            result.returncode,
            "guard must fail when a blocked token is present; stdout=%r stderr=%r"
            % (result.stdout, result.stderr),
        )
        self.assertEqual(1, result.returncode)

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        leak_path = self._write("src/leaky.py", "value = '%s'\n" % INJECTED_TOKEN)

        result = _run_guard(self.tmpdir, self.registry_path, ["--json"])

        self.assertEqual(1, result.returncode)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertGreaterEqual(len(payload["matches"]), 1)
        match = payload["matches"][0]
        self.assertEqual(leak_path, match["path"])
        self.assertIn("hash_prefix", match)
        self.assertEqual(12, len(match["hash_prefix"]))
        # The plaintext token must never appear in the report.
        self.assertNotIn(INJECTED_TOKEN, result.stdout)
        self.assertNotIn(INJECTED_TOKEN, result.stderr)

    def test_clean_tree_passes(self) -> None:
        self._write("src/clean.py", "value = 'nothing-to-see-here'\n")

        result = _run_guard(self.tmpdir, self.registry_path)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("result: CLEAN", result.stdout)

    def test_registry_rejects_plaintext_entry(self) -> None:
        bad_registry = os.path.join(self.tmpdir, "bad_registry.json")
        with open(bad_registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": ["not-a-hash"]}, handle)

        result = _run_guard(self.tmpdir, bad_registry)

        self.assertEqual(2, result.returncode)
        self.assertIn("SHA-256", result.stderr)

    def test_missing_registry_is_usage_error(self) -> None:
        missing = os.path.join(self.tmpdir, "does-not-exist.json")

        result = _run_guard(self.tmpdir, missing)

        self.assertEqual(2, result.returncode)


if __name__ == "__main__":
    unittest.main()
