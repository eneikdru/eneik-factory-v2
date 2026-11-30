"""Unit tests for the blind salted SHA-256 entity leak guard.

Covers: salted digest comparison, malformed-line handling, exit-code mapping,
and the injected-token falsification case (Popper D008).
"""

from __future__ import annotations

import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

import entity_leak_guard as guard  # noqa: E402


class SaltedDigestTest(unittest.TestCase):
    def test_digest_is_deterministic(self) -> None:
        self.assertEqual(
            guard.salted_digest("ENT-001"), guard.salted_digest("ENT-001")
        )

    def test_digest_depends_on_salt(self) -> None:
        self.assertNotEqual(
            guard.salted_digest("ENT-001", salt="a"),
            guard.salted_digest("ENT-001", salt="b"),
        )

    def test_digest_is_sha256_hex(self) -> None:
        digest = guard.salted_digest("ENT-001")
        self.assertEqual(len(digest), 64)
        int(digest, 16)  # raises if not hex

    def test_none_token_rejected(self) -> None:
        with self.assertRaises(ValueError):
            guard.salted_digest(None)  # type: ignore[arg-type]


class RegistryTest(unittest.TestCase):
    def _write(self, content: str) -> str:
        handle = tempfile.NamedTemporaryFile(
            "w", suffix=".txt", delete=False, encoding="utf-8"
        )
        handle.write(content)
        handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def test_plaintext_entries_are_hashed(self) -> None:
        path = self._write("ENT-001\n# comment\n\nENT-002\n")
        digests = guard.load_registry(path)
        self.assertIn(guard.salted_digest("ENT-001"), digests)
        self.assertIn(guard.salted_digest("ENT-002"), digests)
        self.assertEqual(len(digests), 2)

    def test_precomputed_digest_accepted(self) -> None:
        digest = guard.salted_digest("ENT-003")
        path = self._write(digest + "\n")
        self.assertIn(digest, guard.load_registry(path))

    def test_malformed_hex_line_raises(self) -> None:
        path = self._write("deadbeef\n")
        with self.assertRaises(ValueError):
            guard.load_registry(path)


class ScanTest(unittest.TestCase):
    def test_clean_text_has_no_findings(self) -> None:
        blocked = {guard.salted_digest("ENT-001")}
        self.assertEqual(guard.scan_text("nothing here", blocked), [])

    def test_injected_token_is_falsified(self) -> None:
        # Falsification: actively inject the blocked token and prove detection.
        blocked = {guard.salted_digest("ENT-001")}
        findings = guard.scan_text("prefix ENT-001 suffix", blocked, path="x.txt")
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].path, "x.txt")
        self.assertEqual(findings[0].line, 1)

    def test_finding_does_not_render_plaintext(self) -> None:
        blocked = {guard.salted_digest("ENT-001")}
        findings = guard.scan_text("ENT-001", blocked, path="x.txt")
        rendered = findings[0].render()
        self.assertNotIn("ENT-001", rendered)
        self.assertIn("x.txt:1", rendered)

    def test_line_numbers_are_one_based(self) -> None:
        blocked = {guard.salted_digest("ENT-001")}
        findings = guard.scan_text("a\nb\nENT-001\n", blocked)
        self.assertEqual(findings[0].line, 3)


class ExitCodeTest(unittest.TestCase):
    def test_clean_maps_to_zero(self) -> None:
        self.assertEqual(guard.exit_code_for([]), guard.EXIT_CLEAN)

    def test_leak_maps_to_one(self) -> None:
        finding = guard.Finding(path="x", line=1, digest="0" * 64)
        self.assertEqual(guard.exit_code_for([finding]), guard.EXIT_LEAK)

    def test_missing_registry_maps_to_usage(self) -> None:
        code = guard.main(["--registry", "/nonexistent/registry.txt", "."])
        self.assertEqual(code, guard.EXIT_USAGE)


if __name__ == "__main__":
    unittest.main()
