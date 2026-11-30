import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
GUARD = REPO_ROOT / "tools" / "entity_leak_guard.py"
BLOCKLIST = REPO_ROOT / "tools" / "entity_leak_blocklist.json"


def run_guard(args, cwd=None):
    """Run the guard as a subprocess so exit codes are the real contract."""
    return subprocess.run(
        [sys.executable, str(GUARD)] + args,
        cwd=str(cwd) if cwd else str(REPO_ROOT),
        capture_output=True,
        text=True,
    )


class EntityLeakGuardFalsificationTest(unittest.TestCase):
    """Falsification tests: prove the gate fails when it must."""

    def test_guard_script_exists(self):
        self.assertTrue(GUARD.is_file(), f"guard script missing at {GUARD}")

    def test_blocklist_contains_only_hashes(self):
        """No plaintext blocked name may live in the repository blocklist."""
        data = json.loads(BLOCKLIST.read_text(encoding="utf-8"))
        tokens = data.get("blocked_hashes") or data.get("hashes") or []
        self.assertIsInstance(tokens, list)
        for token in tokens:
            self.assertIsInstance(token, str)
            # A sha256 hex digest is 64 lowercase hex chars; anything else is suspect.
            self.assertRegex(
                token,
                r"^[0-9a-f]{64}$",
                "blocklist entries must be sha256 hex digests, never plaintext names",
            )

    def test_injected_blocked_hash_is_caught(self):
        """Inject a blocked hash token into a fixture tree; guard must exit non-zero."""
        data = json.loads(BLOCKLIST.read_text(encoding="utf-8"))
        tokens = data.get("blocked_hashes") or data.get("hashes") or []
        if not tokens:
            self.skipTest("blocklist is empty; nothing to inject")
        blocked = tokens[0]

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            leaking = tmp_path / "leaking.txt"
            leaking.write_text(f"harmless prefix {blocked} harmless suffix\n", encoding="utf-8")

            result = run_guard(["--root", str(tmp_path), "--blocklist", str(BLOCKLIST)])

            self.assertNotEqual(
                result.returncode,
                0,
                f"guard must fail on injected blocked hash; stdout={result.stdout!r} stderr={result.stderr!r}",
            )
            combined = (result.stdout + result.stderr).lower()
            self.assertIn(blocked, combined, "report must name the offending hash")
            self.assertIn("leaking.txt", combined, "report must name the offending file path")

    def test_clean_tree_passes(self):
        """A tree with no blocked tokens must pass with exit code 0."""
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            (tmp_path / "clean.txt").write_text("nothing to see here\n", encoding="utf-8")

            result = run_guard(["--root", str(tmp_path), "--blocklist", str(BLOCKLIST)])

            self.assertEqual(
                result.returncode,
                0,
                f"clean tree must pass; stdout={result.stdout!r} stderr={result.stderr!r}",
            )

    def test_report_names_only_hash_and_path(self):
        """Report must not echo surrounding plaintext context from the leaking file."""
        data = json.loads(BLOCKLIST.read_text(encoding="utf-8"))
        tokens = data.get("blocked_hashes") or data.get("hashes") or []
        if not tokens:
            self.skipTest("blocklist is empty; nothing to inject")
        blocked = tokens[0]
        secret_context = "SECRET_PLAINTEXT_SHOULD_NOT_LEAK"

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            leaking = tmp_path / "leaking.txt"
            leaking.write_text(f"{secret_context} {blocked}\n", encoding="utf-8")

            result = run_guard(["--root", str(tmp_path), "--blocklist", str(BLOCKLIST)])
            combined = result.stdout + result.stderr

            self.assertNotEqual(result.returncode, 0)
            self.assertNotIn(
                secret_context,
                combined,
                "report must not echo plaintext context from the leaking file",
            )


if __name__ == "__main__":
    unittest.main()
