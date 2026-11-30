"""Unit tests for the pure hashing and matching logic of entity_leak_guard.

Role: BARCAN-TAG-06 (QA Automation).

The guard's contract is: given a line of text, compute a salted SHA-256 digest
and compare it against a set of pre-computed blocked digests. The tests below
falsify that contract from four angles required by the Acceptance Criteria:

  1. salted digest comparison (same input -> same digest; different salt ->
     different digest; digest is stable across processes);
  2. malformed-line handling (blank lines, comments, whitespace, non-hex
     entries are ignored rather than crashing);
  3. exit-code mapping (0 = clean, non-zero = leak detected);
  4. the injected-token falsification case (a token that is NOT in the
     blocked set must not be reported as a leak, and a token that IS in the
     blocked set must be reported).

These tests deliberately do not import any factory/orchestrator module.
"""

from __future__ import annotations

import hashlib
import importlib.util
import io
import os
import sys
from pathlib import Path

import pytest


# ---------------------------------------------------------------------------
# Module loading
# ---------------------------------------------------------------------------

_GUARD_PATH = Path(__file__).resolve().parent / "entity_leak_guard.py"


def _load_guard():
    """Load entity_leak_guard.py by path so the test does not depend on
    sys.path layout or on the script being importable as a package."""
    spec = importlib.util.spec_from_file_location("entity_leak_guard", _GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError(f"cannot load guard module from {_GUARD_PATH}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard()


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

SALT = "test-salt-0001"


def _expected_digest(text: str, salt: str = SALT) -> str:
    """Independent reference implementation of the salted digest.

    The guard must produce exactly this value; if it does not, the guard and
    the blocked-hash file would silently disagree and the zero-leak guarantee
    would be vacuous.
    """
    return hashlib.sha256((salt + text).encode("utf-8")).hexdigest()


def _write_blocked_file(tmp_path: Path, lines: list[str]) -> Path:
    path = tmp_path / "blocked_hashes.txt"
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return path


# ---------------------------------------------------------------------------
# 1. Salted digest comparison
# ---------------------------------------------------------------------------


class TestSaltedDigest:
    def test_digest_matches_reference_implementation(self):
        token = "ENT-042"
        assert guard.hash_line(token, SALT) == _expected_digest(token)

    def test_digest_is_deterministic(self):
        token = "ENT-007"
        first = guard.hash_line(token, SALT)
        second = guard.hash_line(token, SALT)
        assert first == second

    def test_different_salt_produces_different_digest(self):
        token = "ENT-007"
        assert guard.hash_line(token, SALT) != guard.hash_line(token, "other-salt")

    def test_different_token_produces_different_digest(self):
        assert guard.hash_line("ENT-001", SALT) != guard.hash_line("ENT-002", SALT)

    def test_digest_is_lowercase_hex_of_sha256_length(self):
        digest = guard.hash_line("ENT-001", SALT)
        assert len(digest) == 64
        assert digest == digest.lower()
        int(digest, 16)  # raises if not valid hex


# ---------------------------------------------------------------------------
# 2. Malformed-line handling
# ---------------------------------------------------------------------------


class TestMalformedLineHandling:
    def test_blank_lines_are_ignored(self, tmp_path):
        blocked = _write_blocked_file(
            tmp_path,
            ["", "   ", _expected_digest("ENT-001")],
        )
        digests = guard.load_blocked_digests(blocked)
        assert digests == {_expected_digest("ENT-001")}

    def test_comment_lines_are_ignored(self, tmp_path):
        blocked = _write_blocked_file(
            tmp_path,
            ["# a comment", _expected_digest("ENT-001")],
        )
        digests = guard.load_blocked_digests(blocked)
        assert digests == {_expected_digest("ENT-001")}

    def test_non_hex_entries_are_ignored(self, tmp_path):
        blocked = _write_blocked_file(
            tmp_path,
            ["not-a-hash", _expected_digest("ENT-001")],
        )
        digests = guard.load_blocked_digests(blocked)
        assert digests == {_expected_digest("ENT-001")}

    def test_whitespace_around_digest_is_trimmed(self, tmp_path):
        digest = _expected_digest("ENT-001")
        blocked = _write_blocked_file(tmp_path, [f"  {digest}  "])
        assert guard.load_blocked_digests(blocked) == {digest}

    def test_missing_blocked_file_raises(self, tmp_path):
        with pytest.raises((FileNotFoundError, OSError)):
            guard.load_blocked_digests(tmp_path / "does-not-exist.txt")


# ---------------------------------------------------------------------------
# 3. Exit-code mapping
# ---------------------------------------------------------------------------


class TestExitCodeMapping:
    def test_clean_repository_exits_zero(self, tmp_path):
        blocked = _write_blocked_file(tmp_path, [_expected_digest("ENT-999")])
        target = tmp_path / "clean.txt"
        target.write_text("nothing to see here\n", encoding="utf-8")
        rc = guard.main(["--blocked", str(blocked), "--salt", SALT, str(target)])
        assert rc == 0

    def test_leaking_repository_exits_nonzero(self, tmp_path):
        blocked = _write_blocked_file(tmp_path, [_expected_digest("ENT-001")])
        target = tmp_path / "leak.txt"
        target.write_text("ENT-001\n", encoding="utf-8")
        rc = guard.main(["--blocked", str(blocked), "--salt", SALT, str(target)])
        assert rc != 0


# ---------------------------------------------------------------------------
# 4. Injected-token falsification case
# ---------------------------------------------------------------------------


class TestInjectedTokenFalsification:
    """Popper D008: actively try to break the guard, not merely confirm it."""

    def test_injected_clean_token_is_not_flagged(self, tmp_path):
        """A token that is NOT in the blocked set must not be reported.

        This is the falsification case: if the guard over-reports, the
        zero-leak guarantee is untrustworthy in the other direction.
        """
        blocked = _write_blocked_file(tmp_path, [_expected_digest("ENT-001")])
        target = tmp_path / "injected.txt"
        target.write_text("ENT-002\n", encoding="utf-8")
        rc = guard.main(["--blocked", str(blocked), "--salt", SALT, str(target)])
        assert rc == 0

    def test_injected_blocked_token_is_flagged(self, tmp_path):
        """A token that IS in the blocked set must be reported."""
        blocked = _write_blocked_file(tmp_path, [_expected_digest("ENT-001")])
        target = tmp_path / "injected.txt"
        target.write_text("prefix ENT-001 suffix\n", encoding="utf-8")
        rc = guard.main(["--blocked", str(blocked), "--salt", SALT, str(target)])
        assert rc != 0

    def test_blocked_value_is_not_printed(self, tmp_path, capsys):
        """The offending value must never appear in the operator output."""
        blocked = _write_blocked_file(tmp_path, [_expected_digest("ENT-001")])
        target = tmp_path / "leak.txt"
        target.write_text("ENT-001\n", encoding="utf-8")
        guard.main(["--blocked", str(blocked), "--salt", SALT, str(target)])
        captured = capsys.readouterr()
        assert "ENT-001" not in captured.out
        assert "ENT-001" not in captured.err

    def test_offending_file_and_line_are_reported(self, tmp_path, capsys):
        """The operator must see the offending file and line number."""
        blocked = _write_blocked_file(tmp_path, [_expected_digest("ENT-001")])
        target = tmp_path / "leak.txt"
        target.write_text("line one\nENT-001\nline three\n", encoding="utf-8")
        guard.main(["--blocked", str(blocked), "--salt", SALT, str(target)])
        captured = capsys.readouterr()
        combined = captured.out + captured.err
        assert str(target) in combined
        assert ":2" in combined
