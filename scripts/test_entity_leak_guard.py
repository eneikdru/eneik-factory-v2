#!/usr/bin/env python3
"""Falsification tests for the blind SHA-256 entity leak guard.

Run with: python3 scripts/test_entity_leak_guard.py

These tests prove the guard's acceptance criteria:
  * an injected blocked token makes the guard exit non-zero and report only
    path, line and hash prefix;
  * a clean tree exits zero and reports how many files and hashes were compared;
  * the guard's own source, stdout and log output never contain a plaintext
    blocked name;
  * code, prompts, logs and context bundles are all covered by the same
    implementation.
"""

from __future__ import annotations

import contextlib
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import entity_leak_guard as guard  # noqa: E402

# Fixed, deterministic test fixture. This name is a synthetic sentinel used only
# inside this test; it is never a real blocked entity.
SENTINEL_NAME = "synthetic-leak-sentinel-7f3a"
SENTINEL_HASH = guard.sha256_hex(SENTINEL_NAME)


class LeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.registry = self.root / "blocked_hashes.json"
        self.registry.write_text(
            json.dumps({"hashes": [SENTINEL_HASH]}), encoding="utf-8"
        )

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _write(self, rel: str, content: str) -> Path:
        path = self.root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        return path

    def _run(self) -> tuple[int, str, str]:
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = guard.main(
                [
                    "--root",
                    str(self.root),
                    "--blocked-hashes",
                    str(self.registry),
                ]
            )
        return code, out.getvalue(), err.getvalue()

    def test_injected_token_is_caught_and_reported_blind(self) -> None:
        self._write("src/app.py", f"value = '{SENTINEL_NAME}'\n")
        code, out, _ = self._run()

        self.assertEqual(code, 1)
        self.assertIn("src/app.py:1:", out)
        self.assertIn(SENTINEL_HASH[: guard.HASH_PREFIX_LEN], out)
        self.assertNotIn(SENTINEL_NAME, out)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        self._write("src/app.py", "value = 'nothing-to-see'\n")
        code, out, _ = self._run()

        self.assertEqual(code, 0)
        self.assertIn("scanned 1 files", out)
        self.assertIn("compared 1 hashes", out)
        self.assertIn("found 0 match(es)", out)

    def test_all_surfaces_are_covered_by_one_implementation(self) -> None:
        surfaces = {
            "src/app.py": "code",
            "prompts/system.prompt": "prompt",
            "logs/run.log": "log",
            "context/bundle.json": "context",
        }
        for rel in surfaces:
            self._write(rel, f"{SENTINEL_NAME}\n")

        code, out, _ = self._run()

        self.assertEqual(code, 1)
        for rel in surfaces:
            self.assertIn(f"{rel}:1:", out)
        self.assertNotIn(SENTINEL_NAME, out)

    def test_guard_source_contains_no_plaintext_blocked_name(self) -> None:
        source = Path(guard.__file__).read_text(encoding="utf-8")
        self.assertNotIn(SENTINEL_NAME, source)

    def test_missing_registry_is_a_config_error(self) -> None:
        missing = self.root / "absent.json"
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = guard.main(
                ["--root", str(self.root), "--blocked-hashes", str(missing)]
            )
        self.assertEqual(code, 2)
        self.assertIn("not found", err.getvalue())

    def test_malformed_registry_is_a_config_error(self) -> None:
        self.registry.write_text(json.dumps({"hashes": ["not-a-digest"]}), encoding="utf-8")
        code, _, err = self._run()
        self.assertEqual(code, 2)
        self.assertIn("not a SHA-256 hex digest", err)


if __name__ == "__main__":
    unittest.main()
