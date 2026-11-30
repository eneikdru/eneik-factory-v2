"""Unit tests for the pure hashing and matching logic of the leak guard.

Covers: salted digest comparison, malformed-line handling, exit-code mapping,
and the injected-token falsification case (Popper D008).
"""

from __future__ import annotations

import io
import os
import tempfile
import unittest

from tools.leak_guard import entity_leak_guard as guard

SALT = "fixed-test-salt"
BLOCKED_TOKEN = "ZaphodBeeblebrox"
CLEAN_TOKEN = "OrdinaryIdentifier"


def _digest(token: str) -> str:
    return guard.salted_digest(token, SALT)


def _registry_text(*tokens: str) -> str:
    lines = [f"salt={SALT}"]
    lines.extend(_digest(t) for t in tokens)
    return "\n".join(lines) + "\n"


class SaltedDigestTest(unittest.TestCase):
    def test_digest_is_deterministic(self) -> None:
        self.assertEqual(_digest(BLOCKED_TOKEN), _digest(BLOCKED_TOKEN))

    def test_digest_depends_on_salt(self) -> None:
        self.assertNotEqual(
            guard.salted_digest(BLOCKED_TOKEN, "salt-a"),
            guard.salted_digest(BLOCKED_TOKEN, "salt-b"),
        )

    def test_digest_is_64_hex(self) -> None:
        self.assertRegex(_digest(BLOCKED_TOKEN), r"^[0-9a-f]{64}$")

    def test_non_str_rejected(self) -> None:
        with self.assertRaises(TypeError):
            guard.salted_digest(123, SALT)  # type: ignore[arg-type]


class ParseRegistryTest(unittest.TestCase):
    def test_parses_salt_and_digests(self) -> None:
        salt, digests = guard.parse_registry(
            io.StringIO(_registry_text(BLOCKED_TOKEN, CLEAN_TOKEN))
        )
        self.assertEqual(salt, SALT)
        self.assertEqual(digests, [_digest(BLOCKED_TOKEN), _digest(CLEAN_TOKEN)])

    def test_comments_and_blank_lines_ignored(self) -> None:
        text = f"# header\n\nsalt={SALT}\n\n{_digest(BLOCKED_TOKEN)}\n"
        salt, digests = guard.parse_registry(io.StringIO(text))
        self.assertEqual(salt, SALT)
        self.assertEqual(digests, [_digest(BLOCKED_TOKEN)])

    def test_missing_salt_line_rejected(self) -> None:
        with self.assertRaises(ValueError):
            guard.parse_registry(io.StringIO(_digest(BLOCKED_TOKEN) + "\n"))

    def test_empty_salt_rejected(self) -> None:
        with self.assertRaises(ValueError):
            guard.parse_registry(io.StringIO("salt=\n"))

    def test_malformed_digest_line_rejected(self) -> None:
        with self.assertRaises(ValueError):
            guard.parse_registry(io.StringIO(f"salt={SALT}\nnot-a-digest\n"))

    def test_uppercase_digest_rejected(self) -> None:
        with self.assertRaises(ValueError):
            guard.parse_registry(
                io.StringIO(f"salt={SALT}\n{_digest(BLOCKED_TOKEN).upper()}\n")
            )

    def test_empty_registry_rejected(self) -> None:
        with self.assertRaises(ValueError):
            guard.parse_registry(io.StringIO(""))


class ScanTextTest(unittest.TestCase):
    def test_clean_text_has_no_findings(self) -> None:
        findings = guard.scan_text("a.txt", "hello OrdinaryIdentifier\n", SALT, [_digest(BLOCKED_TOKEN)])
        self.assertEqual(findings, [])

    def test_injected_token_is_falsified(self) -> None:
        # Popper D008: actively inject the blocked token and require detection.
        text = "line one\nconst x = ZaphodBeeblebrox;\nline three\n"
        findings = guard.scan_text("src/app.js", text, SALT, [_digest(BLOCKED_TOKEN)])
        self.assertEqual(len(findings), 1)
        self.assertEqual(findings[0].path, "src/app.js")
        self.assertEqual(findings[0].line_number, 2)

    def test_finding_never_contains_token_value(self) -> None:
        text = "ZaphodBeeblebrox\n"
        findings = guard.scan_text("f.txt", text, SALT, [_digest(BLOCKED_TOKEN)])
        rendered = guard.format_report(findings)
        self.assertNotIn(BLOCKED_TOKEN, rendered)
        self.assertEqual(rendered, "f.txt:1")

    def test_wrong_salt_does_not_match(self) -> None:
        text = "ZaphodBeeblebrox\n"
        findings = guard.scan_text("f.txt", text, "other-salt", [_digest(BLOCKED_TOKEN)])
        self.assertEqual(findings, [])


class ExitCodeMappingTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name
        self.registry = os.path.join(self.root, "registry.txt")

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _write(self, name: str, content: str) -> None:
        path = os.path.join(self.root, name)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(content)

    def _write_registry(self, content: str) -> None:
        with open(self.registry, "w", encoding="utf-8") as handle:
            handle.write(content)

    def test_clean_repo_maps_to_allowed(self) -> None:
        self._write_registry(_registry_text(BLOCKED_TOKEN))
        self._write("clean.txt", "OrdinaryIdentifier\n")
        code, findings = guard.run(self.root, self.registry)
        self.assertEqual(code, guard.EXIT_ALLOWED)
        self.assertEqual(findings, [])

    def test_leaky_repo_maps_to_blocked(self) -> None:
        self._write_registry(_registry_text(BLOCKED_TOKEN))
        self._write("leak.txt", "ZaphodBeeblebrox\n")
        code, findings = guard.run(self.root, self.registry)
        self.assertEqual(code, guard.EXIT_BLOCKED)
        self.assertEqual(len(findings), 1)

    def test_missing_registry_maps_to_error(self) -> None:
        code, findings = guard.run(self.root, os.path.join(self.root, "nope.txt"))
        self.assertEqual(code, guard.EXIT_ERROR)
        self.assertEqual(findings, [])

    def test_malformed_registry_maps_to_error(self) -> None:
        self._write_registry("garbage\n")
        code, _ = guard.run(self.root, self.registry)
        self.assertEqual(code, guard.EXIT_ERROR)

    def test_main_returns_blocked_and_hides_value(self) -> None:
        self._write_registry(_registry_text(BLOCKED_TOKEN))
        self._write("leak.txt", "ZaphodBeeblebrox\n")
        stderr = io.StringIO()
        old = guard.sys.stderr
        guard.sys.stderr = stderr
        try:
            code = guard.main(["--root", self.root, "--registry", self.registry])
        finally:
            guard.sys.stderr = old
        self.assertEqual(code, guard.EXIT_BLOCKED)
        self.assertNotIn(BLOCKED_TOKEN, stderr.getvalue())
        self.assertIn("leak.txt:1", stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
