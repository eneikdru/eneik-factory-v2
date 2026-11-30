#!/usr/bin/env python3
"""Falsification tests for scripts/entity_leak_guard.py.

These tests deliberately inject a blocked token into a fixture tree and assert
that the guard fails (non-zero exit) and that its report names only the hash
prefix and the file path - never the plaintext token.

Run with:
    python3 -m pytest scripts/test_entity_leak_guard.py -q
or, without pytest:
    python3 scripts/test_entity_leak_guard.py
"""

from __future__ import annotations

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import entity_leak_guard as guard  # noqa: E402


# A synthetic blocked token used only inside this test. It is never committed
# as a plaintext name in the repository: the fixture writes it to a temp dir
# and the registry stores only its SHA-256 digest.
INJECTED_TOKEN = "ZzInjectedBlockedTokenQq"


def _write(path: str, content: str) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(content)


class LeakGuardFalsificationTest(unittest.TestCase):

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.registry_path = os.path.join(self.root, "blocked_hashes.json")
        digest = guard.sha256_hex(INJECTED_TOKEN)
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [digest]}, handle)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_clean_tree_passes_with_exit_zero(self) -> None:
        _write(os.path.join(self.root, "src", "clean.py"), "print('hello')\n")

        code = guard.main(["--root", self.root, "--registry", self.registry_path, "--quiet"])

        self.assertEqual(0, code)

    def test_injected_blocked_token_fails_with_non_zero_exit(self) -> None:
        _write(
            os.path.join(self.root, "src", "leaking.py"),
            "value = '%s'\n" % INJECTED_TOKEN,
        )

        code = guard.main(["--root", self.root, "--registry", self.registry_path, "--quiet"])

        self.assertEqual(1, code)

    def test_report_names_only_hash_prefix_and_path(self) -> None:
        leaking_path = os.path.join(self.root, "src", "leaking.py")
        _write(leaking_path, "value = '%s'\n" % INJECTED_TOKEN)

        blocked = guard.load_blocked_hashes(self.registry_path)
        report = guard.scan(self.root, blocked)

        self.assertTrue(report.leaked)
        self.assertEqual(1, len(report.matches))
        match = report.matches[0]
        self.assertEqual(leaking_path, match.path)
        self.assertEqual(guard.sha256_hex(INJECTED_TOKEN)[: guard.HASH_PREFIX_LEN], match.hash_prefix)

        rendered = guard.format_report(report)
        self.assertIn("hash_prefix=", rendered)
        self.assertIn(leaking_path, rendered)
        self.assertNotIn(INJECTED_TOKEN, rendered)

    def test_json_report_contains_no_plaintext(self) -> None:
        _write(os.path.join(self.root, "src", "leaking.py"), "value = '%s'\n" % INJECTED_TOKEN)

        blocked = guard.load_blocked_hashes(self.registry_path)
        report = guard.scan(self.root, blocked)
        payload = json.dumps(report.as_dict(), sort_keys=True)

        self.assertNotIn(INJECTED_TOKEN, payload)
        self.assertIn("hash_prefix", payload)

    def test_registry_rejects_plaintext_entry(self) -> None:
        bad_registry = os.path.join(self.root, "bad_registry.json")
        with open(bad_registry, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [INJECTED_TOKEN]}, handle)

        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(bad_registry)

    def test_missing_registry_is_a_config_error_exit_two(self) -> None:
        missing = os.path.join(self.root, "does-not-exist.json")

        code = guard.main(["--root", self.root, "--registry", missing, "--quiet"])

        self.assertEqual(2, code)

    def test_skipped_directories_are_not_scanned(self) -> None:
        _write(os.path.join(self.root, ".eneik", "leaking.py"), "value = '%s'\n" % INJECTED_TOKEN)

        code = guard.main(["--root", self.root, "--registry", self.registry_path, "--quiet"])

        self.assertEqual(0, code)

    def test_binary_extensions_are_not_scanned(self) -> None:
        _write(os.path.join(self.root, "src", "image.png"), INJECTED_TOKEN)

        code = guard.main(["--root", self.root, "--registry", self.registry_path, "--quiet"])

        self.assertEqual(0, code)


if __name__ == "__main__":
    unittest.main()
