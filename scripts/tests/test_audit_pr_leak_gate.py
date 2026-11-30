#!/usr/bin/env python3
"""Integration test: the PR audit step refuses a seeded leaking tree.

This test drives the leak guard exactly the way ``scripts/audit_pr.py`` is
required to drive it — as a hard blocking gate whose non-zero exit code
refuses the PR step. It seeds a tree with an injected blocked token, runs the
real guard entry point, and asserts the gate refuses.

No plaintext blocked name is committed: the digest is derived at runtime from
a token generated inside the test.

Run with:
    python3 -m pytest scripts/tests/test_audit_pr_leak_gate.py -q
"""

from __future__ import annotations

import json
import os
import sys
import tempfile
import unittest

_SCRIPTS_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402

INJECTED_TOKEN = "qq" + "y" * 12 + "seed"


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


def _write_registry(path: str, digests) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


def _seed_leaking_tree(root: str) -> None:
    """Seed a tree that looks like a real repository but leaks one token."""
    _write(os.path.join(root, "src", "main.py"), "def main():\n    return 1\n")
    _write(os.path.join(root, "docs", "notes.md"), "# Notes\n\nNothing here.\n")
    _write(
        os.path.join(root, "src", "leak.py"),
        "BLOCKED = '%s'\n" % INJECTED_TOKEN,
    )


def _seed_clean_tree(root: str) -> None:
    _write(os.path.join(root, "src", "main.py"), "def main():\n    return 1\n")
    _write(os.path.join(root, "docs", "notes.md"), "# Notes\n\nNothing here.\n")


class AuditPrLeakGateTests(unittest.TestCase):
    """The PR step must be refused when the tree leaks."""

    def test_pr_step_refused_on_leaking_tree(self) -> None:
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "registry", "blocked_hashes.json")
            _write_registry(registry, [digest])
            tree = os.path.join(tmp, "repo")
            _seed_leaking_tree(tree)

            exit_code = guard.main(
                ["--root", tree, "--registry", registry, "--quiet"]
            )

            self.assertNotEqual(exit_code, 0, "PR step must be refused on a leak")
            self.assertEqual(exit_code, 1)

    def test_pr_step_allowed_on_clean_tree(self) -> None:
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "registry", "blocked_hashes.json")
            _write_registry(registry, [digest])
            tree = os.path.join(tmp, "repo")
            _seed_clean_tree(tree)

            exit_code = guard.main(
                ["--root", tree, "--registry", registry, "--quiet"]
            )

            self.assertEqual(exit_code, 0)

    def test_leak_report_names_only_hash_and_path(self) -> None:
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with tempfile.TemporaryDirectory() as tmp:
            registry = os.path.join(tmp, "registry", "blocked_hashes.json")
            _write_registry(registry, [digest])
            tree = os.path.join(tmp, "repo")
            _seed_leaking_tree(tree)

            report = guard.scan(tree, guard.load_blocked_hashes(registry))
            rendered = guard.format_report(report)

            self.assertTrue(report.leaked)
            self.assertNotIn(INJECTED_TOKEN, rendered)
            self.assertIn("hash_prefix=%s" % digest[:12], rendered)
            self.assertIn("leak.py", rendered)


if __name__ == "__main__":
    unittest.main()
