#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard (BARCAN-TAG-07).

These tests prove the acceptance criteria of the leak-guard slice without
committing any plaintext blocked name:

  * an injected blocked token makes the guard exit non-zero and report only
    file path, line number and hash prefix;
  * a clean tree makes the guard exit zero and report how many files and
    hashes were compared;
  * the guard's own source, stdout and log output never contain a plaintext
    blocked name;
  * one implementation covers code, prompts, logs and context bundles.

Run with::

    python3 -m pytest scripts/test_entity_leak_guard.py -q

or, without pytest::

    python3 scripts/test_entity_leak_guard.py
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD = os.path.join(HERE, "entity_leak_guard.py")

# Synthetic tokens used only inside this test. They are not real entity names
# and are never written to the production registry.
BLOCKED_TOKEN = "ZzqSyntheticBlockedToken9f3a"
CLEAN_TOKEN = "ZzqSyntheticCleanToken7b1c"


def sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def write_registry(directory: str, digests) -> str:
    path = os.path.join(directory, "blocked_hashes.json")
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def run_guard(root: str, registry: str, extra_args=None):
    argv = [sys.executable, GUARD, "--root", root, "--registry", registry]
    if extra_args:
        argv.extend(extra_args)
    return subprocess.run(
        argv,
        capture_output=True,
        text=True,
        check=False,
    )


class LeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = self._tmp.name
        self.registry = write_registry(self.root, [sha256_hex(BLOCKED_TOKEN)])

    def _write(self, relative_path: str, content: str) -> str:
        full = os.path.join(self.root, relative_path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full

    def test_injected_token_exits_non_zero_and_reports_only_hash_prefix(self):
        target = self._write(
            "src/leaky.py",
            "# harmless header\nvalue = '%s'\n" % BLOCKED_TOKEN,
        )
        result = run_guard(self.root, self.registry)

        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn("LEAK", result.stdout)
        self.assertIn(target, result.stdout)
        self.assertIn(":2", result.stdout)
        self.assertIn(sha256_hex(BLOCKED_TOKEN)[:12], result.stdout)
        # The plaintext blocked name must never appear in the report.
        self.assertNotIn(BLOCKED_TOKEN, result.stdout)
        self.assertNotIn(BLOCKED_TOKEN, result.stderr)

    def test_clean_tree_exits_zero_and_reports_counts(self):
        self._write("src/clean.py", "value = '%s'\n" % CLEAN_TOKEN)
        result = run_guard(self.root, self.registry)

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("compared", result.stdout)
        self.assertIn("files", result.stdout)
        self.assertIn("result: CLEAN", result.stdout)
        self.assertNotIn(BLOCKED_TOKEN, result.stdout)

    def test_json_report_contains_no_plaintext(self):
        self._write("logs/run.log", "token=%s\n" % BLOCKED_TOKEN)
        result = run_guard(self.root, self.registry, ["--json"])

        self.assertEqual(result.returncode, 1, result.stderr)
        payload = json.loads(result.stdout)
        self.assertTrue(payload["leaked"])
        self.assertGreaterEqual(payload["files_scanned"], 1)
        self.assertGreaterEqual(payload["hashes_compared"], 1)
        for match in payload["matches"]:
            self.assertEqual(set(match.keys()), {"path", "line", "hash_prefix"})
            self.assertEqual(len(match["hash_prefix"]), 12)
        self.assertNotIn(BLOCKED_TOKEN, result.stdout)

    def test_single_implementation_covers_all_surfaces(self):
        surfaces = {
            "src/module.py": "x = '%s'\n" % BLOCKED_TOKEN,
            "prompts/agent.prompt": "context: %s\n" % BLOCKED_TOKEN,
            "logs/app.log": "event %s\n" % BLOCKED_TOKEN,
            "bundles/context.json": json.dumps({"name": BLOCKED_TOKEN}),
        }
        for relative_path, content in surfaces.items():
            self._write(relative_path, content)

        result = run_guard(self.root, self.registry, ["--json"])
        self.assertEqual(result.returncode, 1, result.stderr)
        payload = json.loads(result.stdout)
        matched_paths = {match["path"] for match in payload["matches"]}
        for relative_path in surfaces:
            self.assertIn(os.path.join(self.root, relative_path), matched_paths)
        self.assertNotIn(BLOCKED_TOKEN, result.stdout)

    def test_guard_source_contains_no_plaintext_blocked_name(self):
        with open(GUARD, "r", encoding="utf-8") as handle:
            source = handle.read()
        self.assertNotIn(BLOCKED_TOKEN, source)

    def test_registry_rejects_non_digest_entries(self):
        bad_registry = write_registry(self.root, [BLOCKED_TOKEN])
        result = run_guard(self.root, bad_registry)
        self.assertEqual(result.returncode, 2, result.stdout)
        self.assertNotIn(BLOCKED_TOKEN, result.stdout)

    def test_missing_registry_is_a_config_error(self):
        missing = os.path.join(self.root, "does-not-exist.json")
        result = run_guard(self.root, missing)
        self.assertEqual(result.returncode, 2, result.stdout)


if __name__ == "__main__":
    unittest.main()
