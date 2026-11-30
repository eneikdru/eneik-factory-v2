"""Falsification tests for the blind SHA-256 leak guard.

Each test states the claim it falsifies. No plaintext blocked name appears in
this file: the injected token is generated at test time and only its digest is
written to the blocked-hash fixture.
"""

from __future__ import annotations

import io
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import audit_pr  # noqa: E402
import entity_leak_guard  # noqa: E402


def _write(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


class EntityLeakGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        self.blocked_file = self.root / "blocked_hashes.json"

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def _block(self, token: str) -> str:
        digest = entity_leak_guard.sha256_hex(token)
        self.blocked_file.write_text(f'["{digest}"]', encoding="utf-8")
        return digest

    def test_injected_blocked_token_exits_non_zero(self) -> None:
        """Claim: a file containing a blocked token makes the guard exit non-zero."""
        token = "injected-token-" + "a1b2c3"
        digest = self._block(token)
        _write(self.root / "src" / "leaky.txt", f"prefix {token} suffix\n")
        out = io.StringIO()
        with redirect_stdout(out):
            code = entity_leak_guard.main(
                ["--blocked-hashes", str(self.blocked_file), "--root", str(self.root)]
            )
        self.assertEqual(code, 1)
        rendered = out.getvalue()
        self.assertIn("leaky.txt:1:", rendered)
        self.assertIn(digest[: entity_leak_guard.HASH_PREFIX_LEN], rendered)
        self.assertNotIn(token, rendered)

    def test_clean_tree_exits_zero_and_reports_counts(self) -> None:
        """Claim: a clean tree exits zero and reports files and hashes compared."""
        self._block("never-present-token")
        _write(self.root / "src" / "clean.txt", "nothing to see here\n")
        out = io.StringIO()
        with redirect_stdout(out):
            code = entity_leak_guard.main(
                ["--blocked-hashes", str(self.blocked_file), "--root", str(self.root)]
            )
        self.assertEqual(code, 0)
        rendered = out.getvalue()
        self.assertIn("files_scanned=", rendered)
        self.assertIn("hashes_compared=", rendered)
        self.assertIn("matches=0", rendered)

    def test_guard_output_never_contains_plaintext(self) -> None:
        """Claim: stdout and stderr contain hashes and file references only."""
        token = "secret-blocked-name"
        self._block(token)
        _write(self.root / "src" / "leaky.txt", f"{token}\n")
        out = io.StringIO()
        err = io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            entity_leak_guard.main(
                ["--blocked-hashes", str(self.blocked_file), "--root", str(self.root)]
            )
        combined = out.getvalue() + err.getvalue()
        self.assertNotIn(token, combined)

    def test_single_implementation_covers_all_surfaces(self) -> None:
        """Claim: code, prompts, logs and context bundles are covered by one scan."""
        token = "surface-token"
        digest = self._block(token)
        surfaces = [
            self.root / "src" / "main.py",
            self.root / "prompts" / "system.txt",
            self.root / "logs" / "app.log",
            self.root / "context" / "bundle.json",
        ]
        for surface in surfaces:
            _write(surface, f"value={token}\n")
        report = entity_leak_guard.scan(
            [self.root], entity_leak_guard.load_blocked_hashes(self.blocked_file)
        )
        matched_paths = {match.path for match in report.matches}
        for surface in surfaces:
            self.assertIn(str(surface), matched_paths)
        for match in report.matches:
            self.assertEqual(match.hash_prefix, digest[: entity_leak_guard.HASH_PREFIX_LEN])

    def test_audit_pr_blocks_on_match(self) -> None:
        """Claim: audit_pr returns non-zero when the guard finds a blocked digest."""
        token = "audit-blocked-token"
        self._block(token)
        _write(self.root / "src" / "leaky.txt", f"{token}\n")
        out = io.StringIO()
        err = io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = audit_pr.run(
                ["--blocked-hashes", str(self.blocked_file), "--root", str(self.root)]
            )
        self.assertEqual(code, 1)
        self.assertNotIn(token, out.getvalue() + err.getvalue())

    def test_audit_pr_passes_on_clean_tree(self) -> None:
        """Claim: audit_pr returns zero on a clean tree."""
        self._block("absent-token")
        _write(self.root / "src" / "clean.txt", "clean\n")
        out = io.StringIO()
        with redirect_stdout(out):
            code = audit_pr.run(
                ["--blocked-hashes", str(self.blocked_file), "--root", str(self.root)]
            )
        self.assertEqual(code, 0)
        self.assertIn("audit_pr: OK", out.getvalue())

    def test_rejects_plaintext_blocked_entries(self) -> None:
        """Claim: the blocked-hash file cannot contain plaintext names."""
        self.blocked_file.write_text('["not-a-digest"]', encoding="utf-8")
        with self.assertRaises(ValueError):
            entity_leak_guard.load_blocked_hashes(self.blocked_file)


if __name__ == "__main__":
    unittest.main()
