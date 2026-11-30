"""Unit tests for the pure hashing and matching logic of the leak guard.

Covers: salted digest comparison, malformed-line handling, exit-code mapping,
and the injected-token falsification case (Popper D008).
"""

from __future__ import annotations

import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))

from entity_leak_guard import (  # noqa: E402
    EXIT_CLEAN,
    EXIT_LEAK,
    EXIT_USAGE,
    Finding,
    RegistryError,
    exit_code_for,
    format_report,
    load_registry,
    salted_digest,
    scan_text,
)

SALT = "fixed-test-salt"
BLOCKED = "BlockedEntityName"


def _registry_for(*tokens: str) -> frozenset[str]:
    return frozenset(salted_digest(token, SALT) for token in tokens)


def test_salted_digest_is_deterministic_for_fixed_salt():
    assert salted_digest(BLOCKED, SALT) == salted_digest(BLOCKED, SALT)


def test_salted_digest_differs_across_salts():
    assert salted_digest(BLOCKED, SALT) != salted_digest(BLOCKED, "other-salt")


def test_salted_digest_is_64_hex_chars():
    digest = salted_digest(BLOCKED, SALT)
    assert len(digest) == 64
    assert all(c in "0123456789abcdef" for c in digest)


def test_salted_digest_rejects_non_string():
    with pytest.raises(TypeError):
        salted_digest(123, SALT)  # type: ignore[arg-type]


def test_load_registry_ignores_blank_and_comment_lines():
    digest = salted_digest(BLOCKED, SALT)
    registry = load_registry(["", "   ", "# comment", digest], SALT)
    assert registry == frozenset({digest})


def test_load_registry_rejects_malformed_line():
    with pytest.raises(RegistryError):
        load_registry(["not-a-digest"], SALT)


def test_load_registry_rejects_uppercase_hex():
    with pytest.raises(RegistryError):
        load_registry(["A" * 64], SALT)


def test_scan_text_clean_when_no_blocked_token():
    registry = _registry_for(BLOCKED)
    assert scan_text("harmless content\n", "f.txt", registry, SALT) == []


def test_scan_text_detects_blocked_token_with_line_number():
    registry = _registry_for(BLOCKED)
    text = "first line\nsecond has BlockedEntityName here\n"
    findings = scan_text(text, "f.txt", registry, SALT)
    assert len(findings) == 1
    assert findings[0].path == "f.txt"
    assert findings[0].line_number == 2


def test_scan_text_falsification_injected_token_is_caught():
    """Popper D008: actively inject a blocked token and require detection."""
    registry = _registry_for(BLOCKED)
    text = "prefix BlockedEntityName suffix"
    findings = scan_text(text, "injected.txt", registry, SALT)
    assert len(findings) == 1
    assert findings[0].line_number == 1


def test_scan_text_falsification_wrong_salt_misses_token():
    """A digest built with a different salt must not match: proves salting."""
    registry = frozenset({salted_digest(BLOCKED, "other-salt")})
    assert scan_text("BlockedEntityName", "f.txt", registry, SALT) == []


def test_scan_text_reports_each_occurrence():
    registry = _registry_for(BLOCKED)
    text = "BlockedEntityName\nBlockedEntityName\n"
    findings = scan_text(text, "f.txt", registry, SALT)
    assert [f.line_number for f in findings] == [1, 2]


def test_exit_code_mapping():
    assert exit_code_for([]) == EXIT_CLEAN
    assert exit_code_for([Finding("f.txt", 1, "0" * 64)]) == EXIT_LEAK


def test_exit_codes_are_distinct():
    assert len({EXIT_CLEAN, EXIT_LEAK, EXIT_USAGE}) == 3


def test_format_report_never_prints_blocked_value():
    registry = _registry_for(BLOCKED)
    findings = scan_text("BlockedEntityName", "f.txt", registry, SALT)
    report = format_report(findings)
    assert report == "f.txt:1"
    assert BLOCKED not in report
