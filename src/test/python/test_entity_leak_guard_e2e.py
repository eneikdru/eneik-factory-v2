"""End-to-end tests for the operator journey (BARCAN-TAG-06).

Runs the real CLI as a subprocess on a temporary repository containing a
leak. The run must abort before commit (non-zero exit), the operator must see
the offending file and line, and the blocked value must never be printed.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


class EndToEndTests(unittest.TestCase):
    def _registry(self, digests) -> str:
        handle = tempfile.NamedTemporaryFile(
            mode="w", suffix=".json", delete=False, encoding="utf-8"
        )
        try:
            json.dump({"blocked_hashes": list(digests)}, handle)
        finally:
            handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def _run(self, root: str, registry: str, *extra):
        return subprocess.run(
            [
                sys.executable,
                str(GUARD_PATH),
                "--root",
                root,
                "--registry",
                registry,
                *extra,
            ],
            capture_output=True,
            text=True,
            check=False,
        )

    def test_leak_aborts_and_reports_file_and_line(self):
        seeded = "ENT-007"
        with tempfile.TemporaryDirectory() as root:
            leak_file = Path(root, "leaky.py")
            leak_file.write_text(
                "# header\nvalue = '%s'\n" % seeded, encoding="utf-8"
            )
            registry = self._registry([_sha256(seeded)])
            result = self._run(root, registry)
            self.assertEqual(result.returncode, 1)
            self.assertIn("LEAK", result.stdout)
            self.assertIn("leaky.py:2", result.stdout)
            self.assertIn("hash_prefix=", result.stdout)
            self.assertNotIn(seeded, result.stdout)
            self.assertNotIn(seeded, result.stderr)

    def test_clean_repository_exits_zero(self):
        with tempfile.TemporaryDirectory() as root:
            Path(root, "clean.py").write_text("x = 1\n", encoding="utf-8")
            registry = self._registry([_sha256("ENT-007")])
            result = self._run(root, registry)
            self.assertEqual(result.returncode, 0)
            self.assertIn("result: CLEAN", result.stdout)

    def test_json_output_contains_no_plaintext(self):
        seeded = "ENT-007"
        with tempfile.TemporaryDirectory() as root:
            Path(root, "leaky.py").write_text(
                "value = '%s'\n" % seeded, encoding="utf-8"
            )
            registry = self._registry([_sha256(seeded)])
            result = self._run(root, registry, "--json")
            self.assertEqual(result.returncode, 1)
            payload = json.loads(result.stdout)
            self.assertTrue(payload["leaked"])
            self.assertEqual(len(payload["matches"]), 1)
            self.assertNotIn(seeded, result.stdout)

    def test_missing_registry_exits_two(self):
        with tempfile.TemporaryDirectory() as root:
            result = self._run(root, "/nonexistent/blocked_hashes.json")
            self.assertEqual(result.returncode, 2)
            self.assertIn("entity_leak_guard", result.stderr)


if __name__ == "__main__":
    unittest.main()
