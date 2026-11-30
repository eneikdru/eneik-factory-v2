"""Unit tests for scripts/entity_leak_guard.py.

Covers the pure hashing/matching logic, malformed-line handling and
exit-code mapping, including the injected-token falsification case
(BARCAN-TAG-06: actively try to break the guard, do not merely re-run it).

Run with:  python -m pytest tests/leak_guard -q
"""

from __future__ import annotations

import hashlib
import importlib.util
import io
import os
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard():
    """Import scripts/entity_leak_guard.py as a module without packaging it."""
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError(f"cannot load guard module from {GUARD_PATH}")
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
 def guard():
    return _load_guard()


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_salted_digest_is_deterministic_for_fixed_salt(guard):
    salt = "fixed-test-salt"
    token = "ENT-042"
    first = guard.salted_digest(token, salt)
    second = guard.salted_digest(token, salt)
    assert first == second
    assert first == hashlib.sha256((salt + token).encode("utf-8")).hexdigest()


def test_salted_digest_differs_across_salts(guard):
    token = "ENT-042"
    assert guard.salted_digest(token, "salt-a") != guard.salted_digest(token, "salt-b")


def test_salted_digest_does_not_contain_plaintext(guard):
    token = "ENT-042"
    digest = guard.salted_digest(token, "salt")
    assert token not in digest
    assert len(digest) == 64


def test_matching_digest_is_detected(guard):
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    assert guard.is_blocked("ENT-042", salt, blocked) is True


def test_non_matching_digest_is_allowed(guard):
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    assert guard.is_blocked("ENT-043", salt, blocked) is False


def test_matching_is_case_sensitive(guard):
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    assert guard.is_blocked("ent-042", salt, blocked) is False


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_parse_blocked_hashes_skips_blank_and_comment_lines(guard):
    raw = "\n# comment\n" + guard.salted_digest("ENT-001", "s") + "\n\n"
    parsed = guard.parse_blocked_hashes(raw)
    assert parsed == {guard.salted_digest("ENT-001", "s")}


def test_parse_blocked_hashes_rejects_non_hex_line(guard):
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.parse_blocked_hashes("not-a-hex-digest\n")


def test_parse_blocked_hashes_rejects_wrong_length(guard):
    with pytest.raises(guard.MalformedBlockedHashError):
        guard.parse_blocked_hashes("abc123\n")


def test_parse_blocked_hashes_accepts_empty_input(guard):
    assert guard.parse_blocked_hashes("") == set()


def test_scan_text_reports_line_numbers(guard):
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    text = "clean line\nENT-042 appears here\nanother clean line\n"
    findings = guard.scan_text(text, salt, blocked)
    assert len(findings) == 1
    assert findings[0].line_number == 2


def test_scan_text_never_echoes_blocked_value(guard):
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    findings = guard.scan_text("ENT-042\n", salt, blocked)
    assert findings
    rendered = guard.render_findings(findings)
    assert "ENT-042" not in rendered


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def test_exit_code_clean_is_zero(guard):
    assert guard.exit_code_for([]) == 0


def test_exit_code_leak_is_one(guard):
    finding = guard.Finding(path="a.txt", line_number=1)
    assert guard.exit_code_for([finding]) == 1


def test_exit_code_malformed_is_two(guard):
    assert guard.EXIT_MALFORMED == 2


# ---------------------------------------------------------------------------
# Falsification: injected token must be caught
# ---------------------------------------------------------------------------


def test_injected_token_is_caught(guard, tmp_path):
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    target = tmp_path / "injected.txt"
    target.write_text("harmless\nENT-042\n", encoding="utf-8")
    findings = guard.scan_paths([target], salt, blocked)
    assert len(findings) == 1
    assert findings[0].line_number == 2
    assert guard.exit_code_for(findings) == 1


def test_injected_token_in_filename_is_caught(guard, tmp_path):
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    target = tmp_path / "ENT-042.txt"
    target.write_text("clean\n", encoding="utf-8")
    findings = guard.scan_paths([target], salt, blocked)
    assert findings
    assert guard.exit_code_for(findings) == 1


def test_clean_tree_yields_no_findings(guard, tmp_path):
    salt = "fixed-test-salt"
    blocked = {guard.salted_digest("ENT-042", salt)}
    target = tmp_path / "clean.txt"
    target.write_text("nothing to see\n", encoding="utf-8")
    assert guard.scan_paths([target], salt, blocked) == []
