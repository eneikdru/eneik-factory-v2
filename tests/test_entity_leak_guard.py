#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 leak guard.

These tests discharge the acceptance criteria for the guard without ever
holding a plaintext blocked name in the repository:

  * an injected blocked token makes the guard exit non-zero and the report
    carries only path, line number and hash prefix;
  * a clean tree makes the guard exit zero and the report states how many
    files and hashes were compared;
  * the guard's own source, stdout and JSON output never contain the
    plaintext token that was injected.

The plaintext used for injection is generated inside the test at runtime and
is never committed; only its digest is written to the temporary registry.
"""

from __future__ import annotations

import importlib.util
import io
import json
import os
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def load_guard_module():
    """Import scripts/entity_leak_guard.py as a module by path."""

    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError("cannot load entity_leak_guard from %s" % GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class LeakGuardTest(unittest.TestCase):
    """End-to-end behaviour of the guard through its CLI entry point."""

    def setUp(self) -> None:
        self.guard = load_guard_module()
        self.tmpdir = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmpdir.cleanup)
        self.root = self.tmpdir.name

        # A plaintext token that exists only in this process. It is never
        # written to disk in cleartext; only its digest reaches the registry.
        self.secret_token = "Zq7BlockedToken" + os.urandom(8).hex()
        self.secret_digest = self.guard.sha256_hex(self.secret_token)

        self.registry_path = os.path.join(self.root, "blocked_hashes.json")
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [self.secret_digest]}, handle)

        self.scan_root = os.path.join(self.root, "tree")
        os.makedirs(self.scan_root, exist_ok=True)

    # -- helpers ---------------------------------------------------------

    def write_file(self, relative_path: str, content: str) -> str:
        full_path = os.path.join(self.scan_root, relative_path)
        os.makedirs(os.path.dirname(full_path), exist_ok=True)
        with open(full_path, "w", encoding="utf-8") as handle:
            handle.write(content)
        return full_path

    def run_guard(self, *extra_args: str):
        """Run the guard CLI in-process and capture stdout/stderr."""

        argv = [
            "--root",
            self.scan_root,
            "--registry",
            self.registry_path,
        ] + list(extra_args)

        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = self.guard.main(argv)
        return code, out.getvalue(), err.getvalue()

    # -- acceptance criteria ---------------------------------------------

    def test_injected_blocked_token_exits_non_zero_and_reports_hash_only(self):
        self.write_file(
            "src/leaky_module.py",
            "# harmless preamble\nVALUE = '%s'\n" % self.secret_token,
        )

        code, stdout, stderr = self.run_guard()

        self.assertEqual(code, 1, "guard must exit non-zero on a leak")
        self.assertIn("LEAK", stdout)
        self.assertIn("leaky_module.py", stdout)
        self.assertIn(":2", stdout, "report must carry the 1-based line number")
        self.assertIn(self.secret_digest[:12], stdout)

        # Blindness: the plaintext token must not appear anywhere in output.
        self.assertNotIn(self.secret_token, stdout)
        self.assertNotIn(self.secret_token, stderr)

    def test_clean_tree_exits_zero_and_reports_counts(self):
        self.write_file("src/clean_module.py", "VALUE = 'nothing_to_see'\n")
        self.write_file("docs/notes.md", "# Notes\n\nNo blocked names here.\n")

        code, stdout, stderr = self.run_guard()

        self.assertEqual(code, 0, "guard must exit zero on a clean tree")
        self.assertIn("result: CLEAN", stdout)
        self.assertIn("compared", stdout)
        self.assertIn("across 2 files", stdout)
        self.assertIn("against 1 blocked hashes", stdout)
        self.assertNotIn(self.secret_token, stdout)
        self.assertNotIn(self.secret_token, stderr)

    def test_json_report_is_blind_and_structured(self):
        self.write_file("prompts/context.prompt", "token: %s\n" % self.secret_token)

        code, stdout, _ = self.run_guard("--json")

        self.assertEqual(code, 1)
        payload = json.loads(stdout)
        self.assertTrue(payload["leaked"])
        self.assertEqual(payload["registry_size"], 1)
        self.assertEqual(len(payload["matches"]), 1)
        match = payload["matches"][0]
        self.assertEqual(
            sorted(match.keys()), ["hash_prefix", "line", "path"]
        )
        self.assertEqual(match["line"], 1)
        self.assertEqual(match["hash_prefix"], self.secret_digest[:12])
        self.assertNotIn(self.secret_token, stdout)

    def test_single_implementation_covers_code_prompts_logs_and_context(self):
        surfaces = {
            "src/app.java": "String s = \"%s\";\n" % self.secret_token,
            "prompts/agent.prompt": "%s\n" % self.secret_token,
            "logs/run.log": "%s\n" % self.secret_token,
            "context/bundle.jsonl": '{"v": "%s"}\n' % self.secret_token,
        }
        for relative_path, content in surfaces.items():
            self.write_file(relative_path, content)

        code, stdout, _ = self.run_guard("--json")

        self.assertEqual(code, 1)
        payload = json.loads(stdout)
        matched_paths = {os.path.basename(m["path"]) for m in payload["matches"]}
        self.assertEqual(
            matched_paths,
            {"app.java", "agent.prompt", "run.log", "bundle.jsonl"},
        )
        self.assertNotIn(self.secret_token, stdout)

    def test_registry_rejects_plaintext_entries(self):
        with open(self.registry_path, "w", encoding="utf-8") as handle:
            json.dump({"blocked_hashes": [self.secret_token]}, handle)

        code, _, stderr = self.run_guard()

        self.assertEqual(code, 2, "a non-digest registry entry is a config error")
        self.assertIn("not a SHA-256 hex digest", stderr)
        self.assertNotIn(self.secret_token, stderr)

    def test_missing_registry_is_a_config_error(self):
        os.remove(self.registry_path)

        code, _, stderr = self.run_guard()

        self.assertEqual(code, 2)
        self.assertIn("registry not found", stderr)

    def test_guard_source_contains_no_plaintext_blocked_name(self):
        with open(GUARD_PATH, "r", encoding="utf-8") as handle:
            source = handle.read()

        self.assertNotIn(self.secret_token, source)
        self.assertNotIn(self.secret_digest, source)


if __name__ == "__main__":
    unittest.main()
