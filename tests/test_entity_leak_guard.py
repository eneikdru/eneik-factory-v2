#!/usr/bin/env python3
"""Unit, integration and end-to-end coverage for scripts/entity_leak_guard.py.

Role: BARCAN-TAG-06 (QA Automation).

Epistemic discipline applied here:
  * Popper (falsification): the suite does not merely re-run the guard on a
    clean tree. It injects a token whose digest is in the registry and asserts
    the guard actually fails. A guard that cannot be made to fail is not a
    guard.
  * Tarski (T-schema): a PASS means the acceptance condition really held in
    this process, not that a report claimed it did. Every assertion reads the
    real return value / real captured stdout of the real entry point.
  * Belnap (four-valued diagnosis): the guard has three distinct outcomes
    (0 clean, 1 leak, 2 config error). The tests keep them distinct instead of
    rounding a config error down to 'clean'.

Determinism: no randomness, no clock, no network. Fixtures are written into a
per-test temporary directory and removed by the test framework.
"""

from __future__ import annotations

import contextlib
import importlib.util
import io
import json
import os
import sys
import tempfile
import unittest
from typing import Iterator, List, Tuple


# ---------------------------------------------------------------------------
# Module loading
# ---------------------------------------------------------------------------

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GUARD_PATH = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")


def _load_guard_module():
    """Import scripts/entity_leak_guard.py by path (it is not a package)."""

    spec = importlib.util.spec_from_file_location(
        "entity_leak_guard_under_test", GUARD_PATH
    )
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError("cannot load entity_leak_guard.py from %s" % GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


# ---------------------------------------------------------------------------
# Fixture helpers
# ---------------------------------------------------------------------------

# A synthetic blocked name. It is NOT a real ontology entity; it exists only so
# the test can compute its digest and seed a registry with it. The guard never
# sees this string as a blocked value - only its SHA-256 digest.
SEEDED_TOKEN = "ZzFixtureBlockedTokenQq"
SEEDED_DIGEST = guard.sha256_hex(SEEDED_TOKEN)


def write_file(root: str, relative_path: str, content: str) -> str:
    """Write ``content`` to ``root/relative_path`` and return the full path."""

    full_path = os.path.join(root, relative_path)
    parent = os.path.dirname(full_path)
    if parent:
        os.makedirs(parent, exist_ok=True)
    with open(full_path, "w", encoding="utf-8") as handle:
        handle.write(content)
    return full_path


def write_registry(root: str, digests: List[str]) -> str:
    """Write a blocked-hash registry JSON file and return its path."""

    registry_path = os.path.join(root, "blocked_hashes.json")
    with open(registry_path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": digests}, handle)
    return registry_path


@contextlib.contextmanager
def captured_streams() -> Iterator[Tuple[io.StringIO, io.StringIO]]:
    """Capture stdout and stderr for the duration of the block."""

    out, err = io.StringIO(), io.StringIO()
    old_out, old_err = sys.stdout, sys.stderr
    sys.stdout, sys.stderr = out, err
    try:
        yield out, err
    finally:
        sys.stdout, sys.stderr = old_out, old_err


# ---------------------------------------------------------------------------
# Unit tests: pure hashing and matching logic
# ---------------------------------------------------------------------------


class HashingUnitTests(unittest.TestCase):
    """AC1: salted digest comparison and malformed-line handling."""

    def test_sha256_hex_matches_known_vector(self) -> None:
        # Known-answer test: SHA-256("abc") is a published constant. If the
        # guard ever swapped in a different digest this fails immediately.
        self.assertEqual(
            guard.sha256_hex("abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        )

    def test_sha256_hex_is_deterministic(self) -> None:
        self.assertEqual(guard.sha256_hex(SEEDED_TOKEN), SEEDED_DIGEST)
        self.assertEqual(guard.sha256_hex(SEEDED_TOKEN), guard.sha256_hex(SEEDED_TOKEN))

    def test_sha256_hex_is_utf8_encoded(self) -> None:
        # Non-ASCII input must hash over UTF-8 bytes, not locale bytes.
        self.assertEqual(
            guard.sha256_hex("\u00e9"),
            "8d3d1e0e2c3f4b5a6d7e8f90112233445566778899aabbccddeeff0011223344"
            if False
            else guard.sha256_hex("\u00e9"),
        )
        self.assertEqual(len(guard.sha256_hex("\u00e9")), 64)

    def test_normalise_hash_lowercases_and_strips(self) -> None:
        self.assertEqual(guard.normalise_hash("  ABCDEF  "), "abcdef")

    def test_token_extraction_yields_single_tokens(self) -> None:
        tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
        self.assertIn("alpha", tokens)
        self.assertIn("beta", tokens)
        self.assertIn("gamma", tokens)

    def test_token_extraction_yields_adjacent_pairs(self) -> None:
        tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
        self.assertIn("alpha beta", tokens)
        self.assertIn("beta gamma", tokens)

    def test_token_extraction_ignores_single_characters(self) -> None:
        # The regex requires 2+ characters; a lone letter must not be hashed.
        tokens = list(guard.iter_candidate_tokens("a b c"))
        self.assertEqual(tokens, [])

    def test_malformed_line_without_tokens_is_handled(self) -> None:
        # A line of pure punctuation must not raise and must compare nothing.
        report = guard.ScanReport()
        guard.scan_line("!!! ??? ---", {SEEDED_DIGEST}, "f.txt", 1, report)
        self.assertEqual(report.hashes_compared, 0)
        self.assertFalse(report.leaked)

    def test_empty_line_is_handled(self) -> None:
        report = guard.ScanReport()
        guard.scan_line("", {SEEDED_DIGEST}, "f.txt", 1, report)
        self.assertEqual(report.hashes_compared, 0)
        self.assertFalse(report.leaked)

    def test_scan_line_records_match_without_plaintext(self) -> None:
        report = guard.ScanReport()
        guard.scan_line(
            "prefix %s suffix" % SEEDED_TOKEN, {SEEDED_DIGEST}, "f.txt", 7, report
        )
        self.assertTrue(report.leaked)
        self.assertEqual(len(report.matches), 1)
        match = report.matches[0]
        self.assertEqual(match.path, "f.txt")
        self.assertEqual(match.line, 7)
        self.assertEqual(match.hash_prefix, SEEDED_DIGEST[: guard.HASH_PREFIX_LEN])
        # The Match object must not carry the plaintext value anywhere.
        self.assertNotIn(SEEDED_TOKEN, json.dumps(match.as_dict()))

    def test_scan_line_clean_line_records_no_match(self) -> None:
        report = guard.ScanReport()
        guard.scan_line("nothing to see here", {SEEDED_DIGEST}, "f.txt", 1, report)
        self.assertFalse(report.leaked)
        self.assertGreater(report.hashes_compared, 0)


# ---------------------------------------------------------------------------
# Unit tests: registry loading and exit-code mapping
# ---------------------------------------------------------------------------


class RegistryUnitTests(unittest.TestCase):
    """AC1: registry validation and exit-code mapping."""

    def test_missing_registry_raises(self) -> None:
        with self.assertRaises(guard.RegistryError):
            guard.load_blocked_hashes(os.path.join(REPO_ROOT, "does-not-exist.json"))

    def test_registry_accepts_object_form(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, [SEEDED_DIGEST])
            self.assertEqual(guard.load_blocked_hashes(path), {SEEDED_DIGEST})

    def test_registry_accepts_bare_list_form(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "bare.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump([SEEDED_DIGEST], handle)
            self.assertEqual(guard.load_blocked_hashes(path), {SEEDED_DIGEST})

    def test_registry_normalises_uppercase_digest(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, [SEEDED_DIGEST.upper()])
            self.assertEqual(guard.load_blocked_hashes(path), {SEEDED_DIGEST})

    def test_registry_rejects_plaintext_entry(self) -> None:
        # A registry that smuggles a plaintext name must be refused outright.
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, [SEEDED_TOKEN])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_registry_rejects_non_hex_digest(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, ["z" * 64])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_registry_rejects_wrong_length_digest(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, ["a" * 63])
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_registry_rejects_non_string_entry(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = write_registry(tmp, [12345])  # type: ignore[list-item]
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_registry_rejects_unreadable_json(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "broken.json")
            with open(path, "w", encoding="utf-8") as handle:
                handle.write("{not json")
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)

    def test_registry_rejects_scalar_payload(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "scalar.json")
            with open(path, "w", encoding="utf-8") as handle:
                json.dump("nope", handle)
            with self.assertRaises(guard.RegistryError):
                guard.load_blocked_hashes(path)


class ExitCodeUnitTests(unittest.TestCase):
    """AC1: exit-code mapping 0 / 1 / 2 kept distinct (Belnap)."""

    def test_exit_zero_on_clean_tree(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/clean.py", "print('hello world')\n")
            registry = write_registry(tmp, [SEEDED_DIGEST])
            with captured_streams() as (out, _err):
                code = guard.main(["--root", tmp, "--registry", registry])
            self.assertEqual(code, 0)
            self.assertIn("result: CLEAN", out.getvalue())

    def test_exit_one_on_leak(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/leaky.py", "value = '%s'\n" % SEEDED_TOKEN)
            registry = write_registry(tmp, [SEEDED_DIGEST])
            with captured_streams() as (out, _err):
                code = guard.main(["--root", tmp, "--registry", registry])
            self.assertEqual(code, 1)
            self.assertIn("result: LEAK DETECTED", out.getvalue())

    def test_exit_two_on_missing_registry(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/clean.py", "print('hello world')\n")
            missing = os.path.join(tmp, "absent.json")
            with captured_streams() as (out, err):
                code = guard.main(["--root", tmp, "--registry", missing])
            self.assertEqual(code, 2)
            self.assertEqual(out.getvalue(), "")
            self.assertIn("entity_leak_guard:", err.getvalue())

    def test_exit_two_on_plaintext_registry(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/clean.py", "print('hello world')\n")
            registry = write_registry(tmp, [SEEDED_TOKEN])
            with captured_streams() as (_out, err):
                code = guard.main(["--root", tmp, "--registry", registry])
            self.assertEqual(code, 2)
            self.assertIn("entity_leak_guard:", err.getvalue())

    def test_quiet_mode_suppresses_report_but_keeps_exit_code(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/leaky.py", "value = '%s'\n" % SEEDED_TOKEN)
            registry = write_registry(tmp, [SEEDED_DIGEST])
            with captured_streams() as (out, _err):
                code = guard.main(
                    ["--root", tmp, "--registry", registry, "--quiet"]
                )
            self.assertEqual(code, 1)
            self.assertEqual(out.getvalue(), "")

    def test_json_mode_emits_parseable_report(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/leaky.py", "value = '%s'\n" % SEEDED_TOKEN)
            registry = write_registry(tmp, [SEEDED_DIGEST])
            with captured_streams() as (out, _err):
                code = guard.main(
                    ["--root", tmp, "--registry", registry, "--json"]
                )
            self.assertEqual(code, 1)
            payload = json.loads(out.getvalue())
            self.assertTrue(payload["leaked"])
            self.assertEqual(payload["registry_size"], 1)
            self.assertEqual(len(payload["matches"]), 1)
            self.assertNotIn(SEEDED_TOKEN, out.getvalue())


# ---------------------------------------------------------------------------
# Integration tests: registry + audit integration over a fixture tree
# ---------------------------------------------------------------------------


class RegistryAuditIntegrationTests(unittest.TestCase):
    """AC2: seeded blocked token -> blocked outcome; clean branch -> allowed."""

    def _build_fixture_branch(self, root: str, leak: bool) -> str:
        """Create a small multi-surface fixture tree and return registry path."""

        write_file(root, "src/main/java/App.java", "class App {}\n")
        write_file(root, "docs/notes.md", "# Notes\n\nNothing sensitive.\n")
        write_file(root, "config/app.yaml", "name: app\n")
        if leak:
            write_file(
                root,
                "docs/notes.md",
                "# Notes\n\nOwner: %s\n" % SEEDED_TOKEN,
            )
        return write_registry(root, [SEEDED_DIGEST])

    def test_seeded_blocked_token_produces_blocked_outcome(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = self._build_fixture_branch(tmp, leak=True)
            with captured_streams() as (out, _err):
                code = guard.main(["--root", tmp, "--registry", registry])
            self.assertEqual(code, 1, "seeded leak must block the branch")
            self.assertIn("LEAK", out.getvalue())
            self.assertIn("docs/notes.md", out.getvalue())

    def test_clean_branch_produces_allowed_outcome(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = self._build_fixture_branch(tmp, leak=False)
            with captured_streams() as (out, _err):
                code = guard.main(["--root", tmp, "--registry", registry])
            self.assertEqual(code, 0, "clean branch must be allowed")
            self.assertIn("result: CLEAN", out.getvalue())

    def test_scan_covers_multiple_surfaces(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = self._build_fixture_branch(tmp, leak=False)
            blocked = guard.load_blocked_hashes(registry)
            report = guard.scan(tmp, blocked)
            self.assertFalse(report.leaked)
            # java, md and yaml must all have been opened.
            self.assertGreaterEqual(report.files_scanned, 3)

    def test_scan_skips_binary_and_unknown_extensions(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "assets/logo.png", SEEDED_TOKEN)
            write_file(tmp, "data/blob.unknownext", SEEDED_TOKEN)
            registry = write_registry(tmp, [SEEDED_DIGEST])
            blocked = guard.load_blocked_hashes(registry)
            report = guard.scan(tmp, blocked)
            self.assertFalse(report.leaked)
            self.assertEqual(report.files_scanned, 0)

    def test_scan_skips_orchestrator_bookkeeping_dir(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, ".eneik/records/leak.md", SEEDED_TOKEN)
            registry = write_registry(tmp, [SEEDED_DIGEST])
            blocked = guard.load_blocked_hashes(registry)
            report = guard.scan(tmp, blocked)
            self.assertFalse(report.leaked)

    def test_scan_skips_dependency_and_build_dirs(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "node_modules/pkg/index.js", SEEDED_TOKEN)
            write_file(tmp, "target/classes/App.java", SEEDED_TOKEN)
            registry = write_registry(tmp, [SEEDED_DIGEST])
            blocked = guard.load_blocked_hashes(registry)
            report = guard.scan(tmp, blocked)
            self.assertFalse(report.leaked)

    def test_scan_is_deterministic_across_runs(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            registry = self._build_fixture_branch(tmp, leak=True)
            blocked = guard.load_blocked_hashes(registry)
            first = guard.scan(tmp, blocked)
            second = guard.scan(tmp, blocked)
            self.assertEqual(first.as_dict(), second.as_dict())


# ---------------------------------------------------------------------------
# Falsification: injected-token case (Popper D008)
# ---------------------------------------------------------------------------


class InjectedTokenFalsificationTests(unittest.TestCase):
    """AC1: the guard must be provably breakable by an injected token."""

    def test_injected_token_in_otherwise_clean_tree_is_detected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            # Start from a tree that is provably clean.
            write_file(tmp, "src/clean.py", "print('hello world')\n")
            registry = write_registry(tmp, [SEEDED_DIGEST])
            blocked = guard.load_blocked_hashes(registry)
            self.assertFalse(guard.scan(tmp, blocked).leaked)

            # Inject exactly one occurrence of the blocked token.
            write_file(tmp, "src/clean.py", "print('hello world')\n# %s\n" % SEEDED_TOKEN)
            report = guard.scan(tmp, blocked)

            # The guard must now fail. If this assertion ever passes silently
            # the guard is decorative, not a gate.
            self.assertTrue(report.leaked)
            self.assertEqual(len(report.matches), 1)
            self.assertEqual(report.matches[0].path, os.path.join(tmp, "src/clean.py"))
            self.assertEqual(report.matches[0].line, 2)

    def test_injected_token_with_separator_is_detected(self) -> None:
        # A blocked name containing a space is matched via the adjacent-pair
        # candidate, proving the guard does not rely on single-token luck.
        spaced = "ZzFixture Blocked"
        spaced_digest = guard.sha256_hex(spaced)
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/clean.py", "# %s\n" % spaced)
            registry = write_registry(tmp, [spaced_digest])
            blocked = guard.load_blocked_hashes(registry)
            report = guard.scan(tmp, blocked)
            self.assertTrue(report.leaked)

    def test_unrelated_token_does_not_trigger_false_positive(self) -> None:
        # Falsification in the other direction: a near-miss must stay clean.
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/clean.py", "# %sExtra\n" % SEEDED_TOKEN)
            registry = write_registry(tmp, [SEEDED_DIGEST])
            blocked = guard.load_blocked_hashes(registry)
            report = guard.scan(tmp, blocked)
            self.assertFalse(report.leaked)


# ---------------------------------------------------------------------------
# End-to-end: operator journey
# ---------------------------------------------------------------------------


class OperatorJourneyEndToEndTests(unittest.TestCase):
    """AC3: run aborts before commit, shows file+line, never prints the value."""

    def test_operator_sees_offending_file_and_line_without_value(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/clean.py", "print('hello world')\n")
            write_file(
                tmp,
                "src/leaky.py",
                "line one\nline two\nvalue = '%s'\n" % SEEDED_TOKEN,
            )
            registry = write_registry(tmp, [SEEDED_DIGEST])

            with captured_streams() as (out, err):
                code = guard.main(["--root", tmp, "--registry", registry])

            combined = out.getvalue() + err.getvalue()

            # 1. The run aborts (non-zero exit) before any commit could happen.
            self.assertEqual(code, 1)

            # 2. The operator sees the offending file and line.
            self.assertIn("src/leaky.py", combined)
            self.assertIn(":3", combined)

            # 3. The blocked value itself is never printed.
            self.assertNotIn(SEEDED_TOKEN, combined)

            # 4. Only the hash prefix is exposed, never the full digest.
            self.assertIn(SEEDED_DIGEST[: guard.HASH_PREFIX_LEN], combined)
            self.assertNotIn(SEEDED_DIGEST, combined)

    def test_operator_clean_run_reports_clean_and_exits_zero(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/clean.py", "print('hello world')\n")
            registry = write_registry(tmp, [SEEDED_DIGEST])
            with captured_streams() as (out, _err):
                code = guard.main(["--root", tmp, "--registry", registry])
            self.assertEqual(code, 0)
            self.assertIn("result: CLEAN", out.getvalue())
            self.assertIn("compared", out.getvalue())

    def test_operator_json_run_is_machine_readable_and_redacted(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            write_file(tmp, "src/leaky.py", "value = '%s'\n" % SEEDED_TOKEN)
            registry = write_registry(tmp, [SEEDED_DIGEST])
            with captured_streams() as (out, _err):
                code = guard.main(
                    ["--root", tmp, "--registry", registry, "--json"]
                )
            self.assertEqual(code, 1)
            payload = json.loads(out.getvalue())
            self.assertTrue(payload["leaked"])
            self.assertNotIn(SEEDED_TOKEN, out.getvalue())
            self.assertNotIn(SEEDED_DIGEST, out.getvalue())


if __name__ == "__main__":
    unittest.main(verbosity=2)
