#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests deliberately inject a blocked token into a fixture tree and assert
that the guard fails (non-zero exit) and that its report names only the hash
prefix and file path. The blocked digest is derived at runtime from a synthetic
string, so no plaintext blocked name is ever committed to the repository.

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

sys.path.insert(0, HERE)

import entity_leak_guard as guard  # noqa: E402


# A synthetic token that exists only inside this test process. It is never
# written to the repository as plaintext; only its digest is placed in the
# temporary registry used by the test.
SYNTHETIC_BLOCKED_TOKEN = "zzq-synthetic-blocked-token-7f3a"


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


class HashComparisonFalsificationTest(unittest.TestCase):
    """Unit-level: the hash comparison must fire on an injected token."""

    def test_injected_token_is_detected_and_report_carries_no_plaintext(self) -> None:
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)
        blocked = {digest}

        with tempfile.TemporaryDirectory() as tmp:
            leaking = os.path.join(tmp, "leaking.py")
            _write(leaking, "value = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN)

            report = guard.scan(tmp, blocked)

        self.assertTrue(report.leaked, "guard failed to detect an injected token")
        self.assertEqual(1, len(report.matches))
        match = report.matches[0]
        self.assertTrue(match.path.endswith("leaking.py"))
        self.assertEqual(digest[: guard.HASH_PREFIX_LEN], match.hash_prefix)

        rendered = guard.format_report(report)
        self.assertIn("LEAK DETECTED", rendered)
        self.assertIn(match.hash_prefix, rendered)
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, rendered)

    def test_clean_tree_reports_no_matches(self) -> None:
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)

        with tempfile.TemporaryDirectory() as tmp:
            _write(os.path.join(tmp, "clean.py"), "value = 'nothing-to-see'\n")
            report = guard.scan(tmp, {digest})

        self.assertFalse(report.leaked)
        self.assertEqual(0, len(report.matches))
        self.assertIn("CLEAN", guard.format_report(report))

    def test_registry_rejects_plaintext_entries(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry_path = os.path.join(tmp, "blocked_hashes.json")
            _write(
                registry_path,
                json.dumps({"blocked_hashes": [SYNTHETIC_BLOCKED_TOKEN]}),
            )
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(registry_path)


class CliGateFalsificationTest(unittest.TestCase):
    """Integration-level: the exit code is the gate."""

    def test_cli_exits_non_zero_on_seeded_leak(self) -> None:
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)

        with tempfile.TemporaryDirectory() as tmp:
            _write(
                os.path.join(tmp, "tree", "leaking.py"),
                "value = '%s'\n" % SYNTHETIC_BLOCKED_TOKEN,
            )
            registry_path = os.path.join(tmp, "blocked_hashes.json")
            _write(
                registry_path,
                json.dumps({"blocked_hashes": [digest]}),
            )

            completed = subprocess.run(
                [
                    sys.executable,
                    GUARD,
                    "--root",
                    os.path.join(tmp, "tree"),
                    "--registry",
                    registry_path,
                    "--json",
                ],
                capture_output=True,
                text=True,
                check=False,
            )

        self.assertEqual(1, completed.returncode, completed.stderr)
        payload = json.loads(completed.stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(1, len(payload["matches"]))
        self.assertEqual(digest[: guard.HASH_PREFIX_LEN], payload["matches"][0]["hash_prefix"])
        self.assertNotIn(SYNTHETIC_BLOCKED_TOKEN, completed.stdout)

    def test_cli_exits_zero_on_clean_tree(self) -> None:
        digest = guard.sha256_hex(SYNTHETIC_BLOCKED_TOKEN)

        with tempfile.TemporaryDirectory() as tmp:
            _write(os.path.join(tmp, "tree", "clean.py"), "value = 'ok'\n")
            registry_path = os.path.join(tmp, "blocked_hashes.json")
            _write(registry_path, json.dumps({"blocked_hashes": [digest]}))

            completed = subprocess.run(
                [
                    sys.executable,
                    GUARD,
                    "--root",
                    os.path.join(tmp, "tree"),
                    "--registry",
                    registry_path,
                    "--quiet",
                ],
                capture_output=True,
                text=True,
                check=False,
            )

        self.assertEqual(0, completed.returncode, completed.stderr)

    def test_cli_exits_two_on_malformed_registry(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry_path = os.path.join(tmp, "blocked_hashes.json")
            _write(registry_path, json.dumps({"blocked_hashes": ["not-a-digest"]}))

            completed = subprocess.run(
                [
                    sys.executable,
                    GUARD,
                    "--root",
                    tmp,
                    "--registry",
                    registry_path,
                    "--quiet",
                ],
                capture_output=True,
                text=True,
                check=False,
            )

        self.assertEqual(2, completed.returncode, completed.stderr)


if __name__ == "__main__":
    unittest.main()
