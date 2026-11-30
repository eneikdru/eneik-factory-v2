"""Unit tests for the pure hashing and matching logic (AC 1)."""

from __future__ import annotations

import pytest

from entity_leak_guard import (
    EXIT_CLEAN,
    EXIT_LEAK,
    MalformedRegistryError,
    RegistryEntry,
    exit_code_for,
    iter_tokens,
    parse_registry,
    salted_digest,
    scan_text,
)

SALT = "fixed-test-salt"


def _entry(entity_id: str, slot_id: str, token: str) -> RegistryEntry:
    return RegistryEntry(entity_id=entity_id, slot_id=slot_id, digest=salted_digest(token, SALT))


def test_salted_digest_is_deterministic_and_salt_sensitive():
    assert salted_digest("Alice", SALT) == salted_digest("Alice", SALT)
    assert salted_digest("Alice", SALT) != salted_digest("Alice", "other-salt")
    assert len(salted_digest("Alice", SALT)) == 64


def test_salted_digest_separator_prevents_boundary_collision():
    assert salted_digest("ab", "c") != salted_digest("a", "bc")


def test_salted_digest_rejects_non_str():
    with pytest.raises(TypeError):
        salted_digest(123, SALT)  # type: ignore[arg-type]


def test_parse_registry_accepts_valid_lines_and_skips_comments():
    digest = salted_digest("Alice", SALT)
    lines = ["# header", "", f"ENT-001\tSLOT-00\t{digest}"]
    entries = parse_registry(lines)
    assert entries == [RegistryEntry("ENT-001", "SLOT-00", digest)]


def test_parse_registry_rejects_malformed_line_without_echoing_content():
    with pytest.raises(MalformedRegistryError) as excinfo:
        parse_registry(["ENT-001 SLOT-00 not-a-digest"])
    assert "line 1" in str(excinfo.value)
    assert "not-a-digest" not in str(excinfo.value)


def test_parse_registry_rejects_uppercase_digest():
    with pytest.raises(MalformedRegistryError):
        parse_registry(["ENT-001\tSLOT-00\t" + "A" * 64])


def test_iter_tokens_extracts_word_like_runs():
    assert list(iter_tokens("call Alice and Bob_2 now")) == ["call", "Alice", "and", "Bob_2", "now"]


def test_scan_text_finds_blocked_token_with_line_number():
    entries = [_entry("ENT-007", "SLOT-03", "Alice")]
    text = "line one\nhello Alice here\n"
    findings = scan_text("a.txt", text, entries, SALT)
    assert len(findings) == 1
    assert findings[0].line_number == 2
    assert findings[0].entity_id == "ENT-007"
    assert findings[0].slot_id == "SLOT-03"


def test_scan_text_clean_text_yields_no_findings():
    entries = [_entry("ENT-007", "SLOT-03", "Alice")]
    assert scan_text("a.txt", "nothing to see", entries, SALT) == []


def test_scan_text_does_not_match_substring_of_longer_token():
    entries = [_entry("ENT-007", "SLOT-03", "Alice")]
    assert scan_text("a.txt", "AliceInWonderland", entries, SALT) == []


def test_injected_token_falsification_case():
    """Popper D008: actively inject a blocked token and require detection."""
    entries = [_entry("ENT-042", "SLOT-11", "InjectedSecret")]
    text = "harmless\nInjectedSecret\nharmless"
    findings = scan_text("falsify.txt", text, entries, SALT)
    assert [f.entity_id for f in findings] == ["ENT-042"]
    assert findings[0].line_number == 2


def test_finding_render_never_contains_blocked_value():
    entries = [_entry("ENT-042", "SLOT-11", "InjectedSecret")]
    finding = scan_text("falsify.txt", "InjectedSecret", entries, SALT)[0]
    rendered = finding.render()
    assert "InjectedSecret" not in rendered
    assert "ENT-042" in rendered
    assert "falsify.txt:1" in rendered


def test_exit_code_mapping():
    entries = [_entry("ENT-001", "SLOT-00", "Alice")]
    assert exit_code_for([]) == EXIT_CLEAN
    assert exit_code_for(scan_text("a.txt", "Alice", entries, SALT)) == EXIT_LEAK
