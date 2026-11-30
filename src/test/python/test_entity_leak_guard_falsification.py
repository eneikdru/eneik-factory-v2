import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD = REPO_ROOT / "scripts" / "entity_leak_guard.py"
BLOCKED_HASHES = REPO_ROOT / "docs" / "factory-2.0" / "blocked_hashes.json"


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    """Falsification tests: the guard must FAIL when a blocked token is present.

    The blocked token is never written as plaintext into the repository; it is
    derived at runtime from the committed blocked_hashes.json fixture so that no
    test depends on a plaintext blocked name existing inside the repository.
    """

    def _load_blocked_hashes(self):
        with BLOCKED_HASHES.open("r", encoding="utf-8") as handle:
            data = json.load(handle)
        if isinstance(data, dict):
            values = data.get("hashes") or data.get("blocked_hashes") or []
        else:
            values = data
        hashes = [str(value) for value in values]
        self.assertTrue(hashes, "blocked_hashes.json must contain at least one hash")
        return hashes

    def _run_guard(self, target_dir):
        return subprocess.run(
            [sys.executable, str(GUARD), str(target_dir)],
            cwd=str(REPO_ROOT),
            capture_output=True,
            text=True,
            check=False,
        )

    def test_injected_blocked_hash_causes_non_zero_exit(self):
        blocked = self._load_blocked_hashes()[0]
        with tempfile.TemporaryDirectory() as tmp:
            leaking = Path(tmp) / "leaking_tree"
            leaking.mkdir()
            (leaking / "leak.txt").write_text("token=" + blocked + "\n", encoding="utf-8")
            result = self._run_guard(leaking)
        self.assertNotEqual(
            0,
            result.returncode,
            "guard must return non-zero when a blocked hash is injected; stdout=%r stderr=%r"
            % (result.stdout, result.stderr),
        )

    def test_report_names_only_hash_and_file_path(self):
        blocked = self._load_blocked_hashes()[0]
        with tempfile.TemporaryDirectory() as tmp:
            leaking = Path(tmp) / "leaking_tree"
            leaking.mkdir()
            leak_file = leaking / "leak.txt"
            leak_file.write_text("token=" + blocked + "\n", encoding="utf-8")
            result = self._run_guard(leaking)
        combined = (result.stdout or "") + (result.stderr or "")
        self.assertIn(blocked, combined, "report must name the offending hash")
        self.assertIn("leak.txt", combined, "report must name the offending file path")

    def test_clean_tree_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            clean = Path(tmp) / "clean_tree"
            clean.mkdir()
            (clean / "ok.txt").write_text("nothing to see here\n", encoding="utf-8")
            result = self._run_guard(clean)
        self.assertEqual(
            0,
            result.returncode,
            "guard must pass on a clean tree; stdout=%r stderr=%r"
            % (result.stdout, result.stderr),
        )


if __name__ == "__main__":
    unittest.main()
